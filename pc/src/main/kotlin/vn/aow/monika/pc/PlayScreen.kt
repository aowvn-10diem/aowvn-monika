package vn.aow.monika.pc

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Surface

/**
 * Màn chơi nằm ngay trong cửa sổ Monika: thanh nhỏ phía trên, hình game ở giữa, menu trượt lên từ dưới như bản Android.
 * [frame] null là đang dùng khung của Windows nên thanh nhỏ nằm dưới thanh tiêu đề.
 */
@Composable
fun PlayScreen(control: PlayControl, frame: WindowFrame?, fullscreen: Boolean) = MonikaTheme(dark = true) {
    val session = control.session
    val shell = control.shell
    val focusManager = LocalFocusManager.current
    SideEffect { shell.focusManager = focusManager }
    var nearTop by remember { mutableStateOf(true) }
    LaunchedEffect(fullscreen) { nearTop = true; delay(BAR_STAYS); nearTop = false }
    // Tay cầm do tiến trình game đọc; ở đây chỉ nhận trong lúc menu mở.
    if (control.phone) LaunchedEffect(control) {
        var ports = emptyList<Int>()
        var lookAt = 0L
        while (true) {
            val now = System.nanoTime() / 1_000_000
            val scan = now >= lookAt // Windows dò cổng trống rất chậm
            val states = withContext(Dispatchers.IO) { (if (scan) (0..3).toList() else ports).mapNotNull { p -> Windows.pad(p)?.let { p to it } } }
            if (scan) lookAt = now + 3_000
            ports = states.map { it.first }
            control.onPhonePad(if (control.focused) states.flatMapTo(HashSet()) { it.second.held } else emptySet(), now)
            delay(if (ports.isEmpty()) 500 else 16)
        }
    }
    else LaunchedEffect(control.sheet != null) { while (control.sheet != null) { control.onPad(session.padHeld, System.nanoTime() / 1_000_000); delay(16) } }

    CompositionLocalProvider(LocalShell provides shell) {
        Box(
            Modifier.fillMaxSize().background(STAGE).onFocusChanged { shell.hasFocus = it.hasFocus }
                .pointerInput(fullscreen) {
                    awaitPointerEventScope {
                        while (true) {
                            val e = awaitPointerEvent(PointerEventPass.Initial)
                            val at = e.changes.first()
                            if (e.type == PointerEventType.Press) shell.showFocus = false
                            if (fullscreen) nearTop = at.position.y < BAR.toPx() * 2
                        }
                    }
                },
        ) {
            val barShown = !fullscreen || nearTop || control.sheet != null
            Box(Modifier.fillMaxSize().padding(top = if (fullscreen) 0.dp else BAR)) { Stage(control) }
            AnimatedVisibility(barShown, enter = fadeIn(tween(Monika.motion.fast)), exit = fadeOut(tween(Monika.motion.fast))) { PlayBar(control, frame.takeIf { !fullscreen }, fullscreen) }
            Messages(control)
            PlayMenu(control, fullscreen)
        }
    }
}

private val BAR = TITLE_BAR
private const val BAR_STAYS = 2_500L
private val STAGE = Color(0xFF0B0A0C)

/** Máy không có card đồ họa dùng được, Windows vẽ bằng CPU. */
val LocalSlowGraphics = staticCompositionLocalOf { false }

