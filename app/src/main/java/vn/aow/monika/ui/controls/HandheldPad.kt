package vn.aow.monika.ui.controls

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.ui.theme.Monika

/*
 * Bộ nút kiểu "Máy cầm tay Monika" (docs/dac-ta/BO-NUT-KIEU-B.md): mỗi nút có ảnh thường và ảnh đang nhấn
 * (`res/drawable/pad_*`). File này chỉ vẽ; bắt chạm, rung và gửi mã phím vẫn ở MonikaControls.
 */

/** Bật bộ ảnh máy cầm tay cho các nút bên trong. */
val LocalHandheldPad = staticCompositionLocalOf { false }

/** Cụm phím đang nằm trên mặt máy (không đè lên game) → vẽ hốc tròn dưới D-pad. */
val LocalPadOnDeck = staticCompositionLocalOf { false }

/**
 * Viền sáng quanh mặt nút khi phím nằm ngoài mặt máy kem: mặt nút than đặt trên viền đen của game (NDS, 3DS, PSP)
 * không có viền thì gần như không thấy. Trên mặt máy thì không vẽ. [shape] dựng đường viền (px) theo cỡ ảnh nút.
 */
@Composable
private fun Modifier.offDeckOutline(shape: (Size) -> Path): Modifier {
    if (LocalPadOnDeck.current) return this
    val color = Monika.colors.controlSurface
    return testTag(PAD_OUTLINE_TAG).drawWithCache {
        val path = shape(size)
        val stroke = Stroke(1.5.dp.toPx())
        onDrawWithContent { drawContent(); drawPath(path, color, style = stroke) }
    }
}

/** testTag của mặt nút có viền sáng (phím không nằm trên mặt máy). */
const val PAD_OUTLINE_TAG = "pad-outline"

/** Dáng nút viên. [width] × [height] là mặt nút (dp); ảnh chừa thêm 8 × 12 cho viền sáng và cạnh nổi. */
enum class PadPill(val width: Int, val height: Int, @DrawableRes val up: Int, @DrawableRes val down: Int,
    /** Bo góc hai bên mặt nút (dp), khớp ảnh. */
    val leftCorner: Int = 24, val rightCorner: Int = 24) {
    SHOULDER_L(80, 48, R.drawable.pad_shoulder_l, R.drawable.pad_shoulder_l_down, rightCorner = 12),
    SHOULDER_R(80, 48, R.drawable.pad_shoulder_r, R.drawable.pad_shoulder_r_down, leftCorner = 12),
    SHOULDER_M(80, 48, R.drawable.pad_shoulder_m, R.drawable.pad_shoulder_m_down),
    SHOULDER_L_WIDE(112, 48, R.drawable.pad_shoulder_l_wide, R.drawable.pad_shoulder_l_wide_down, rightCorner = 12),
    SHOULDER_R_WIDE(112, 48, R.drawable.pad_shoulder_r_wide, R.drawable.pad_shoulder_r_wide_down, leftCorner = 12),
    PILL(92, 44, R.drawable.pad_pill, R.drawable.pad_pill_down, leftCorner = 22, rightCorner = 22),
    MINI(52, 44, R.drawable.pad_pill_mini, R.drawable.pad_pill_mini_down, leftCorner = 22, rightCorner = 22),
}

/** Ký hiệu PlayStation vẽ bằng ảnh màu thay cho chữ. */
internal val PAD_SYMBOLS = mapOf(
    "△" to R.drawable.pad_sym_triangle,
    "○" to R.drawable.pad_sym_circle,
    "×" to R.drawable.pad_sym_cross,
    "□" to R.drawable.pad_sym_square,
)

/** Mặt nút tròn: khung ảnh 76×80, mặt đường kính 64 có tâm (38, 36); khi nhấn mặt lún 4. */
@Composable
internal fun HandheldRoundFace(
    label: String, text: String, down: Boolean, primary: Boolean, yellow: Boolean, enabled: Boolean,
    diameter: Dp, modifier: Modifier = Modifier, showLabel: Boolean,
) {
    val c = Monika.colors
    val symbol = PAD_SYMBOLS[label]
    // Nút PlayStation giữ nền than để ký hiệu màu đọc rõ.
    val gradient = primary && symbol == null
    val art = when {
        yellow -> if (down) R.drawable.pad_face_yellow_down else R.drawable.pad_face_yellow
        gradient -> if (down) R.drawable.pad_face_primary_down else R.drawable.pad_face_primary
        else -> if (down) R.drawable.pad_face_dark_down else R.drawable.pad_face_dark
    }
    val unit = diameter / 64
    val sink = unit * (if (down) 4 else 0)
    Box(modifier.requiredSize(unit * 76, unit * 80).offset(y = unit * 4).alpha(if (enabled) 1f else .4f),
        contentAlignment = Alignment.Center) {
        Image(painterResource(art), null, Modifier.fillMaxSize().offDeckOutline { size ->
            val u = size.width / 76
            Path().apply { addOval(Rect(Offset(38 * u, (if (down) 40 else 36) * u), 32 * u)) }
        }, contentScale = ContentScale.FillBounds)
        if (showLabel) Box(Modifier.offset(y = sink - unit * 4), contentAlignment = Alignment.Center) {
            if (symbol != null) Image(painterResource(symbol), null, Modifier.size(unit * 30))
            else Text(text, style = Monika.type.sectionTitle, color = if (yellow || gradient) c.controlInk else c.controlSurface)
        }
    }
}

