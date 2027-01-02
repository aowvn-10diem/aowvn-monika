package vn.aow.monika.runner

import vn.aow.monika.ui.theme.MonikaMenuSheet
import vn.aow.monika.ui.theme.SheetAction
import vn.aow.monika.ui.theme.SheetChip
import vn.aow.monika.ui.theme.SheetColors
import vn.aow.monika.ui.theme.SheetRow

import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.WindowInsets
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.aow.monika.R
import vn.aow.monika.skin.LoadedSkin
import vn.aow.monika.skin.PadView
import vn.aow.monika.skin.PxRect
import vn.aow.monika.ui.controls.*
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.primaryGradient
import kotlin.math.abs

/*
 * Giao diện trong game (Compose, nổi trên màn hình giả lập):
 * - Header kính mờ: quay lại · hệ máy + tên game · menu.
 * - Menu nhanh: Lưu / Tải trạng thái, Tăng tốc, Độ mờ phím, Thoát — hiện khi bấm "…" (phóng từ góc nút).
 * - Tay cầm ảo theo từng hệ máy. Vùng trống không chặn chạm (màn cảm ứng NDS vẫn dùng được).
 *
 * Nút theo VỊ TRÍ chuẩn Android: dưới = BUTTON_A, phải = BUTTON_B, trái = BUTTON_X, trên = BUTTON_Y.
 * Nhờ vậy nút "A" của Nintendo (bên phải) và "×" của PlayStation (bên dưới) đều đúng.
 */

enum class PadLayout {
    GB, GBA, NDS, PS, RPG,
    /** SNES: L R + 4 nút vị trí X/Y/A/B (giống NDS nhưng không có màn cảm ứng). */
    SNES,
    /** Mega Drive: 3 nút A B C + hàng X Y Z (tay 6 nút). */
    GEN,
    /** N64: cần analog + A B + Z L R + 4 nút C (gửi qua cần phải). */
    N64,
    /** Dreamcast: cần analog + A B X Y + 2 cò LT RT. */
    DC,
    /** PSP: cần analog (nub) + d-pad + △□○× + L R. */
    PSP,
    /** 3DS: Circle Pad + X Y A B + L R (ZL ZR của New 3DS); màn cảm ứng dưới chạm thẳng vào game như NDS. */
    N3DS;

    /** Có cần analog (chuyển qua lại với D-pad bằng nút nhỏ dưới cụm trái). */
    val hasStick get() = this == N64 || this == DC || this == PSP || this == PS || this == N3DS
    /** Mở game là dùng cần luôn (N64 / Dreamcast / PSP); PS1 mặc định D-pad, bật cần khi game cần. */
    val stickDefault get() = this == N64 || this == DC || this == PSP || this == N3DS
}

/** Mã nguồn cần analog gửi cho lõi. */
const val STICK_LEFT = 0
const val STICK_RIGHT = 1

fun padFor(core: String, override: String?): PadLayout = override?.let { runCatching { PadLayout.valueOf(it.uppercase()) }.getOrNull() }
    ?: when (core) {
        "desmume", "melonds", "melondsds" -> PadLayout.NDS
        "gambatte", "fceumm", "nestopia", "prosystem", "stella2014", "handy", "mednafen_pce_fast", "mednafen_wswan", "mednafen_ngp" -> PadLayout.GB
        "snes9x", "bsnes" -> PadLayout.SNES
        "genesis_plus_gx", "picodrive" -> PadLayout.GEN
        "mupen64plus_next_gles3", "mupen64plus_next", "parallel_n64" -> PadLayout.N64
        "flycast" -> PadLayout.DC
        "ppsspp" -> PadLayout.PSP
        "citra" -> PadLayout.N3DS
        "pcsx_rearmed" -> PadLayout.PS
        "easyrpg" -> PadLayout.RPG
        else -> PadLayout.GBA
    }

class InGameState {
    var menuOpen by mutableStateOf(false)
    /** Menu, bảng tùy chọn hoặc chỉnh phím đang mở: tay cầm điều khiển giao diện, không vào game. */
    val capturesPad get() = menuOpen || options != null || editing
    /** Hệ số tốc độ game: 1x → 2x → 3x → 4x (bấm "Tốc độ" trong menu để xoay vòng). */
    var speed by mutableStateOf(1)
    val turbo get() = speed > 1
    var opacity by mutableStateOf(0.65f)
    var toast by mutableStateOf<String?>(null)

    /** Ô lưu trạng thái đang chọn (1–3) và ô nào đã có dữ liệu. */
    var slot by mutableStateOf(1)
    var filledSlots by mutableStateOf(setOf<Int>())

    /** Đang mở trình chỉnh giao diện tay cầm ([PadEditor]). */
    var editing by mutableStateOf(false)
    var scale by mutableStateOf(1f)
    var dpadOffset by mutableStateOf(Offset.Zero)
    var faceOffset by mutableStateOf(Offset.Zero)

    /** Mép dưới khung game (px, màn dọc) do activity báo; 0 = không biết / game phủ màn → không vẽ mặt máy. */
    var gameBottom by mutableStateOf(0)

    /** Bề ngang (px) mỗi tay cầm ở màn ngang khi khung game đã thu vào giữa; 0 = không có tay cầm, phím đè lên game. */
    var gripWidth by mutableStateOf(0)

    /** Giao diện tay cầm người chơi tự làm (đã nạp ảnh); null = bộ nút mặc định. Đang chỉnh thì đây là bản nháp. */
    var skin by mutableStateOf<LoadedSkin?>(null)
    /** Vị trí thật (px) của từng nút trong bố cục mặc định, theo chiều màn (true = ngang): điểm xuất phát khi bắt đầu chỉnh. */
    internal val placed = mapOf(false to HashMap<String, androidx.compose.ui.geometry.Rect>(), true to HashMap())
    /** Khung game thật (px) do activity báo. */
    var gameFrame by mutableStateOf<PxRect?>(null)
    /** Bố cục mặc định đang vẽ mặt máy kem (dọc). */
    internal var deckShown = false

