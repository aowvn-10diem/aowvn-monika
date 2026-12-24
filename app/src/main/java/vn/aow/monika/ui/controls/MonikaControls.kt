package vn.aow.monika.ui.controls

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import vn.aow.monika.Prefs
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.primaryGradient
import vn.aow.monika.ui.theme.AowButtonState
import vn.aow.monika.ui.theme.AowPixelShape
import vn.aow.monika.ui.theme.AowPixelSurface
import vn.aow.monika.ui.theme.AowPixelMetrics
import vn.aow.monika.ui.theme.AowColors
import vn.aow.monika.ui.theme.LocalMonikaColors
import vn.aow.monika.ui.theme.LocalMonikaMotion
import vn.aow.monika.ui.theme.MonikaMotion
import vn.aow.monika.ui.theme.PerformanceTier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.roundToInt

val LocalControllerOptions = staticCompositionLocalOf { ControllerOptions() }
val LocalControllerTurbo = staticCompositionLocalOf { false }
/** V85b chỉ bật cho VirtualPad; overlay do Nova phụ trách giữ kiểu hiện có. */
val LocalAowControllerStyle = staticCompositionLocalOf { false }

/** Game chỉ đọc file thiết lập chính, không ghi đè SharedPreferences từ tiến trình :game. */
@Composable
fun ControllerOptionsProvider(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val options = remember(context) { Prefs(context).controllerOptions }
    CompositionLocalProvider(LocalControllerOptions provides options, content = content)
}

enum class ControlVisualState { RELEASED, PRESSED, HELD, TURBO, DISABLED }

/** Tông đỏ nhấn đậm hơn trên overlay trong suốt, giữ nhãn trắng >=4.5:1 ở 65%. */
internal fun AowColors.controllerColors(pad: Boolean = false) = copy(
    dark = if (pad) padSurface else dark,
    darkPressed = lerp(darkPressed, dark, .5f),
    disabledDark = padSurface,
)

/** V70a vẫn điều khiển lún/rung; surface V85a chỉ vẽ mặt, viền và bóng. */
@Composable
private fun AowControlFace(state: AowButtonState, modifier: Modifier, shape: Shape,
    pad: Boolean = false, content: @Composable BoxScope.(Color) -> Unit) {
    val base = Monika.colors
    // Mặt vô hiệu là xám than để chữ trắng vẫn đạt 4.5:1 ở độ mờ mặc định 65%.
    val colors = base.copy(aow = base.aow.controllerColors(pad))
    CompositionLocalProvider(LocalMonikaColors provides colors,
        LocalMonikaMotion provides MonikaMotion(PerformanceTier.OFF)) {
        AowPixelSurface(state, modifier, shape = shape, content = content)
    }
}

/** Nút chung nhận cạnh nhấn/nhả; không tự đổi mã phím hay tạo nhịp turbo xuống engine. */
@Composable
fun MonikaKey(
    label: String,
    onPress: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    visualState: ControlVisualState = ControlVisualState.RELEASED,
    selected: Boolean = false,
    /** Chữ hiện trên mặt nút khi khác tên nút (vd. nút C của N64 chỉ hiện mũi tên). */
    text: String = label,
    /** Đường kính mặt nút trước khi nhân cỡ người chơi chọn. */
    face: Dp = 64.dp,
    yellow: Boolean = false,
) = PressControl(label, onPress, modifier, primary, enabled, visualState, pill = false, selected = selected,
    text = text, face = face, yellow = yellow)

@Composable
fun MonikaPill(
    label: String,
    onPress: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    visualState: ControlVisualState = ControlVisualState.RELEASED,
    selected: Boolean = false,
    /** Dáng ảnh trong bộ nút máy cầm tay. */
    shape: PadPill = PadPill.PILL,
    @DrawableRes icon: Int? = null,
) = PressControl(label, onPress, modifier, false, enabled, visualState, pill = true, selected = selected,
    padShape = shape, icon = icon)

