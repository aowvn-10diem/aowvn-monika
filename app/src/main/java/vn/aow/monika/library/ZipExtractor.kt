package vn.aow.monika.library

import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.exception.ZipException
import java.io.File
import java.io.IOException
import vn.aow.monika.ui.FlavorText
import vn.aow.monika.util.SafeZipPath

/** Giải nén .zip bằng zip4j (Java thuần): ZipCrypto + AES-256, tên file tiếng Việt, chặn đường dẫn thoát khỏi thư mục đích. */
object ZipExtractor {
    fun extract(source: File, target: File, passwords: List<String>, progress: ExtractProgress? = null, stage: ExtractStage? = null) {
        val candidates = listOf<String?>(null) + passwords.filter { it.isNotEmpty() }.distinct()
        var sawPassword = false
        for (pw in candidates) {
            stage?.at("mo-tep")
            var zip = ZipFile(source, pw?.toCharArray())
            // Tên file: ưu tiên UTF-8; nếu giải mã ra ký tự lỗi (zip tạo trên Windows tiếng Việt, không có cờ UTF-8) → Windows-1258.
            stage?.at("doc-danh-sach")
            zip.charset = Charsets.UTF_8
            if (zip.fileHeaders.any { '\uFFFD' in it.fileName }) {
                // zip4j đọc danh sách một lần rồi giữ lại: đổi bảng mã trên đối tượng cũ làm tên trong danh sách lệch với
                // tên ở từng mục và cả file bị báo hỏng. Mở lại với bảng mã đúng ngay từ đầu.
                zip = ZipFile(source, pw?.toCharArray())
                zip.charset = runCatching { java.nio.charset.Charset.forName("windows-1258") }.getOrDefault(Charsets.ISO_8859_1)
            }
            try {
                val headers = zip.fileHeaders
                if (pw == null && headers.any { it.isEncrypted }) { sawPassword = true; continue }
                val total = headers.filter { !it.isDirectory }.sumOf { it.uncompressedSize }.coerceAtLeast(1)
                ArchiveExtractor.requireSpace(target, total, stage)
                val tracker = ArchiveExtractor.Tracker(progress)
                var done = 0L
                for (h in headers) {
                    // Chỉ đánh dấu bước kiểm tên khi nó thật sự hỏng: gọi mỗi tệp sẽ tạo thêm một vệt vô ích
                    // (và xen kẽ với bước ghi nên chống trùng không bắt được).
                    val out = SafeZipPath.resolve(target, h.fileName) ?: run {
                        stage?.at("kiem-ten-tep")
                        throw IOException("File nén không hợp lệ: ${h.fileName}")
                    }
                    if (h.isDirectory) {
                        if (!out.mkdirs() && !out.isDirectory) {
                            stage?.at("ghi-ra-dich")
                            throw IOException("Không tạo được thư mục: ${h.fileName}")
                        }
                        continue
                    }
                    // Đặt ngay trước lệnh ghi: lỗi đĩa/quyền trong vòng lặp phải báo đúng bước ghi, không phải bước kiểm tên.
                    stage?.at("ghi-ra-dich")
                    zip.extractFile(h, target.absolutePath)
                    done += h.uncompressedSize
                    tracker.set(done * 100 / total)
                }
                tracker.set(100)
                return
            } catch (e: ZipException) { // diag: bỏ qua — nhánh mật khẩu ném PasswordException, lỗi khác đổi thành IOException cho tầng trên.
                if (e.type == ZipException.Type.WRONG_PASSWORD || e.message.orEmpty().contains("password", ignoreCase = true)) {
                    sawPassword = true
                    stage?.at("mat-khau-sai")
                    ArchiveExtractor.clearExtractTarget(target, stage)
                    continue
                }
                throw IOException("Không giải nén được zip: ${e.message}", e)
            }
        }
        throw ArchiveExtractor.PasswordException(
            if (sawPassword && candidates.size > 1) "Sai mật khẩu file nén. Hãy nhập đúng mật khẩu${FlavorText.PASSWORD_AT_END}."
            else "File nén có mật khẩu. Hãy nhập mật khẩu${FlavorText.PASSWORD_AT_END}."
        )
    }

    /** zip dùng kiểu nén/mã hóa zip4j không có: 7-Zip có thể đọc được, khác với tệp hỏng. */
    internal fun needsOtherExtractor(e: Throwable): Boolean {
        val type = generateSequence(e) { it.cause }.filterIsInstance<ZipException>().firstOrNull()?.type
        return type == ZipException.Type.UNKNOWN_COMPRESSION_METHOD || type == ZipException.Type.UNSUPPORTED_ENCRYPTION
    }
}
