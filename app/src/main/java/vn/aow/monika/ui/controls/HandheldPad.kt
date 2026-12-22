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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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

/** Dáng nút viên. [width] × [height] là mặt nút (dp); ảnh chừa thêm 8 × 12 cho viền sáng và cạnh nổi. */
enum class PadPill(val width: Int, val height: Int, @DrawableRes val up: Int, @DrawableRes val down: Int) {
    SHOULDER_L(80, 48, R.drawable.pad_shoulder_l, R.drawable.pad_shoulder_l_down),
    SHOULDER_R(80, 48, R.drawable.pad_shoulder_r, R.drawable.pad_shoulder_r_down),
    SHOULDER_M(80, 48, R.drawable.pad_shoulder_m, R.drawable.pad_shoulder_m_down),
    SHOULDER_L_WIDE(112, 48, R.drawable.pad_shoulder_l_wide, R.drawable.pad_shoulder_l_wide_down),
    SHOULDER_R_WIDE(112, 48, R.drawable.pad_shoulder_r_wide, R.drawable.pad_shoulder_r_wide_down),
    PILL(92, 44, R.drawable.pad_pill, R.drawable.pad_pill_down),
    MINI(52, 44, R.drawable.pad_pill_mini, R.drawable.pad_pill_mini_down),
}

/** Ký hiệu PlayStation vẽ bằng ảnh màu thay cho chữ. */
private val PAD_SYMBOLS = mapOf(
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
        Image(painterResource(art), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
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
        Image(painterResource(if (down) shape.down else shape.up), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        // Tâm mặt nút cao hơn tâm khung ảnh 2; nhấn thì lún 3.
        Box(Modifier.offset(y = if (down) 1.dp else (-2).dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(painterResource(icon), null, Modifier.size(22.dp), tint = c.controlSurface)
            else if (showLabel) Text(label, style = Monika.type.caption, fontWeight = FontWeight.Bold, color = c.controlSurface, maxLines = 1)
        }
    }
}

/** D-pad: hốc nền (chỉ trên mặt máy, để không che game), chữ thập, rồi ảnh sáng cho từng hướng đang giữ (đi chéo sáng 2 hướng). */
@Composable
internal fun HandheldDPadFace(active: Set<Int>, size: Float) {
    if (LocalPadOnDeck.current) Box(Modifier.requiredSize(164.dp * size), contentAlignment = Alignment.Center) {
        Image(painterResource(R.drawable.pad_well), null, Modifier.fillMaxSize())
    }
    Box(Modifier.requiredSize(150.dp * size, 156.dp * size).offset(y = 3.dp * size)) {
        Image(painterResource(R.drawable.pad_dpad), null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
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
