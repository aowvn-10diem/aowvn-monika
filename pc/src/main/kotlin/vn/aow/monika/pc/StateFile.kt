package vn.aow.monika.pc

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater

/**
 * Tệp save nhanh của RetroArch: khối `RASTATE`, có thể nén thêm một lớp `#RZIP`. Khung chơi đọc được mọi save nhanh cũ, và ghi đúng
 * kiểu này để chọn lại RetroArch thì vẫn mở được.
 */
internal object StateFile {
    private const val HEAD = 8
    private const val LIMIT = 256 shl 20

    fun wrap(state: ByteArray): ByteArray {
        val padded = (state.size + 7) and 7.inv()
        return ByteBuffer.allocate(HEAD + HEAD + padded + HEAD).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RASTATE".toByteArray()).put(1)
            put("MEM ".toByteArray()).putInt(state.size).put(state)
            position(HEAD + HEAD + padded)
            put("END ".toByteArray()).putInt(0)
        }.array()
    }

    /** Lấy phần của lõi trong tệp; tệp đời cũ không có khối nào thì cả tệp là của lõi. */
    fun unwrap(file: ByteArray): ByteArray {
        val bytes = if (file.startsWith("#RZIPv")) unzip(file) else file
        if (!bytes.startsWith("RASTATE")) return bytes
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).position(HEAD)
        while (buffer.remaining() >= HEAD) {
            val name = ByteArray(4).also(buffer::get).decodeToString()
            val size = buffer.getInt()
            if (size < 0 || size > buffer.remaining()) break
            if (name == "MEM ") return ByteArray(size).also(buffer::get)
            if (name == "END ") break
            buffer.position(minOf(buffer.limit(), buffer.position() + ((size + 7) and 7.inv())))
        }
        throw IOException("Tệp save nhanh bị hỏng")
    }

    /** `#RZIPv1#`, cỡ mỗi khúc (4 byte), cỡ cả tệp (8 byte), rồi từng khúc: cỡ nén (4 byte) và dữ liệu zlib. */
    private fun unzip(file: ByteArray): ByteArray = try {
        val buffer = ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN).position(HEAD)
        val chunk = ByteArray(buffer.getInt().also { require(it in 1..LIMIT) })
        val total = buffer.getLong().also { require(it in 0..LIMIT) }.toInt()
        val out = ByteArrayOutputStream(total)
        while (out.size() < total) {
            val size = buffer.getInt()
            require(size in 1..buffer.remaining())
            val inflater = Inflater()
            inflater.setInput(file, buffer.position(), size)
            val n = try { inflater.inflate(chunk) } finally { inflater.end() }
            require(n > 0)
            out.write(chunk, 0, n)
            buffer.position(buffer.position() + size)
        }
        out.toByteArray()
    } catch (e: Exception) { throw IOException("Tệp save nhanh bị hỏng", e) }

    private fun ByteArray.startsWith(text: String) = size >= HEAD && text.indices.all { this[it] == text[it].code.toByte() }
}
