package vn.aow.monika.patch

import java.io.BufferedInputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel

/**
 * ROM gốc đọc theo vị trí, không nạp cả tệp vào RAM (ISO vài GB). Bộ nối mở `content://` bằng
 * `ParcelFileDescriptor` rồi truyền `FileInputStream(pfd.fileDescriptor).channel` vào [of].
 * ROM khớp theo biến thể `headerless` thì dùng [slice] để bỏ header trước khi áp patch.
 */
abstract class SeekableSource : Closeable {
    abstract val size: Long

    /** Đọc tối đa [len] byte tại [pos] (pos < size). Trả số byte đọc được, <= 0 khi hết dữ liệu. */
    protected abstract fun readAt(pos: Long, buf: ByteArray, off: Int, len: Int): Int

    /** Đọc tối đa [len] byte tại [pos], dừng ở cuối nguồn. Trả số byte đã đọc. */
    fun read(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
        if (pos < 0 || pos >= size || len <= 0) return 0
        val n = minOf(len.toLong(), size - pos).toInt()
        var done = 0
        while (done < n) {
            val r = readAt(pos + done, buf, off + done, n - done)
            if (r <= 0) break
            done += r
        }
        return done
    }

    /** Như [read] nhưng phần vượt cuối nguồn điền 0 (dùng cho định dạng XOR). */
    fun readPadded(pos: Long, buf: ByteArray, off: Int, len: Int) {
        val n = read(pos, buf, off, len)
        if (n < len) java.util.Arrays.fill(buf, off + n, off + len, 0)
    }

    /** Nguồn con bắt đầu từ [offset] (bỏ header). Đóng nguồn con không đóng nguồn cha. */
    fun slice(offset: Long): SeekableSource {
        require(offset in 0..size)
        val parent = this
        return object : SeekableSource() {
            override val size = parent.size - offset
            override fun readAt(pos: Long, buf: ByteArray, off: Int, len: Int) = parent.read(pos + offset, buf, off, len)
            override fun close() {}
        }
    }

    /** Nguồn con dài đúng [length]: bỏ phần đuôi, hoặc đệm thêm 0xFF khi thiếu. Đóng nguồn con không đóng nguồn cha. */
    fun resize(length: Long): SeekableSource {
        require(length >= 0)
        val parent = this
        return object : SeekableSource() {
            override val size = length
            override fun readAt(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
                if (pos < parent.size) return parent.read(pos, buf, off, len)
                java.util.Arrays.fill(buf, off, off + len, 0xFF.toByte())
                return len
            }
            override fun close() {}
        }
    }

    companion object {
        fun of(file: File): SeekableSource {
            val raf = RandomAccessFile(file, "r")
            return of(raf.channel, raf)
        }

        fun of(channel: FileChannel, owner: Closeable? = null): SeekableSource = object : SeekableSource() {
            override val size = channel.size()
            override fun readAt(pos: Long, buf: ByteArray, off: Int, len: Int) = channel.read(ByteBuffer.wrap(buf, off, len), pos)
            override fun close() { (owner ?: channel).close() }
        }

        fun of(bytes: ByteArray): SeekableSource = object : SeekableSource() {
            override val size = bytes.size.toLong()
            override fun readAt(pos: Long, buf: ByteArray, off: Int, len: Int): Int {
                System.arraycopy(bytes, pos.toInt(), buf, off, len); return len
            }
            override fun close() {}
        }
    }
}

/** Đọc tuần tự tệp patch có đếm vị trí; mọi lỗi cắt cụt thành [PatchException] tiếng Việt. */
internal class PatchInput(file: File, private val limit: Long = file.length()) : Closeable {
    private val input = BufferedInputStream(FileInputStream(file), 64 * 1024)
    var pos = 0L
        private set

    val remaining: Long get() = limit - pos

    /** Byte kế tiếp, hoặc -1 nếu đã tới [limit]. */
    fun u8OrEnd(): Int {
        if (pos >= limit) return -1
        val b = input.read()
        if (b < 0) return -1
        pos++
        return b
    }

