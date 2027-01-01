package vn.aow.monika.library

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipInputStream
import vn.aow.monika.ui.UserErrorText
import vn.aow.monika.util.SafeZipPath

data class ImportResult(
    /** Thư mục game trong thư viện. */
    val dir: File,
    /** Null = thành công. Có lỗi thì file nén gốc vẫn nằm trong [dir] để giải nén lại sau. */
    val error: String? = null,
    /** File nén nhiều phần chưa đủ bộ → đang chờ phần tiếp theo (dir = thư mục chờ, không phải thư viện). */
    val pending: Boolean = false,
    /** [error] là do máy hết chỗ trống: thêm tiếp tệp khác cũng sẽ hỏng (xem [ImportBatch]). */
    val noSpace: Boolean = false,
) {
    /** Câu báo giải nén hỏng kèm việc cần làm; [error] đã nhắc nút "Giải nén" thì không nhắc lần hai. */
    fun extractFailureText(where: String): String =
        error.orEmpty() + if ("\"Giải nén\"" in error.orEmpty()) "" else "\n$where"
}

/**
 * Đưa 1 file (tải về hoặc chọn từ máy) vào thư viện.
 * - .zip/.rar/.7z: giải nén (ArchiveExtractor). Lỗi (sai mật khẩu...) thì giữ file nén để thử lại.
 * - File khác: chép vào thư mục riêng.
 */
object Importer {

    internal const val BUSY_MESSAGE = "Game này đang được giải nén. Hãy chờ xong rồi thử lại."

    /** Thư mục game đang được giải nén tại chỗ. */
    private val extractingDirs: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** Khoá theo bộ file nén nhiều phần (một thư mục chờ). */
    private val partLocks = ConcurrentHashMap<String, Any>()

    /**
     * V112: giải nén là thao tác người dùng → lỗi thật (file hỏng, hết chỗ, lib 7-Zip lỗi…) để lại báo cáo `op-fail`.
     * Cần mật khẩu, và máy thiếu gói 7-Zip mà không có mạng để tải, là luồng bình thường → chỉ ghi vệt, không báo.
     * Tên bước kèm định dạng file (`giai-nen:7z`) để đọc báo cáo là biết hỏng ở bộ giải nào.
     */
    internal fun extractOp(context: Context?, name: String, block: (ExtractStage) -> Unit): Throwable? {
        if (context == null) return runCatching { block(ExtractStage {}) }.exceptionOrNull() // diag: bỏ qua — gọi từ nơi không có Context (test/tiện ích)
        val stepName = "giai-nen:" + archiveFormat(name)
        return vn.aow.monika.diag.Diagnostics.op(context, vn.aow.monika.diag.Diagnostics.Op.EXTRACT, name,
            expected = {
                it is ArchiveExtractor.PasswordException || it is ArchiveExtractor.NeedsExtractorPackException ||
                    it is ArchiveExtractor.MissingPartException
            }) {
            step(stepName)
            // Bước cuối trước khi lỗi là bước được ghi vào báo cáo: "giai-nen:rar/mo-tep" đọc là biết hỏng ở đâu.
            block(ExtractStage { s -> step("$stepName/$s") })
        }.exceptionOrNull()
    }

    /** Đuôi file nén cho tên bước: chỉ chữ/số, không lộ tên file. Bộ nhiều phần `game.7z.001` → `7z`. */
    private fun archiveFormat(name: String): String {
        val n = name.lowercase()
        val ext = if (Regex("""\.7z\.\d{3}$""").containsMatchIn(n)) "7z" else n.substringAfterLast('.', "")
        return ext.filter { it in 'a'..'z' || it in '0'..'9' }.take(8).ifBlank { "khac" }
    }

