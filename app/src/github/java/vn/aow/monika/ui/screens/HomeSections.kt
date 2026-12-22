package vn.aow.monika.ui.screens

import vn.aow.monika.ui.theme.MonikaIcon
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import kotlinx.coroutines.launch
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.community.Community
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaCard
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.SectionHeader
import vn.aow.monika.ui.theme.primaryGradient

/** Nhớ hệ máy người dùng chạm ở Trang chủ để màn "Game" mở sẵn đúng bộ lọc. */
object GamesFilter {
    /** null = không có yêu cầu; "" = bỏ lọc (xem mọi bài). */
    @Volatile private var pending: String? = null

    fun request(label: String?) { pending = label.orEmpty() }

    /** Áp yêu cầu đang chờ (nếu có) rồi quên đi. */
    fun applyTo(select: (String?) -> Unit) {
        val wanted = pending ?: return
        pending = null
        select(wanted.ifEmpty { null })
    }
}

/** Emoji 3D theo tên drawable (`fluent3d_*`) trong config; không thấy thì dùng bong bóng chat. */
@Composable
internal fun Emoji(name: String, size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val id = remember(name) { context.resources.getIdentifier(name, "drawable", context.packageName).takeIf { it != 0 } ?: R.drawable.fluent3d_speech_balloon }
    Image(painterResource(id), null, modifier.size(size))
}

/** "Duyệt theo hệ máy": chạm 1 hệ → sang màn Game đã lọc sẵn. */
@Composable
internal fun SystemChips(onPick: (String) -> Unit) {
    val cfg by AppGraph.config.config.collectAsState()
    val labels = cfg.feedLabels()
    if (labels.isEmpty()) return
    val c = Monika.colors
    Column(Modifier.padding(top = 4.dp)) {
        SectionHeader("Duyệt theo hệ máy")
        val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
        vn.aow.monika.ui.theme.ChipOverflowHint(scroll) {
        LazyRow(state = scroll, contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(labels, key = { it }) { label ->
                Row(
                    Modifier.clip(Radius.pill).background(c.chip).clickable { onPick(label) }.padding(horizontal = 14.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Emoji("fluent3d_video_game", 18.dp)
                    Text(shortLabel(label) + (if (cfg.systems.any { it.experimental && (label in it.labels || label == it.name) }) " · Thử nghiệm" else ""), style = Monika.type.caption.copy(fontWeight = Monika.type.bodyStrong.fontWeight), color = c.text, maxLines = 1)
                }
            }
        }
    }
    }
}

/** Điểm danh ngay ở Trang chủ (không phải vào Cài đặt/trang cá nhân): hiện tức thì từ bản lưu, bấm là xong. Đã điểm danh hoặc chưa đăng nhập → ẩn. */
@Composable
internal fun CheckinStrip() {
    val session by AppGraph.account.session.collectAsState()
    val cached by AppGraph.aow.profileState.collectAsState()
    val uid = session?.uid ?: return
    val profile = cached?.takeIf { it.first == uid }?.second ?: AppGraph.aow.cachedProfile()
    androidx.compose.runtime.LaunchedEffect(uid) { runCatching { AppGraph.aow.profile() } }
    if (profile == null || profile.checkedInToday()) return
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    CheckinLine(profile.streak, profile.progress) {
        scope.launch {
            runCatching { AppGraph.aow.checkinFast() }
                .onSuccess { r -> android.widget.Toast.makeText(context, if (r.pointAwarded) "Hoàn thành chuỗi 14 ngày! +1 điểm" else "Điểm danh thành công! Ngày ${r.profile.progress}/14", android.widget.Toast.LENGTH_SHORT).show() }
                .onFailure { android.widget.Toast.makeText(context, vn.aow.monika.ui.UserErrorText.of(it, vn.aow.monika.ui.UserErrorText.Action.CHECKIN), android.widget.Toast.LENGTH_LONG).show() }
        }
    }
}
