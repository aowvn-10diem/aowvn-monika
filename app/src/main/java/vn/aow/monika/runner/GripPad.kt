package vn.aow.monika.runner

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.ui.controls.*
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.primaryGradient

/** testTag của hai tay cầm ở màn ngang. */
const val GRIP_LEFT_TAG = "pad-grip-left"
const val GRIP_RIGHT_TAG = "pad-grip-right"

/**
 * Màn ngang: hai tay cầm hai bên khung game (khung đã được activity thu vào giữa, xem [GripFrame]).
 * Trái: nút vai trái, D-pad/cần, SELECT. Phải: nút vai phải, cụm nút, START và tua nhanh.
 */
@Composable
internal fun GripPad(layout: PadLayout, state: InGameState, send: (Int, Int) -> Unit, motion: (Int, Float, Float) -> Unit,
    width: Dp, chipVisible: Boolean = true, onFast: (() -> Unit)? = null) {
    ControllerOptionsProvider {
        val stored = LocalControllerOptions.current
        // Tay cầm có bề ngang cố định: cỡ phím người chơi chọn chỉ được nhỏ đi, không phình ra ngoài.
        val options = stored.copy(size = stored.size.coerceAtMost(1f))
        // Gói giao diện có nền riêng: tay cầm trong suốt để thấy nền đó.
        val backdrop = state.padView(layout, true)?.hasBackdrop == true
        CompositionLocalProvider(LocalControllerOptions provides options, LocalControllerTurbo provides state.turbo,
            LocalHandheldPad provides true, LocalPadOnDeck provides !backdrop) {
            val useStick = layout.hasStick && (state.stickMode ?: layout.stickDefault)
            val gen = layout == PadLayout.GEN
            Box(Modifier.fillMaxSize()) {
                // Trái
                Grip(width, left = true, clear = backdrop, Modifier.align(Alignment.CenterStart).testTag(GRIP_LEFT_TAG)) {
                    val (outer, inner) = when (layout) {
                        PadLayout.PS -> "L2" to "L"; PadLayout.N64 -> "Z" to "L"; PadLayout.DC -> "LT" to null; PadLayout.N3DS -> "ZL" to "L"
                        PadLayout.GB, PadLayout.RPG, PadLayout.GEN -> null to null; else -> null to "L"
                    }
                    Shoulders(outer, KeyEvent.KEYCODE_BUTTON_L2, inner, KeyEvent.KEYCODE_BUTTON_L1, left = true, send)
                    GripArea(state, state.dpadOffset) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (useStick) MonikaStick({ x, y -> motion(STICK_LEFT, x, y) }) else MonikaDPad(send)
                            if (layout.hasStick) {
                                Spacer(Modifier.height(8.dp))
                                SwapPill(if (useStick) "Cần → D-pad" else "D-pad → Cần", autoHideAlpha(chipVisible)) {
                                    state.stickMode = !useStick
                                    motion(STICK_LEFT, 0f, 0f)
                                }
                            }
                        }
                    }
                    // Mép trái chừa cho nút ẩn/hiện phím, đối xứng với nút tua nhanh bên phải.
                    Row(Modifier.fillMaxWidth().padding(start = PAD_TOGGLE_TOUCH), horizontalArrangement = Arrangement.Center) {
                        PillKey("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, send)
                    }
                }
                // Phải
                Grip(width, left = false, clear = backdrop, Modifier.align(Alignment.CenterEnd).testTag(GRIP_RIGHT_TAG)) {
                    val (outer, inner) = when (layout) {
                        PadLayout.PS -> "R2" to "R"; PadLayout.DC -> "RT" to null; PadLayout.N3DS -> "ZR" to "R"
                        PadLayout.GB, PadLayout.RPG, PadLayout.GEN -> null to null; else -> null to "R"
                    }
                    Shoulders(outer, KeyEvent.KEYCODE_BUTTON_R2, inner, KeyEvent.KEYCODE_BUTTON_R1, left = false, send)
                    GripArea(state, state.faceOffset) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            // Tay 6 nút: hàng X Y Z nằm ngay trên A B C.
                            if (gen) Row {
                                listOf("X" to KeyEvent.KEYCODE_BUTTON_L1, "Y" to KeyEvent.KEYCODE_BUTTON_Y, "Z" to KeyEvent.KEYCODE_BUTTON_R1)
                                    .forEach { (label, key) -> MiniKey(label, key, send) }
                            }
                            FaceButtons(layout, send, motion, compact = true)
                        }
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                        PillKey("START", KeyEvent.KEYCODE_BUTTON_START, send, modifier = Modifier.weight(1f, fill = false))
                        if (onFast != null) {
                            val fast by rememberUpdatedState(onFast)
                            MonikaPill("Tua nhanh", { down -> if (down) fast() }, selected = state.turbo,
                                shape = PadPill.MINI, icon = R.drawable.ic_fluent_top_speed_24_regular)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Khoảng giữa tay cầm cho cụm phím. Độ dời và cỡ dùng chung với màn dọc nên khi vẽ bị giới hạn: phóng to tối đa vừa khoảng,
 * dời không quá mép → cụm phím luôn nằm trọn, không bị tay cầm cắt.
 */
@Composable
private fun ColumnScope.GripArea(state: InGameState, offset: Offset, content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        val area = IntSize(constraints.maxWidth, constraints.maxHeight)
        var size by remember { mutableStateOf(IntSize.Zero) }
        val scale = if (size.width > 0 && size.height > 0)
            minOf(state.scale, area.width / size.width.toFloat(), area.height / size.height.toFloat()) else minOf(state.scale, 1f)
        val shown = GripFrame.keepInside(offset, size, scale, area)
        Movable(shown, scale) {
            Box(Modifier.wrapContentSize(unbounded = true).onSizeChanged { size = it }) { content() }
        }
    }
}

/** Nửa mặt máy: nền kem cao hết màn, bo góc và viền gradient ở cạnh giáp game. */
@Composable
private fun Grip(width: Dp, left: Boolean, clear: Boolean, modifier: Modifier, content: @Composable ColumnScope.() -> Unit) {
    fun shape(radius: Dp) = if (left) RoundedCornerShape(topEnd = radius, bottomEnd = radius)
        else RoundedCornerShape(topStart = radius, bottomStart = radius)
    Box(
        modifier.width(width).fillMaxHeight().then(if (clear) Modifier else Modifier.clip(shape(30.dp)).background(primaryGradient())
            .padding(start = if (left) 0.dp else 3.dp, end = if (left) 3.dp else 0.dp)
            .clip(shape(28.dp)).background(Monika.colors.controlSurface)),
    ) {
        Column(
            Modifier.fillMaxSize()
                .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars)
                    .only(if (left) WindowInsetsSides.Left else WindowInsetsSides.Right))
                .padding(vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            content = content,
        )
    }
}

/** Nút vai của một bên: hai nút chia đều, một nút thì dùng dáng rộng. Nút ngoài nằm sát mép máy. */
@Composable
private fun Shoulders(outer: String?, outerKey: Int, inner: String?, innerKey: Int, left: Boolean, send: (Int, Int) -> Unit) {
    if (outer == null && inner == null) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
        val shapeOuter = if (left) PadPill.SHOULDER_L else PadPill.SHOULDER_R
        val alone = if (left) PadPill.SHOULDER_L_WIDE else PadPill.SHOULDER_R_WIDE
        val items = listOfNotNull(
            outer?.let { Triple(it, outerKey, shapeOuter) },
            inner?.let { Triple(it, innerKey, if (outer == null) alone else PadPill.SHOULDER_M) },
        )
        (if (left) items else items.reversed()).forEach { (label, key, shape) ->
            PillKey(label, key, send, shape, Modifier.weight(1f))
        }
    }
}

@Composable
private fun MiniKey(label: String, key: Int, send: (Int, Int) -> Unit) {
    MonikaPill(label, { down -> send(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, key) }, Modifier.width(50.dp),
        visualState = if (LocalControllerTurbo.current) ControlVisualState.TURBO else ControlVisualState.RELEASED,
        shape = PadPill.MINI)
}