    fun importFile(context: Context, src: File, deleteSource: Boolean, passwords: List<String>, progress: ExtractProgress? = null): ImportResult {
        MultiPart.parse(src.name)?.let { return importPart(context, src, it, passwords, progress) }
        // Game.rar đầu bộ cũ (Game.rar + .r00...) nằm cùng chỗ các phần khác → gom chung.
        if (src.extension.equals("rar", true) && src.parentFile?.listFiles().orEmpty().any { MultiPart.parse(it.name)?.base == src.name.lowercase() }) {
            return importPart(context, src, MultiPart.Piece(src.name.lowercase(), 0), passwords, progress)
        }
        val jar = MisnamedJar.jarName(src)
        val name = jar ?: src.name
        val archive = jar == null && ArchiveExtractor.isArchive(src)
        val dir = gameDirFor(context, name, archive)
        if (!archive) {
            val dest = File(dir, name)
            // Tệp thường (không phải file nén): chép thẳng vào thư mục game. Trước đây nhánh này không có báo cáo
            // nên tệp không chép được (hết dung lượng, quyền, tệp nguồn biến mất) chỉ hiện lỗi chung chung.
            vn.aow.monika.diag.Diagnostics.op(context, vn.aow.monika.diag.Diagnostics.Op.IMPORT, src.name) {
                step("nhap-tep-thuong")
                if (!(deleteSource && src.renameTo(dest))) {
                    step("chep-file")
                    writeWhole(dest) { out -> src.inputStream().use { it.copyTo(out) } }
                    if (deleteSource) src.delete()
                }
            }.onFailure { dir.delete() }.getOrThrow()
            return ImportResult(dir)
        }
        val error = extractOp(context, src.name) { stage -> ArchiveExtractor.extract(src, dir, passwords, progress, stage) }
        if (error == null) {
            if (deleteSource) src.delete()
            return ImportResult(dir)
        }
        // Giải nén hỏng: dọn phần dở, giữ lại file nén trong thư mục game để user thử lại (nhập mật khẩu...).
        dir.listFiles()?.forEach { it.deleteRecursively() }
        val kept = File(dir, src.name)
        try {
            if (!(deleteSource && src.renameTo(kept))) {
                writeWhole(kept) { out -> src.inputStream().use { it.copyTo(out) } }
                if (deleteSource) src.delete()
            }
        // diag: bỏ qua — lỗi gốc (giải nén) đã có báo cáo và được ném lại ngay dưới; file nén vẫn ở chỗ cũ nếu còn.
        } catch (e: IOException) {
            // File nén đã mất hoặc không còn chỗ chép: đừng để lại một "game" rỗng trong Thư viện.
            dir.deleteRecursively()
            throw error.apply { addSuppressed(e) }
        }
        return failed(dir, error)
    }

    private fun failed(dir: File, e: Throwable) = ImportResult(dir, extractMessage(e), noSpace = ArchiveExtractor.isNoSpace(e))

    /** Câu người chơi đọc khi giải nén hỏng: câu viết sẵn giữ nguyên, lỗi kỹ thuật đổi sang lời thường. */
    private fun extractMessage(e: Throwable): String = UserErrorText.of(e, UserErrorText.Action.EXTRACT)

    /**
     * Ghi [dest] qua một tệp tạm cùng thư mục rồi mới đổi tên. Hết chỗ, mất tệp nguồn hay app bị tắt giữa chừng thì
     * không có nửa tệp game mang tên thật nằm trong Thư viện, và tệp cũ cùng tên còn nguyên.
     */
    private fun writeWhole(dest: File, write: (java.io.OutputStream) -> Unit) {
        val temp = File(dest.parentFile, ".dang-chep-${System.nanoTime()}")
        try {
            temp.outputStream().use(write)
            if (!temp.renameTo(dest)) throw IOException("Không đổi được tên tệp vừa chép")
        } finally {
            temp.delete()
        }
    }

    /**
     * 1 phần của file nén nhiều phần: gom vào thư mục chờ `_TaiVe/_phan/<tên bộ>/`.
     * Đủ bộ liên tục → thử giải nén; thiếu phần → trả về pending, chờ phần tiếp theo.
     */
    private fun importPart(context: Context, src: File, piece: MultiPart.Piece, passwords: List<String>, progress: ExtractProgress?): ImportResult {
        val staging = File(GameStorage.downloads(context), "_phan/" + piece.base.replace(Regex("""[\\/:*?"<>|]"""), "_"))
        // Các phần tải xong gần nhau chạy song song trên cùng thư mục chờ: lượt xong trước xoá cả thư mục
        // trong khi lượt kia đang mở file. Nhận phần + giải nén từng lượt một.
        return synchronized(partLocks.getOrPut(staging.path) { Any() }) {
            importPartLocked(context, src, piece, staging, passwords, progress)
        }
    }