    /** Bố cục của giao diện đang dùng cho hệ máy này; null = giao diện không đụng tới hệ này. */
    fun padView(layout: PadLayout, landscape: Boolean): PadView? = skin?.skin?.view(layout.skinKey, landscape)

    /** Khác null = đang mở bảng tùy chọn giả lập. */
    var options by mutableStateOf<List<CoreOption>?>(null)

    /** V188: mã lõi đang chạy — để bảng tùy chọn biết có chia nhóm NDS hay không. */
    var coreId by mutableStateOf("")

    /** Cụm trái đang là cần analog (null = theo mặc định của bố cục). */
    var stickMode by mutableStateOf<Boolean?>(null)

    /** Tên kiểu hiển thị đang dùng (vd. "LCD cổ điển"); null = lõi này không có nhiều kiểu → không hiện nút. */
    var styleLabel by mutableStateOf<String?>(null)

    /** A31: thanh tên game + chip gợi ý tự ẩn khi đang chơi; chạm mép hoặc mở menu thì hiện lại. */
    val chrome = AutoHide()

    /** Nút hiện lại phím ở màn ngang khi phím đang ẩn: tự mờ để hình phủ kín không bị che; chạm màn ([touched]) là hiện lại. */
    val padButton = AutoHide()

    /** Activity báo người chơi vừa chạm màn (lớp phủ không tự bắt, kẻo nuốt cú chạm màn cảm ứng của game). */
    fun touched() { if (!padVisible) padButton.reveal() }

    /**
     * V162: ẩn/hiện phím ảo. Người chơi tự ẩn thì nhớ trong Prefs; cắm tay cầm tự ẩn, rút tự hiện
     * nhưng không tự hiện lại nếu người chơi đã tự ẩn.
     */
    val pad = ru.playsoftware.j2meloader.AowPadVisibility()
    /** Trạng thái hiện phím ảo để Compose vẽ lại (nguồn thật là [pad]). */
    var padVisible by mutableStateOf(true)
        private set

    /** Nạp lựa chọn đã lưu trong Prefs lúc mở game. */
    fun setPadManualHidden(hidden: Boolean) {
        pad.setManualHidden(hidden)
        padVisible = pad.isVisible
    }

    /** Bấm nút ẩn/hiện; trả về lựa chọn tự ẩn mới để activity ghi vào Prefs. */
    fun togglePad(): Boolean {
        pad.toggle()
        padVisible = pad.isVisible
        return pad.isManualHidden
    }

    /** Cắm/rút tay cầm thật (hoặc đồng bộ lúc mở game). */
    fun setPadConnected(connected: Boolean) {
        pad.setPadConnected(connected)
        padVisible = pad.isVisible
    }
}

/** testTag của thanh tên game trong game (test giao diện). */
const val HEADER_TAG = "in-game-header"
/** Dải mép (dp) chạm vào thì hiện lại thanh đang ẩn. */
private val HEADER_REVEAL_EDGE = 40.dp
/** A30: NDS dọc — thanh tên/menu gọn sát đáy, cao (dp) kể cả đệm; bàn phím ảo chừa chỗ này để thanh không đè phím. */
const val NDS_BOTTOM_BAR_DP = 52

/** Vùng an toàn phía trên: thanh trạng thái ∪ camera/cutout (cả khi thanh trạng thái bị ẩn), và 2 bên cạnh cutout khi máy ngang. */
private val SafeTop: WindowInsets
    @Composable get() = WindowInsets.statusBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