@Composable
private fun Stage(control: PlayControl) {
    val session = control.session
    val slow = LocalSlowGraphics.current
    val soft = remember(slow) { if (slow) Enlarger() else null }
    DisposableEffect(soft) { onDispose { soft?.close() } }
    Box(
        Modifier.fillMaxSize().clipToBounds().pointerInput(control) {
            awaitPointerEventScope {
                while (true) {
                    val e = awaitPointerEvent()
                    val at = e.changes.first()
                    control.onPointer(at.position, at.pressed)
                }
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            session.frame // có hình mới thì vẽ lại đúng phần này
            session.drawPicture { picture ->
                val turned = picture.turns % 2 == 1
                val at = fitPicture(size, if (turned) picture.image.width else picture.image.height, picture.shape, control.fit)
                control.shown = at
                drawIntoCanvas { drawPicture(it.nativeCanvas, picture, at, control.sharp, soft) }
            }
        }
    }
}

/**
 * Hình nét: mỗi điểm ảnh của game là một ô vuông, chỉ làm mềm đúng chỗ giáp hai ô, nên phóng bao nhiêu lần cũng đều.
 * Phóng theo kiểu lấy điểm gần nhất thì ô to ô nhỏ; làm mịn cả hình thì nhòe.
 */
private val SHARP = RuntimeEffect.makeForShader(
    """
    uniform shader image;
    uniform float2 times;
    half4 main(float2 p) {
        float2 at = p / times;
        float2 f = fract(at) - 0.5;
        float2 flat_ = max(0.5 - 0.5 / times, 0.0);
        return half4(image.eval(floor(at) + 0.5 + (f - clamp(f, -flat_, flat_)) * times).rgb, 1);
    }
    """.trimIndent(),
)
private val NEAREST = FilterMipmap(FilterMode.NEAREST, MipmapMode.NONE)
private val SMOOTH = FilterMipmap(FilterMode.LINEAR, MipmapMode.NONE)

/**
 * Hình nét cho máy không có card đồ họa: ở đó [SHARP] phải tính bằng CPU cho từng điểm của cửa sổ, chậm hơn cả nhịp của game.
 * Phóng chẵn số lần kiểu điểm gần nhất rồi mới giãn nốt phần lẻ: nhìn gần như nhau mà nhẹ hơn nhiều lần.
 */
internal class Enlarger : AutoCloseable {
    private var surface: Surface? = null

    fun <T> use(image: Image, times: Int, block: (Image) -> T): T {
        if (times < 2) return block(image)
        val (w, h) = image.width * times to image.height * times
        val to = surface?.takeIf { it.width == w && it.height == h } ?: Surface.makeRaster(ImageInfo(w, h, image.colorType, ColorAlphaType.OPAQUE)).also { surface?.close(); surface = it }
        to.canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(image.width.toFloat(), image.height.toFloat()), org.jetbrains.skia.Rect.makeWH(w.toFloat(), h.toFloat()), NEAREST, null, true)
        return to.makeImageSnapshot().use(block)
    }

    override fun close() { surface?.close(); surface = null }
}

/** [soft] khác null là máy vẽ bằng CPU. */
internal fun drawPicture(canvas: org.jetbrains.skia.Canvas, picture: Picture, at: Rect, sharp: Boolean, soft: Enlarger? = null) {
    val image = picture.image
    val (w, h) = if (picture.turns % 2 == 1) at.height to at.width else at.width to at.height
    val x = w / image.width
    val y = h / image.height
    canvas.save()
    canvas.translate(at.center.x, at.center.y)
    if (picture.turns != 0) canvas.rotate(-90f * picture.turns)
    canvas.translate(-w / 2, -h / 2)
    val area = org.jetbrains.skia.Rect.makeWH(w, h)
    Paint().use { paint ->
        // Từ 3 lần trở lên, ô to ô nhỏ chỉ lệch nhau một phần ba là cùng: phóng thẳng một bước cho nhẹ.
        if (sharp && soft != null) soft.use(image, minOf(x, y).toInt().takeIf { it < 3 } ?: 1) { canvas.drawImageRect(it, org.jetbrains.skia.Rect.makeWH(it.width.toFloat(), it.height.toFloat()), area, if (minOf(x, y) >= 3) NEAREST else SMOOTH, paint, true) }
        else if (sharp && x >= 1 && y >= 1) {
            RuntimeShaderBuilder(SHARP).use { build ->
                build.uniform("times", x, y)
                image.makeShader(FilterTileMode.CLAMP, FilterTileMode.CLAMP, SamplingMode.LINEAR).use { source ->
                    build.child("image", source)
                    build.makeShader().use { paint.shader = it; canvas.drawRect(area, paint) }
                }
            }
        } else canvas.drawImageRect(image, org.jetbrains.skia.Rect.makeWH(image.width.toFloat(), image.height.toFloat()), area, SMOOTH, paint, true)
    }
    canvas.restore()
}

