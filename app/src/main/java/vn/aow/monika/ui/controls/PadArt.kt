package vn.aow.monika.ui.controls

import android.view.KeyEvent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.aow.monika.ui.theme.Monika

/*
 * Mặt nút theo giao diện người chơi tự làm (gói `.monikaskin`): ảnh riêng hoặc màu riêng. Nút nào gói không đổi thì vẫn vẽ
 * bằng bộ ảnh máy cầm tay của app. File này chỉ vẽ; bắt chạm vẫn ở MonikaControls.
 */

/** Hình của một nút: ảnh ([image], [down] lúc nhấn) hoặc màu [color]; [label] = app có vẽ chữ lên nút không. */
@Immutable
data class PadFaceArt(val image: ImageBitmap? = null, val down: ImageBitmap? = null, val color: Color? = null, val label: Boolean = true)

/** Tra hình theo mã nút ([vn.aow.monika.skin.PadIds]); null = vẽ mặc định. */
fun interface PadArtSource { fun face(id: String): PadFaceArt? }

val LocalPadArt = staticCompositionLocalOf<PadArtSource?> { null }

/** Nơi nhận vị trí thật của từng nút (px, theo gốc lớp phủ) để trình chỉnh giao diện bắt đầu đúng từ bố cục đang thấy. */
val LocalPadTracker = staticCompositionLocalOf<((id: String, bounds: Rect) -> Unit)?> { null }

/** Báo vị trí nút [id]; [size] = cỡ quy ước khi khác vùng chạm (nút tròn tính theo mặt nút). */
@Composable
internal fun Modifier.trackPad(id: String, size: Dp? = null): Modifier {
    val report = LocalPadTracker.current ?: return this
    val fixed = size?.let { with(LocalDensity.current) { it.toPx() } }
    return onGloballyPositioned { c ->
        val a = c.localToRoot(Offset.Zero)
        val b = c.localToRoot(Offset(c.size.width.toFloat(), c.size.height.toFloat()))
        val rect = if (fixed == null) Rect(a, b) else {
            // Cụm nút có thể đang phóng to/thu nhỏ: cỡ quy ước đi theo cùng hệ số.
            val zoom = if (c.size.width > 0) (b.x - a.x) / c.size.width else 1f
            Rect(center = (a + b) / 2f, radius = fixed * zoom / 2)
        }
        report(id, rect)
    }
}

/** Ảnh nhấn: có ảnh riêng thì dùng, không thì ảnh thường tối đi. */
private val PRESSED = ColorFilter.tint(Color(0xFFB0B0B0), BlendMode.Modulate)

private fun inkOn(color: Color) = if (color.luminance() > .45f) Color(0xFF181719) else Color.White

@Composable
private fun ArtImage(art: PadFaceArt, down: Boolean, modifier: Modifier, scale: ContentScale) {
    val image = art.image ?: return
    Image((if (down) art.down else null) ?: image, null, modifier, contentScale = scale,
        colorFilter = if (down && art.down == null) PRESSED else null)
}

/** Vẽ mặt nút màu trơn có cạnh nổi; nhấn thì lún xuống. [corner] < 0 = bo tròn hết cỡ. */
@Composable
private fun ColorFace(color: Color, down: Boolean, modifier: Modifier) = Canvas(modifier) {
    val edge = 4.dp.toPx().coerceAtMost(size.height * .12f)
    val h = size.height - edge
    val radius = CornerRadius(minOf(size.width, h) / 2)
    val top = if (down) edge * .8f else 0f
    drawRoundRect(lerp(color, Color.Black, .35f), Offset(0f, edge), Size(size.width, h), radius)
    drawRoundRect(Brush.verticalGradient(listOf(lerp(color, Color.White, if (down) 0f else .18f), color), top, top + h),
        Offset(0f, top), Size(size.width, h), radius)
}

/** Nút tròn. Trả về false khi giao diện không đổi nút này. */
@Composable
internal fun PadArtRound(id: String, text: String, symbol: Int?, down: Boolean, enabled: Boolean, diameter: Dp, showLabel: Boolean, modifier: Modifier): Boolean {
    val art = LocalPadArt.current?.face(id) ?: return false
    Box(modifier.requiredSize(diameter * 1.06f).alpha(if (enabled) 1f else .4f), contentAlignment = Alignment.Center) {
        if (art.image != null) ArtImage(art, down, Modifier.fillMaxSize(), ContentScale.Fit)
        else ColorFace(art.color ?: Color.DarkGray, down, Modifier.fillMaxSize())
        if (showLabel && art.label) {
            val unit = diameter / 64
            Box(Modifier.offset(y = unit * (if (down) 1 else -2)), contentAlignment = Alignment.Center) {
                if (symbol != null) {
                    // Mặt tối giữ ký hiệu màu; mặt sáng dùng một màu tương phản; trên ảnh thì trắng, có bóng đậm để nền nào cũng rõ.
                    if (art.image != null) Icon(painterResource(symbol), null, Modifier.size(unit * 35), tint = Color(0xB3000000))
                    val dark = art.image == null && (art.color ?: Color.Black).luminance() < .1f
                    Icon(painterResource(symbol), null, Modifier.size(unit * 30),
                        tint = if (dark) Color.Unspecified else if (art.image != null) Color.White else inkOn(art.color ?: Color.Black))
                }
                else ArtLabel(text, art, Monika.type.sectionTitle)
            }
        }
    }
    return true
}

/** Chữ trên nút. Trên ảnh thì không biết nền sáng hay tối nên chữ trắng có viền bóng đậm. */
@Composable
private fun ArtLabel(text: String, art: PadFaceArt, style: androidx.compose.ui.text.TextStyle) {
    if (art.image == null) Text(text, style = style, fontWeight = FontWeight.Bold, color = inkOn(art.color ?: Color.Black), maxLines = 1)
    else Text(text, style = style.copy(shadow = Shadow(Color(0xE6000000), Offset.Zero, 8f)), fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1)
}

