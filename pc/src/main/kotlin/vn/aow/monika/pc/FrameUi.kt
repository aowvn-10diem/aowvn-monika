package vn.aow.monika.pc

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.ClipMode
import org.jetbrains.skia.FilterBlurMode
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.IRect
import org.jetbrains.skia.Image
import org.jetbrains.skia.MaskFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Surface
import kotlin.math.ceil
import org.jetbrains.skia.Rect as SkRect

/** Lề trong suốt quanh cửa sổ để vẽ bóng đổ; cũng là mép kéo giãn. */
internal const val FRAME_MARGIN = 14
internal val TITLE_BAR = 36.dp
private val CORNER = 14.dp

/** Dải tiêu đề phủ lên phần trên cùng của trang: trang nào cũng chừa lại từng này. 0 khi dùng khung gốc của Windows hoặc toàn màn hình. */
val LocalTitleBar = staticCompositionLocalOf<Dp> { 0.dp }

/** Cửa sổ tự vẽ: bóng đổ, góc bo, dải tiêu đề và ba nút. [frame] null là đang dùng khung gốc của Windows. */
@Composable
fun MonikaFrame(frame: WindowFrame?, onArt: Boolean = false, content: @Composable BoxScope.() -> Unit) {
    if (frame == null) return Box(Modifier.fillMaxSize().background(Monika.colors.bg), content = content)
    val fullscreen = frame.fullscreen
    val flat = fullscreen || frame.flat
    val shape = if (flat) RectangleShape else RoundedCornerShape(CORNER)
    val density = LocalDensity.current
    SideEffect {
        frame.edge = with(density) { (FRAME_MARGIN + 3).dp.toPx() }
    }
    CompositionLocalProvider(LocalTitleBar provides if (fullscreen) 0.dp else TITLE_BAR) {
        Box(Modifier.fillMaxSize().then(if (flat) Modifier else Modifier.padding(FRAME_MARGIN.dp).windowShadow(frame.active))) {
            Box(Modifier.fillMaxSize().clip(shape).background(Monika.colors.bg)) {
                content()
                if (!fullscreen) TitleBar(frame, onArt)
            }
            if (!flat) Box(Modifier.fillMaxSize().border(1.dp, if (onArt) Color(0x33FFFFFF) else Monika.colors.track, shape))
        }
    }
}

/**
 * Bóng đổ quanh cửa sổ, vẽ sẵn một lần thành mảnh nhỏ rồi kéo giãn theo cạnh. `Modifier.shadow` tính lại chỗ mờ mỗi khi cửa sổ vẽ, mà lúc chơi là
 * 60 lần mỗi giây: máy Windows không có card đồ họa mất 13 ms cho mỗi hình, riêng phần bóng.
 */
private fun Modifier.windowShadow(active: Boolean) = drawWithCache {
    val corner = CORNER.toPx()
    val margin = FRAME_MARGIN.dp.roundToPx()
    val patch = shadowPatch(corner, margin, density, active)
    val keep = margin + ceil(corner).toInt() + margin // góc giữ nguyên cỡ, phần giữa mới giãn
    onDrawBehind {
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            // Phần nằm dưới cửa sổ không ai thấy nên khỏi vẽ.
            canvas.clipRect(SkRect.makeLTRB(corner, corner, size.width - corner, size.height - corner), ClipMode.DIFFERENCE)
            canvas.drawImageNine(patch, IRect.makeLTRB(keep, keep, keep + 1, keep + 1), SkRect.makeLTRB(-margin.toFloat(), -margin.toFloat(), size.width + margin, size.height + margin), FilterMode.LINEAR, null)
            canvas.restore()
        }
    }
}

