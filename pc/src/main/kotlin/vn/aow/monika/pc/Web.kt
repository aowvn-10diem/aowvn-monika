package vn.aow.monika.pc

import java.awt.Desktop
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

/** Tải nhỏ qua HTTPS và mở trình duyệt. Tải game thì luôn mở trình duyệt, app không tự tải. */
object Web {
    private const val TIMEOUT_MS = 10_000

    /** @param max dừng khi tệp lớn hơn chừng này byte. Tự theo chuyển hướng vì Java dừng lại khi link kế tiếp là http. */
    fun read(url: String, max: Int, hops: Int = 5): ByteArray {
        val uri = URI(secure(url) ?: throw IOException("Chỉ tải qua HTTPS"))
        val connection = open(uri).apply { instanceFollowRedirects = false }
        try {
            val code = connection.responseCode
            val next = if (code in 301..308) connection.getHeaderField("Location") else null
            if (next != null) return if (hops > 0) read(uri.resolve(next).toString(), max, hops - 1) else throw IOException("Chuyển hướng quá nhiều lần")
            if (code != 200) throw IOException("HTTP $code")
            val out = ByteArrayOutputStream()
            connection.inputStream.use { input ->
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) return out.toByteArray()
                    out.write(buffer, 0, n)
                    if (out.size() > max) throw IOException("Tệp quá lớn")
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    /** Mã HTTP và Content-Type, không tải nội dung. */
    fun head(url: String): Pair<Int, String?> {
        val connection = open(URI(secure(url) ?: throw IOException("Chỉ tải qua HTTPS"))).apply { requestMethod = "HEAD" }
        try { return connection.responseCode to connection.contentType } finally { connection.disconnect() }
    }

    private fun open(uri: URI) = (uri.toURL().openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
        setRequestProperty("User-Agent", "MonikaPC")
    }

    /** Chỉ mở trang web: link lấy từ bài viết nên không được chạy tệp hay chương trình nào khác. */
    fun browse(url: String): Boolean {
        val target = secure(url) ?: return false
        return runCatching { Desktop.getDesktop().browse(URI(target)) }.isSuccess
    }

    /** Link http của Blogger đổi sang https; mọi loại khác bị bỏ. */
    internal fun secure(url: String): String? {
        val fixed = if (url.startsWith("http://")) "https://" + url.removePrefix("http://") else url
        return fixed.takeIf { runCatching { URI(it) }.getOrNull()?.let { u -> u.scheme == "https" && !u.host.isNullOrEmpty() } == true }
    }

    /** Mã hóa một đoạn đường dẫn: dấu cách thành %20, không phải dấu cộng. */
    fun encode(text: String): String = java.net.URLEncoder.encode(text, Charsets.UTF_8).replace("+", "%20")
}
