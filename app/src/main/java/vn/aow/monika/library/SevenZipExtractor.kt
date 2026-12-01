package vn.aow.monika.library

import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.utils.MultiReadOnlySeekableByteChannel
import java.io.File
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import vn.aow.monika.util.SafeZipPath

/**
 * Giải nén 7z có mật khẩu (AES-256) — libarchive không hỗ trợ. Dùng Apache Commons Compress (thuần Java).
 * Chậm hơn libarchive nên chỉ dùng khi libarchive báo lỗi với file .7z.
 */
object SevenZipExtractor {

    fun extract(parts: List<File>, target: File, passwords: List<String>, progress: ExtractProgress? = null) {
        target.mkdirs()
        // Thử không mật khẩu trước (file 7z thường mà libarchive đọc lỗi), rồi lần lượt từng mật khẩu.
        val candidates = listOf<String?>(null) + passwords.filter { it.isNotEmpty() }.distinct()
        var last: IOException? = null
        for (password in candidates) {
            val zip = try {
                open(parts, password)
            } catch (e: PasswordRequiredException) {
                // Mã hoá nội dung hoặc cả tên file mà chưa có mật khẩu → thử mật khẩu kế tiếp.
                last = e
                continue
            } catch (e: IOException) {
                // Tên file bị mã hoá và mật khẩu sai cũng chỉ hiện "no Header"; có mật khẩu để thử thì coi là sai mật khẩu.
                if (candidates.size > 1 && e.message.orEmpty().contains("no Header", ignoreCase = true)) {
                    last = e
                    continue
                }
                // Mở không được vì file hỏng / tải thiếu / không phải 7z. Trước đây ca này bị báo "file có mật khẩu"
                // nên người chơi nhập mật khẩu mãi, còn báo cáo thì không có (PasswordException là lỗi mong đợi).
                target.listFiles()?.forEach { it.deleteRecursively() }
                throw IOException("File 7z hỏng hoặc không đọc được: ${e.message}", e)
            }
            try {
                unpack(zip, target, progress)
                return
            } catch (e: IOException) {
                last = e
                target.listFiles()?.forEach { it.deleteRecursively() }
            } finally {
                runCatching { zip.close() }
            }
        }
        throw if (candidates.size == 1 || last is PasswordRequiredException) {
            ArchiveExtractor.PasswordException("File 7z có mật khẩu. Hãy nhập đúng mật khẩu (thường ghi trong bài viết).")
        } else {
            ArchiveExtractor.PasswordException("Sai mật khẩu file 7z. Hãy nhập đúng mật khẩu (thường ghi trong bài viết).")
        }
    }

    /** Mở file 7z (1 file hoặc nhiều phần); đóng kênh nếu mở hỏng để không rò file handle. */
    private fun open(parts: List<File>, password: String?): SevenZFile {
        val channel = if (parts.size == 1) FileChannel.open(parts[0].toPath(), StandardOpenOption.READ)
        else MultiReadOnlySeekableByteChannel.forFiles(*parts.toTypedArray())
        val builder = SevenZFile.builder().setSeekableByteChannel(channel)
        if (password != null) builder.setPassword(password.toCharArray())
        return try {
            builder.get()
        } catch (e: Throwable) {
            runCatching { channel.close() }
            throw e
        }
    }

    private fun unpack(zip: SevenZFile, target: File, progress: ExtractProgress?) {
        val total = zip.entries.sumOf { if (it.isDirectory) 0L else it.size }.coerceAtLeast(1)
        val tracker = ArchiveExtractor.Tracker(progress)
        var done = 0L
        val buf = ByteArray(256 * 1024)
        while (true) {
            val entry = zip.nextEntry ?: break
            val out = SafeZipPath.resolve(target, entry.name)
                ?: throw IOException("File nén không hợp lệ: ${entry.name}")
            if (entry.isDirectory) { out.mkdirs(); continue }
            out.parentFile?.mkdirs()
            out.outputStream().use { os ->
                while (true) {
                    val n = zip.read(buf)
                    if (n < 0) break
                    os.write(buf, 0, n)
                    done += n
                    tracker.set(done * 100 / total)
                }
            }
        }
        tracker.set(100)
    }
}
