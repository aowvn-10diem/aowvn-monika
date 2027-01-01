package vn.aow.monika.download

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.webkit.CookieManager
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.aow.monika.Prefs
import vn.aow.monika.library.GameMeta
import vn.aow.monika.library.GameStorage
import vn.aow.monika.library.ImportWorker
import vn.aow.monika.notify.Notifier
import vn.aow.monika.runner.Installer
import vn.aow.monika.ui.MainActivity
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

enum class DlState { RUNNING, READY, SAVING, SAVED, FAILED, CANCELED }

/**
 * Máy chủ trả mã lỗi HTTP (không phải 2xx/3xx). Phân biệt để báo cáo đúng chỗ:
 * 4xx là link chết / tệp đã bị xoá / máy chủ chặn — chuyện của nguồn tải, người chơi chỉ cần link khác;
 * 5xx mới là sự cố phía máy chủ cần biết (có thể do app gửi sai).
 */
class HttpStatusException(
    val code: Int,
    message: String = if (code in 400..499) "Máy chủ trả lỗi $code — liên kết có thể đã hỏng hoặc tệp đã bị xoá. Hãy tìm link tải khác trong bài viết."
    else "Máy chủ trả lỗi $code. Hãy thử lại sau ít phút.",
) : IOException(message), vn.aow.monika.ui.UserFacingError {
    val serverSide: Boolean get() = code >= 500
}

/** Nơi lưu file đã tải. */
sealed interface SaveDest {
    /** Thư viện game của Monika (thư mục _TaiVe → tự đưa vào Thư viện, giải nén nếu cần). */
    data object Library : SaveDest
    /** Thư mục Tải xuống chung của máy. */
    data object Downloads : SaveDest
    /** Thư mục người dùng tự chọn (SAF). */
    data class Folder(val treeUri: String, val label: String) : SaveDest
}

/** 1 lượt tải từ trình duyệt nhúng. File ĐÃ được tải về ngay lúc bấm; đặt tên / chọn nơi lưu chỉ quyết định chuyển nó đi đâu. */
class DlJob(val id: Int, val url: String, val userAgent: String?, val referer: String?, val mime: String?, val meta: GameMeta?) {
    var name by mutableStateOf("")
    var total by mutableLongStateOf(-1L)
    var done by mutableLongStateOf(0L)
    var speed by mutableLongStateOf(0L)
    var state by mutableStateOf(DlState.RUNNING)
    var error by mutableStateOf<String?>(null)
    var confirmed by mutableStateOf(false)
    /** V193: người dùng đã thấy cảnh báo nguồn Pixeldrain và đồng ý tải — tách khỏi [confirmed] (tên/nơi lưu). */
    var pixeldrainConfirmed = false
    /** Link ban đầu hoặc một bước chuyển hướng là Pixeldrain → bảng tải ghi nguồn bên thứ ba. */
    var viaPixeldrain by mutableStateOf(false)
    /** Màn mở bảng tải này tự lo lưu khi đóng; trình duyệt đóng không được lưu hộ. */
    var ownSheet = false
    /** Link Pixeldrain đang tải (sau chuyển hướng), để mở trình duyệt ngoài khi lỗi. */
    @Volatile var pixeldrainPage: String? = null
    @Volatile var dest: SaveDest? = null
    @Volatile var call: Call? = null
    @Volatile var savedName: String = ""
    val finishing = java.util.concurrent.atomic.AtomicBoolean(false)
    lateinit var part: File

    val progress: Float get() = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else -1f
    val active get() = state == DlState.RUNNING || state == DlState.SAVING || (state == DlState.READY && confirmed)
}

/**
 * Trình quản lý tải của Monika cho trình duyệt nhúng.
 * Luồng: link tải → BẮT ĐẦU TẢI NGAY vào thư mục tạm cùng ổ với thư viện game → hiện menu popup (tên + nơi lưu) →
 * người dùng đồng ý thì chuyển file sang đúng chỗ (cùng ổ = đổi tên tức thì, không chép) → thông báo hoàn tất.
 * Tải nền có dịch vụ nền + thông báo tiến độ, tiến độ hiện ở góc trình duyệt.
 */
