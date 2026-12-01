package vn.aow.monika.library

import java.io.File
import java.io.IOException

/** Báo tiến độ giải nén 0..100 (chỉ gọi khi % đổi). */
fun interface ExtractProgress {
    fun update(percent: Int)
}

/**
 * Giải nén zip / rar (cả RAR5) / 7z. Không còn libarchive (tiết kiệm ~2 MB APK):
 * - .zip → zip4j (Java thuần; ZipCrypto + AES, mật khẩu thử lần lượt).
 * - rar / 7z / zip lạ → 7-Zip native (gói tải khi cần, xem SevenZipNative) → lỗi thì 7z có bộ giải thuần Java.
 */
object ArchiveExtractor {
    val EXTENSIONS = setOf("zip", "rar", "7z")

    class PasswordException(message: String) : IOException(message)

    /**
     * Máy chưa có gói 7-Zip và không tải được (thường là mất mạng): luồng bình thường, có thông điệp hướng dẫn
     * cho người chơi → nơi gọi khai báo `expected` để chỉ ghi vệt, không lập báo cáo `op-fail`.
     */
    class NeedsExtractorPackException(message: String, cause: Throwable? = null) : IOException(message, cause)

    fun isArchive(file: File) = isArchiveName(file.name)

    /** Như [isArchive] nhưng chỉ theo tên: dùng khi chưa có tệp (chọn từ máy) mà vẫn phải biết là gói nén. */
    fun isArchiveName(name: String) = name.substringAfterLast('.', "").lowercase() in EXTENSIONS || MultiPart.parse(name) != null

    fun extract(source: File, target: File, passwords: List<String>, progress: ExtractProgress? = null, step: (String) -> Unit = {}) =
        extractParts(listOf(source), target, passwords, progress, step)

    /**
     * 1 file, hoặc file nén chia nhiều phần (part1.rar, part2.rar… / .7z.001, .002…) theo đúng thứ tự.
     * [step] nhận tên bộ giải đang chạy ("zip4j", "7z", "7z-java") để báo cáo `op-fail` nói được hỏng ở bộ nào,
     * không chỉ dừng ở `giai-nen:<định dạng>` (#709).
     */
    fun extractParts(parts: List<File>, target: File, passwords: List<String>, progress: ExtractProgress? = null, step: (String) -> Unit = {}) {
        target.mkdirs()
        var zipError: Throwable? = null
        // zip thường: bộ giải Java nhanh, không cần tải thêm gì.
        if (parts.size == 1 && parts[0].extension.equals("zip", ignoreCase = true)) {
            step("zip4j")
            val e = runCatching { ZipExtractor.extract(parts[0], target, passwords, progress) }.exceptionOrNull() ?: return
            target.listFiles()?.forEach { it.deleteRecursively() }
            if (e is PasswordException) throw e
            // zip lạ mà zip4j không đọc được (nén kiểu hiếm, hỏng nhẹ…) → thử 7-Zip. Giữ lý do để câu lỗi cuối
            // không đổ oan cho "thiếu bộ giải nén" khi file zip đã hỏng.
            zipError = e
        }
        step("7z")
        val e7 = runCatching { SevenZipNative.extract(parts, target, passwords, progress) }.exceptionOrNull() ?: return
        target.listFiles()?.forEach { it.deleteRecursively() }
        if (e7 is PasswordException) throw e7
        // 7-Zip native không nạp/tải được (máy lạ, mất mạng) và là 7z → bộ giải 7z thuần Java.
        if (e7 is UnsatisfiedLinkError || e7 is net.sf.sevenzipjbinding.SevenZipNativeInitializationException) {
            if (is7z(parts.first())) {
                step("7z-java")
                try {
                    SevenZipExtractor.extract(parts, target, passwords, progress)
                    return
                } catch (e3: IOException) {
                    target.listFiles()?.forEach { it.deleteRecursively() }
                    if (e3 is PasswordException) throw e3
                    // Bộ giải thuần Java đã đọc thử và báo file hỏng: nói đúng lý do, đừng đổ cho "thiếu gói"
                    // (người chơi mất mạng sẽ tải gói xong vẫn hỏng, còn báo cáo thì không có).
                    throw e3
                }
            }
            // Chỉ "chưa tải được gói" (mất mạng) mới là luồng bình thường; lib nạp lỗi/bản sai ABI vẫn là lỗi thật.
            if (e7 is SevenZipNative.PackUnavailableError) {
                throw NeedsExtractorPackException(packMessage(zipError), e7)
            }
            throw IOException("Chưa giải nén được: cần tải bộ giải nén (kiểm tra mạng) rồi thử lại." + zipNote(zipError), e7)
        }
        throw if (e7 is IOException) IOException((e7.message ?: "không rõ lý do") + zipNote(zipError), e7)
        else IOException("Không giải nén được: ${e7.message ?: "không rõ lý do"}" + zipNote(zipError), e7)
    }

    /** Câu báo khi máy chưa có gói 7-Zip: kèm lý do bộ giải zip đã báo (nếu có) để không nói oan "kiểm tra mạng". */
    private fun packMessage(zipError: Throwable?): String =
        if (zipError == null) "Chưa giải nén được: cần tải bộ giải nén (kiểm tra mạng) rồi thử lại."
        else "Chưa giải nén được: bộ giải zip báo \"${zipError.message}\". Máy cũng chưa có bộ giải nén 7-Zip — kiểm tra mạng rồi thử lại, hoặc tải lại file."

    /** Nối lý do của lần giải zip đầu tiên (nếu có) vào câu lỗi cuối. */
    private fun zipNote(zipError: Throwable?): String = zipError?.message?.let { " (bộ giải zip báo: $it)" }.orEmpty()

    fun is7z(file: File): Boolean {
        val n = file.name.lowercase()
        return n.endsWith(".7z") || Regex("""\.7z\.\d{3}$""").containsMatchIn(n)
    }

    /** Gọi [ExtractProgress] chỉ khi % tăng, tránh cập nhật thông báo quá dày. */
    internal class Tracker(private val progress: ExtractProgress?) {
        private var last = -1
        fun set(percent: Long) {
            val p = percent.coerceIn(0, 100).toInt()
            if (p > last) { last = p; progress?.update(p) }
        }
    }

}
