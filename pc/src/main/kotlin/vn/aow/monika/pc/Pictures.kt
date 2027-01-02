package vn.aow.monika.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Image

/**
 * Ảnh và biểu tượng đóng kèm. `painterResource` của Compose làm được việc này nhưng kéo theo cả bộ đọc XML của Java vào MonikaPC.exe và RAM,
 * trong khi biểu tượng của Monika chỉ là vài thuộc tính và một nét vẽ.
 */
@Composable
internal fun picture(name: String): Painter =
    if (name.endsWith(".xml")) rememberVectorPainter(remember(name) { icon(String(packed(name))) })
    else remember(name) { BitmapPainter(Image.makeFromEncoded(packed(name)).toComposeImageBitmap()) }

/** Có ảnh này trong app không. */
internal fun hasPicture(name: String) = PcData::class.java.getResource("/$name") != null

private fun packed(name: String): ByteArray = checkNotNull(PcData::class.java.getResourceAsStream("/$name")) { "Thiếu ảnh $name" }.use { it.readBytes() }

/** Biểu tượng kiểu Android: một khung, bên trong là các nét `path`. Màu do nơi dùng tô. */
internal fun icon(xml: String): ImageVector {
    fun String.read(name: String) = Regex("""android:$name="([^"]*)"""").find(this)?.groupValues?.get(1)
    fun String.number(name: String) = checkNotNull(read(name)) { "Biểu tượng thiếu $name" }.removeSuffix("dp").toFloat()
    val (frame, paths) = xml.split("<path", limit = 2).also { check(it.size == 2) { "Biểu tượng không có nét vẽ" } }
    return ImageVector.Builder(
        defaultWidth = frame.number("width").dp, defaultHeight = frame.number("height").dp,
        viewportWidth = frame.number("viewportWidth"), viewportHeight = frame.number("viewportHeight"),
    ).apply {
        for (path in paths.split("<path")) {
            val line = path.read("strokeWidth")?.toFloat()
            addPath(
                addPathNodes(path.read("pathData")), fill = if (line == null) BLACK else null, stroke = if (line == null) null else BLACK, strokeLineWidth = line ?: 0f,
                strokeLineCap = if (path.read("strokeLineCap") == "round") StrokeCap.Round else StrokeCap.Butt,
                strokeLineJoin = if (path.read("strokeLineJoin") == "round") StrokeJoin.Round else StrokeJoin.Miter,
            )
        }
    }.build()
}

private val BLACK = SolidColor(Color.Black)