/** testTag của vòng sáng khi nhấn (chỉ có mặt trong lúc đang tỏa). */
const val PAD_BURST_TAG = "pad-burst"

/** Vòng sáng tỏa ra một lần mỗi khi nhấn. Tắt khi người chơi tắt hiệu ứng hoặc máy chạy mức OFF. */
@Composable
internal fun PressBurst(pressed: Boolean, animate: Boolean, diameter: Dp) {
    val motion = Monika.motion
    val progress = remember { Animatable(1f) }
    // Đếm số lần nhấn: nhả tay sớm không hủy hiệu ứng đang chạy, vòng luôn tỏa hết rồi tắt.
    var presses by remember { mutableIntStateOf(0) }
    LaunchedEffect(pressed) { if (pressed && animate) presses++ }
    LaunchedEffect(presses) {
        if (presses > 0) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(motion.normal, easing = motion.easing))
        }
    }
    if (progress.value < 1f) Image(
        painterResource(R.drawable.pad_ring), null,
        Modifier.requiredSize(diameter * 1.5f).testTag(PAD_BURST_TAG).graphicsLayer {
            val p = progress.value
            scaleX = .75f + .35f * p; scaleY = scaleX
            alpha = (1f - p) * .8f
        },
    )
}

/** Mặt nút viên (nút vai, Select/Start, nút tua). */
@Composable
internal fun HandheldPillFace(
    shape: PadPill, label: String, down: Boolean, enabled: Boolean, scale: Float,
    modifier: Modifier = Modifier, @DrawableRes icon: Int?, showLabel: Boolean,
) {
    val c = Monika.colors
    Box(modifier.fillMaxWidth().height((shape.height + 12).dp * scale).alpha(if (enabled) 1f else .4f),
        contentAlignment = Alignment.Center) {
        Image(painterResource(if (down) shape.down else shape.up), null, Modifier.fillMaxSize().offDeckOutline { size ->
            // Ảnh nút bị kéo theo bề ngang thật của phím nên bo góc cũng giãn theo từng trục.
            val x = size.width / (shape.width + 8)
            val y = size.height / (shape.height + 12)
            val top = (if (down) 7 else 4) * y
            val left = CornerRadius(shape.leftCorner * x, shape.leftCorner * y)
            val right = CornerRadius(shape.rightCorner * x, shape.rightCorner * y)
            Path().apply {
                addRoundRect(RoundRect(4 * x, top, (4 + shape.width) * x, top + shape.height * y, left, right, right, left))
            }
        }, contentScale = ContentScale.FillBounds)
        // Tâm mặt nút cao hơn tâm khung ảnh 2; nhấn thì lún 3.
        Box(Modifier.offset(y = if (down) 1.dp else (-2).dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = c.controlSurface)
            else if (showLabel) Text(label, style = Monika.type.caption, fontWeight = FontWeight.Bold, color = c.controlSurface, maxLines = 1)
        }
    }
}

/** Đường viền mặt chữ thập, chép từ `pad_dpad.xml` (khung 156x162). */
private const val DPAD_OUTLINE = "M65.8,3H90.2Q103,3 103,15.8V53H140.2Q153,53 153,65.8V90.2Q153,103 140.2,103H103V140.2" +
    "Q103,153 90.2,153H65.8Q53,153 53,140.2V103H15.8Q3,103 3,90.2V65.8Q3,53 15.8,53H53V15.8Q53,3 65.8,3Z"

/** D-pad: hốc nền (chỉ trên mặt máy, để không che game), chữ thập, rồi ảnh sáng cho từng hướng đang giữ (đi chéo sáng 2 hướng). */
@Composable
internal fun HandheldDPadFace(active: Set<Int>, size: Float) {
    if (LocalPadOnDeck.current) Box(Modifier.requiredSize(164.dp * size), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.pad_well), null, Modifier.fillMaxSize())
    }
    Box(Modifier.requiredSize(150.dp * size, 156.dp * size).offset(y = 3.dp * size)) {
        Image(painterResource(R.drawable.pad_dpad), null, Modifier.fillMaxSize().offDeckOutline { size ->
            PathParser().parsePathString(DPAD_OUTLINE).toPath().apply {
                transform(Matrix().apply { scale(size.width / 156, size.height / 162) })
            }
        }, contentScale = ContentScale.FillBounds)
        listOf(
            KeyEvent.KEYCODE_DPAD_UP to R.drawable.pad_dpad_press_up,
            KeyEvent.KEYCODE_DPAD_DOWN to R.drawable.pad_dpad_press_down,
            KeyEvent.KEYCODE_DPAD_LEFT to R.drawable.pad_dpad_press_left,
            KeyEvent.KEYCODE_DPAD_RIGHT to R.drawable.pad_dpad_press_right,
        ).forEach { (key, art) ->
            if (key in active) Image(painterResource(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        }
    }
}

/** Cần analog: đế chìm + núm; [knob] là độ lệch hiện tại của núm (px). */
@Composable
internal fun HandheldStickFace(knob: Modifier, touching: Boolean, size: Float) {
    Box(Modifier.requiredSize(148.dp * size), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.pad_stick_base), null, Modifier.fillMaxSize())
        Image(painterResource(if (touching) R.drawable.pad_stick_knob_down else R.drawable.pad_stick_knob), null,
            knob.requiredSize(72.dp * size, 78.dp * size))
    }
}
