package vn.aow.monika.pc

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.defaultScrollbarStyle
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/* Thành phần giao diện dùng chung của bản PC. Màn hình chỉ ghép từ đây và token Monika.*. */

@Composable
fun PrimaryButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.background(primaryGradient(), Radius.pill).tap(Radius.pill, onClick = onClick).padding(horizontal = 28.dp, vertical = 14.dp)) {
        Text(label, style = Monika.type.button, color = Monika.colors.controlInk)
    }
}

@Composable
fun SoftButton(label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Monika.colors
    Box(Modifier.background(c.chip, Radius.pill).tap(Radius.pill, enabled = enabled, onClick = onClick).padding(horizontal = 18.dp, vertical = 10.dp)) {
        Text(label, style = Monika.type.button, color = if (enabled) c.chipText else c.textSecondary, maxLines = 1)
    }
}

/** Nút tròn chỉ có hình, cùng bề cao với [SoftButton]. */
@Composable
fun RoundButton(icon: String, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    val c = Monika.colors
    Box(Modifier.size(40.dp).background(c.chip, Radius.pill).tap(Radius.pill, label = label, enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(picture("icon/ic_fluent_${icon}_24_regular.xml"), label, Modifier.size(20.dp), tint = if (enabled) c.chipText else c.textSecondary.copy(alpha = 0.4f))
    }
}

/** Mũi tên cuộn ngang cho chuột; phím và tay cầm đi thẳng vào từng ô nên bỏ qua nút này. */
@Composable
internal fun ArrowButton(label: String, angle: Float, enabled: Boolean, onClick: () -> Unit) {
    val c = Monika.colors
    Box(
        Modifier.focusProperties { canFocus = false }.size(32.dp).background(c.chip, Radius.pill).tap(Radius.pill, label = label, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(picture("icon/ic_fluent_chevron_right_24_regular.xml"), label, Modifier.size(18.dp).rotate(angle), tint = if (enabled) c.chipText else c.textSecondary.copy(alpha = 0.4f)) }
}

/** Mũi tên và tên trang để quay về, nằm trên cùng như các app khác. */
@Composable
internal fun BackButton(to: String, onClick: () -> Unit) {
    val c = Monika.colors
    Row(
        Modifier.background(c.chip, Radius.pill).tap(Radius.pill, label = "Về $to", onClick = onClick).padding(start = 12.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(picture("icon/ic_fluent_arrow_left_24_regular.xml"), null, Modifier.size(20.dp), tint = c.chipText)
        Text(to, style = Monika.type.bodyStrong, color = c.chipText, maxLines = 1)
    }
}

/** Nút chọn một trong vài mục. */
@Composable
fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = Monika.colors
    Box(
        Modifier.then(if (selected) Modifier.background(primaryGradient(), Radius.pill) else Modifier.background(c.chip, Radius.pill))
            .tap(Radius.pill, role = Role.RadioButton, onClick = onClick).semantics { this.selected = selected }
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(label, style = Monika.type.bodyStrong, color = if (selected) c.controlInk else c.chipText, maxLines = 1) }
}

@Composable
fun MonikaCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val c = Monika.colors
    Column(
        modifier.fillMaxWidth().background(c.surface, Radius.medium).border(1.dp, c.track, Radius.medium).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp), content = content,
    )
}

/** Trang cuộn dọc có tiêu đề; [title] null là trang tự vẽ tiêu đề. Nội dung không giãn quá rộng để dòng chữ còn dễ đọc. */
@Composable
fun ScrollPage(title: String?, content: @Composable ColumnScope.() -> Unit) {
    val scroll = rememberScrollState()
    val shell = LocalShell.current
    val scope = rememberCoroutineScope()
    val step = with(LocalDensity.current) { 160.dp.toPx() }
    DisposableEffect(shell) {
        val move = { down: Boolean -> scope.launch { scroll.animateScrollBy(if (down) step else -step) }; Unit }
        shell.scroll = move
        onDispose { if (shell.scroll === move) shell.scroll = null }
    }
    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scroll).padding(horizontal = 28.dp, vertical = 24.dp).widthIn(max = 760.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (title != null) Text(title, style = Monika.type.pageTitle, color = Monika.colors.text)
            content()
        }
        MonikaScrollbar(rememberScrollbarAdapter(scroll))
    }
}

@Composable
fun BoxScope.MonikaScrollbar(adapter: ScrollbarAdapter) {
    val c = Monika.colors
    VerticalScrollbar(
        adapter, Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp),
        style = defaultScrollbarStyle().copy(unhoverColor = c.text.copy(alpha = 0.18f), hoverColor = c.text.copy(alpha = 0.45f)),
    )
}
