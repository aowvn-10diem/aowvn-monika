@file:Suppress("PackageDirectoryMismatch", "UNUSED_PARAMETER")

package android.graphics

import java.awt.image.BufferedImage
import java.io.OutputStream
import javax.imageio.ImageIO

/** Đủ để đọc icon trong tệp game rồi lưu thành PNG. */
class Bitmap private constructor(private val image: BufferedImage) {
    enum class Config { ARGB_8888 }
    enum class CompressFormat { PNG }

    fun compress(format: CompressFormat, quality: Int, out: OutputStream): Boolean = ImageIO.write(image, "png", out)

    companion object {
        fun createBitmap(argb: IntArray, width: Int, height: Int, config: Config): Bitmap =
            Bitmap(BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB).apply { setRGB(0, 0, width, height, argb, 0, width) })

        internal fun of(image: BufferedImage) = Bitmap(image)
    }
}

object BitmapFactory {
    fun decodeByteArray(bytes: ByteArray, offset: Int, length: Int): Bitmap? =
        ImageIO.read(bytes.inputStream(offset, length))?.let(Bitmap::of)
}