@Composable
fun InGameOverlay(
    state: InGameState,
    system: String,
    title: String,
    layout: PadLayout,
    showPad: Boolean,
    send: (action: Int, key: Int) -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
    onLoad: () -> Unit,
    onTurbo: () -> Unit,
    onOpacity: () -> Unit,
    onEditDone: () -> Unit,
    onOptions: () -> Unit = {},
    onOptionChange: (CoreOption, String) -> Unit = { _, _ -> },
    onOptionsReset: () -> Unit = {},
    /** Chụp màn hình + tự lưu game + mở Group Facebook để hỏi. */
    onAsk: () -> Unit = {},
    /** Cần analog / nút C: (STICK_LEFT | STICK_RIGHT, x, y) với x,y ∈ [-1,1], y dương = xuống. */
    onMotion: (Int, Float, Float) -> Unit = { _, _, _ -> },
    /** Nút riêng của từng giả lập (vd. "Mã cheat" của 3DS), đặt trước "Chơi tiếp". */
    extraActions: List<SheetAction> = emptyList(),
    /** A31: tự ẩn thanh tên game + chip gợi ý khi đang chơi (mọi giả lập); chạm mép hoặc mở menu thì hiện lại. */
    autoHideHeader: Boolean = true,
    /** V162: báo lựa chọn tự ẩn phím ảo để activity ghi vào Prefs. */
    onPadHiddenChange: (Boolean) -> Unit = {},
    /** V188: mục "Màn hình" của lõi NDS trong config — bố cục/tỉ lệ chọn bằng chip, danh sách lấy từ đây. */
    screen: vn.aow.monika.config.CoreScreen? = null,
    /** Ngang và đang ẩn phím: nút hiện phím tự mờ sau [AutoHide.HIDE_MS]. Chỉ bật khi activity gọi [InGameState.touched]. */
    padButtonFades: Boolean = false,
    /** Activity có áp khung game và nền theo giao diện ([SkinFrame]) không. */
    screenEditable: Boolean = false,
) {
    // Nút Back của máy: mở menu (thay vì thoát ngay, dễ bấm nhầm khi đang chơi); đang chỉnh phím thì trình chỉnh tự xử lý.
    androidx.activity.compose.BackHandler(enabled = !state.menuOpen && state.options == null && !state.editing) {
        state.menuOpen = true
    }
    // A30: NDS dọc xếp kiểu DraStic — màn hình game trên cùng, bàn phím ảo dưới, thanh tên/menu gọn sát đáy.
    val headerAtBottom = layout == PadLayout.NDS &&
        LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT
    // A31: thanh + chip gợi ý hiện lúc đang tải / mở menu / chỉnh phím / bảng tùy chọn; đang chơi thì ẩn sau AutoHide.HIDE_MS.
    // Chạm vùng mép (state.chrome.seq đổi) hiện lại và đếm lại.
    val pinned = state.menuOpen || state.editing || state.options != null || !showPad
    AutoHideEffect(state.chrome, autoHideHeader, pinned)
    // Hiện thật sự tính thẳng lúc vẽ, không phụ thuộc hiệu ứng nền.
    val headerVisible = state.chrome.visible(autoHideHeader, pinned)
    val headerAlpha = autoHideAlpha(headerVisible)
    val edgeAlign = if (headerAtBottom) Alignment.BottomCenter else Alignment.TopCenter
    // V162: phím ảo còn hiện không (sẵn sàng + người chơi không tự ẩn + không có tay cầm cắm).
    val padShown = showPad && state.padVisible
    // Ngang có tay cầm hai bên: thanh tên và nút ẩn phím nằm trong phần game, không đè lên tay cầm.
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val grip = if (landscape && padShown) with(LocalDensity.current) { state.gripWidth.toDp() } else 0.dp
    Box(Modifier.fillMaxSize()) {
        // Né camera / "con nhộng" (display cutout) + thanh trạng thái — lúc chơi game thanh trạng thái bị ẩn nên phải dùng cutout.
        // Đang chỉnh giao diện thì nhường chỗ cho bảng chỉnh.
        if (headerAlpha > 0f && !state.editing) {
            GameHeader(
                system, title, state.menuOpen, onBack, { state.menuOpen = !state.menuOpen }, compact = headerAtBottom,
                // Dọc: chừa góc phải cho nút ẩn/hiện phím.
                modifier = Modifier.align(edgeAlign).padding(start = grip, end = if (landscape) grip else PAD_TOGGLE_TOUCH - 4.dp).testTag(HEADER_TAG).graphicsLayer { alpha = headerAlpha },
            )
        }
        // Thanh đang ẩn: dải mỏng sát mép bắt cú chạm để hiện lại (NDS dọc: mép dưới, ngoài vùng phím; còn lại: mép trên).
        if (autoHideHeader && !headerVisible) {
            RevealEdge(state.chrome, Modifier.align(edgeAlign).fillMaxWidth().height(HEADER_REVEAL_EDGE))
        }

        state.toast?.let {
            Text(
                it, style = Monika.type.bodyStrong, color = Color.White,
                modifier = Modifier.align(Alignment.Center).clip(Radius.pill).background(Color(0xCC181719)).padding(horizontal = 18.dp, vertical = 10.dp),
            )
        }

        if (padShown) SkinnedPad(layout, state, landscape, send, onMotion, chipVisible = headerVisible, onFast = onTurbo) {
            if (grip > 0.dp) GripPad(layout, state, send, onMotion, grip, chipVisible = headerVisible, onFast = onTurbo)
            else VirtualPad(layout, state, send, onMotion, Modifier.align(Alignment.BottomCenter),
                chipVisible = headerVisible, bottomReserve = if (headerAtBottom) NDS_BOTTOM_BAR_DP.dp else 0.dp, onFast = onTurbo)
        }

        // V162/V184: nút nhỏ ẩn/hiện phím ảo, nằm ngoài hình game (khung game: [GameFrame]). Riêng màn ngang đang
        // ẩn phím: hình phủ kín màn nên nút tự mờ hẳn, chạm màn là hiện lại.
        // Dọc: góc phải của dải thanh tên (NDS: thanh sát đáy). Ngang: góc trái dưới, cạnh SELECT; hai góc trên là nút vai.
        val fades = padButtonFades && landscape && !state.padVisible
        AutoHideEffect(state.padButton, fades, pinned)
        // Thanh tên đang hiện (vd. mở bằng TalkBack) thì nút cũng hiện.
        val buttonAlpha = autoHideAlpha(state.padButton.visible(fades, pinned) || headerVisible)
        if (showPad && buttonAlpha > 0f && !state.editing) {
            val corner = when {
                headerAtBottom -> Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end = 8.dp, bottom = 2.dp)
                !landscape -> Modifier.align(Alignment.TopEnd).windowInsetsPadding(SafeTop).padding(top = 10.dp, end = 8.dp)
                grip > 0.dp -> Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(bottom = 12.dp)
                // Viền đen quanh hình có thể rất mỏng: nút sát đáy, dịch vào để không bị góc bo của máy cắt.
                else -> Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(start = 16.dp)
            }
            PadToggle(
                hidden = !state.padVisible, atBottom = landscape && grip == 0.dp,
                onClick = { onPadHiddenChange(state.togglePad()) }, modifier = corner.graphicsLayer { alpha = buttonAlpha },
            )
        }

        // Chỉnh giao diện: kéo, đổi cỡ, đổi ảnh/màu từng nút, màn hình game và nền.
        if (state.editing) PadEditor(state, layout, screenEditable) { state.editing = false; onEditDone() }

        // Menu trong game: CÙNG menu popup dưới đáy như Aow Monika (thẻ than bo tròn trượt lên).
        MonikaMenuSheet(
            state.menuOpen, { state.menuOpen = false },
            title = title, subtitle = system,
            // Màn ngang thấp: bảy cột để mọi nút, kể cả "Thoát game", nằm gọn không phải cuộn.
            columns = if (landscape) 7 else 4,
            header = {
                // Chọn ô lưu: chấm = ô đã có dữ liệu.
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Ô lưu", style = Monika.type.bodyStrong, color = SheetColors.textSecondary, modifier = Modifier.padding(start = 4.dp, end = 4.dp))
                    (1..3).forEach { s -> SheetChip(if (s in state.filledSlots) "$s •" else "$s", state.slot == s, Modifier.weight(1f)) { state.slot = s } }
                    // Bản tự lưu (tạo khi bấm "Hỏi nhóm").
                    if (0 in state.filledSlots) SheetChip("Tự lưu", state.slot == 0) { state.slot = 0 }
                }
            },
            actions = listOf(
                SheetAction(if (state.slot == 0) "Lưu bản tự lưu" else "Lưu ô ${state.slot}", R.drawable.ic_fluent_save_24_regular, highlight = true, onClick = onSave),
                SheetAction(if (state.slot == 0) "Tải bản tự lưu" else "Tải ô ${state.slot}", R.drawable.ic_fluent_folder_open_24_regular, enabled = state.slot in state.filledSlots || state.filledSlots.isEmpty(), onClick = onLoad),
                SheetAction("Tốc độ ${state.speed}x", R.drawable.ic_fluent_top_speed_24_regular, highlight = state.turbo, keepOpen = true, onClick = onTurbo),
                SheetAction("Độ mờ phím ${(state.opacity * 100).toInt()}%", R.drawable.ic_fluent_eye_24_regular, keepOpen = true, onClick = onOpacity),
                SheetAction("Giao diện phím", R.drawable.ic_fluent_xbox_controller_24_regular) {
                    state.editing = true
                    // Đang ẩn phím (tự ẩn hoặc tay cầm) mà mở chỉnh phím: hiện lại để thấy mà kéo.
                    if (!state.padVisible) onPadHiddenChange(state.togglePad())
                },
                SheetAction("Tùy chọn giả lập", R.drawable.ic_fluent_settings_24_regular, onClick = onOptions),
                SheetAction("Hỏi nhóm FB", R.drawable.ic_fluent_people_community_24_regular, onClick = onAsk),
            ) + extraActions + listOf(
                SheetAction("Chơi tiếp", R.drawable.ic_fluent_play_24_regular) {},
                vn.aow.monika.ui.gameReportAction { state.menuOpen = false },
                SheetAction("Thoát game", R.drawable.ic_fluent_door_arrow_left_24_regular, onClick = onBack),
            ),
        )

        // Tùy chọn lõi: bấm 1 dòng = chuyển sang giá trị kế tiếp, áp ngay vào game.
        val opts = state.options
        // V188: lõi NDS xếp 3 nhóm cố định (Màn hình · Bố cục · Hiệu năng) cho dễ tìm.
        val ndsSections = opts?.takeIf { NdsSettings.isNds(state.coreId, it) }?.let { NdsSettings.sections(it) }
        MonikaMenuSheet(
            opts != null, { state.options = null },
            title = "Tùy chọn giả lập",
            subtitle = if (opts.isNullOrEmpty()) "Lõi này không có tùy chọn chỉnh được." else "Vài tùy chọn chỉ có tác dụng sau khi mở lại game.",
            header = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (ndsSections != null) {
                        ndsSections.forEach { (group, groupOptions) ->
                            Text(
                                group?.title ?: "Khác", style = Monika.type.bodyStrong, color = SheetColors.textSecondary,
                                modifier = Modifier.padding(start = 2.dp, top = 8.dp),
                            )
                            groupOptions.forEach { o -> OptionRow(o, screen, onOptionChange) }
                        }
                    } else {
                        opts.orEmpty().forEach { o -> OptionRow(o, null, onOptionChange) }
                    }
                }
            },
            actions = listOf(
                SheetAction("Về mặc định", R.drawable.ic_fluent_arrow_counterclockwise_24_regular, onClick = onOptionsReset),
                SheetAction("Xong", R.drawable.ic_fluent_checkmark_circle_24_filled, highlight = true) {},
            ),
        )
    }
}