@Composable
private fun PressControl(
    label: String, onPress: (Boolean) -> Unit, modifier: Modifier, primary: Boolean,
    enabled: Boolean, visualState: ControlVisualState, pill: Boolean, selected: Boolean,
    text: String = label, face: Dp = 64.dp, yellow: Boolean = false,
    padShape: PadPill = PadPill.PILL, @DrawableRes icon: Int? = null,
) {
    val c = Monika.colors
    val motion = Monika.motion
    val options = LocalControllerOptions.current
    val handheld = LocalHandheldPad.current
    val aow = LocalAowControllerStyle.current
    val view = LocalView.current
    val callback by rememberUpdatedState(onPress)
    var touching by remember { mutableStateOf(false) }
    val usable = enabled && visualState != ControlVisualState.DISABLED
    val pressed = touching || visualState in listOf(ControlVisualState.PRESSED, ControlVisualState.HELD)
    val animate = options.pressAnimation && motion.enabled
    val scale by animateFloatAsState(if (pressed && animate) .92f else 1f,
        tween(if (animate) motion.fast else 0, easing = motion.easing), label = "Lún nút")
    val sink by animateFloatAsState(if (pressed && animate) 2f else 0f,
        tween(if (animate) motion.fast else 0, easing = motion.easing), label = "Dịch nút")
    val shape = if (aow && pill) AowPixelShape else Radius.pill
    val turbo = visualState == ControlVisualState.TURBO
    val rotation = if (turbo && motion.enabled) {
        val transition = rememberInfiniteTransition(label = "Viền tua nhanh")
        transition.animateFloat(0f, 360f,
            infiniteRepeatable(tween(motion.slow * 4, easing = LinearEasing)), label = "Viền chạy").value
    } else 0f
    val description = "Nút $label"
    val interaction = Modifier.semantics {
        contentDescription = description
        role = Role.Button
        if (!usable) disabled()
        stateDescription = when {
            !usable -> "Đã tắt"
            visualState == ControlVisualState.TURBO -> "Tua nhanh"
            pressed -> "Đang giữ"
            selected -> "Đang chọn"
            else -> "Sẵn sàng"
        }
        if (usable) onClick {
            controllerHaptic(view, options.haptic)
            callback(true); callback(false); true
        }
    }.pointerInput(usable, label) {
        if (usable) awaitEachGesture {
            val down = awaitFirstDown(); down.consume()
            touching = true
            controllerHaptic(view, options.haptic)
            val gestureCallback = callback
            try {
                gestureCallback(true)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    change.consume()
                }
            } finally { touching = false; gestureCallback(false) }
        }
    }
    val diameter = face * options.size
    val touch = if (handheld && face < 64.dp) face.coerceAtLeast(48.dp) else (diameter + 8.dp).coerceAtLeast(72.dp)
    val pillWidth = if (handheld) (padShape.width + 8).dp * options.size.coerceAtLeast(1f)
        else (if (label.length > 2) 96.dp else 72.dp) * options.size.coerceAtLeast(1f)
    val bounds = if (pill) Modifier.heightIn(min = if (handheld) 60.dp else 72.dp).width(pillWidth)
        else Modifier.size(touch)
    val id = vn.aow.monika.skin.PadIds.of(label)
    // Nút tròn báo cỡ theo mặt nút (mặt 64 dp ↔ vùng chạm 72 dp) để trình chỉnh giao diện dựng lại đúng cỡ đang thấy.
    val track = Modifier.trackPad(id, if (pill) null else diameter * 1.125f)
    Box(modifier.then(bounds).then(track).then(interaction), contentAlignment = Alignment.Center) {
        if (handheld) {
            // Ảnh đổi ngay khi nhấn; lún và vòng sáng theo Monika.motion.
            val down = usable && (pressed || selected)
            val press = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }
            val arc = Modifier.drawWithContent {
                drawContent()
                if (turbo) drawArc(c.accentOrange, rotation - 90f, 70f, false,
                    topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                    size = size.copy(width = size.width - 2.dp.toPx(), height = size.height - 2.dp.toPx()),
                    style = Stroke(2.dp.toPx()))
            }
            if (pill) {
                val pillScale = options.size.coerceAtMost(1f)
                if (!PadArtPill(id, label, icon, down, usable, (padShape.height + 12).dp * pillScale, options.labels, press.then(arc)))
                    HandheldPillFace(padShape, label, down, usable, pillScale, press.then(arc), icon, options.labels)
            } else {
                PressBurst(pressed && usable, animate, diameter)
                if (!PadArtRound(id, text, PAD_SYMBOLS[label], down, usable, diameter, options.labels, press.then(arc))) HandheldRoundFace(label, text, down, primary, yellow, usable, diameter, press.then(arc), options.labels)
            }
            return@Box
        }
        if (aow) {
            val state = when {
                !usable -> AowButtonState.DISABLED
                pressed -> AowButtonState.PRESSED
                turbo || selected -> AowButtonState.SELECTED
                else -> AowButtonState.NORMAL
            }
            val face = if (pill) Modifier.fillMaxWidth().height(40.dp + AowPixelMetrics.shadow)
                else Modifier.width(diameter).height(diameter + AowPixelMetrics.shadow)
            AowControlFace(state, face.graphicsLayer {
                scaleX = scale; scaleY = scale; translationY = sink.dp.toPx()
            }.drawWithContent {
                drawContent()
                if (turbo) drawArc(c.aow.focus, rotation - 90f, 70f, false,
                    topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                    size = size.copy(width = size.width - 2.dp.toPx(), height = size.height - 2.dp.toPx()),
                    style = Stroke(2.dp.toPx()))
            }, shape) { ink ->
                if (options.labels) Text(label,
                    style = if (pill) Monika.type.caption else Monika.type.sectionTitle, color = ink)
            }
            return@Box
        }
        val face = if (pill) Modifier.fillMaxWidth().height(40.dp) else Modifier.size(diameter)
        val surface = when { !usable -> c.surfaceDarkSoft; pressed -> c.surfaceDark; else -> c.controlSurface }
        Box(face.graphicsLayer { scaleX = scale; scaleY = scale; translationY = sink.dp.toPx() }
            .shadow(if (animate && !pressed) 6.dp else 0.dp, shape)
            .clip(shape)
            .background(if (primary && usable && !pressed) primaryGradient() else Brush.linearGradient(listOf(surface, surface)))
            // Hai vòng sáng/tối: ảnh game sáng hoặc tối đều còn một đường bao rõ.
            .border(2.dp, c.controlInk, shape)
            .border(4.dp, if (turbo) c.accentOrange else c.textOnDark, shape)
            .drawWithContent {
                drawContent()
                if (turbo) drawArc(c.accentPink, rotation - 90f, 70f, false,
                    topLeft = Offset(1.dp.toPx(), 1.dp.toPx()),
                    size = size.copy(width = size.width - 2.dp.toPx(), height = size.height - 2.dp.toPx()), style = Stroke(2.dp.toPx()))
            },
            contentAlignment = Alignment.Center) {
            if (options.labels) Text(label, style = if (pill) Monika.type.caption else Monika.type.sectionTitle,
                color = if (usable && !pressed) c.controlInk else if (usable) c.textOnDark else c.textOnDarkSecondary)
        }
    }
}

