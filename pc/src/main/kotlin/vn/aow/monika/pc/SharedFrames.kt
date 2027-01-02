package vn.aow.monika.pc

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.Pixmap
import java.io.IOException
import java.lang.invoke.MethodHandles
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Path
import java.nio.file.StandardOpenOption

/** 12 byte đầu của một hình: rộng, cao, kiểu điểm ảnh, số lần xoay, giờ, tỉ lệ. Giống nhau dù hình tới qua ống hay vùng nhớ chung. */
internal class FrameHead(b: ByteBuffer, at: Int = 0) {
    val width = b.getShort(at).toInt() and 0xFFFF
    val height = b.getShort(at + 2).toInt() and 0xFFFF
    private val format = b.get(at + 4).toInt()
    val bytes = if (format == 1 || format == 3) 4 else 2
    val turns = b.get(at + 5).toInt() and 3
    val stamp = b.getShort(at + 6).toInt() and 0xFFFF
    val aspect = b.getFloat(at + 8).takeIf { it.isFinite() && it > 0.1f && it < 10f } ?: (width.toFloat() / height)
    val info get() = ImageInfo(width, height, when (format) { 1 -> ColorType.BGRA_8888; 3 -> ColorType.RGBA_8888; else -> ColorType.RGB_565 }, ColorAlphaType.OPAQUE)
    val size get() = width * height * bytes

    companion object { const val SIZE = 12 }
}

/**
 * Bên đọc của vùng nhớ chung mà `monika-khung` ghi hình vào; cách ba ô đổi chỗ cho nhau ghi ở phần "Vùng nhớ chung" của pc/khung/khung.c.
 * [told] là nội dung gói M: tên, cỡ cả vùng, cỡ một ô. Chỉ một luồng được gọi.
 */
internal class SharedFrames(told: String) : AutoCloseable {
    private val view: Pointer
    private val buffer: ByteBuffer
    private val slot: Int
    private var mine = 2

    init {
        val (name, size, slot) = told.lines()
        this.slot = slot.toInt()
        buffer = map(name, size.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        view = Native.getDirectBufferPointer(buffer)
        if (size.toInt() < HEAD + 3 * this.slot) { close(); throw IOException("vùng nhớ chung sai cỡ") }
    }

    /** Hình mới nhất; null khi chưa có gì mới từ lần đọc trước. */
    fun take(): Picture? {
        if (MIDDLE.getVolatile(buffer, 0) as Int and NEW == 0) return null
        mine = (MIDDLE.getAndSet(buffer, 0, mine) as Int and 3).coerceAtMost(2)
        val at = HEAD + mine * slot
        val head = FrameHead(buffer, at)
        if (head.size == 0 || HEAD + head.size > slot) return null
        // Chép một lần thẳng sang bộ nhớ của Skia, không qua mảng của Java: 60 hình mỗi giây mà không sinh rác. Phải chép: Image.makeFromPixmap chỉ
        // trỏ vào vùng nhớ chung, mà màn hình còn vẽ hình này sau khi ô bị ghi đè, hoặc sau khi vùng nhớ đã đóng.
        val image = Bitmap().use { own ->
            check(own.allocPixels(head.info))
            val copied = Pixmap.make(head.info, Pointer.nativeValue(view) + at + HEAD, head.width * head.bytes).use { from -> checkNotNull(own.peekPixels()).use(from::readPixels) }
            check(copied)
            own.setImmutable() // đã là bản riêng nên makeFromBitmap khỏi chép thêm lần nữa
            Image.makeFromBitmap(own)
        }
        return Picture(image, head.turns, head.aspect, head.stamp)
    }

    override fun close() { if (WINDOWS) call("UnmapViewOfFile", view) }

    private companion object {
        const val HEAD = 64
        const val NEW = 4
        const val FILE_MAP_ALL_ACCESS = 0xF001F
        val WINDOWS = System.getProperty("os.name").startsWith("Windows")
        val MIDDLE = MethodHandles.byteBufferViewVarHandle(IntArray::class.java, ByteOrder.LITTLE_ENDIAN)
        val kernel by lazy { NativeLibrary.getInstance("kernel32") }

        fun call(name: String, vararg args: Any?): Pointer? = kernel.getFunction(name, Function.C_CONVENTION).invokePointer(args)

        fun map(name: String, size: Int): ByteBuffer {
            // Máy không phải Windows chỉ dùng khi chạy test: vùng nhớ chung là một tệp trong /dev/shm.
            if (!WINDOWS) return FileChannel.open(Path.of(name), StandardOpenOption.READ, StandardOpenOption.WRITE).use { it.map(FileChannel.MapMode.READ_WRITE, 0, size.toLong()) }
            val handle = call("OpenFileMappingW", FILE_MAP_ALL_ACCESS, 0, WString(name)) ?: throw IOException("không mở được vùng nhớ chung")
            try {
                return call("MapViewOfFile", handle, FILE_MAP_ALL_ACCESS, 0, 0, Pointer(size.toLong()))?.getByteBuffer(0, size.toLong()) ?: throw IOException("không đọc được vùng nhớ chung")
            } finally { call("CloseHandle", handle) }
        }
    }
}