/**
 * V188: 1 tùy chọn trong bảng. Bố cục / tỉ lệ của NDS hiện bằng chip (danh sách lấy từ config, nên đúng 3 bố cục);
 * các tùy chọn khác giữ kiểu cũ: bấm 1 dòng = sang giá trị kế tiếp.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionRow(option: CoreOption, screen: vn.aow.monika.config.CoreScreen?, onOptionChange: (CoreOption, String) -> Unit) {
    val choices = when (option.key) {
        screen?.layoutKey -> screen.layouts
        screen?.ratioKey -> screen.ratios
        else -> null
    }
    if (choices.isNullOrEmpty()) {
        SheetRow(
            option.label,
            trailing = {
                Text(
                    option.display(), style = Monika.type.bodyStrong, color = Monika.colors.onGradient, maxLines = 1,
                    modifier = Modifier.padding(start = 10.dp).clip(Radius.pill).background(primaryGradient()).padding(horizontal = 12.dp, vertical = 6.dp),
                )
            },
            onClick = { onOptionChange(option, option.next()) },
        )
        return
    }
    Column(
        Modifier.fillMaxWidth().clip(Radius.medium).background(SheetColors.row).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(option.label, style = Monika.type.bodyStrong, color = SheetColors.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            choices.forEach { choice ->
                SheetChip(choice.label, on = NdsSettings.sameChoice(choice.value, option.value)) {
                    onOptionChange(option, choice.value)
                }
            }
        }
    }
}

/**
 * Lớp phím ảo có áp giao diện người chơi: gói đặt chỗ riêng cho hệ này thì vẽ tự do ([FreePad]); không thì vẽ bố cục mặc định
 * [fallback] với ảnh/màu của gói, đồng thời ghi lại vị trí từng nút để trình chỉnh bắt đầu từ đó.
 */
@Composable
internal fun SkinnedPad(layout: PadLayout, state: InGameState, landscape: Boolean, send: (Int, Int) -> Unit, motion: (Int, Float, Float) -> Unit,
    chipVisible: Boolean = true, onFast: (() -> Unit)? = null, fallback: @Composable () -> Unit) {
    val skin = state.skin
    val art = remember(skin?.skin?.images, skin?.skin?.colors, skin?.skin?.plain, skin?.bitmaps, layout) { skin?.art(layout) }
    val view = state.padView(layout, landscape)
    val track = remember(state, landscape) { { id: String, r: androidx.compose.ui.geometry.Rect -> state.placed.getValue(landscape)[id] = r } }
    androidx.compose.runtime.CompositionLocalProvider(LocalPadArt provides art, LocalPadTracker provides track) {
        if (view != null && view.places.any { it.key != vn.aow.monika.skin.PadIds.SCREEN }) FreePad(layout, view, state, send, motion, chipVisible, onFast)
        else fallback()
    }
}