private val CrossShape = GenericShape { size, _ ->
    val a = size.width / 3f; val b = size.width * 2f / 3f
    moveTo(a, 0f); lineTo(b, 0f); lineTo(b, a); lineTo(size.width, a)
    lineTo(size.width, b); lineTo(b, b); lineTo(b, size.height); lineTo(a, size.height)
    lineTo(a, b); lineTo(0f, b); lineTo(0f, a); lineTo(a, a); close()
}

@Composable
fun MonikaDPad(send: (Int, Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Monika.colors
    val handheld = LocalHandheldPad.current
    val aow = LocalAowControllerStyle.current
    val view = LocalView.current
    val options = LocalControllerOptions.current
    val callback by rememberUpdatedState(send)
    var active by remember { mutableStateOf(emptySet<Int>()) }
    val motion = Monika.motion
    val animate = options.pressAnimation && motion.enabled
    val scale by animateFloatAsState(if (active.isNotEmpty() && animate) .92f else 1f,
        tween(if (animate) motion.fast else 0, easing = motion.easing), label = "Lún phím hướng")
    Box(modifier.size(150.dp * options.size).trackPad(vn.aow.monika.skin.PadIds.DPAD).semantics { contentDescription = "Phím hướng, hỗ trợ đi chéo" }
        .pointerInput(options) {
            awaitEachGesture {
                val gestureCallback = callback
                fun update(next: Set<Int>) {
                    (active - next).forEach { gestureCallback(KeyEvent.ACTION_UP, it) }
                    (next - active).forEach { gestureCallback(KeyEvent.ACTION_DOWN, it) }
                    active = next
                }
                val down = awaitFirstDown(); down.consume()
                controllerHaptic(view, options.haptic)
                try {
                    fun at(p: Offset) = directionKeys(p.x - size.width / 2f, p.y - size.height / 2f, size.width.toFloat())
                    update(at(down.position))
                    while (true) {
                        val e = awaitPointerEvent(); val change = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        update(at(change.position)); change.consume()
                    }
                } finally { update(emptySet()) }
            }
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            scaleX = scale; scaleY = scale
            translationY = if (active.isNotEmpty() && animate) 2.dp.toPx() else 0f
        }, contentAlignment = Alignment.Center) {
        if (handheld) { if (!PadArtDPad(active, options.size)) HandheldDPadFace(active, options.size) }
        else if (aow) AowControlFace(if (active.isEmpty()) AowButtonState.NORMAL else AowButtonState.PRESSED,
            Modifier.fillMaxSize(), CrossShape, pad = true) {}
        else Box(Modifier.fillMaxSize().shadow(if (animate && active.isEmpty()) 6.dp else 0.dp, CrossShape)
            .clip(CrossShape).background(if (active.isEmpty()) c.controlSurface else c.surfaceDark)
            .border(2.dp, c.controlInk, CrossShape).border(4.dp, c.textOnDark, CrossShape))
        listOf("▲" to KeyEvent.KEYCODE_DPAD_UP, "▼" to KeyEvent.KEYCODE_DPAD_DOWN,
            "◀" to KeyEvent.KEYCODE_DPAD_LEFT, "▶" to KeyEvent.KEYCODE_DPAD_RIGHT).forEachIndexed { index, (text, key) ->
            val distance = 50.dp * options.size
            val offset = when (index) { 0 -> Modifier.offset(y = -distance); 1 -> Modifier.offset(y = distance)
                2 -> Modifier.offset(x = -distance); else -> Modifier.offset(x = distance) }
            // Bộ nút máy cầm tay đã vẽ mũi tên trong ảnh: chữ ẩn đi, chỉ giữ vùng cho trình đọc màn hình.
            Text(text, style = Monika.type.button, color = if (handheld) Color.Transparent else if (aow) c.aow.onDark else if (key in active) c.accentOrange else if (active.isNotEmpty()) c.textOnDark else c.controlInk,
                modifier = offset.semantics {
                    contentDescription = when (index) { 0 -> "Hướng lên"; 1 -> "Hướng xuống"; 2 -> "Hướng trái"; else -> "Hướng phải" }
                    role = Role.Button
                    onClick { controllerHaptic(view, options.haptic); callback(KeyEvent.ACTION_DOWN, key); callback(KeyEvent.ACTION_UP, key); true }
                })
        }
        }
    }
}