class BrowserDownloads(
    private val context: Context,
    private val http: OkHttpClient,
    private val prefs: Prefs,
    /** [A109] APK chính chủ: được tải Pixeldrain không cần dán link. */
    private val official: () -> Boolean = { false },
    private val hosts: () -> List<vn.aow.monika.config.DownloadHost> = { emptyList() },
) {
    val jobs = mutableStateListOf<DlJob>()
    /** Lượt tải cần hỏi tên / nơi lưu (hiện menu popup). */
    var sheetFor by mutableStateOf<DlJob?>(null)
    /** Test hook: báo khi một job kết thúc (mọi nhánh tải). */
    @Volatile internal var onJobFinished: ((DlJob) -> Unit)? = null
    /** Thông báo ngắn "đã tải xong" hiện ở góc. */
    var justSaved by mutableStateOf<String?>(null)
    /** Thư mục vừa chọn từ trình chọn thư mục hệ thống, chờ menu popup nhận. */
    var pickedFolder by mutableStateOf<SaveDest.Folder?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val ids = AtomicInteger(1)

    private fun staging(): File = runCatching { File(GameStorage.downloads(context), ".tmp").apply { mkdirs() } }
        .getOrNull()?.takeIf { it.isDirectory && it.canWrite() } ?: File(context.cacheDir, "dl").apply { mkdirs() }

    /** Bắt đầu tải ngay. Gọi từ luồng bất kỳ. [confirmed] = người dùng đã xác nhận cảnh báo ở hộp thoại dán link. */
    fun start(url: String, userAgent: String?, contentDisposition: String?, mime: String?, referer: String?, meta: GameMeta? = null, confirmed: Boolean = false, pixeldrainConfirmed: Boolean = false): DlJob {
        val job = DlJob(ids.getAndIncrement(), url, userAgent, referer, mime, meta)
        job.name = suggestName(url, contentDisposition, mime)
        job.pixeldrainConfirmed = pixeldrainConfirmed
        if (PixeldrainHost.matches(url)) {
            job.viaPixeldrain = true
            job.pixeldrainPage = PixeldrainHost.pageUrl(url)
        }
        // V193 G2: chốt chặn cuối — không có đồng ý cảnh báo Pixeldrain thì không phát request nào.
        if (PixeldrainHost.matches(url) && !job.pixeldrainConfirmed) {
            job.error = "${PixeldrainHost.WARNING} Hãy dán link Pixeldrain trong mục Tải xuống để xác nhận."
            job.state = DlState.FAILED
            main.post { jobs.add(job) }
            return job
        }
        job.part = File(staging(), "${System.currentTimeMillis()}-${job.id}.part")
        main.post { jobs.add(job); sheetFor = job; ensureService() }
        scope.launch { vn.aow.monika.library.Prefetch.onDownloadStart(context, meta?.labels.orEmpty(), job.name) }
        scope.launch { download(job) }
        return job
    }

    private fun download(job: DlJob) {
        try {
            // V193: tự theo redirect bị tắt cho luồng này để kiểm từng hop; client dùng chung không đổi.
            val client = http.newBuilder()
                .followRedirects(false).followSslRedirects(false)
                .readTimeout(0, java.util.concurrent.TimeUnit.SECONDS).callTimeout(0, java.util.concurrent.TimeUnit.SECONDS)
                .build()
            var url = job.url
            var hops = 0
            while (true) {
                val b = Request.Builder().url(url)
                job.userAgent?.let { b.header("User-Agent", it) }
                job.referer?.let { b.header("Referer", it) }
                // diag: bỏ qua cookie không đọc được là lỗi hệ thống, không phải lỗi app.
                runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()?.takeIf { it.isNotBlank() }?.let { b.header("Cookie", it) }
                val call = client.newCall(b.build())
                job.call = call
                var nextUrl: String? = null
                call.execute().use { r ->
                    if (r.code in 300..399) {
                        val location = r.header("Location") ?: throw IOException("Chuyển hướng thiếu Location")
                        val next = r.request.url.resolve(location) ?: throw IOException("Chuyển hướng không hợp lệ")
                        var target = next.toString()
                        if (PixeldrainHost.matches(target)) {
                            // Chốt từng hop: bản không chính chủ chưa đồng ý cảnh báo thì không gửi request tới Pixeldrain.
                            if (!job.pixeldrainConfirmed && !official()) {
                                throw vn.aow.monika.ui.UserFacingIOException("${PixeldrainHost.WARNING} Link này chuyển tới Pixeldrain; hãy dán link Pixeldrain trong mục Tải xuống để xác nhận.")
                            }
                            job.pixeldrainPage = PixeldrainHost.pageUrl(target)
                            main.post { job.viaPixeldrain = true }
                            // [A109] Chuyển tới trang xem tệp thì đổi sang link API, không tải nhầm trang HTML.
                            if (official() && PixeldrainHost.isViewerPage(target)) {
                                target = (PixeldrainHost.target(target, hosts()) as? PixeldrainHost.Target.Single)?.directUrl
                                    ?: throw vn.aow.monika.ui.UserFacingIOException("Link Pixeldrain này chưa tải thẳng được. Hãy mở bằng trình duyệt.")
                            }
                        }
                        if (++hops > MAX_REDIRECTS) throw IOException("Quá nhiều chuyển hướng")
                        nextUrl = target
                        return@use
                    }
                    if (!r.isSuccessful) {
                        if (!official() || !PixeldrainHost.matches(url)) throw HttpStatusException(r.code)
                        // diag: bỏ qua thân lỗi đứt giữa chừng — vẫn báo theo mã HTTP.
                        val body = runCatching { r.peekBody(4096).string() }.getOrDefault("")
                        throw HttpStatusException(r.code, PixeldrainHost.errorText(PixeldrainApi.errorValue(body), r.code))
                    }
                    // Kiểm "đã xác nhận" LẠI trên luồng chính lúc áp tên: nếu người dùng đặt tên đúng lúc tiêu đề máy chủ về (race), tên người dùng đặt không được bị đè.
                    r.header("Content-Disposition")?.let { cd -> main.post { if (!job.confirmed) job.name = suggestName(job.url, cd, job.mime) } }
                    val len = r.body!!.contentLength()
                    main.post { job.total = len }
                    var last = System.nanoTime(); var lastBytes = 0L; var got = 0L
                    job.part.parentFile?.mkdirs()
                    r.body!!.byteStream().use { ins ->
                        // V166: `ins` là luồng mạng → bọc để đứt giữa chừng được đánh dấu là chuyện mạng.
                        val source = vn.aow.monika.diag.Diagnostics.networkStream(ins)
                        job.part.outputStream().buffered(1 shl 16).use { out ->
                            val buf = ByteArray(1 shl 16)
                            while (true) {
                                val n = source.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n); got += n
                                val now = System.nanoTime()
                                if (now - last > 250_000_000L) {
                                    val sp = (got - lastBytes) * 1_000_000_000L / (now - last)
                                    val g = got
                                    main.post { job.done = g; job.speed = sp }
                                    last = now; lastBytes = got
                                }
                            }
                        }
                    }
                    main.post { job.done = got; if (job.total < 0) job.total = got; job.speed = 0 }
                }
                val next = nextUrl ?: break
                url = next
            }
            if (job.state == DlState.CANCELED) { runCatching { job.part.delete() }; return }
            // Hủy có thể xen vào giữa lúc kiểm tra ở trên và lúc chạy trên luồng chính → không được ghi đè trạng thái "đã hủy".
            // Đặt READY và quyết định chuyển file CÙNG MỘT chỗ trên luồng chính: nếu người dùng xác nhận đúng lúc tải vừa xong
            // (trước khi READY được gắn) thì confirm() không thấy READY → file kẹt ở thư mục tạm. Giờ cả hai nhánh đều gọi startFinish (chỉ chạy 1 lần).
            main.post { if (job.state != DlState.CANCELED) { job.state = DlState.READY; if (job.confirmed) startFinish(job) } }
        } catch (e: Exception) {
            runCatching { job.part.delete() }
            if (job.state == DlState.CANCELED) return
            vn.aow.monika.diag.Diagnostics.opFail(
                context, vn.aow.monika.diag.Diagnostics.Op.DOWNLOAD, "tai-ve", e, job.name,
                // 4xx = link chết/nguồn chặn (người chơi đổi link là xong) → chỉ ghi vệt; 5xx mới lập báo cáo.
                expected = { it is HttpStatusException && !it.serverSide },
            )
            // Lỗi HTTP (gồm lời của PixeldrainHost.errorText cho link Pixeldrain) giữ nguyên câu; lỗi khác đổi sang lời thường.
            val shown = (e as? HttpStatusException)?.message
                ?: vn.aow.monika.ui.UserErrorText.of(e, vn.aow.monika.ui.UserErrorText.Action.DOWNLOAD)
            main.post { job.error = shown; job.state = DlState.FAILED }
            // [A109] Bản chính chủ: lượt Pixeldrain lỗi thì bấm thông báo mở trang của họ trong trình duyệt ngoài.
            val page = job.pixeldrainPage?.takeIf { official() }
            Notifier.downloadDone(
                context, "Tải thất bại",
                "${job.name}: $shown" + if (page != null) " Bấm để mở bằng trình duyệt." else "",
                page?.let { Intent(Intent.ACTION_VIEW, Uri.parse(it)) } ?: Intent(context, MainActivity::class.java),
            )
        } finally {
            onJobFinished?.invoke(job)
        }
    }

    /** Người dùng đã đặt tên + chọn nơi lưu: nếu file đã tải xong thì chuyển đi ngay, chưa xong thì tự chuyển khi tải xong. */
    fun confirm(job: DlJob, name: String, dest: SaveDest) {
        job.name = sanitize(name).ifBlank { job.name }
        job.dest = dest
        job.confirmed = true
        when (dest) {
            SaveDest.Library -> prefs.dlDest = "lib"
            SaveDest.Downloads -> prefs.dlDest = "dl"
            is SaveDest.Folder -> { prefs.dlDest = "folder"; prefs.dlFolder = dest.treeUri; prefs.dlFolderLabel = dest.label }
        }
        if (sheetFor === job) sheetFor = null
        if (job.state == DlState.READY) startFinish(job)
    }

    private fun startFinish(job: DlJob) {
        if (job.finishing.compareAndSet(false, true)) scope.launch { finish(job) }
    }

    /** Lượt tải bị bỏ dở chưa chọn nơi lưu (đóng trình duyệt) → lưu theo lựa chọn lần trước, không để mất. */
    fun autoConfirmPending() {
        jobs.filter { !it.ownSheet && !it.confirmed && (it.state == DlState.RUNNING || it.state == DlState.READY) }.forEach { confirm(it, it.name, defaultDest()) }
    }

    fun defaultDest(): SaveDest = when (prefs.dlDest) {
        "dl" -> SaveDest.Downloads
        "folder" -> prefs.dlFolder?.let { SaveDest.Folder(it, prefs.dlFolderLabel ?: "Thư mục đã chọn") } ?: SaveDest.Library
        else -> SaveDest.Library
    }

    fun cancel(job: DlJob) {
        job.state = DlState.CANCELED
        runCatching { job.call?.cancel() }
        scope.launch { runCatching { job.part.delete() } }
        // Đặt sau lệnh thêm vào danh sách (đã post từ start) để không sót lượt tải đã hủy.
        main.post { if (sheetFor === job) sheetFor = null; jobs.remove(job) }
    }

    fun dismiss(job: DlJob) { if (job.state == DlState.SAVED || job.state == DlState.FAILED) jobs.remove(job) }

    // ---- Chuyển file sang đúng nơi ----

    private fun finish(job: DlJob) {
        main.post { job.state = DlState.SAVING }
        val name = job.name
        try {
            val dest = job.dest ?: SaveDest.Library
            var openIntent: Intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            var place = ""
            when (dest) {
                SaveDest.Library -> {
                    val target = unique(File(GameStorage.downloads(context), name))
                    if (!job.part.renameTo(target)) { job.part.inputStream().use { i -> target.outputStream().use { i.copyTo(it) } }; job.part.delete() }
                    job.savedName = target.name
                    place = "Thư viện game"
                    if (target.extension.lowercase() in setOf("apk", "apks", "xapk", "apkm")) openIntent = vn.aow.monika.apkinstall.ApkInstallActivity.intent(context, target)
                    else ImportWorker.enqueue(context, target, job.meta?.toJson())
                }
                SaveDest.Downloads -> {
                    val uri = saveToMediaStore(job, name)
                    place = "Tải xuống"
                    openIntent = viewIntent(uri, mimeOf(name))
                }
                is SaveDest.Folder -> {
                    val tree = DocumentFile.fromTreeUri(context, Uri.parse(dest.treeUri)) ?: throw vn.aow.monika.ui.UserFacingIOException("Không mở được thư mục đã chọn (có thể đã bị xoá hoặc hết quyền). Hãy bấm \"Chọn thư mục khác…\" để chọn thư mục lưu khác rồi tải lại.")
                    val doc = tree.createFile(mimeOf(name), name) ?: throw vn.aow.monika.ui.UserFacingIOException("Không tạo được tệp trong thư mục đã chọn. Hãy bấm \"Chọn thư mục khác…\" để chọn thư mục lưu khác rồi tải lại.")
                    context.contentResolver.openOutputStream(doc.uri)!!.use { o -> job.part.inputStream().use { it.copyTo(o) } }
                    job.part.delete()
                    job.savedName = doc.name ?: name
                    place = dest.label
                    openIntent = viewIntent(doc.uri, mimeOf(name))
                }
            }
            main.post {
                job.state = DlState.SAVED
                justSaved = "Đã tải xong · ${job.savedName.ifBlank { name }}"
                jobs.remove(job)
            }
            Notifier.downloadDone(context, "Đã tải xong", "${job.savedName.ifBlank { name }} · lưu ở $place", openIntent)
        } catch (e: Exception) {
            vn.aow.monika.diag.Diagnostics.opFail(context, vn.aow.monika.diag.Diagnostics.Op.DOWNLOAD, "luu-file", e, name)
            val shown = vn.aow.monika.ui.UserErrorText.of(e, vn.aow.monika.ui.UserErrorText.Action.SAVE_FILE)
            main.post { job.error = shown; job.state = DlState.FAILED }
            Notifier.downloadDone(context, "Không lưu được file", "$name: $shown", Intent(context, MainActivity::class.java))
        }
    }

    private fun saveToMediaStore(job: DlJob, name: String): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, mimeOf(name))
                put(MediaStore.Downloads.RELATIVE_PATH, "Download/")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw IOException("Không ghi được vào Tải xuống")
            context.contentResolver.openOutputStream(uri)!!.use { o -> job.part.inputStream().use { it.copyTo(o) } }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            job.part.delete()
            job.savedName = name
            return uri
        }
        // Android 9 trở xuống: chưa có quyền ghi thì Tải xuống công khai không ghi được → lưu Tải xuống riêng của app.
        val shared = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
        val dir = if ((shared.isDirectory || shared.mkdirs()) && shared.canWrite()) shared
        else context.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS) ?: throw IOException("Không ghi được vào Tải xuống")
        val target = unique(File(dir.apply { mkdirs() }, name))
        if (!job.part.renameTo(target)) { job.part.inputStream().use { i -> target.outputStream().use { i.copyTo(it) } }; job.part.delete() }
        job.savedName = target.name
        return androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.files", target)
    }

    private fun viewIntent(uri: Uri, mime: String) =
        Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

    // ---- Dịch vụ nền: giữ tiến trình sống + thông báo tiến độ khi ra khỏi trình duyệt ----

    private fun ensureService() {
        runCatching { ContextCompat.startForegroundService(context, Intent(context, BrowserDownloadService::class.java)) }
    }

    fun activeJobs(): List<DlJob> = jobs.filter { it.active }

    companion object {
        private const val MAX_REDIRECTS = 5
        fun sanitize(n: String) = n.replace(Regex("""[\\/:*?"<>|]"""), "_").trim().trim('.').take(180)

        fun suggestName(url: String, disposition: String?, mime: String?): String {
            val utf8 = disposition?.let { Regex("""filename\*=(?:UTF-8|utf-8)''([^;]+)""").find(it)?.groupValues?.get(1) }
                ?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() }
            return sanitize(utf8 ?: URLUtil.guessFileName(url, disposition, mime)).ifBlank { "tai-ve" }
        }

        fun mimeOf(name: String): String =
            MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase()) ?: "application/octet-stream"

        fun unique(f: File): File {
            if (!f.exists()) return f
            val base = f.nameWithoutExtension; val ext = f.extension.let { if (it.isEmpty()) "" else ".$it" }
            var i = 1
            while (true) { val c = File(f.parentFile, "$base ($i)$ext"); if (!c.exists()) return c; i++ }
        }
    }
}