/** Ô vuông có bóng của một cửa sổ bo góc nhỏ xíu: một lớp mờ rộng lệch xuống dưới và một lớp hẹp sát mép. */
internal fun shadowPatch(corner: Float, margin: Int, density: Float, active: Boolean): Image {
    val side = 2 * (2 * margin + ceil(corner).toInt()) + 1
    val box = RRect.makeLTRB(margin.toFloat(), margin.toFloat(), (side - margin).toFloat(), (side - margin).toFloat(), corner)
    return Surface.makeRasterN32Premul(side, side).use { surface ->
        fun layer(blur: Float, down: Float, alpha: Int) = MaskFilter.makeBlur(FilterBlurMode.NORMAL, blur * density).use { mask ->
            Paint().use { paint ->
                paint.color = alpha shl 24
                paint.maskFilter = mask
                surface.canvas.drawRRect(RRect.makeLTRB(box.left, box.top + down * density, box.right, box.bottom + down * density, corner), paint)
            }
        }
        if (active) { layer(4.5f, 3f, 0x50); layer(1.5f, 0.5f, 0x18) } else { layer(3f, 1.5f, 0x34); layer(1f, 0.5f, 0x12) }
        surface.makeImageSnapshot()
    }
}

@Composable
private fun BoxScope.TitleBar(frame: WindowFrame, onArt: Boolean) {
    DisposableEffect(frame) { onDispose { frame.caption = Rect.Zero; frame.buttons.clear() } }
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(TITLE_BAR).onGloballyPositioned { frame.caption = it.boundsInWindow() }) {
        Row(Modifier.align(Alignment.TopEnd).fillMaxHeight()) { FrameButton.entries.forEach { CaptionButton(frame, it, if (onArt) Color.White else Monika.colors.text) } }
    }
}

/**
 * Chuột ở đây do Windows báo (bảng xếp cửa sổ của Windows 11 cần vậy), nên màu rê và bấm lấy từ [frame] chứ không từ Compose.
 * Trình đọc màn hình thì bấm qua semantics.
 */
@Composable
private fun CaptionButton(frame: WindowFrame, button: FrameButton, ink: Color) {
    val on = frame.hovered == button
    val close = button == FrameButton.CLOSE
    val back = when {
        !on -> Color.Transparent
        close -> Color(0xFFE5484D).copy(alpha = if (frame.pressed == button) 0.8f else 1f)
        else -> ink.copy(alpha = if (frame.pressed == button) 0.16f else 0.10f)
    }
    val color = if (on && close) Color.White else ink
    val label = when (button) {
        FrameButton.MINIMIZE -> "Thu nhỏ"
        FrameButton.MAXIMIZE -> if (frame.zoomed) "Thu lại" else "Phóng to"
        FrameButton.CLOSE -> "Đóng"
    }
    Box(
        Modifier.width(46.dp).fillMaxHeight().background(back).onGloballyPositioned { frame.buttons[button] = it.boundsInWindow() }
            .semantics { contentDescription = label; role = Role.Button; onClick { frame.click(button); true } },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(10.dp)) {
            val line = Stroke(1.1.dp.toPx(), cap = StrokeCap.Round)
            val (w, h) = size
            when (button) {
                FrameButton.MINIMIZE -> drawLine(color, Offset(0f, h / 2), Offset(w, h / 2), line.width, StrokeCap.Round)
                FrameButton.MAXIMIZE -> if (frame.zoomed) {
                    drawRoundRect(color, Offset(0f, h * 0.22f), Size(w * 0.78f, h * 0.78f), CornerRadius(w * 0.15f), line)
                    drawLine(color, Offset(w * 0.28f, 0f), Offset(w * 0.85f, 0f), line.width, StrokeCap.Round)
                    drawLine(color, Offset(w, h * 0.15f), Offset(w, h * 0.72f), line.width, StrokeCap.Round)
                } else drawRoundRect(color, Offset.Zero, size, CornerRadius(w * 0.2f), line)
                FrameButton.CLOSE -> {
                    drawLine(color, Offset.Zero, Offset(w, h), line.width, StrokeCap.Round)
                    drawLine(color, Offset(w, 0f), Offset(0f, h), line.width, StrokeCap.Round)
                }
            }
        }
    }
}

/** Ô bấm được nằm trong dải tiêu đề: chuột ở đây vào app, không thành kéo cửa sổ. */
internal fun Modifier.onTitleBar(frame: WindowFrame?): Modifier = if (frame == null) this else composed {
    val own = androidx.compose.runtime.remember { Any() }
    DisposableEffect(frame) { onDispose { frame.release(own) } }
    onGloballyPositioned { frame.hole(own, it.boundsInWindow()) }
}
