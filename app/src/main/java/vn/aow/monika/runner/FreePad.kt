package vn.aow.monika.runner

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.skin.*
import vn.aow.monika.ui.controls.*
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.primaryGradient

/** Khóa của bố cục phím trong gói giao diện. */
internal val PadLayout.skinKey get() = name.lowercase()

/** Một nút của hệ máy: [size] = cỡ gốc (dp) khi vẽ, rồi phóng theo chỗ người chơi đặt. */
internal class PadControl(val id: String, val label: String, val key: Int = 0, val kind: Kind, val shape: PadPill = PadPill.PILL) {
    enum class Kind(val w: Int, val h: Int) { ROUND(72, 72), C(72, 72), PILL(100, 60), DPAD(150, 150), STICK(148, 148), SWAP(112, 32), FAST(60, 60) }
}

/** Mọi nút của một hệ máy: đúng bộ nút và mã phím mà [VirtualPad]/[GripPad] dùng. */
internal fun padControls(layout: PadLayout): List<PadControl> = buildList {
    fun pill(label: String, key: Int, shape: PadPill = PadPill.PILL) = add(PadControl(PadIds.of(label), label, key, PadControl.Kind.PILL, shape))
    add(PadControl(PadIds.DPAD, "", kind = PadControl.Kind.DPAD))
    if (layout.hasStick) {
        add(PadControl(PadIds.STICK, "", kind = PadControl.Kind.STICK))
        add(PadControl(PadIds.SWAP, "", kind = PadControl.Kind.SWAP))
    }
    val (left2, left) = when (layout) {
        PadLayout.PS -> "L2" to "L"; PadLayout.N64 -> "Z" to "L"; PadLayout.DC -> "LT" to null; PadLayout.N3DS -> "ZL" to "L"
        PadLayout.GB, PadLayout.RPG, PadLayout.GEN -> null to null; else -> null to "L"
    }
    val (right2, right) = when (layout) {
        PadLayout.PS -> "R2" to "R"; PadLayout.DC -> "RT" to null; PadLayout.N3DS -> "ZR" to "R"
        PadLayout.GB, PadLayout.RPG, PadLayout.GEN -> null to null; else -> null to "R"
    }
    left2?.let { pill(it, KeyEvent.KEYCODE_BUTTON_L2, PadPill.SHOULDER_L) }
    left?.let { pill(it, KeyEvent.KEYCODE_BUTTON_L1, if (left2 == null) PadPill.SHOULDER_L_WIDE else PadPill.SHOULDER_M) }
    right?.let { pill(it, KeyEvent.KEYCODE_BUTTON_R1, if (right2 == null) PadPill.SHOULDER_R_WIDE else PadPill.SHOULDER_M) }
    right2?.let { pill(it, KeyEvent.KEYCODE_BUTTON_R2, PadPill.SHOULDER_R) }
    if (layout == PadLayout.GEN) {
        pill("X", KeyEvent.KEYCODE_BUTTON_L1, PadPill.SHOULDER_M)
        pill("Y", KeyEvent.KEYCODE_BUTTON_Y, PadPill.SHOULDER_M)
        pill("Z", KeyEvent.KEYCODE_BUTTON_R1, PadPill.SHOULDER_M)
    }
    PadFaceKeys.labels(layout).forEach { add(PadControl(PadIds.of(it), it, PadFaceKeys.key(layout, it), PadControl.Kind.ROUND)) }
    if (layout == PadLayout.N64) listOf("C ▲", "C ▼", "C ◀", "C ▶").forEach { add(PadControl(PadIds.of(it), it, kind = PadControl.Kind.C)) }
    pill("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT)
    pill("START", KeyEvent.KEYCODE_BUTTON_START)
    add(PadControl(PadIds.FAST, "Tua nhanh", kind = PadControl.Kind.FAST))
}

/** Nhóm theo vị trí của nút mặt [id] trên hệ máy này (để một bộ ảnh dùng được cho mọi hệ). */
private fun facePosition(layout: PadLayout, id: String): String? {
    val label = PadFaceKeys.labels(layout).firstOrNull { PadIds.of(it) == id } ?: return null
    return when (PadFaceKeys.key(layout, label)) {
        KeyEvent.KEYCODE_BUTTON_A -> PadIds.FACE_BOTTOM
        KeyEvent.KEYCODE_BUTTON_B -> PadIds.FACE_RIGHT
        KeyEvent.KEYCODE_BUTTON_X -> PadIds.FACE_LEFT
        else -> PadIds.FACE_TOP
    }
}

/** Hình nút theo gói cho hệ máy [layout]: tìm theo mã nút, rồi nhóm nút, rồi "*" (chỉ với màu). */
internal fun LoadedSkin.art(layout: PadLayout): PadArtSource? {
    if (skin.images.isEmpty() && skin.colors.isEmpty()) return null
    val cache = HashMap<String, PadFaceArt?>()
    return PadArtSource { id ->
        cache.getOrPut(id) {
            val keys = listOfNotNull(id, PadIds.slot(id, facePosition(layout, id)))
            // Tô màu riêng cho đúng nút này thì thắng ảnh dùng chung của cả nhóm.
            val ownColor = skin.colors[id].takeIf { skin.images[id] == null }
            val imageKey = keys.firstOrNull { bitmap(skin.images[it]) != null }.takeIf { ownColor == null }
            val color = ownColor ?: keys.firstNotNullOfOrNull { skin.colors[it] } ?: skin.colors[PadSkin.ANY]
            if (imageKey == null && color == null) null
            else PadFaceArt(imageKey?.let { bitmap(skin.images[it]) }, imageKey?.let { bitmap(skin.images[it + PadSkin.DOWN]) },
                color?.let(::skinColor), label = id !in skin.plain && PadSkin.ANY !in skin.plain)
        }
    }
}

internal fun skinColor(hex: String) = Color(0xFF000000L or hex.removePrefix("#").toLong(16))

/** Phím đặt tự do theo gói giao diện. Kích thước lớp này phải bằng cả màn. */
@Composable
internal fun FreePad(layout: PadLayout, view: PadView, state: InGameState, send: (Int, Int) -> Unit, motion: (Int, Float, Float) -> Unit,
    chipVisible: Boolean = true, onFast: (() -> Unit)? = null) {
    ControllerOptionsProvider {
        val stored = LocalControllerOptions.current
        BoxWithConstraints(Modifier.fillMaxSize().testTag(FREE_PAD_TAG)) {
            val (w, h) = constraints.maxWidth to constraints.maxHeight
            if (view.board && !view.hasBackdrop) Board(state, landscape = w > h)
            val solid = view.board || view.hasBackdrop
            val base = if (state.editing || solid) 1f else state.opacity * stored.opacity
            val useStick = layout.hasStick && (state.stickMode ?: layout.stickDefault)
            // Đã bỏ nút đổi: cả mũi tên lẫn cần cùng có mặt như tay cầm thật.
            val both = view.places[PadIds.SWAP]?.hidden != false
            CompositionLocalProvider(LocalControllerOptions provides stored.copy(size = 1f), LocalControllerTurbo provides state.turbo,
                LocalHandheldPad provides true, LocalPadOnDeck provides view.board, LocalPadTracker provides null) {
                padControls(layout).forEach { c ->
                    val place = view.places[c.id] ?: return@forEach
                    if (place.hidden || (c.id == PadIds.FAST && onFast == null)) return@forEach
                    if (!both && layout.hasStick && ((c.id == PadIds.DPAD && useStick) || (c.id == PadIds.STICK && !useStick))) return@forEach
                    key(c.id) { FreeControl(c, place.px(w, h), place.alpha ?: base, state, useStick, send, motion, chipVisible, onFast) }
                }
            }
        }
    }
}

const val FREE_PAD_TAG = "pad-free"

@Composable
private fun FreeControl(c: PadControl, rect: PxRect, alpha: Float, state: InGameState, useStick: Boolean,
    send: (Int, Int) -> Unit, motion: (Int, Float, Float) -> Unit, chipVisible: Boolean, onFast: (() -> Unit)?) {
    val density = LocalDensity.current
    // Vẽ ở cỡ gốc rồi phóng bằng mật độ điểm ảnh: chữ, viền và ảnh cùng phóng, hình vẫn nét.
    val wide = c.kind == PadControl.Kind.PILL
    val zoom = if (wide) rect.height / (c.kind.h * density.density) else rect.width / (c.kind.w * density.density)
    Box(
        Modifier.offset { IntOffset(rect.left.toInt(), rect.top.toInt()) }.wrapContentSize(Alignment.TopStart, unbounded = true)
            .requiredSize(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() }).alpha(alpha),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalDensity provides Density(density.density * zoom, 1f)) {
            val visual = if (LocalControllerTurbo.current) ControlVisualState.TURBO else ControlVisualState.RELEASED
            when (c.kind) {
                PadControl.Kind.ROUND -> MonikaKey(c.label, { down -> send(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, c.key) },
                    primary = c.label == "A" || c.label == "C" || c.label == "×", visualState = visual)
                PadControl.Kind.C -> {
                    val (x, y) = when (c.id) { "c-up" -> 0f to -1f; "c-down" -> 0f to 1f; "c-left" -> -1f to 0f; else -> 1f to 0f }
                    MonikaKey(c.label, { down -> motion(STICK_RIGHT, if (down) x else 0f, if (down) y else 0f) },
                        visualState = visual, text = c.label.takeLast(1), yellow = true)
                }
                PadControl.Kind.PILL -> PillKey(c.label, c.key, send, c.shape, Modifier.requiredSize(60.dp * (rect.width / rect.height), 60.dp))
                PadControl.Kind.FAST -> {
                    val fast by rememberUpdatedState(onFast)
                    MonikaPill(c.label, { down -> if (down) fast?.invoke() }, Modifier.requiredSize(60.dp),
                        selected = state.turbo, shape = PadPill.MINI, icon = R.drawable.ic_fluent_top_speed_24_regular)
                }
                PadControl.Kind.DPAD -> MonikaDPad(send)
                PadControl.Kind.STICK -> MonikaStick({ x, y -> motion(STICK_LEFT, x, y) })
                PadControl.Kind.SWAP -> SwapPill(if (useStick) "Cần → D-pad" else "D-pad → Cần", autoHideAlpha(chipVisible || state.editing)) {
                    state.stickMode = !useStick
                    motion(STICK_LEFT, 0f, 0f)
                }
            }
        }
    }
}

