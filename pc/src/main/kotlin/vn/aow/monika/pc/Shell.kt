package vn.aow.monika.pc

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Các màn của bản PC, theo thứ tự trên thanh trái. Icon lấy từ bộ icon của app Android. */
enum class Page(val label: String, private val icon: String, private val hasFilled: Boolean = true) {
    HOME("Trang chủ", "home"),
    LIBRARY("Thư viện", "library"),
    KEYS("Phím bấm", "keyboard", hasFilled = false),
    SETTINGS("Cài đặt", "settings");

    fun iconFile(selected: Boolean) = "icon/ic_fluent_${icon}_24_${if (selected && hasFilled) "filled" else "regular"}.xml"
}

/** Lệnh của cửa sổ mà phím tắt gọi tới. */
interface ShellActions {
    fun pickFolder()
    fun rescan()
    fun toggleFullscreen()
    /** @return false khi cửa sổ không ở chế độ toàn màn hình. */
    fun leaveFullscreen(): Boolean
}

/** Trạng thái khung app: màn đang mở, ô đang chọn bằng phím hoặc tay cầm, và mọi phím tắt. */
class Shell(private val actions: ShellActions) {
    var page by mutableStateOf(Page.HOME)

    /** Khung chọn chỉ hiện khi đang dùng phím hoặc tay cầm, như các app khác của Windows. */
    var showFocus by mutableStateOf(false)
        internal set
    var padConnected by mutableStateOf(false)

    /** Tên bản mới, hiện dưới các mục ở thanh trái; null khi đang dùng bản mới nhất. */
    var newVersion by mutableStateOf<String?>(null)

    /** Trang đang mở xử lý Esc và nút B trước, vd. đóng trang game; trả false thì về Trang chủ. */
    internal var onBack: (() -> Boolean)? = null

    /** Ctrl+F: đưa con trỏ vào ô tìm của trang đang mở. */
    internal var onFind: (() -> Unit)? = null

    /** Bấm Ctrl+F lúc đang ở trang khác: Thư viện dựng xong thì đưa con trỏ vào ô tìm. */
    internal var findWhenReady = false

    internal var focusManager: FocusManager? = null
    internal var hasFocus = false
    internal val content = FocusRequester()

    /** Việc sẽ làm khi bấm nút A của tay cầm. */
    internal var focused: Focused? = null

    /** Cuộn trang đang mở; dùng khi trang không còn ô nào để chọn theo hướng đó, vd. trang Phím bấm. */
    internal var scroll: ((down: Boolean) -> Unit)? = null

    internal class Focused(val click: () -> Unit)

    /** Phím tắt chạy trước mọi ô trên màn hình. */
    fun onPreviewKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown) return false
        when {
            e.key == Key.F11 || (e.isAltPressed && e.key == Key.Enter) -> actions.toggleFullscreen()
            e.key == Key.F5 -> actions.rescan()
            !e.isCtrlPressed || e.isAltPressed -> {
                if (e.key == Key.Tab) showFocus = true
                return false
            }
            e.key == Key.O -> actions.pickFolder()
            e.key == Key.F -> { page = Page.LIBRARY; onFind?.invoke() ?: run { findWhenReady = true } }
            e.key == Key.Tab -> turnPage(if (e.isShiftPressed) -1 else 1)
            e.key in PAGE_KEYS -> page = Page.entries[PAGE_KEYS.indexOf(e.key)]
            else -> return false
        }
        return true
    }

    /** Phím mà ô đang chọn không dùng tới. */
    fun onKey(e: KeyEvent): Boolean {
        if (e.type != KeyEventType.KeyDown || e.isCtrlPressed || e.isAltPressed) return false
        when (e.key) {
            Key.DirectionUp -> move(FocusDirection.Up)
            Key.DirectionDown -> move(FocusDirection.Down)
            Key.DirectionLeft -> move(FocusDirection.Left)
            Key.DirectionRight -> move(FocusDirection.Right)
            Key.Escape -> back()
            else -> return false
        }
        return true
    }

    fun onPad(pad: Pad) {
        when (pad) {
            Pad.UP -> move(FocusDirection.Up)
            Pad.DOWN -> move(FocusDirection.Down)
            Pad.LEFT -> move(FocusDirection.Left)
            Pad.RIGHT -> move(FocusDirection.Right)
            Pad.LB -> turnPage(-1)
            Pad.RB -> turnPage(1)
            Pad.A -> if (showFocus) focused?.click?.invoke() else showFocus = true
            Pad.B -> back()
            else -> Unit
        }
    }

    private fun move(direction: FocusDirection) {
        val manager = focusManager ?: return
        showFocus = true
        // Chưa có ô nào được chọn thì vào ô đầu tiên của trang, trang không có ô nào thì vào thanh trái.
        if (!hasFocus) {
            runCatching { content.requestFocus() }
            if (!hasFocus) manager.moveFocus(FocusDirection.Next)
            return
        }
        val moved = manager.moveFocus(direction)
        if (!moved && (direction == FocusDirection.Up || direction == FocusDirection.Down)) scroll?.invoke(direction == FocusDirection.Down)
    }

    private fun back() {
        if (!actions.leaveFullscreen() && onBack?.invoke() != true) page = Page.HOME
    }

    private fun turnPage(step: Int) {
        page = Page.entries[(page.ordinal + step).mod(Page.entries.size)]
    }

    private companion object {
        val PAGE_KEYS = listOf(Key.One, Key.Two, Key.Three, Key.Four)
    }
}

val LocalShell = staticCompositionLocalOf<Shell> { error("Thiếu ShellFrame") }

/**
 * Ô bấm được bằng chuột, phím Enter và nút A; có nền khi rê chuột và khung chọn khi đi bằng phím.
 * @param onImage ô nằm trên ảnh: rê chuột thì sáng lên thay vì tối đi.
 */