    private fun importPartLocked(context: Context, src: File, piece: MultiPart.Piece, staging: File, passwords: List<String>, progress: ExtractProgress?): ImportResult {
        staging.mkdirs()
        val moved = File(staging, src.name)
        if (src.canonicalPath != moved.canonicalPath && !src.renameTo(moved)) { src.copyTo(moved, overwrite = true); src.delete() }
        val parts = MultiPart.siblings(staging, piece)
        val pending = { msg: String -> ImportResult(staging, msg, pending = true) }
        if (!MultiPart.looksContiguous(parts)) return pending("Đã nhận ${parts.size} phần của \"${piece.base}\". Đang chờ các phần còn lại.")

        val dir = newGameDir(context, piece.base)
        val error = extractOp(context, piece.base) { stage -> ArchiveExtractor.extractParts(parts, dir, passwords, progress, stage) }
        if (error == null) {
            // Giữ thông tin bài viết (ảnh bìa...) đã ghi lúc nhận các phần trước.
            File(staging, ".monika.json").takeIf { it.exists() }?.copyTo(File(dir, ".monika.json"), overwrite = true)
            staging.deleteRecursively()
            return ImportResult(dir)
        }
        dir.deleteRecursively()
        // Hết chỗ: nói thẳng, đừng bảo người chơi "tải tiếp các phần còn lại".
        if (ArchiveExtractor.isNoSpace(error)) return ImportResult(staging, UserErrorText.of(error, UserErrorText.Action.ADD_GAME), pending = true, noSpace = true)
        if (error is ArchiveExtractor.PasswordException) return ImportResult(staging, error.message, pending = true)
        // Thiếu gói 7-Zip + không có mạng: báo đúng việc cần làm, không nói "thiếu phần" gây hiểu nhầm.
        if (error is ArchiveExtractor.NeedsExtractorPackException) return ImportResult(staging, error.message, pending = true)
        return pending("Đã nhận ${parts.size} phần của \"${piece.base}\" nhưng chưa đủ bộ. Tải tiếp các phần còn lại.")
    }

    fun importUri(context: Context, uri: Uri, passwords: List<String>, progress: ExtractProgress? = null): ImportResult {
        val name = displayName(context, uri) ?: "game-${System.currentTimeMillis()}"
        if (MultiPart.parse(name) != null || name.endsWith(".rar", true)) {
            // Chép ra thư mục tải về trước, để các phần của cùng bộ nằm cạnh nhau.
            val tmp = File(GameStorage.downloads(context), name)
            copyUri(context, uri, tmp, name)
            return importFile(context, tmp, deleteSource = true, passwords = passwords, progress = progress)
        }
        // `Game.jar.zip`: chưa đọc được nội dung nên chỉ bỏ đuôi thừa khỏi tên thư mục; chép xong mới biết có phải game Java.
        val folder = if (name.endsWith(".jar.zip", ignoreCase = true)) name.dropLast(4) else name
        val dir = gameDirFor(context, folder, ArchiveExtractor.isArchiveName(name))
        val tmp = File(dir, name)
        try {
            copyUri(context, uri, tmp, name)
        } catch (e: Throwable) { // diag: bỏ qua — copyUri đã lập báo cáo; ở đây chỉ dọn rồi ném lại nguyên lỗi.
            dir.delete() // Chỉ xoá được khi thư mục rỗng: thư mục đang có game khác thì còn nguyên.
            throw e
        }
        if (!ArchiveExtractor.isArchive(tmp)) return ImportResult(dir)
        return extractInPlace(dir, passwords, progress, context)
    }