/** Thanh trên cùng: nút menu, tên game, vài nút hay dùng. Nằm chung hàng với ba nút của cửa sổ. */
@Composable
private fun BoxScope.PlayBar(control: PlayControl, frame: WindowFrame?, fullscreen: Boolean) {
    val game = control.session.game
    Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(if (fullscreen) BAR * 2 else BAR).background(if (fullscreen) Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)) else Brush.linearGradient(listOf(Monika.colors.surface, Monika.colors.surface)))) {
        Row(Modifier.fillMaxWidth().height(BAR).padding(end = if (frame != null) CAPTION_BUTTONS else 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BarButton(frame, "navigation", "Menu trong game") { if (control.sheet == null) control.open(PlayControl.Sheet.MAIN) else control.resume() }
            Row(Modifier.weight(1f).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(game.title, style = Monika.type.caption.copy(fontFamily = Monika.type.bodyStrong.fontFamily), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Text(game.system.name, style = Monika.type.caption, color = Monika.colors.textSecondary, maxLines = 1)
            }
            if (control.speed > 1) Text("${control.speed}x", style = Monika.type.caption, color = Monika.colors.accentCoral, modifier = Modifier.padding(horizontal = 6.dp))
            if (!control.phone) {
                BarButton(frame, "save", "Lưu nhanh (F2)") { control.save(0) }
                BarButton(frame, "folder_open", "Tải ô nhanh (F4)") { control.load(0) }
            }
            if (!control.phone) BarButton(frame, "speaker_2", if (control.volume == 0) "Bật tiếng" else "Tắt tiếng", dim = control.volume == 0) { control.changeVolume(if (control.volume == 0) 100 else 0) }
            BarButton(frame, null, if (fullscreen) "Thu về cửa sổ (F11)" else "Toàn màn hình (F11)") { control.toggleFullscreen() }
        }
    }
}

private val CAPTION_BUTTONS = 46.dp * 3 + 6.dp

@Composable
private fun BarButton(frame: WindowFrame?, icon: String?, label: String, dim: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.width(36.dp).fillMaxHeight().onTitleBar(frame).tap(Radius.thumb, label = label, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(painterResource(if (icon == null) FULLSCREEN_ICON else "icon/ic_fluent_${icon}_24_regular.xml"), label, Modifier.size(18.dp).alpha(if (dim) 0.35f else 1f), tint = Color.White)
    }
}

internal const val FULLSCREEN_ICON = "icon/toan_man_hinh.xml"

/** Dòng chữ giữa hình: đang mở, đang dừng, và lời báo ngắn phía dưới. */
@Composable
private fun BoxScope.Messages(control: PlayControl) {
    val session = control.session
    val middle = when {
        control.leaving -> "Đang lưu và thoát"
        !session.started || !session.shown -> "Đang mở ${session.game.title}"
        !control.focused && control.sheet == null -> "Đang tạm dừng, bấm vào đây để chơi tiếp"
        else -> null
    }
    if (middle != null) Box(Modifier.matchParentSize().padding(top = BAR).background(Color(if (!session.shown) 0x00000000 else 0x80000000)), contentAlignment = Alignment.Center) { Pill(middle) }
    var shown by remember { mutableStateOf<String?>(null) }
    val notice = session.notice
    LaunchedEffect(notice) { if (notice != null) { shown = notice.second; delay(2_200); shown = null } }
    AnimatedVisibility(shown != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp), enter = fadeIn(tween(Monika.motion.fast)), exit = fadeOut(tween(Monika.motion.normal))) {
        var last by remember { mutableStateOf("") }
        shown?.let { last = it }
        Pill(last)
    }
}

@Composable
private fun Pill(text: String) = Text(
    text, style = Monika.type.bodyStrong, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis,
    modifier = Modifier.padding(horizontal = 24.dp).background(Color(0xCC181719), Radius.pill).padding(horizontal = 18.dp, vertical = 10.dp),
)
