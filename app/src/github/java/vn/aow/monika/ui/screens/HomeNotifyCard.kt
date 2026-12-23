package vn.aow.monika.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import vn.aow.monika.AppGraph
import vn.aow.monika.Prefs
import vn.aow.monika.R
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaIcon
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.pressable

/**
 * "Báo khi có bài mới": app không xin quyền lúc mở mà bài viết lại bật sẵn, nên đây là chỗ mời người mới.
 * Chỉ hiện khi Android chưa cho thông báo; đóng hoặc từ chối là không hiện lại. Người gọi chỉ đặt thẻ khi bài đang bật.
 */
@Composable
internal fun NewPostNotifyCard(prefs: Prefs = AppGraph.prefs) {
    val context = LocalContext.current
    var dismissed by remember { mutableStateOf(prefs.notifyCardDismissed) }
    var needed by remember { mutableStateOf(needsNotificationPermission(context)) }
    // Hộp hỏi quyền và màn Cài đặt Android là màn khác: quay lại thì kiểm quyền lần nữa.
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) needed = needsNotificationPermission(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val dismiss = {
        prefs.notifyCardDismissed = true
        dismissed = true
    }
    val ask = rememberNotificationAsk(onDenied = dismiss)
    if (dismissed || !needed) return

    val c = Monika.colors
    val strong = Monika.type.caption.copy(fontWeight = Monika.type.bodyStrong.fontWeight)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(Radius.pill).background(c.surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Hai nút đứng cạnh nhau, không lồng nhau, để tay cầm đi tới được cả hai.
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).pressable(remember { MutableInteractionSource() }, ask)
                .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Emoji("fluent3d_bell", 20.dp)
            Text("Báo khi có bài mới", style = strong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("Bật", style = strong, color = c.accentCoral)
        }
        Box(
            Modifier.size(48.dp).pressable(remember { MutableInteractionSource() }, dismiss),
            contentAlignment = Alignment.Center,
        ) { MonikaIcon(R.drawable.ic_fluent_dismiss_24_regular, "Đóng", Modifier.size(18.dp), tint = c.textSecondary) }
    }
}
