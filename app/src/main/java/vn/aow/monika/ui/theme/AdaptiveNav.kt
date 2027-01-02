package vn.aow.monika.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Ba kiểu màn (V211): dọc, ngang thấp (điện thoại xoay), ngang rộng (máy cầm tay, tablet). */
enum class WindowKind { PORTRAIT, SHORT_LANDSCAPE, WIDE }

/** Ngưỡng chia kiểu màn — hằng giao diện, không nằm trong config. */
object Breakpoints {
    val WideWidth = 840.dp
    val ShortHeight = 480.dp
}

/** Xét theo thứ tự: ngang thấp trước, rồi ngang rộng, còn lại là dọc. */
fun windowKind(width: Dp, height: Dp): WindowKind = when {
    height < Breakpoints.ShortHeight && width > height -> WindowKind.SHORT_LANDSCAPE
    width >= Breakpoints.WideWidth -> WindowKind.WIDE
    else -> WindowKind.PORTRAIT
}

val LocalWindowKind = staticCompositionLocalOf { WindowKind.PORTRAIT }

/** Bề rộng thanh trái đang thay menu nổi; 0 = đang dùng menu nổi (hoặc không có menu). */
val LocalNavRailWidth = staticCompositionLocalOf { 0.dp }

private fun railWidth(kind: WindowKind): Dp = when (kind) {
    WindowKind.PORTRAIT -> 0.dp
    WindowKind.SHORT_LANDSCAPE -> 64.dp
    WindowKind.WIDE -> 80.dp
}

/**
 * Khung điều hướng co giãn: dọc dùng [FloatingDock], ngang dùng thanh trái.
 * [content] giữ nguyên vị trí trong cây Compose khi xoay nên không mất trạng thái.
 * Màn nào có menu thì tự bọc [NavRailInset] để chừa chỗ cho thanh trái.
 */
@Composable
fun AdaptiveNavShell(
    items: List<DockItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    showNav: Boolean,
    /** Đang có menu popup: menu nổi trượt xuống; thanh trái đứng yên. */
    covered: Boolean = false,
    /** Popup nằm trong vùng nội dung (không phủ tới thanh trái) → làm tối và khóa thanh trái. */
    dimRail: Boolean = false,
    /** Chế độ tay cầm cho mọi màn bên trong khung này. */
    gamepad: Boolean = rememberGamepadMode(),
    overlay: @Composable BoxScope.() -> Unit = {},
    content: @Composable () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val kind = windowKind(maxWidth, maxHeight)
        val rail = railWidth(kind)
        CompositionLocalProvider(LocalWindowKind provides kind, LocalNavRailWidth provides rail, LocalGamepadMode provides gamepad) {
            content()
            if (kind == WindowKind.PORTRAIT) {
                FloatingDock(items, selected, onSelect, Modifier.align(Alignment.BottomCenter).dockOffset(showNav && !covered))
            } else if (showNav) {
                NavRail(items, selected, onSelect, rail, Modifier.align(Alignment.CenterStart))
                if (dimRail) Box(
                    Modifier.align(Alignment.CenterStart).fillMaxHeight()
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                        .width(rail).background(Color(0x99000000))
                        .clickable(remember { MutableInteractionSource() }, null) {},
                )
            }
            overlay()
        }
    }
}

/**
 * Cho bản không có menu (Play): cung cấp kiểu bố cục theo cỡ cửa sổ để các màn Thư viện đổi theo khi xoay,
 * và chừa hai mép cho tai thỏ / thanh điều hướng. Không có thanh trái nên [LocalNavRailWidth] vẫn là 0.
 */
@Composable
fun WindowKindProvider(gamepad: Boolean = rememberGamepadMode(), content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalWindowKind provides windowKind(maxWidth, maxHeight), LocalGamepadMode provides gamepad, LocalHasDock provides false) {
            Box(Modifier.fillMaxSize().background(Monika.colors.bg).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))) { content() }
        }
    }
}

/** Chừa bên trái cho thanh trái và hai mép cho tai thỏ / thanh điều hướng khi xoay ngang. */
@Composable
fun NavRailInset(content: @Composable () -> Unit) {
    val rail = LocalNavRailWidth.current
    val inset = if (rail == 0.dp) Modifier else Modifier.background(Monika.colors.bg)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
        .padding(start = rail)
    Box(Modifier.fillMaxSize().then(inset)) { content() }
}

/** Thanh điều hướng dọc bên trái, cùng danh sách mục với menu nổi. */
@Composable
fun NavRail(items: List<DockItem>, selected: Int, onSelect: (Int) -> Unit, width: Dp, modifier: Modifier = Modifier) {
    val c = Monika.colors
    Box(
        modifier.fillMaxHeight().background(c.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
            .width(width),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEachIndexed { i, item ->
                val on = i == selected
                val tint = if (on) c.onGradient else c.textSecondary
                Box {
                    Column(
                        Modifier.width(width - 8.dp).heightIn(min = 52.dp).clip(Radius.small)
                            .background(if (on) primaryGradient() else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
                            .focusRing(Radius.small)
                            .clickable(remember { MutableInteractionSource() }, null, role = Role.Tab) { onSelect(i) }
                            .semantics(mergeDescendants = true) { contentDescription = item.label },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(painterResource(if (on) item.iconSelected else item.icon), null, Modifier.size(22.dp), tint = tint)
                        Text(
                            item.label, style = Monika.type.caption.copy(fontSize = 10.sp, lineHeight = 13.sp),
                            color = tint, maxLines = 1, textAlign = TextAlign.Center,
                        )
                    }
                    item.badge?.let { b ->
                        Box(
                            Modifier.align(Alignment.TopEnd).offset(x = (-6).dp, y = 4.dp).size(if (b.isEmpty()) 10.dp else 16.dp)
                                .clip(Radius.pill).background(Color(0xFFF25962)),
                            contentAlignment = Alignment.Center,
                        ) { if (b.isNotEmpty()) Text(b, color = Color.White, fontSize = 9.sp, lineHeight = 11.sp, maxLines = 1) }
                    }
                }
            }
        }
    }
}
