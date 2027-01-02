package vn.aow.monika.pc

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import java.io.File
import java.security.MessageDigest
import kotlin.math.ceil
import kotlin.math.max

/**
 * Tải ảnh bài viết và ảnh bìa: RAM trước, rồi đĩa, rồi mạng. Hỏng thì trả null và ô đó giữ nền màu.
 * Trên đĩa giữ ảnh gốc, trong RAM chỉ giữ bản vừa đủ cho ô đang hiện: ảnh bìa gốc thường to gấp bốn tới mười lần ô của nó.
 */
class Images(private val dir: File, private val read: (String) -> ByteArray = ::fetch) {
    /** [room] là cỡ ô mà ảnh đã được thu cho vừa; null là ảnh gốc, ô nào cũng đủ. */
    private class Held(val image: ImageBitmap, val room: IntSize?) {
        val bytes = image.width.toLong() * image.height * 4
        fun fits(want: IntSize) = room == null || (want != IntSize.Zero && room.width >= want.width && room.height >= want.height)
    }

    private val gate = Semaphore(6)
    private val memory = LinkedHashMap<String, Held>(64, 0.75f, true)
    private var held = 0L
    private var dropped = 0L

    /** Ảnh đang có trong RAM. Cho [want] thì phải đủ nét cho ô cỡ đó. */
    fun ready(url: String, want: IntSize? = null): ImageBitmap? = synchronized(memory) { memory[url]?.takeIf { want == null || it.fits(want) }?.image }

    /** @param want cỡ ô tính bằng điểm ảnh; để trống thì lấy ảnh gốc. */
    suspend fun load(url: String, want: IntSize = IntSize.Zero): ImageBitmap? = ready(url, want) ?: withContext(Dispatchers.IO) {
        gate.withPermit {
            ready(url, want) ?: runCatching {
                val file = File(dir, MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })
                val image = saved(file, want) ?: read(url).let { bytes ->
                    decode(bytes, want).also { runCatching { dir.mkdirs(); file.replaceWith(durable = false) { it.writeBytes(bytes) } } }
                }
                keep(url, image)
                image.image
            }.getOrNull()
        }
    }

    /** Bỏ hết ảnh trong RAM, như lúc vào game. Ảnh vẫn còn trên đĩa. */
    fun clear() = synchronized(memory) { memory.clear(); held = 0 }

    private fun keep(url: String, image: Held) {
        val tidy = synchronized(memory) {
            memory.put(url, image)?.let { held -= it.bytes; dropped += it.bytes }
            held += image.bytes
            val oldest = memory.values.iterator()
            while (held > MAX_MEMORY && memory.size > 1) oldest.next().let { held -= it.bytes; dropped += it.bytes; oldest.remove() }
            (dropped > MAX_DROPPED).also { if (it) dropped = 0 }
        }
        // Điểm ảnh nằm ngoài vùng nhớ của máy Java nên nó không biết là đang thừa nhiều, phải nhắc.
        if (tidy) System.gc()
    }

    /** Thu ảnh cho vừa phủ kín ô; không bao giờ phóng to. Giải nén xong thì bỏ luôn ảnh gốc. */
    private fun decode(bytes: ByteArray, want: IntSize): Held = Image.makeFromEncoded(bytes).use { full ->
        val room = if (want == IntSize.Zero) null else IntSize(roomy(want.width), roomy(want.height))
        val scale = if (room == null) 1f else max(room.width / full.width.toFloat(), room.height / full.height.toFloat()).coerceAtMost(1f)
        val small = Bitmap()
        val w = ceil(full.width * scale).toInt()
        val h = ceil(full.height * scale).toInt()
        check(small.allocPixels(ImageInfo.makeN32(w, h, if (full.imageInfo.isOpaque) ColorAlphaType.OPAQUE else ColorAlphaType.PREMUL)))
        Canvas(small).use { it.drawImageRect(full, Rect.makeWH(full.width.toFloat(), full.height.toFloat()), Rect.makeWH(w.toFloat(), h.toFloat()), SHRINK, null, true) }
        small.setImmutable()
        Held(small.asComposeImageBitmap(), room.takeIf { scale < 1f })
    }

    /** Làm tròn lên từng nấc để kéo giãn cửa sổ không phải giải nén lại liên tục. */
    private fun roomy(size: Int) = (size + STEP - 1) / STEP * STEP

    /** Ảnh đã lưu; tệp hỏng thì xóa để tải lại. */
    private fun saved(file: File, want: IntSize): Held? {
        if (!file.isFile) return null
        val image = runCatching { decode(file.readBytes(), want) }.getOrNull()
        if (image == null) file.delete() else file.setLastModified(System.currentTimeMillis())
        return image
    }

    /** Giữ thư mục ảnh dưới [max] byte, xóa ảnh lâu không xem trước. */
    fun trim(max: Long = MAX_DISK) {
        var left = 0L
        dir.listFiles().orEmpty().sortedByDescending { it.lastModified() }.forEach {
            left += it.length()
            if (left > max) it.delete()
        }
    }

    companion object {
        private const val MAX_FILE = 6 * 1024 * 1024
        private const val MAX_MEMORY = 24L * 1024 * 1024
        private const val MAX_DROPPED = 16L * 1024 * 1024
        private const val MAX_DISK = 150L * 1024 * 1024
        private const val STEP = 64
        private val SHRINK = FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR)

        fun fetch(url: String): ByteArray = Web.read(url, MAX_FILE)
    }
}

val LocalImages = staticCompositionLocalOf<Images?> { null }

/** Ảnh phủ kín ô. Trang trí nên không có mô tả; tên bài đã nằm cạnh. */
@Composable
fun RemoteImage(url: String?, modifier: Modifier = Modifier) {
    val images = LocalImages.current ?: return
    if (url == null) return
    var room by remember { mutableStateOf(IntSize.Zero) }
    Box(modifier.onSizeChanged { room = it }) {
        val image by produceState(images.ready(url), url, room) {
            if (room != IntSize.Zero) value = images.load(url, room)
        }
        image?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) }
    }
}
