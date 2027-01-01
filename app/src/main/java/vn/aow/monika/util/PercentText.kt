package vn.aow.monika.util

import java.io.ByteArrayOutputStream

/** Mã hóa phần trăm cho một đoạn link, cùng kết quả với `Uri.encode` và `Uri.decode` của Android nhưng chạy được trên máy tính. */
object PercentText {
    private const val KEEP = "_-!.~'()*"

    fun encode(text: String): String = buildString {
        for (b in text.toByteArray(Charsets.UTF_8)) {
            val c = (b.toInt() and 0xFF).toChar()
            if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in KEEP) append(c)
            else append('%').append(HEX[c.code shr 4]).append(HEX[c.code and 15])
        }
    }

    /** Dấu cộng giữ nguyên. Cụm `%` hỏng cũng giữ nguyên thay vì ném lỗi. */
    fun decode(text: String): String {
        if ('%' !in text) return text
        val out = ByteArrayOutputStream(text.length)
        val bytes = text.toByteArray(Charsets.UTF_8)
        var i = 0
        while (i < bytes.size) {
            val high = if (bytes[i] == '%'.code.toByte() && i + 2 < bytes.size) digit(bytes[i + 1]) else -1
            val low = if (high >= 0) digit(bytes[i + 2]) else -1
            if (low >= 0) { out.write(high * 16 + low); i += 3 } else out.write(bytes[i++].toInt())
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private const val HEX = "0123456789ABCDEF"
    private fun digit(b: Byte) = Character.digit(b.toInt().toChar(), 16)
}