/** Cụm phím dời chỗ và đổi cỡ theo chỉnh sửa của bản app cũ (0.8.29 trở về trước); nay chỉnh từng nút bằng [PadEditor]. */
@Composable
internal fun Movable(offset: Offset, scale: Float, content: @Composable () -> Unit) {
    Box(
        Modifier.offset { IntOffset(offset.x.roundToInt(), offset.y.roundToInt()) }
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) { content() }
}

/**
 * Thanh tên game kính mờ: quay lại · hệ máy + tên game · menu. [compact] = hàng gọn sát đáy, dưới bàn phím ảo
 * (NDS dọc, A30): thấp hơn, né thanh điều hướng thay vì camera/thanh trạng thái.
 */
@Composable
private fun GameHeader(
    system: String, title: String, menuOpen: Boolean, onBack: () -> Unit, onMenu: () -> Unit,
    compact: Boolean, modifier: Modifier = Modifier,
) {
    val insets = if (compact) Modifier.navigationBarsPadding() else Modifier.windowInsetsPadding(SafeTop)
    val circle = if (compact) 40.dp else 52.dp
    Row(
        modifier.fillMaxWidth().then(insets).padding(horizontal = 16.dp, vertical = if (compact) 4.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GlassCircle(R.drawable.ic_fluent_arrow_left_24_regular, "Thoát", onBack, size = circle)
        Spacer(Modifier.width(10.dp))
        Row(
            Modifier.weight(1f).height(if (compact) 40.dp else 52.dp).clip(Radius.pill).background(Color(0xB8181719)).border(1.dp, Color(0x24FFFFFF), Radius.pill).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_fluent_xbox_controller_24_regular), null, Modifier.size(if (compact) 18.dp else 22.dp), tint = Color.White)
            if (compact) {
                // Một dòng: hệ máy · tên game (thanh gọn, cao ≤ 40 dp).
                Text("$system · $title", Modifier.padding(start = 10.dp), style = Monika.type.caption, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else {
                Column(Modifier.padding(start = 10.dp)) {
                    Text(system, style = Monika.type.bodyStrong, color = Color.White, maxLines = 1)
                    Text(title, style = Monika.type.caption, color = Color(0xFFC8C5CB), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        GlassCircle(R.drawable.ic_fluent_grid_24_regular, "Menu", onMenu, active = menuOpen, size = circle)
    }
}

@Composable
private fun GlassCircle(@DrawableRes icon: Int, desc: String, onClick: () -> Unit, active: Boolean = false, size: androidx.compose.ui.unit.Dp = 52.dp) {
    Box(
        Modifier.size(size).clip(Radius.pill)
            .background(if (active) primaryGradient() else Brush.linearGradient(listOf(Color(0xB8181719), Color(0xB8181719))))
            .border(1.dp, Color(0x24FFFFFF), Radius.pill)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); val up = awaitRelease(); if (up) onClick() } },
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource(icon), desc, Modifier.size(24.dp), tint = if (active) Monika.colors.onGradient else Color.White) }
}

/** Chờ nhả tay; true nếu nhả (không bị hủy). */
private suspend fun androidx.compose.ui.input.pointer.AwaitPointerEventScope.awaitRelease(): Boolean {
    while (true) {
        val e = awaitPointerEvent()
        if (e.changes.all { !it.pressed }) return true
    }
}

@Composable
internal fun VirtualPad(layout: PadLayout, state: InGameState, send: (Int, Int) -> Unit, motion: (Int, Float, Float) -> Unit, modifier: Modifier,
    /** Bộ nút "Máy cầm tay Monika" (docs/dac-ta/BO-NUT-KIEU-B.md). */
    handheld: Boolean = true,
    /** A31: chip gợi ý ("D-pad → Cần") mờ đi cùng thanh tên game đang tự ẩn. */
    chipVisible: Boolean = true,
    /** A30: chỗ chừa dưới cùng cho thanh tên/menu của NDS dọc. */
    bottomReserve: androidx.compose.ui.unit.Dp = 0.dp,
    /** Nút tua nhanh cạnh Select/Start; null = máy này không có tua. */
    onFast: (() -> Unit)? = null) {
    ControllerOptionsProvider {
    val stored = LocalControllerOptions.current
    BoxWithConstraints(modifier.fillMaxWidth()) {
    val faceWidth = when (layout) { PadLayout.N64 -> 224f; PadLayout.GEN -> 216f; PadLayout.GB, PadLayout.GBA, PadLayout.RPG -> 160f; else -> 180f }
    val fit = ((maxWidth.value - 16f) / (150f + faceWidth)).coerceIn(.7f, 1.4f)
    val options = stored.copy(size = stored.size.coerceAtMost(fit))
    val compact = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    androidx.compose.runtime.CompositionLocalProvider(LocalControllerOptions provides options, LocalControllerTurbo provides state.turbo,
        LocalHandheldPad provides handheld) {
    val useStick = layout.hasStick && (state.stickMode ?: layout.stickDefault)
    // Máy hai màn cầm dọc: hình rất cao nên các khoảng trống xếp sát hơn (tổng chiều cao: [GameFrame.N3DS_PAD_DP], [GameFrame.NDS_PAD_DP]).
    val tight = (layout == PadLayout.N3DS || layout == PadLayout.NDS) && !compact
    // Mặt máy chỉ vẽ khi toàn bộ cụm phím nằm dưới khung game; game còn nằm dưới phím (ngang, RPG, NDS trên máy thấp) thì để trong suốt.
    var padTop by remember { mutableStateOf(0f) }
    val below = handheld && !compact && state.gameBottom > 0 && padTop >= state.gameBottom
    // Gói giao diện có nền riêng thì không vẽ mặt máy kem đè lên nền đó.
    val backdrop = state.padView(layout, compact)?.hasBackdrop == true
    val deck = below && !backdrop
    androidx.compose.runtime.SideEffect { state.deckShown = deck }
    val deckColor = Monika.colors.controlSurface
    val deckLine = primaryGradient()
    androidx.compose.runtime.CompositionLocalProvider(LocalPadOnDeck provides deck) {
    Column(
        Modifier.fillMaxWidth()
            .onGloballyPositioned { padTop = it.positionInRoot().y }
            .drawBehind {
                if (!deck) return@drawBehind
                // Kéo mặt máy lên sát dưới khung game.
                val top = (state.gameBottom - padTop + 8.dp.toPx()).coerceAtMost(0f)
                val corner = CornerRadius(30.dp.toPx())
                drawRoundRect(deckLine, Offset(0f, top - 4.dp.toPx()), Size(size.width, corner.y * 2), corner)
                drawRoundRect(deckColor, Offset(0f, top), Size(size.width, size.height - top + corner.y), corner)
            }
            .testTag(if (deck) PAD_DECK_TAG else PAD_PANEL_TAG)
            .navigationBarsPadding().padding(bottom = bottomReserve).padding(horizontal = 8.dp, vertical = if (compact || tight) 8.dp else 12.dp)
            // Trên mặt máy không che game nên nút luôn đậm; độ mờ áp dụng khi phím đè lên game.
            .alpha(if (state.editing || below) 1f else state.opacity * options.opacity),
    ) {
        ShoulderRow(layout, send, compact || tight)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Movable(state.dpadOffset, state.scale) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (useStick) AnalogStick { x, y -> motion(STICK_LEFT, x, y) } else DPad(send)
                    if (layout.hasStick) {
                        Spacer(Modifier.height(if (tight) 4.dp else 12.dp))
                        // Nằm trên mặt máy (không che game) thì luôn hiện: PSP, PS1 mở ra là cần, ẩn nút này thì không biết đổi sang D-pad ở đâu.
                        val chipAlpha = autoHideAlpha(chipVisible || below)
                        SwapPill(if (useStick) "Cần → D-pad" else "D-pad → Cần", chipAlpha) {
                            state.stickMode = !useStick
                            // Đổi chế độ khi đang nghiêng cần → nhả cần để game không bị kẹt hướng.
                            motion(STICK_LEFT, 0f, 0f)
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            Movable(state.faceOffset, state.scale) { FaceButtons(layout, send, motion) }
        }
        Spacer(Modifier.height(if (compact || tight) 4.dp else 12.dp))
        SystemRow(send, state.turbo, handheld, onFast, leftReserve = if (compact && onFast != null) PAD_TOGGLE_TOUCH + 12.dp else 0.dp)
    }
    }
    }
    }
    }
}

/**
 * Hàng SELECT · START (canh giữa) và nút tua ở mép phải. Máy hẹp hoặc phím cỡ lớn thì cụm SELECT/START
 * dịch sang trái (rồi mới thu hẹp) để vùng chạm không đè lên nút tua.
 */
@Composable
private fun SystemRow(send: (Int, Int) -> Unit, turbo: Boolean, handheld: Boolean, onFast: (() -> Unit)?,
    /** Chỗ chừa ở mép trái cho nút ẩn/hiện phím (màn ngang). */
    leftReserve: Dp = 0.dp) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val grow = LocalControllerOptions.current.size.coerceAtLeast(1f)
        val gap = 8.dp
        val fastWidth = if (onFast == null) 0.dp else (if (handheld) 60.dp else 96.dp) * grow
        val room = maxWidth - fastWidth - (if (onFast == null) 0.dp else 4.dp)
        val pill = ((if (handheld) 100.dp else 96.dp) * grow).coerceAtMost((room - leftReserve - gap) / 2)
        val pair = pill * 2 + gap
        val start = ((maxWidth - pair) / 2).coerceAtMost(room - pair).coerceAtLeast(leftReserve)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.width(start))
            PillKey("SELECT", KeyEvent.KEYCODE_BUTTON_SELECT, send, modifier = Modifier.width(pill))
            Spacer(Modifier.width(gap))
            PillKey("START", KeyEvent.KEYCODE_BUTTON_START, send, modifier = Modifier.width(pill))
            if (onFast != null) {
                val fast by rememberUpdatedState(onFast)
                Spacer(Modifier.weight(1f))
                MonikaPill("Tua nhanh", { down -> if (down) fast() }, Modifier.width(fastWidth),
                    selected = turbo, shape = PadPill.MINI, icon = R.drawable.ic_fluent_top_speed_24_regular)
            }
        }
    }
}