@Composable
fun MonikaStick(onMove: (Float, Float) -> Unit, modifier: Modifier = Modifier) {
    val c = Monika.colors
    val handheld = LocalHandheldPad.current
    val aow = LocalAowControllerStyle.current
    val motion = Monika.motion
    val view = LocalView.current
    val options = LocalControllerOptions.current
    val callback by rememberUpdatedState(onMove)
    var knob by remember { mutableStateOf(Offset.Zero) }
    var touching by remember { mutableStateOf(false) }
    // Chỉ hồi tâm là chuyển động; tín hiệu gửi lõi về 0 ngay khi nhả, không chờ hoạt ảnh.
    val returnSpec = if (!touching && motion.enabled) spring<Float>(dampingRatio = .7f,
        stiffness = 39.48f / (motion.normal / 1000f).let { it * it }) else tween(0)
    val x by animateFloatAsState(knob.x, returnSpec, label = "Hồi tâm X")
    val y by animateFloatAsState(knob.y, returnSpec, label = "Hồi tâm Y")
    val legacyFace = if (aow || handheld) Modifier else Modifier.clip(Radius.pill).background(c.controlSurface)
        .border(2.dp, c.controlInk, Radius.pill).border(4.dp, c.textOnDark, Radius.pill)
    Box(modifier.size(148.dp * options.size).trackPad(vn.aow.monika.skin.PadIds.STICK).then(legacyFace)
        .semantics { contentDescription = "Cần analog" }
        .pointerInput(options) {
            awaitEachGesture {
                val down = awaitFirstDown(); down.consume(); touching = true
                val gestureCallback = callback
                controllerHaptic(view, options.haptic)
                val radius = (size.width / 2f - (32.dp * options.size).toPx()).coerceAtLeast(1f)
                val center = Offset(size.width / 2f, size.height / 2f)
                fun update(pos: Offset) {
                    val raw = pos - center
                    val distance = raw.getDistance()
                    knob = if (distance > radius) raw * (radius / distance) else raw
                    gestureCallback(stickValue(knob.x / radius), stickValue(knob.y / radius))
                }
                try {
                    update(down.position)
                    while (true) {
                        val e = awaitPointerEvent(); val change = e.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        update(change.position); change.consume()
                    }
                } finally { touching = false; knob = Offset.Zero; gestureCallback(0f, 0f) }
            }
        }, contentAlignment = Alignment.Center) {
        if (handheld) {
            val knobAt = Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
            if (!PadArtStick(knobAt, touching, options.size)) HandheldStickFace(knobAt, touching, options.size)
        } else if (aow) {
            AowControlFace(AowButtonState.NORMAL, Modifier.fillMaxSize(), Radius.pill, pad = true) {}
            AowControlFace(if (touching) AowButtonState.PRESSED else AowButtonState.NORMAL,
                Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }
                    .width(64.dp * options.size).height(64.dp * options.size + AowPixelMetrics.shadow), Radius.pill) {}
        } else Box(Modifier.offset { IntOffset(x.roundToInt(), y.roundToInt()) }.size(64.dp * options.size)
            .clip(Radius.pill).background(primaryGradient()).border(2.dp, c.controlInk, Radius.pill).border(4.dp, c.textOnDark, Radius.pill))
    }
}