/** Nút viên, nút vai. Nút bên phải lật gương ảnh nút vai bên trái. */
@Composable
internal fun PadArtPill(id: String, label: String, icon: Int?, down: Boolean, enabled: Boolean, height: Dp, showLabel: Boolean, modifier: Modifier): Boolean {
    val art = LocalPadArt.current?.face(id) ?: return false
    val mirror = id in MIRRORED
    Box(modifier.fillMaxWidth().height(height).padding(horizontal = 4.dp, vertical = 4.dp).alpha(if (enabled) 1f else .4f), contentAlignment = Alignment.Center) {
        if (art.image != null) ArtImage(art, down, Modifier.fillMaxSize().graphicsLayer { if (mirror) scaleX = -1f }, ContentScale.FillBounds)
        else ColorFace(art.color ?: Color.DarkGray, down, Modifier.fillMaxSize())
        Box(Modifier.offset(y = if (down) 1.dp else (-1).dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp),
                tint = if (art.image != null) Color.White else inkOn(art.color ?: Color.Black))
            else if (showLabel && art.label) ArtLabel(label, art, Monika.type.caption)
        }
    }
    return true
}

private val MIRRORED = setOf("r", "r2", "zr", "rt")

private const val CROSS = "M65.8,3H90.2Q103,3 103,15.8V53H140.2Q153,53 153,65.8V90.2Q153,103 140.2,103H103V140.2" +
    "Q103,153 90.2,153H65.8Q53,153 53,140.2V103H15.8Q3,103 3,90.2V65.8Q3,53 15.8,53H53V15.8Q53,3 65.8,3Z"

/** Phím mũi tên: hướng đang giữ sáng lên, đi chéo sáng hai hướng. */
@Composable
internal fun PadArtDPad(active: Set<Int>, size: Float): Boolean {
    val art = LocalPadArt.current?.face(vn.aow.monika.skin.PadIds.DPAD) ?: return false
    Box(Modifier.requiredSize(150.dp * size), contentAlignment = Alignment.Center) {
        if (art.image != null) Image(art.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else {
            val color = art.color ?: Color.DarkGray
            Canvas(Modifier.fillMaxSize()) {
                val cross = PathParser().parsePathString(CROSS).toPath().apply { transform(Matrix().apply { scale(this@Canvas.size.width / 156, this@Canvas.size.height / 156) }) }
                val edge = 3.dp.toPx()
                drawPath(cross, lerp(color, Color.Black, .35f), alpha = 1f)
                translateUp(edge) { drawPath(cross, Brush.verticalGradient(listOf(lerp(color, Color.White, .18f), color))) }
                val ink = inkOn(color).copy(alpha = .75f)
                val c = this.size.width / 2
                val far = this.size.width * .36f
                val s = this.size.width * .05f
                listOf(0f to -1f, 0f to 1f, -1f to 0f, 1f to 0f).forEach { (dx, dy) ->
                    val tip = Offset(c + dx * (far + s), c + dy * (far + s) - edge)
                    val base = Offset(c + dx * (far - s), c + dy * (far - s) - edge)
                    drawPath(Path().apply {
                        moveTo(tip.x, tip.y); lineTo(base.x + dy * s * 1.4f, base.y + dx * s * 1.4f); lineTo(base.x - dy * s * 1.4f, base.y - dx * s * 1.4f); close()
                    }, ink)
                }
            }
        }
        Canvas(Modifier.fillMaxSize()) {
            val c = this.size.width / 2
            val d = this.size.width * .33f
            active.forEach { key ->
                val at = when (key) {
                    KeyEvent.KEYCODE_DPAD_UP -> Offset(c, c - d); KeyEvent.KEYCODE_DPAD_DOWN -> Offset(c, c + d)
                    KeyEvent.KEYCODE_DPAD_LEFT -> Offset(c - d, c); else -> Offset(c + d, c)
                }
                drawCircle(Brush.radialGradient(listOf(Color(0xB3FFFFFF), Color.Transparent), at, d * .75f), d * .75f, at)
            }
        }
    }
    return true
}

private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.translateUp(by: Float, block: androidx.compose.ui.graphics.drawscope.DrawScope.() -> Unit) {
    drawContext.transform.translate(0f, -by); block(); drawContext.transform.translate(0f, by)
}

/** Cần xoay: đế và núm đổi hình riêng; thiếu cái nào thì vẽ cái đó bằng màu của cái kia. */
@Composable
internal fun PadArtStick(knob: Modifier, touching: Boolean, size: Float): Boolean {
    val source = LocalPadArt.current ?: return false
    val base = source.face(vn.aow.monika.skin.PadIds.STICK_BASE)
    val top = source.face(vn.aow.monika.skin.PadIds.STICK_KNOB)
    if (base == null && top == null) return false
    Box(Modifier.requiredSize(148.dp * size), contentAlignment = Alignment.Center) {
        val ring = base?.color ?: top?.color ?: Color.DarkGray
        if (base?.image != null) Image(base.image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Canvas(Modifier.fillMaxSize()) {
            drawCircle(lerp(ring, Color.Black, .45f).copy(alpha = .75f))
            drawCircle(ring, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()), radius = this.size.width / 2 - 2.dp.toPx())
        }
        val at = knob.requiredSize(76.dp * size)
        if (top?.image != null) ArtImage(top, touching, at, ContentScale.Fit)
        else ColorFace(top?.color ?: ring, touching, at)
    }
    return true
}