/** testTag của cụm phím khi có / không vẽ mặt máy. */
const val PAD_DECK_TAG = "pad-deck"
const val PAD_PANEL_TAG = "pad-panel"

/** Hàng nút vai phía trên, theo từng hệ: nút vai ngoài sát mép, hai nút mỗi bên nằm cạnh nhau. */
@Composable
private fun ShoulderRow(layout: PadLayout, send: (Int, Int) -> Unit, compact: Boolean) {
    val bottom = if (compact) 4.dp else 12.dp
    when (layout) {
        PadLayout.GB, PadLayout.RPG -> return
        PadLayout.GEN -> Row(Modifier.fillMaxWidth().padding(bottom = bottom), horizontalArrangement = Arrangement.SpaceEvenly) {
            // Tay 6 nút: X = L, Y = nút trên, Z = R (theo cách lõi genesis_plus_gx ánh xạ).
            PillKey("X", KeyEvent.KEYCODE_BUTTON_L1, send, PadPill.SHOULDER_M)
            PillKey("Y", KeyEvent.KEYCODE_BUTTON_Y, send, PadPill.SHOULDER_M)
            PillKey("Z", KeyEvent.KEYCODE_BUTTON_R1, send, PadPill.SHOULDER_M)
        }
        else -> {
            val twoLeft = when (layout) { PadLayout.PS -> "L2" to "L"; PadLayout.N64 -> "Z" to "L"; PadLayout.DC -> "LT" to null; PadLayout.N3DS -> "ZL" to "L"; else -> null to "L" }
            val twoRight = when (layout) { PadLayout.PS -> "R2" to "R"; PadLayout.DC -> "RT" to null; PadLayout.N3DS -> "ZR" to "R"; else -> null to "R" }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = bottom)) {
                // Máy hẹp: bốn nút chia đều bề ngang, không nút nào bị đẩy ra ngoài.
                val each = ((maxWidth - 8.dp) / 4).coerceAtMost(88.dp * LocalControllerOptions.current.size.coerceAtLeast(1f))
                Row(Modifier.fillMaxWidth()) {
                    twoLeft.first?.let { PillKey(it, KeyEvent.KEYCODE_BUTTON_L2, send, PadPill.SHOULDER_L, Modifier.width(each)) }
                    twoLeft.second?.let {
                        val alone = twoLeft.first == null
                        PillKey(it, KeyEvent.KEYCODE_BUTTON_L1, send,
                            if (alone) PadPill.SHOULDER_L_WIDE else PadPill.SHOULDER_M, if (alone) Modifier else Modifier.width(each))
                    }
                    Spacer(Modifier.weight(1f))
                    twoRight.second?.let {
                        val alone = twoRight.first == null
                        PillKey(it, KeyEvent.KEYCODE_BUTTON_R1, send,
                            if (alone) PadPill.SHOULDER_R_WIDE else PadPill.SHOULDER_M, if (alone) Modifier else Modifier.width(each))
                    }
                    twoRight.first?.let { PillKey(it, KeyEvent.KEYCODE_BUTTON_R2, send, PadPill.SHOULDER_R, Modifier.width(each)) }
                }
            }
        }
    }
}

