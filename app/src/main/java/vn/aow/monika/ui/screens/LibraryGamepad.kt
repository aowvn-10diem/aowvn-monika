package vn.aow.monika.ui.screens

import androidx.compose.ui.unit.dp
import vn.aow.monika.ui.theme.LocalNavRailWidth
import vn.aow.monika.ui.theme.GamepadHintHeight
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.Spacer
import android.view.KeyEvent
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import vn.aow.monika.ui.theme.GamepadHintBar
import vn.aow.monika.ui.theme.FocusMemory
import vn.aow.monika.ui.theme.LocalGamepadMode
import vn.aow.monika.ui.theme.SheetsOpen
import vn.aow.monika.ui.theme.dockContentClearance

/**
 * Nút tay cầm ở Thư viện: LB/RB đổi mục Chơi/Đọc/Tệp, Y mở "+ Thêm", X mở Tác vụ.
 * A và B do Android tự quy về "chọn" và "quay lại" nên không bắt ở đây.
 */
internal fun Modifier.libraryGamepadKeys(
    section: LibrarySection,
    onSection: (LibrarySection) -> Unit,
    onAdd: () -> Unit,
    onTasks: (() -> Unit)?,
): Modifier = onPreviewKeyEvent { event ->
    val all = LibrarySection.values()
    val action: (() -> Unit)? = when (event.nativeKeyEvent.keyCode) {
        KeyEvent.KEYCODE_BUTTON_L1 -> { { onSection(all[(section.ordinal + all.size - 1) % all.size]) } }
        KeyEvent.KEYCODE_BUTTON_R1 -> { { onSection(all[(section.ordinal + 1) % all.size]) } }
        KeyEvent.KEYCODE_BUTTON_Y -> onAdd
        KeyEvent.KEYCODE_BUTTON_X -> onTasks
        else -> null
    }
    // Nuốt cả lúc nhả nút để Android không quy tiếp Y/X thành phím khác. Giữ nút lâu chỉ tính một lần.
    if (action != null && event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) action()
    action != null
}

/** Nút ☰ (START) khi khung chọn đang ở ô game: mở menu của game, vì nút "…" nằm lọt trong ô nên D-pad không tới. */
internal fun Modifier.openMenuKey(onMenu: () -> Unit): Modifier = onKeyEvent { event ->
    val code = event.nativeKeyEvent.keyCode
    if (code != KeyEvent.KEYCODE_BUTTON_START && code != KeyEvent.KEYCODE_MENU) return@onKeyEvent false
    if (event.type == KeyEventType.KeyUp) onMenu()
    true
}

/** Màn ngang: thanh gợi ý có một dải riêng dưới danh sách, nếu không nó đè lên nút "Chơi" của hàng game. */
@Composable
internal fun LibraryHintStrip() {
    if (LocalGamepadMode.current && LocalNavRailWidth.current > 0.dp) Spacer(Modifier.navigationBarsPadding().height(GamepadHintHeight))
}

/** Thanh gợi ý nút nằm trên menu nổi, hoặc trong dải riêng sát đáy khi xoay ngang. Chỉ hiện ở chế độ tay cầm. */
@Composable
internal fun BoxScope.LibraryHintBar(hasTasks: Boolean) {
    if (!LocalGamepadMode.current) return
    GamepadHintBar(
        listOfNotNull("A" to "Chọn", "☰" to "Menu", ("X" to "Tác vụ").takeIf { hasTasks }, "Y" to "Thêm", "LB/RB" to "Đổi mục"),
        Modifier.align(Alignment.BottomCenter).then(if (LocalNavRailWidth.current > 0.dp) Modifier.navigationBarsPadding() else Modifier.padding(bottom = dockContentClearance())),
    )
}

/**
 * Chỗ khung chọn bắt đầu: nội dung trang, không có gì chọn được (trang rỗng) thì thanh trên.
 * Phải luôn có một ô đang chọn trong Thư viện, nếu không LB/RB, Y, X không tới được.
 */
internal class LibraryFocus {
    val top = FocusRequester()
    val page = FocusRequester()
    val memory = FocusMemory()
    var within by mutableStateOf(false)
}

@Composable
internal fun rememberLibraryFocus(section: LibrarySection, loaded: Boolean): LibraryFocus {
    val gamepad = LocalGamepadMode.current
    // Chỉ chủ động chọn khi người dùng đang dùng nút: ở chế độ chạm, chọn sẵn sẽ rơi vào ô tìm và bật bàn phím.
    val keys = LocalInputModeManager.current.inputMode == InputMode.Keyboard
    val focus = remember { LibraryFocus() }
    // Đóng menu: ô đang chọn trong menu biến mất, phải trả khung chọn về ô đã mở nó.
    val sheetOpen = SheetsOpen.count.intValue > 0
    var sheetWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(sheetOpen) {
        if (sheetOpen) { sheetWasOpen = true; return@LaunchedEffect }
        if (!sheetWasOpen) return@LaunchedEffect
        sheetWasOpen = false
        if (!gamepad || !keys) return@LaunchedEffect
        repeat(5) {
            withFrameNanos {}
            (focus.memory.last ?: focus.page).requestFocus()
            if (focus.within) return@LaunchedEffect
        }
        focus.top.requestFocus()
    }
    LaunchedEffect(gamepad, keys, section, loaded) {
        if (!gamepad || !keys) return@LaunchedEffect
        // Danh sách lười dựng ô sau lượt bố cục đầu nên thử lại vài khung hình.
        repeat(5) {
            withFrameNanos {}
            focus.page.requestFocus()
            if (focus.within) return@LaunchedEffect
        }
        focus.top.requestFocus()
    }
    // Ô đang chọn bị gỡ (xóa game) mà không còn gì được chọn: chọn lại trong nội dung trang.
    val lost = focus.memory.lost
    LaunchedEffect(lost) {
        if (lost == 0 || !gamepad || !keys) return@LaunchedEffect
        repeat(5) {
            withFrameNanos {}
            if (focus.within || SheetsOpen.count.intValue > 0) return@LaunchedEffect
            focus.page.requestFocus()
        }
        if (!focus.within) focus.top.requestFocus()
    }
    return focus
}
