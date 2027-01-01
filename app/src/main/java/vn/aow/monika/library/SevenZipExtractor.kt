package vn.aow.monika.library

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import vn.aow.monika.ui.FlavorText
import vn.aow.monika.util.SafeZipPath

/**
 * Giải nén 7z có mật khẩu (AES-256) — libarchive không hỗ trợ. Dùng Apache Commons Compress (thuần Java).
 * Chậm hơn libarchive nên chỉ dùng khi libarchive báo lỗi với file .7z.
 */
object SevenZipExtractor {

    fun extract(parts: List<File>, target: File, passwords: List<String>, progress: ExtractProgress? = null, stage: ExtractStage? = null) {
        // Thử không mật khẩu trước (file 7z thường mà libarchive đọc lỗi), rồi lần lượt từng mật khẩu.
        val candidates = listOf<String?>(null) + passwords.filter { it.isNotEmpty() }.distinct()
        var last: IOException? = null
        for (password in candidates) {
            try {
                extractOnce(parts, target, password, progress, stage)
                return
            } catch (e: IOException) { // diag: bỏ qua — giữ lỗi cuối rồi đổi thành PasswordException ở dưới, không nuốt.
                last = e
                ArchiveExtractor.clearExtractTarget(target, stage)
                // Hết chỗ không phải sai mật khẩu: báo đúng nguyên nhân, đừng thử tiếp mật khẩu khác.
                if (ArchiveExtractor.isNoSpace(e)) throw e
            }
        }
        throw if (candidates.size == 1 || last is org.apache.commons.compress.PasswordRequiredException) {
            ArchiveExtractor.PasswordException("File 7z có mật khẩu. Hãy nhập đúng mật khẩu${FlavorText.PASSWORD_IN_POST}.")
        } else {
            ArchiveExtractor.PasswordException("Sai mật khẩu file 7z. Hãy nhập đúng mật khẩu${FlavorText.PASSWORD_IN_POST}.")
        }
    }

    private fun extractOnce(parts: List<File>, target: File, password: String?, progress: ExtractProgress?, stage: ExtractStage?) {
        stage?.at("mo-tep")
        target.mkdirs()
        val channel = if (parts.size == 1) FileChannel.open(parts[0].toPath(), StandardOpenOption.READ)
        else MultiReadOnlySeekableByteChannel.forFiles(*parts.toTypedArray())
        val builder = SevenZFile.builder().setSeekableByteChannel(channel)
        if (password != null) builder.setPassword(password.toCharArray())
        builder.get().use { zip ->
            stage?.at("doc-danh-sach")
            val total = zip.entries.sumOf { if (it.isDirectory) 0L else it.size }.coerceAtLeast(1)
            ArchiveExtractor.requireSpace(target, total, stage)
            val tracker = ArchiveExtractor.Tracker(progress)
            var done = 0L
            val buf = ByteArray(256 * 1024)
            while (true) {
                val entry = zip.nextEntry ?: break
                // Tên thoát thư mục: cùng một bước với bộ giải zip để đọc báo cáo không phải đoán bộ giải.
                val out = SafeZipPath.resolve(target, entry.name) ?: run {
                    stage?.at("kiem-ten-tep")
                    throw IOException("File nén không hợp lệ: ${entry.name}")
                }
                if (entry.isDirectory) { out.mkdirs(); continue }
                out.parentFile?.mkdirs()
                // Đọc khối đầu trước khi đánh dấu bước ghi: lỗi giải nén/mật khẩu ở khối này vẫn là bước đọc.
                var n = zip.read(buf)
                stage?.at("ghi-ra-dich")
                out.outputStream().use { os ->
                    while (n >= 0) {
                        os.write(buf, 0, n)
                        done += n
                        tracker.set(done * 100 / total)
                        n = zip.read(buf)
                    }
                }
            }
            tracker.set(100)
        }
    }
}