@Composable
internal fun SwapPill(text: String, alpha: Float, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.trackPad(vn.aow.monika.skin.PadIds.SWAP).alpha(alpha).clip(Radius.pill).background(Color(0x99181719)).border(1.dp, Color(0x33FFFFFF), Radius.pill)
            .pointerInput(alpha > 0f) { if (alpha > 0f) awaitEachGesture { awaitFirstDown(); if (awaitRelease()) onClick() } }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Cần analog kính mờ: kéo núm trong vòng tròn, nhả tay về giữa. Gửi (x, y) ∈ [-1,1]; y dương = xuống. */
@Composable
private fun AnalogStick(onMove: (Float, Float) -> Unit) = MonikaStick(onMove)

@Composable
private fun DPad(send: (Int, Int) -> Unit) = MonikaDPad(send)

@Composable
internal fun FaceButtons(layout: PadLayout, send: (Int, Int) -> Unit, motion: (Int, Float, Float) -> Unit,
    /** Tay cầm ngang: nút 52 dp xếp gọn cho vừa bề ngang 150 dp. */
    compact: Boolean = false) {
    // V159: mã phím lấy từ bảng chung PadFaceKeys, không hard-code tại đây.
    fun key(label: String) = PadFaceKeys.key(layout, label)
    val face = if (compact) 52.dp else 64.dp
    when (layout) {
        // Tay cầm ngang: cụm hẹp hơn để nút A không sát mép máy.
        PadLayout.GB, PadLayout.GBA, PadLayout.RPG -> Box(Modifier.size(width = if (compact) 120.dp else 160.dp, height = if (compact) 112.dp else 130.dp)) {
            RoundKey("B", key("B"), send, Modifier.align(Alignment.BottomStart), face)
            RoundKey("A", key("A"), send, Modifier.align(Alignment.TopEnd), face)
        }
        PadLayout.NDS, PadLayout.SNES, PadLayout.N3DS -> Diamond(send, listOf("X" to key("X"), "Y" to key("Y"), "A" to key("A"), "B" to key("B")), compact)
        PadLayout.PS, PadLayout.PSP -> Diamond(send, listOf("△" to key("△"), "□" to key("□"), "○" to key("○"), "×" to key("×")), compact)
        PadLayout.DC -> Diamond(send, listOf("Y" to key("Y"), "X" to key("X"), "B" to key("B"), "A" to key("A")), compact)
        PadLayout.GEN -> Row(Modifier.padding(top = if (compact) 4.dp else 20.dp), horizontalArrangement = Arrangement.spacedBy(0.dp), verticalAlignment = Alignment.Bottom) {
            val step = if (compact) 12.dp else 18.dp
            val small = if (compact) 48.dp else 64.dp
            RoundKey("A", key("A"), send, face = small)
            RoundKey("B", key("B"), send, Modifier.padding(bottom = step), small)
            RoundKey("C", key("C"), send, Modifier.padding(bottom = step * 2), small)
        }
        PadLayout.N64 -> if (compact) Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CKeys(motion)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                RoundKey("B", key("B"), send, face = 52.dp)
                RoundKey("A", key("A"), send, face = 52.dp)
            }
        } else Box(Modifier.size(width = 224.dp, height = 190.dp)) {
            Box(Modifier.align(Alignment.TopEnd)) { CKeys(motion) }
            // C giữ cụm hình thoi bên phải; A/B bên trái, không chồng vùng chạm.
            RoundKey("B", key("B"), send, Modifier.align(Alignment.TopStart))
            RoundKey("A", key("A"), send, Modifier.align(Alignment.BottomStart))
        }
    }
}