/** Mặt máy kem mặc định khi người chơi mới dời nút mà chưa chọn nền: giống [VirtualPad] (dọc) và [GripPad] (ngang). */
@Composable
private fun BoxScope.Board(state: InGameState, landscape: Boolean) {
    val density = LocalDensity.current
    if (landscape) {
        val grip = with(density) { state.gripWidth.toDp() }
        if (grip <= 0.dp) return
        listOf(Alignment.CenterStart to RoundedCornerShape(topEnd = 30.dp, bottomEnd = 30.dp),
            Alignment.CenterEnd to RoundedCornerShape(topStart = 30.dp, bottomStart = 30.dp)).forEachIndexed { i, (at, shape) ->
            Box(Modifier.align(at).width(grip).fillMaxHeight().clip(shape).background(primaryGradient())
                .padding(start = if (i == 1) 3.dp else 0.dp, end = if (i == 0) 3.dp else 0.dp).clip(shape).background(Monika.colors.controlSurface))
        }
    } else if (state.gameBottom > 0) {
        val shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
        Box(Modifier.fillMaxSize().padding(top = with(density) { state.gameBottom.toDp() } + 4.dp).clip(shape).background(primaryGradient())
            .padding(top = 4.dp).clip(shape).background(Monika.colors.controlSurface))
    }
}