fun Modifier.tap(shape: Shape, label: String? = null, role: Role = Role.Button, enabled: Boolean = true, onImage: Boolean = false, onClick: () -> Unit) = composed {
    val shell = LocalShell.current
    val c = Monika.colors
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val click by rememberUpdatedState(onClick)
    val own = remember { Shell.Focused { click() } }
    var focused by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (shell.focused === own) shell.focused = null } }
    clip(shape)
        .hoverable(interaction, enabled)
        .then(if (hovered && enabled) Modifier.background(if (onImage) Color.White.copy(alpha = 0.12f) else c.text.copy(alpha = 0.06f)) else Modifier)
        .onFocusChanged {
            focused = it.isFocused
            if (it.isFocused) shell.focused = own else if (shell.focused === own) shell.focused = null
        }
        // Hai viền để thấy rõ trên cả nền sáng lẫn ảnh bìa tối, như khung chọn tay cầm ở Android.
        .then(if (focused && shell.showFocus) Modifier.border(3.dp, c.accentCoral, shape).border(5.dp, Color.White, shape) else Modifier)
        .clickable(interaction, indication = null, enabled = enabled, onClickLabel = label, role = role, onClick = onClick)
}

/** Khung chung: thanh trái và nội dung. Cửa sổ rộng thì thanh trái có chữ cạnh icon, hẹp thì thu gọn. */
@Composable
fun ShellFrame(shell: Shell, content: @Composable (Page) -> Unit) {
    val focusManager = LocalFocusManager.current
    SideEffect { shell.focusManager = focusManager }
    CompositionLocalProvider(LocalShell provides shell) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Monika.colors.bg)
                .onFocusChanged { shell.hasFocus = it.hasFocus }
                .pointerInput(shell) {
                    awaitPointerEventScope {
                        while (true) if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) shell.showFocus = false
                    }
                },
        ) {
            val wide = maxWidth >= WIDE
            Row(Modifier.fillMaxSize()) {
                NavPane(shell, wide)
                Box(Modifier.weight(1f).fillMaxHeight().padding(top = LocalTitleBar.current).focusRequester(shell.content).focusGroup()) {
                    // Vẽ bằng CPU thì chuyển mờ chỉ kịp vài hình rồi thôi, mà phải vẽ cả hai trang: đổi thẳng cho nhanh.
                    if (LocalSlowGraphics.current) content(shell.page) else Crossfade(shell.page, animationSpec = tween(Monika.motion.fast)) { content(it) }
                    if (shell.padConnected) PadHints(Modifier.align(Alignment.BottomCenter))
                }
            }
        }
    }
}

private val WIDE = 1000.dp

/** Gợi ý nút, chỉ hiện khi đang cắm tay cầm. */
@Composable
private fun PadHints(modifier: Modifier) {
    val c = Monika.colors
    Row(
        modifier.padding(bottom = 10.dp).background(c.surface, Radius.pill).border(1.dp, c.track, Radius.pill).padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        listOf("A" to "Mở", "B" to "Quay lại", "LB RB" to "Chuyển màn").forEach { (key, label) ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(key, style = Monika.type.caption.copy(fontFamily = Monika.type.bodyStrong.fontFamily), color = c.text, maxLines = 1)
                Text(label, style = Monika.type.caption, color = c.textSecondary, maxLines = 1)
            }
        }
    }
}

@Composable
private fun NavPane(shell: Shell, wide: Boolean) {
    val c = Monika.colors
    Column(
        Modifier.width(if (wide) 212.dp else 80.dp).fillMaxHeight().background(c.surface).verticalScroll(rememberScrollState())
            .padding(horizontal = if (wide) 12.dp else 6.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (wide) {
            Image(
                picture(if (c.isDark) "monika_wordmark_on_dark.webp" else "monika_wordmark_on_light.webp"),
                contentDescription = "AowVN Monika", modifier = Modifier.align(Alignment.Start).padding(start = 8.dp).height(44.dp),
            )
        } else {
            Image(picture("monika_logo.webp"), contentDescription = "AowVN Monika", modifier = Modifier.size(44.dp).clip(Radius.thumb))
        }
        Spacer(Modifier.height(12.dp))
        Page.entries.forEach { NavItem(it, it == shell.page, wide) { shell.page = it } }
        shell.newVersion?.let { name ->
            Text(
                if (wide) "Có bản mới $name" else "Bản mới", style = Monika.type.caption, color = c.chipText, textAlign = TextAlign.Center, maxLines = 2,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).background(c.chip, Radius.thumb)
                    .tap(Radius.thumb, label = "Mở Cài đặt để xem bản mới") { shell.page = Page.SETTINGS }.padding(horizontal = 8.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun NavItem(page: Page, selected: Boolean, wide: Boolean, onClick: () -> Unit) {
    val c = Monika.colors
    val tint = if (selected) c.controlInk else c.textSecondary
    val base = Modifier.fillMaxWidth().heightIn(min = if (wide) 44.dp else 56.dp)
        .then(if (selected) Modifier.background(primaryGradient(), Radius.thumb) else Modifier)
        .tap(Radius.thumb, role = Role.Tab, onClick = onClick).semantics { this.selected = selected }
    val icon = picture(page.iconFile(selected))
    if (wide) {
        Row(base.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Text(page.label, style = Monika.type.bodyStrong, color = tint, maxLines = 1)
        }
    } else {
        Column(base, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(icon, null, Modifier.size(22.dp), tint = tint)
            Text(page.label, style = Monika.type.caption.copy(fontSize = 11.sp, lineHeight = 14.sp), color = tint, maxLines = 1)
        }
    }
}
