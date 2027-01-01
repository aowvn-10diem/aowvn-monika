package vn.aow.monika.library

import java.io.File
import java.io.IOException
import java.util.zip.ZipFile

/**
 * Game Java (J2ME) bị trình duyệt hay trình quản lý tệp thêm hoặc đổi sang đuôi `.zip` (`Game.jar.zip`).
 * Tệp .jar vốn là một gói zip nên app từng giải nén nó ra, và game Java đã bị bung tệp thì không chạy được.
 */
internal object MisnamedJar {
    /** Tên `.jar` đúng cho [file] nếu nó thật ra là game Java; `null` = gói nén bình thường. */
    fun jarName(file: File): String? {
        if (!file.extension.equals("zip", ignoreCase = true) || !hasMidletManifest(file)) return null
        val base = file.name.dropLast(4)
        return if (base.endsWith(".jar", ignoreCase = true)) base else "$base.jar"
    }

    /** Nhìn nội dung, không nhìn tên: gói zip có `.jar` bên trong không có manifest MIDlet ở gốc nên vẫn được giải nén. */
    private fun hasMidletManifest(file: File): Boolean = try {
        ZipFile(file).use { zip ->
            val entry = zip.getEntry("META-INF/MANIFEST.MF") ?: return false
            val text = zip.getInputStream(entry).use { it.readNBytesUpTo(MAX_MANIFEST) }.toString(Charsets.UTF_8)
            text.lineSequence().any { it.startsWith("MIDlet-", ignoreCase = true) }
        }
    } catch (e: IOException) { // diag: bỏ qua — zip hỏng hoặc có mật khẩu: để bộ giải nén xử lý và báo lỗi như thường.
        false
    } catch (e: IllegalArgumentException) { // diag: bỏ qua — tên tệp trong zip không phải UTF-8: cũng để bộ giải nén lo.
        false
    }

    private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (out.size() < max) {
            val n = read(buffer, 0, minOf(buffer.size, max - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    private const val MAX_MANIFEST = 256 * 1024
}
