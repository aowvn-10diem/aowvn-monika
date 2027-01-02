package vn.aow.monika.runner

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.pack.PackTransaction
import vn.aow.monika.config.CoreDef
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream

/**
 * Tải lõi libretro (.so) khi cần, theo link trong cấu hình.
 * Nâng cấp lõi = đổi "version" trong config, app tự tải lại. Không cần phát hành APK.
 */
class CoreManager(
    private val context: Context,
    private val http: OkHttpClient,
    private val configRepo: ConfigRepository,
) {
    // Theo thư viện native của CHÍNH app (không theo máy): máy x86 chạy app ARM qua lớp dịch vẫn cần lõi ARM, nếu không dlopen thất bại.
    private val abi: String = when (context.applicationInfo.nativeLibraryDir.substringAfterLast('/')) {
        "arm64" -> "arm64-v8a"
        "arm" -> "armeabi-v7a"
        "x86_64" -> "x86_64"
        "x86" -> "x86"
        else -> null
    } ?: Build.SUPPORTED_ABIS.firstOrNull { it in SUPPORTED_ABIS } ?: "arm64-v8a"

    fun systemDir() = File(context.filesDir, "system").apply { mkdirs() }
    private fun coreDir(id: String) = File(context.filesDir, "cores/$id")
    private fun versionFile(id: String) = File(coreDir(id), "version")

    fun installedVersion(id: String): String? = versionFile(id).takeIf { it.exists() }?.readText()

    /** Ghi chú về bản lõi đang cài (ngày tải, kích thước, Last-Modified của máy chủ) — đính vào báo lỗi. */
    fun info(id: String): String = runCatching { File(coreDir(id), "info.txt").readText() }.getOrDefault("")
    fun delete(id: String) = coreDir(id).deleteRecursively()

    private fun CoreDef.supportsAbi() = (abis.isEmpty() || abi in abis) && (artifacts.isEmpty() || abi in artifacts)
    private fun CoreDef.wantedVersion() = artifacts[abi]?.version ?: version

    /** Lõi có chạy được trên kiến trúc CPU của app này không (vd. melondsds chỉ có bản arm64). */
    fun supports(id: String): Boolean {
        val def = configRepo.current.cores[id] ?: return false
        return def.supportsAbi()
    }

    fun isReady(id: String): Boolean {
        val def = configRepo.current.cores[id] ?: return false
        val so = File(coreDir(id), "${id}_libretro_android.so")
        return def.supportsAbi() && so.isFile && so.length() > 0 && installedVersion(id) == def.wantedVersion() &&
            (def.systemFiles == null || SystemFilesCache(systemDir()).ready(id, def.systemFiles, def.wantedVersion()))
    }

    /** Tải sẵn lõi cho các hệ máy đang có game (chạy ngầm) → bấm Chơi vào game ngay, không chờ tải. */
    suspend fun prefetch(ids: Collection<String>) {
        for (id in ids.distinct()) if (!isReady(id)) runCatching { ensureCore(id) }
    }

    /** Các lõi trong [ids] còn thiếu/lỗi thời (bỏ lõi không tồn tại trong config hoặc không hợp ABI máy này). */
    fun missing(ids: Collection<String>): List<String> = ids.distinct().filter { id ->
        val def = configRepo.current.cores[id] ?: return@filter false
        def.supportsAbi() && !isReady(id)
    }

    /**
     * Tải lần lượt các lõi còn thiếu; [onProgress](tên lõi, thứ tự, tổng, %) để báo thông báo. Trả về số lõi tải được.
     * Lõi nào lỗi (mạng...) thì bỏ qua, bấm Chơi sẽ tự tải lại.
     */
    suspend fun prefetchWithProgress(ids: Collection<String>, onProgress: (String, Int, Int, Int) -> Unit): Int {
        val todo = missing(ids)
        var ok = 0
        todo.forEachIndexed { i, id ->
            onProgress(id, i + 1, todo.size, 0)
            val done = runCatching { ensureCore(id, onProgress = { st -> st.percent?.let { onProgress(id, i + 1, todo.size, it) } }) }
            if (done.isSuccess) ok++
        }
        return ok
    }

    /** Khóa theo tiến trình (Mutex) rồi khóa theo file (giữa tiến trình chính và tiến trình :game) → không ghi đè lõi của nhau. */
    suspend fun ensureCore(id: String, onProgress: (CoreProgress) -> Unit = {}): File = withContext(Dispatchers.IO) {
        PackTransaction.locked(coreDir(id)) { ensureCoreLocked(id, onProgress) }
    }

    private suspend fun ensureCoreLocked(id: String, onProgress: (CoreProgress) -> Unit): File = withContext(Dispatchers.IO) {
        val def = configRepo.current.cores[id] ?: throw IOException("Cấu hình chưa có lõi '$id'")
        if (!def.supportsAbi()) throw unsupported(id, def)
        onProgress(CoreProgress("core-check"))
        val wantedVersion = def.wantedVersion()
        val so = File(coreDir(id), "${id}_libretro_android.so")
        if (!so.isFile || so.length() == 0L || installedVersion(id) != wantedVersion) {
            onProgress(CoreProgress("core-download"))
            val artifact = def.artifacts[abi]
            if (artifact == null) installFromBuildbot(id, def, so, onProgress)
            else installPinned(id, artifact, wantedVersion, so, onProgress)
        } else {
            onProgress(CoreProgress("core-cache", so.length(), so.length()))
        }
        def.systemFiles?.let { url ->
            // Một số lõi (PPSSPP...) cần thêm file hệ thống: font, dữ liệu...
            val cache = SystemFilesCache(systemDir())
            if (!cache.ready(id, url, wantedVersion)) {
                onProgress(CoreProgress("system-download"))
                download(url) { cache.install(id, url, wantedVersion, it) }
            }
        }
        // Đánh dấu vừa dùng → bộ dọn bộ đệm không xóa lõi đang dùng thường xuyên.
        coreDir(id).setLastModified(System.currentTimeMillis())
        so
    }

    private fun unsupported(id: String, def: CoreDef): IOException {
        val allowed = if (def.artifacts.isEmpty()) def.abis else def.artifacts.keys.filter { def.abis.isEmpty() || it in def.abis }
        // Máy không chạy được lõi (vd. 3DS chỉ có citra arm64): nói rõ máy này chưa chơi được hệ đó, không bảo "mở lại game".
        val systems = configRepo.current.systems.filter { it.core == id || id in it.altCores }.map { it.name }
        return vn.aow.monika.ui.UserFacingIOException(vn.aow.monika.ui.UserErrorText.deviceNotSupported(systems, abi),
            IOException("Lõi $id chỉ chạy trên ${allowed.joinToString(" / ")} (máy: $abi)"))
    }

    /** Lõi lấy theo link buildbot (không có sha256). */
    private suspend fun installFromBuildbot(id: String, def: CoreDef, so: File, onProgress: (CoreProgress) -> Unit) {
        coreDir(id).mkdirs()
        val tmp = File(coreDir(id), "download.tmp").apply { delete() }
        val archive = File(coreDir(id), "download.zip")
        var serverDate = ""
        try {
            http.newCall(Request.Builder().url(def.url.replace("{abi}", abi)).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Tải lõi thất bại (HTTP ${response.code})")
                serverDate = response.header("Last-Modified").orEmpty()
                val body = response.body ?: throw IOException("Gói lõi không có nội dung")
                body.byteStream().use { input ->
                    downloadCore(input, archive, body.contentLength()) { read, total -> onProgress(CoreProgress("core-download", read, total)) }
                }
            }
            onProgress(CoreProgress("core-unzip"))
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: throw IOException("Gói lõi không chứa file .so")
                    if (entry.name.endsWith(".so")) {
                        tmp.outputStream().use { zip.copyTo(it) }
                        break
                    }
                }
            }
        } finally {
            archive.delete()
        }
        // Nhánh buildbot nightly không có sha256: vẫn phải chặn ZIP cắt cụt / .so sai ABI ở đây,
        // nếu không nó được cài rồi `dlopen` lỗi → người chơi chỉ thấy `core-error` mã 0.
        try {
            PackTransaction.validateElf(tmp, abi)
        } catch (e: IOException) { // diag: bỏ qua lỗi không bị nuốt — ném lại kèm nguyên nhân, op mo-game đã ghi báo cáo
            // Giữ nguyên nhân gốc cho chẩn đoán, nhưng câu người chơi đọc phải nói đúng chuyện gì xảy ra.
            throw IOException("Gói lõi $id tải về hỏng hoặc sai ABI $abi — thử lại sau.", e)
        }
        if (!tmp.renameTo(so)) throw IOException("Không lưu được lõi $id")
        versionFile(id).writeText(def.version)
        runCatching { // diag: bỏ qua info.txt chỉ là thông tin phụ, ghi hỏng không được chặn mở game
            writeCoreInfo(coreDir(id), def.version, so, serverDate)
        }
    }

    /** Ảnh chụp lõi ghim theo sha256. */
    private suspend fun installPinned(id: String, artifact: vn.aow.monika.config.CoreArtifact, wantedVersion: String, so: File, onProgress: (CoreProgress) -> Unit) {
        val url = artifact.url
        val expectedHash = artifact.sha256
        if (!expectedHash.matches(Regex("[a-fA-F0-9]{64}")) || wantedVersion.isBlank())
            throw IOException("Ảnh chụp lõi thiếu hash/version")
        PackTransaction.install(coreDir(id), readOnly = true) { archive, candidate ->
            var serverDate = ""; var lastBytes = -1L; var lastPct = -1
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Tải lõi thất bại (HTTP ${response.code})")
                serverDate = response.header("Last-Modified").orEmpty()
                val body = response.body ?: throw IOException("Gói lõi không có nội dung")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    PackTransaction.download(input, archive, expectedHash, total, onBytes = { read ->
                        val pct = if (total > 0) (read * 100 / total).toInt().coerceIn(0, 100) else -1
                        if (pct != lastPct || read - lastBytes >= 256 * 1024 || read == total) {
                            lastPct = pct; lastBytes = read
                            onProgress(CoreProgress("core-download", read, total))
                        }
                    }, wrapNetwork = vn.aow.monika.diag.Diagnostics::networkStream)
                }
            }
            onProgress(CoreProgress("core-unzip"))
            PackTransaction.unzip(archive, candidate)
            PackTransaction.validate(candidate, so.name, abi)
            File(candidate, "version").writeText(wantedVersion)
            writeCoreInfo(candidate, wantedVersion, File(candidate, so.name), serverDate)
        }
    }

    /**
     * Ghi `info.txt` — tệp được đính vào mọi báo cáo qua `Diagnostics.coreInfo`. Dòng cũ
     * (`cfg v… · <abi> · …KB · tải <ngày>`) giữ nguyên từng chữ để bản cũ đọc lại vẫn như trước; chỉ **thêm**
     * một dòng `build_id=<hex>` khi `.so` còn `NT_GNU_BUILD_ID`, nhờ đó báo cáo `native` ghép được đúng gói
     * ký hiệu của lõi đã cài (kể cả lõi tải từ buildbot, vốn không có `sha256`).
     */
    private fun writeCoreInfo(dir: File, version: String, so: File, serverDate: String) {
        val base = "cfg v$version · $abi · ${so.length() / 1024}KB · tải " +
            java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.US).format(System.currentTimeMillis()) +
            (if (serverDate.isNotBlank()) " · bản dựng $serverDate" else "")
        val buildId = PackTransaction.buildId(so)
        File(dir, "info.txt").writeText(if (buildId.isNullOrBlank()) base else "$base\nbuild_id=$buildId")
    }

    private suspend fun downloadCore(input: java.io.InputStream, archive: File, total: Long, progress: suspend (Long, Long) -> Unit) {
        // V166: `input` là luồng mạng → bọc để đứt giữa chừng được đánh dấu là chuyện mạng.
        val source = vn.aow.monika.diag.Diagnostics.networkStream(input)
        archive.outputStream().use { output ->
            val buffer = ByteArray(64 * 1024)
            var read = 0L; var lastBytes = 0L; var lastPct = -1
            while (true) {
                currentCoroutineContext().ensureActive() // người chơi rời màn thì thôi tải
                val n = source.read(buffer)
                if (n < 0) break
                output.write(buffer, 0, n); read += n
                val pct = if (total > 0) (read * 100 / total).toInt() else -1
                if (pct != lastPct || read - lastBytes >= 256 * 1024) {
                    lastPct = pct; lastBytes = read; progress(read, total)
                }
            }
            progress(read, total)
        }
    }

    private fun download(url: String, onHeaders: ((String) -> Unit)? = null, progress: ((Int) -> Unit)? = null, consume: (ZipInputStream) -> Unit) {
        http.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Tải thất bại (HTTP ${response.code}): $url")
            onHeaders?.invoke(response.header("Last-Modified").orEmpty())
            val body = response.body!!
            val total = body.contentLength()
            // Đếm byte đã tải để báo % (máy chậm mạng biết đang tải chứ không phải treo).
            val counting = object : java.io.FilterInputStream(body.byteStream()) {
                var read = 0L
                private fun tick(n: Long) { if (n > 0) { read += n; if (total > 0) progress?.invoke((read * 100 / total).toInt().coerceIn(0, 100)) } }
                override fun read(): Int = super.read().also { if (it >= 0) tick(1) }
                override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { tick(it.toLong()) }
            }
            // V166: giải nén NGAY TRÊN luồng mạng → đứt luồng ở đây là chuyện mạng (đánh dấu nguồn).
            vn.aow.monika.diag.Diagnostics.networkRead {
                ZipInputStream(counting.buffered()).use(consume)
            }
        }
    }

    /** Câu người chơi đọc khi chuẩn bị lõi lỗi; bản GitHub tải lõi từ mạng nên khuyên kiểm tra mạng. */
    fun failureText(error: Throwable): String =
        vn.aow.monika.ui.UserErrorText.of(error, vn.aow.monika.ui.UserErrorText.Action.LOAD_CORE)

    companion object {
        private val SUPPORTED_ABIS = setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
    }
}