    /** V112: mở/chép file người dùng chọn là bước "nhập game" → lỗi để lại op-fail rồi ném lại như cũ cho giao diện hiện thông báo. */
    private fun copyUri(context: Context, uri: Uri, dest: File, name: String) {
        // V204: tên dùng cho báo cáo cũng phải là tên đơn đã làm sạch.
        val safeName = SafeZipPath.sanitizeSingleFileName(name) ?: "game-${System.currentTimeMillis()}"
        vn.aow.monika.diag.Diagnostics.op(context, vn.aow.monika.diag.Diagnostics.Op.IMPORT, safeName) {
            step("mo-file")
            (context.contentResolver.openInputStream(uri) ?: throw IOException("Không mở được file")).use { input ->
                step("chep-file")
                writeWhole(dest) { input.copyTo(it) }
            }
        }.getOrThrow()
    }

    /** Giải nén file nén đang nằm trong thư mục game (lần đầu lỗi, hoặc user vừa nhập mật khẩu). */
    fun extractInPlace(dir: File, passwords: List<String>, progress: ExtractProgress? = null, context: Context? = null): ImportResult {
        // Đang nhập (hoặc người chơi bấm "Giải nén" lần nữa): lượt thứ hai sẽ xoá thư mục tạm của lượt đầu
        // và mất file nén giữa chừng, nên từ chối thay vì chạy chồng.
        val key = dir.absolutePath
        if (!extractingDirs.add(key)) return ImportResult(dir, BUSY_MESSAGE)
        return try {
            extractInPlaceLocked(dir, passwords, progress, context)
        } finally {
            extractingDirs.remove(key)
        }
    }

    private fun extractInPlaceLocked(dir: File, passwords: List<String>, progress: ExtractProgress?, context: Context?): ImportResult {
        val archive = dir.listFiles().orEmpty().firstOrNull { it.isFile && ArchiveExtractor.isArchive(it) }
            ?: return ImportResult(dir, "Không tìm thấy file nén trong thư mục game.")
        // Game Java bị đổi đuôi: chỉ trả lại tên đúng, không bao giờ giải nén ra.
        MisnamedJar.jarName(archive)?.let { jar ->
            val dest = File(dir, jar)
            return when {
                dest.exists() -> ImportResult(dir, "Game này đã có sẵn tệp \"$jar\" nên không cần giải nén. Hãy mở game để chơi.")
                archive.renameTo(dest) -> ImportResult(dir)
                else -> failed(dir, IOException("Không đổi được tên \"${archive.name}\" thành \"$jar\""))
            }
        }
        val work = File(dir, ".dang-giai-nen").apply { deleteRecursively() }
        val error = extractOp(context, archive.name) { stage ->
            stage.at("tao-thu-muc-tam")
            awaitWritable(work)
            ArchiveExtractor.extract(archive, work, passwords, progress, stage)
        }
        if (error != null) {
            work.deleteRecursively()
            return failed(dir, error)
        }
        // Chuyển ra thư mục game TRƯỚC khi xoá bất cứ thứ gì: `renameTo` hỏng (thiếu quyền, tên đích đã bị chiếm)
        // mà vẫn xoá thư mục tạm thì tệp vừa giải nén của người chơi mất luôn, không có đường lấy lại.
        val moveError = moveOut(context, work, dir, archive)
        if (moveError != null) {
            return failed(dir, moveError)
        }
        work.deleteRecursively()
        return ImportResult(dir)
    }

    /**
     * Tạo [work] và chắc chắn tạo được tệp trong đó. Bộ nhớ dùng chung của Android vừa hết chỗ xong thì có lúc còn từ chối
     * tạo tệp thêm một lát dù đã dọn chỗ trống; người chơi bấm "Giải nén" lại đúng lúc đó sẽ thấy "Không tìm thấy tệp".
     * Chờ tối đa khoảng một giây; vẫn không được thì ném đúng lý do của hệ điều hành.
     */
    internal fun awaitWritable(
        work: File,
        pause: () -> Unit = { Thread.sleep(250) },
        probe: (File) -> Unit = {
            java.nio.file.Files.createDirectories(it.toPath())
            java.nio.file.Files.delete(java.nio.file.Files.createTempFile(it.toPath(), "thu", null))
        },
    ) {
        repeat(4) {
            try {
                return probe(work)
            } catch (e: IOException) { // diag: bỏ qua — thử lại ngay dưới; lần cuối (sau vòng lặp) ném nguyên lỗi.
                if (ArchiveExtractor.isNoSpace(e)) throw e
                pause()
            }
        }
        probe(work)
    }

