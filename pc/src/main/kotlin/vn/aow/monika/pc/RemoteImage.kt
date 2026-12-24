package vn.aow.monika.pc

import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import java.io.File
import java.security.MessageDigest

/** Tải ảnh bài viết và ảnh bìa: RAM trước, rồi đĩa, rồi mạng. Hỏng thì trả null và ô đó giữ nền màu. */
class Images(private val dir: File, private val read: (String) -> ByteArray = ::fetch) {
    private val gate = Semaphore(6)
    private val memory = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        private fun bytes() = values.sumOf { it.width.toLong() * it.height * 4 }
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>) = size > 1 && bytes() > MAX_MEMORY
    }

    fun ready(url: String): ImageBitmap? = synchronized(memory) { memory[url] }

    suspend fun load(url: String): ImageBitmap? = ready(url) ?: withContext(Dispatchers.IO) {
        gate.withPermit {
            ready(url) ?: runCatching {
                val file = File(dir, MessageDigest.getInstance("SHA-1").digest(url.toByteArray()).joinToString("") { "%02x".format(it) })
                val image = saved(file) ?: read(url).let { bytes ->
                    decode(bytes).also { runCatching { dir.mkdirs(); file.replaceWith { it.writeBytes(bytes) } } }
                }
                synchronized(memory) { memory[url] = image }
                image
            }.getOrNull()
        }
    }

    private fun decode(bytes: ByteArray) = Image.makeFromEncoded(bytes).toComposeImageBitmap()

    /** Ảnh đã lưu; tệp hỏng thì xóa để tải lại. */
    private fun saved(file: File): ImageBitmap? {
        if (!file.isFile) return null
        val image = runCatching { decode(file.readBytes()) }.getOrNull()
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
        private const val MAX_MEMORY = 96L * 1024 * 1024
        private const val MAX_DISK = 150L * 1024 * 1024

        fun fetch(url: String): ByteArray = Web.read(url, MAX_FILE)
    }
}

val LocalImages = staticCompositionLocalOf<Images?> { null }

/** Ảnh phủ kín ô. Trang trí nên không có mô tả; tên bài đã nằm cạnh. */
@Composable
fun RemoteImage(url: String?, modifier: Modifier = Modifier) {
    val images = LocalImages.current ?: return
    if (url == null) return
    val image by produceState(images.ready(url), url) { value = images.load(url) }
    image?.let { Image(it, null, modifier, contentScale = ContentScale.Crop) }
}