    fun u8(): Int = u8OrEnd().also { if (it < 0) throw truncated() }
    fun u16le(): Int = u8() or (u8() shl 8)
    fun u32le(): Long = (u8().toLong()) or (u8().toLong() shl 8) or (u8().toLong() shl 16) or (u8().toLong() shl 24)
    fun u32be(): Long = (u8().toLong() shl 24) or (u8().toLong() shl 16) or (u8().toLong() shl 8) or u8().toLong()
    fun u64le(): Long {
        val lo = u32le(); val hi = u32le()
        if (hi >= 0x80000000L) throw PatchException("Bản vá bị hỏng (vị trí quá lớn).")
        return lo or (hi shl 32)
    }

    /** Số nguyên VCDIFF (RFC 3284): 7 bit mỗi byte, byte cao trước, bit 0x80 = còn tiếp. */
    fun varintBE(): Long {
        var v = 0L
        repeat(9) {
            val b = u8()
            v = (v shl 7) or (b and 0x7F).toLong()
            if (b and 0x80 == 0) return v
        }
        throw PatchException("Bản vá bị hỏng (số quá lớn).")
    }

    fun readFully(buf: ByteArray, off: Int = 0, len: Int = buf.size) {
        if (len > remaining) throw truncated()
        var done = 0
        while (done < len) {
            val r = input.read(buf, off + done, len - done)
            if (r < 0) throw truncated()
            done += r
        }
        pos += len
    }

    fun bytes(len: Long, max: Long = 64L * 1024 * 1024): ByteArray {
        if (len < 0 || len > max) throw PatchException("Bản vá bị hỏng (khối quá lớn).")
        if (len > remaining) throw truncated() // không cấp mảng theo số tự khai lớn hơn chính tệp vá
        return ByteArray(len.toInt()).also { readFully(it) }
    }

    fun skip(n: Long) {
        if (n < 0 || n > remaining) throw truncated()
        var left = n
        while (left > 0) {
            val s = input.skip(left)
            if (s <= 0) { if (input.read() < 0) throw truncated(); left-- } else left -= s
        }
        pos += n
    }

    private fun truncated() = PatchException("Bản vá bị cắt cụt hoặc hỏng. Hãy tải lại bản vá.")

    override fun close() = input.close()
}

internal object PatchIo {
    const val CHUNK = 1 shl 20

    /** Chép [length] byte đầu của [source] vào [out] từ vị trí 0 (phần vượt cuối nguồn điền 0), rồi đặt độ dài [length]. */
    /** Kích thước đầu ra tối đa một bản vá được khai (lớn hơn đĩa Blu-ray 2 lớp: coi là bản vá hỏng) [CHƯA KIỂM]. */
    const val MAX_OUTPUT = 64L * 1024 * 1024 * 1024

    /**
     * Chép [source] vào đầu [out] rồi đặt độ dài đầu ra = [length] (bản vá khai). [reserve] được gọi trước với [length]
     * để kiểm dung lượng trống theo kích thước bản vá khai, không chỉ theo ROM nguồn.
     */
    fun copyInto(source: SeekableSource, out: RandomAccessFile, length: Long, reserve: (Long) -> Unit = {}, onBytes: (Long) -> Unit = {}) {
        if (length < 0 || length > MAX_OUTPUT) throw PatchException("Bản vá khai kích thước đầu ra vô lý. Gói hỏng hoặc bị sửa.")
        reserve(length)
        out.setLength(0)
        out.seek(0)
        val buf = ByteArray(CHUNK)
        var pos = 0L
        val copy = minOf(length, source.size)
        while (pos < copy) {
            val n = minOf(CHUNK.toLong(), copy - pos).toInt()
            source.readPadded(pos, buf, 0, n)
            out.write(buf, 0, n)
            pos += n
            onBytes(n.toLong())
        }
        out.setLength(length)
    }

    fun readExactly(raf: RandomAccessFile, pos: Long, buf: ByteArray, off: Int, len: Int) {
        raf.seek(pos)
        try { raf.readFully(buf, off, len) } catch (e: EOFException) { throw PatchException("Bản vá không khớp ROM (đọc vượt cuối tệp).") }
    }
}