    /**
     * Chuyển tệp đã giải nén từ thư mục tạm ra [dir] rồi xoá [archive]; dừng ở tệp lỗi đầu tiên và để nguyên phần
     * còn lại trong tạm (xem [ExtractMove]).
     */
    private fun moveOut(context: Context?, work: File, dir: File, archive: File): Throwable? {
        val move = { ExtractMove.moveAll(work, dir, archive) }
        // Không có Context thì không lập được báo cáo (Breadcrumbs/op-fail đều cần Context); mọi đường gọi thật
        // (LibraryScreen, importFile → importFromUri) đều truyền Context nên ca chuyển hỏng vẫn thành op-fail.
        if (context == null) return runCatching { move() }.exceptionOrNull() // diag: bỏ qua — thiếu Context, không có đường báo cáo
        return vn.aow.monika.diag.Diagnostics.op(context, vn.aow.monika.diag.Diagnostics.Op.EXTRACT, archive.name) {
            step("chuyen-ra-thu-muc-game")
            move()
        }.exceptionOrNull()
    }

    /** Giải nén zip từ luồng mạng (dùng cho file hệ thống của lõi giả lập). */
    fun unzip(input: InputStream, target: File) {
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val out = SafeZipPath.resolve(target, entry.name)
                    ?: throw IOException("File nén không hợp lệ: ${entry.name}")
                if (entry.isDirectory) out.mkdirs()
                else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { zip.copyTo(it) }
                }
            }
        }
    }

    /**
     * Thư mục đích cho một tệp rời. Nhập riêng `.cue` rồi `.bin` (chọn từng tệp, hoặc chọn nhiều tệp) thì tệp thứ
     * hai phải vào **cùng** thư mục với tệp danh sách — mỗi tệp một thư mục thì lõi PS1 không nạp được game
     * (issue #322, #578). Gói nén luôn có thư mục riêng: giải nén ra nhiều tệp nên không gộp vào bộ đĩa đang có.
     */
    private fun gameDirFor(context: Context, name: String, archive: Boolean): File =
        (if (archive) null else DiscSet.companionFolder(GameStorage.games(context), name)) ?: newGameDir(context, name)

    private fun newGameDir(context: Context, fileName: String): File {
        val base = fileName.substringBeforeLast('.').ifBlank { fileName }
            .replace(Regex("""[\\/:*?"<>|]"""), "_").take(80)
        val parent = GameStorage.games(context)
        var dir = File(parent, base)
        var i = 2
        while (dir.exists()) dir = File(parent, "$base ($i)").also { i++ }
        // Không tạo được mà cứ chép tiếp thì lỗi hiện ra là "không tìm thấy tệp" ở bước sau, mất nguyên nhân thật (#731).
        // `Files` thay cho `mkdirs()` vì nó nói rõ lý do của hệ điều hành (hết chỗ, thiếu quyền…).
        vn.aow.monika.diag.Diagnostics.op(context, vn.aow.monika.diag.Diagnostics.Op.IMPORT, fileName) {
            step("tao-thu-muc")
            java.nio.file.Files.createDirectories(dir.toPath())
        }.getOrThrow()
        return dir
    }

    private fun displayName(context: Context, uri: Uri): String? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            // V204: tên do hệ thống trả về có thể chứa đường dẫn/ký tự điều khiển — làm sạch trước khi đặt tên thư mục.
            if (c.moveToFirst()) SafeZipPath.sanitizeSingleFileName(c.getString(0).orEmpty()) else null
        }
}
