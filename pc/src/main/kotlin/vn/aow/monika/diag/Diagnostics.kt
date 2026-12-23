package vn.aow.monika.diag

import android.content.Context
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.LocalDateTime

/** Nhật ký của bản PC: cùng tên hàm với Android nhưng chỉ ghi tệp trên máy, không gửi đi đâu. */
object Diagnostics {
    object Op { const val FETCH_FEED = "tai-bai"; const val FETCH_CONFIG = "tai-cau-hinh" }

    private const val MAX_BYTES = 512 * 1024L

    fun logFile(c: Context) = File(c.filesDir, "nhat-ky-app.txt")

    @Synchronized private fun write(c: Context, line: String, e: Throwable? = null) {
        runCatching {
            val file = logFile(c)
            if (file.length() > MAX_BYTES) file.renameTo(File(file.path + ".cu").also { it.delete() })
            file.appendText("${LocalDateTime.now().withNano(0)} $line${e?.let { "\n" + it.stackTraceToString().take(4_000) }.orEmpty()}\n")
        }
    }

    fun crumb(c: Context, tag: String, msg: String) = write(c, "[$tag] $msg")
    fun recordHandled(c: Context, component: String, what: String, e: Throwable? = null) = write(c, "[lỗi] $component: $what", e)
    fun opFail(c: Context, name: String, step: String, e: Throwable) = write(c, "[lỗi] $name/$step", e)

    fun <T> networkRead(block: () -> T): T = block()
    fun isOffline(@Suppress("UNUSED_PARAMETER") step: String, e: Throwable) = generateSequence(e) { it.cause }.take(8).any { it is IOException }

    /** Bản PC chưa ký số nên không có chứng thư để so; cấu hình tải về luôn bắt buộc chữ ký, xem ConfigRepository. */
    fun certSha256(@Suppress("UNUSED_PARAMETER") c: Context) = ""
    fun sha256Hex(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}
