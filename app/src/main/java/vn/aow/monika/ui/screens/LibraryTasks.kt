package vn.aow.monika.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import vn.aow.monika.ui.theme.focusRing
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.aow.monika.R
import vn.aow.monika.library.GameTask
import vn.aow.monika.ui.theme.MonikaMenuSheet
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.SheetColors
import vn.aow.monika.ui.theme.SheetRow
import vn.aow.monika.ui.theme.primaryGradient

private fun GameTask.status(): String = phase + (percent?.let { " · $it%" } ?: "")

/** Thanh Tác vụ (V211): tải, giải nén, nhập gom một chỗ, không chen vào lưới game. Bấm để xem tất cả. */
@Composable
internal fun LibraryTaskBar(tasks: List<GameTask>, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val task = tasks.firstOrNull() ?: return
    Column(
        modifier.padding(horizontal = 16.dp).widthIn(max = 480.dp).fillMaxWidth()
            .clip(Radius.medium).background(SheetColors.background)
            .focusRing(Radius.large)
            .clickable(onClickLabel = "Xem tác vụ", onClick = onOpen)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(task.title, style = Monika.type.bodyStrong, color = SheetColors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(task.status(), style = Monika.type.caption, color = SheetColors.textSecondary, maxLines = 1)
            }
            if (tasks.size > 1) Text("+${tasks.size - 1}", style = Monika.type.bodyStrong, color = SheetColors.text)
        }
        task.percent?.let { p ->
            Box(Modifier.fillMaxWidth().height(4.dp).clip(Radius.pill).background(SheetColors.tile)) {
                Box(Modifier.fillMaxWidth(p.coerceIn(0, 100) / 100f).height(4.dp).background(primaryGradient()))
            }
        }
    }
}

/** Danh sách mọi tác vụ đang chạy. */
@Composable
internal fun BoxScope.LibraryTaskSheet(visible: Boolean, tasks: List<GameTask>, onDismiss: () -> Unit) {
    MonikaMenuSheet(
        visible, onDismiss, emptyList(),
        title = "Tác vụ (${tasks.size})",
        subtitle = if (tasks.isEmpty()) "Đã xong hết" else "Đang chạy",
        header = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tasks.forEach { SheetRow(it.title, subtitle = it.status(), icon = R.drawable.ic_fluent_arrow_download_24_regular) }
            }
        },
    )
}

/** Phần đáy danh sách phải chừa thêm khi thanh Tác vụ đang hiện, để dòng cuối không nằm dưới thanh. */
internal fun taskBarClearance(hasTasks: Boolean): Dp = if (hasTasks) 72.dp else 0.dp