/** 4 nút C của N64 (nút vàng xếp hình thoi): nhấn = đẩy cần phải về hướng đó. */
@Composable
private fun CKeys(motion: (Int, Float, Float) -> Unit) {
    val turbo = LocalControllerTurbo.current
    @Composable fun key(label: String, arrow: String, x: Float, y: Float, modifier: Modifier) {
        MonikaKey(label, { down -> motion(STICK_RIGHT, if (down) x else 0f, if (down) y else 0f) }, modifier,
            visualState = if (turbo) ControlVisualState.TURBO else ControlVisualState.RELEASED,
            text = arrow, face = 44.dp, yellow = true)
    }
    // Ô 144 dp, mỗi nút chạm 48 dp: bốn vùng chạm sát nhau nhưng không chồng.
    Box(Modifier.size(144.dp)) {
        key("C ▲", "▲", 0f, -1f, Modifier.align(Alignment.TopCenter))
        key("C ◀", "◀", -1f, 0f, Modifier.align(Alignment.CenterStart))
        key("C ▶", "▶", 1f, 0f, Modifier.align(Alignment.CenterEnd))
        key("C ▼", "▼", 0f, 1f, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Diamond(send: (Int, Int) -> Unit, keys: List<Pair<String, Int>>, compact: Boolean = false) {
    val face = if (compact) 52.dp else 64.dp
    val s = if (compact) 52.dp else 60.dp * LocalControllerOptions.current.size.coerceAtLeast(1f)
    Box(Modifier.size(s * 3)) {
        val (top, left, right, bottom) = keys
        RoundKey(top.first, top.second, send, Modifier.align(Alignment.TopCenter), face)
        RoundKey(left.first, left.second, send, Modifier.align(Alignment.CenterStart), face)
        RoundKey(right.first, right.second, send, Modifier.align(Alignment.CenterEnd), face)
        RoundKey(bottom.first, bottom.second, send, Modifier.align(Alignment.BottomCenter), face)
    }
}

@Composable
private fun RoundKey(label: String, key: Int, send: (Int, Int) -> Unit, modifier: Modifier = Modifier, face: Dp = 64.dp) {
    MonikaKey(label, { down -> send(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, key) },
        modifier, primary = label == "A" || label == "C" || label == "×",
        visualState = if (LocalControllerTurbo.current) ControlVisualState.TURBO else ControlVisualState.RELEASED, face = face)
}

@Composable
internal fun PillKey(label: String, key: Int, send: (Int, Int) -> Unit, shape: PadPill = PadPill.PILL, modifier: Modifier = Modifier) {
    MonikaPill(label, { down -> send(if (down) KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP, key) }, modifier, shape = shape,
        visualState = if (LocalControllerTurbo.current) ControlVisualState.TURBO else ControlVisualState.RELEASED)
}

/**
 * V162/V184: nút tròn nhỏ ẩn/hiện phím ảo. Luôn đục (sếp 0.8.9: nút cũ quá to, lại mờ dần); chỉ tự mờ khi màn ngang phủ kín;
 * đang ẩn phím thì nền gradient cam để người chơi tìm lại được.
 */
@Composable
private fun PadToggle(hidden: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, atBottom: Boolean = false) {
    val click by rememberUpdatedState(onClick)
    // Vùng chạm 48 dp; mặt nút thấp hơn nhiều để nằm lọt dải trống ngoài hình game.
    Box(
        modifier.size(PAD_TOGGLE_TOUCH)
            .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); if (awaitRelease()) click() } }
            .testTag(PAD_TOGGLE_TAG),
        contentAlignment = if (atBottom) Alignment.BottomCenter else Alignment.Center,
    ) {
        Box(
            Modifier.padding(bottom = if (atBottom) 2.dp else 0.dp).size(PAD_TOGGLE_WIDTH, PAD_TOGGLE_HEIGHT).clip(Radius.pill)
                .background(if (hidden) primaryGradient() else Brush.linearGradient(listOf(PAD_TOGGLE_BG, PAD_TOGGLE_BG)))
                .border(1.dp, Color(0x33FFFFFF), Radius.pill)
                .testTag(PAD_TOGGLE_FACE_TAG),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painterResource(R.drawable.ic_fluent_keyboard_24_regular),
                if (hidden) "Hiện phím ảo" else "Ẩn phím ảo",
                Modifier.size(18.dp), tint = if (hidden) Monika.colors.onGradient else Color.White,
            )
        }
    }
}

/** Vùng chạm và mặt nút ẩn/hiện phím ảo. Mặt cao 28 dp: vừa dải đen dưới hai màn NDS đặt cạnh nhau trên máy 20:9. */
internal val PAD_TOGGLE_TOUCH = 48.dp
private val PAD_TOGGLE_WIDTH = 40.dp
private val PAD_TOGGLE_HEIGHT = 28.dp
/** Nền nút khi phím đang hiện: than kính đục vừa, không dùng alpha để nút không bị "mờ dần". */
private val PAD_TOGGLE_BG = Color(0xCC181719)

/** testTag của nút ẩn/hiện phím ảo (V162, test giao diện). */
const val PAD_TOGGLE_TAG = "pad-toggle"
/** testTag của mặt nút (phần nhìn thấy), nhỏ hơn vùng chạm. */
const val PAD_TOGGLE_FACE_TAG = "pad-toggle-face"

/**
 * Nút mở menu dùng chung cho mọi giả lập không có thanh tiêu đề (Kirikiri, RPG Maker, Ren'Py, game web):
 * tròn kính mờ 44dp ở góc phải trên, né camera / tai thỏ. A31: tự ẩn sau [AutoHide.HIDE_MS] khi đang chơi để không che game;
 * chạm góc phải trên hiện lại, mở menu (đang [active]) thì luôn hiện.
 */
@Composable
fun GameMenuButton(active: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val auto = rememberAutoHide(enabled = true, pinned = active)
    val visible = auto.visible(true, active)
    val a = autoHideAlpha(visible)
    if (a > 0f) {
        Box(
            modifier.testTag(MENU_BUTTON_TAG).windowInsetsPadding(SafeTop).padding(10.dp).size(44.dp).alpha(a * if (active) 1f else 0.7f).clip(Radius.pill)
                .background(if (active) primaryGradient() else Brush.linearGradient(listOf(Color(0xB8181719), Color(0xB8181719))))
                .border(1.dp, Color(0x24FFFFFF), Radius.pill)
                .pointerInput(Unit) { awaitEachGesture { awaitFirstDown(); if (awaitRelease()) onClick() } },
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(R.drawable.ic_fluent_grid_24_regular), "Menu", Modifier.size(22.dp), tint = if (active) Monika.colors.onGradient else Color.White) }
    } else {
        // Đang ẩn: vùng chạm vô hình ở đúng góc nút để hiện lại.
        RevealEdge(auto, modifier.windowInsetsPadding(SafeTop).size(MENU_REVEAL_DP))
    }
}

/** testTag của nút menu tự ẩn (test giao diện). */
const val MENU_BUTTON_TAG = "game-menu-button"
/** Vùng chạm (dp) ở góc phải trên để hiện lại nút menu đang ẩn. */
private val MENU_REVEAL_DP = 64.dp
