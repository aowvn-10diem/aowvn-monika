package vn.aow.monika.ui.screens

import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import vn.aow.monika.AppGraph
import vn.aow.monika.achievements.GameAchievementsSheet
import vn.aow.monika.R
import vn.aow.monika.library.Game
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.MonikaMenuSheet
import vn.aow.monika.ui.theme.SheetAction
import vn.aow.monika.ui.theme.SheetRow

/** Menu của 1 game (nút ⋯ trên ô hoặc giữ lâu): chơi, mở bài, giữ lại, giải nén, xóa/ẩn + thời gian đã chơi. */
@Composable
internal fun androidx.compose.foundation.layout.BoxScope.GameMenuSheet(
    game: Game?, onDismiss: () -> Unit, pinned: Set<String>, onPatched: () -> Unit,
    onPlay: (Game) -> Unit, onExtract: (Game) -> Unit, onDelete: (Game) -> Unit, onTogglePin: (Game) -> Unit, onRequestAccess: () -> Unit,
    /** Mở trang chi tiết game; mặc định chuyển sang màn Trang game (V139). */
    onOpenPage: ((Game) -> Unit)? = null,
) {
    val context = LocalContext.current
    val openPage: (Game) -> Unit = onOpenPage ?: { openGamePage(context, it) }
    // Giữ game cuối cùng để menu vẫn có nội dung khi đang trượt xuống.
    var last by remember { mutableStateOf<Game?>(null) }
    if (game != null) last = game
    val g = last
    val saveActions = rememberGameSaveActions(g)
    val prefs = AppGraph.prefs
    // Thành tựu RetroAchievements: chỉ khi đã đăng nhập và băm được game này (xem achievements/RaGameIndex).
    val raCreds by AppGraph.ra.creds.collectAsState()
    var raGameId by remember(g?.key, raCreds) { mutableStateOf<Int?>(null) }
    LaunchedEffect(g?.key, raCreds) { raGameId = if (g == null || raCreds == null) null else runCatching { AppGraph.raIndex.gameIdFor(g) }.getOrNull() }
    var raOpen by remember { mutableStateOf<Int?>(null) }
    val patch = rememberPatchAction(onPatched)
    MonikaMenuSheet(
        game != null, onDismiss,
        title = g?.name,
        subtitle = g?.let { x ->
            listOfNotNull(
                x.system?.name,
                prefs.playTime(x.key).takeIf { it > 0 }?.let { "Đã chơi ${formatPlayTime(it)}" },
                prefs.playCount(x.key).takeIf { it > 0 }?.let { "$it lần" },
            ).joinToString(" · ").ifBlank { null }
        },
        actions = if (g == null) emptyList() else buildList {
            if (g.system != null && !g.locked && !g.evicted) add(SheetAction("Chơi", R.drawable.ic_fluent_play_24_filled, highlight = true) { onPlay(g) })
            if (g.system != null && !g.locked && !g.evicted) add(SheetAction("Trang game", R.drawable.ic_fluent_open_24_regular) { openPage(g) })
            if (g.needsExtract) add(SheetAction("Giải nén", R.drawable.ic_fluent_archive_24_regular) { onExtract(g) })
            if (canPatch(g)) add(
                SheetAction(if (patch.busy) "Đang vá…" else "Vá Việt hóa", R.drawable.ic_fluent_archive_24_regular, enabled = !patch.busy) { patch.start(g) }
            )
            if (g.meta != null && !g.external && !g.evicted) add(
                SheetAction(if (g.key in pinned) "Bỏ giữ lại" else "Giữ lại", if (g.key in pinned) R.drawable.ic_fluent_heart_24_filled else R.drawable.ic_fluent_heart_24_regular) { onTogglePin(g) }
            )
            raGameId?.let { id -> add(SheetAction("Thành tựu RetroAchievements", R.drawable.ic_fluent_star_24_regular) { raOpen = id }) }
            if (g.locked) add(SheetAction("Chọn lại tệp", R.drawable.ic_fluent_folder_open_24_regular, onClick = onRequestAccess))
            add(SheetAction(if (g.external) "Ẩn khỏi Thư viện" else "Xóa game", R.drawable.ic_fluent_delete_24_regular) { onDelete(g) })
        },
        // Việc hay làm nhất (Chơi, Trang game) nằm ngay đầu menu; chuyển save và đường dẫn tệp xuống dưới.
        footer = if (g == null) null else ({
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                GameSaveButtons(vn.aow.monika.library.GameSaveTransfer.supported(g, AppGraph.config.current),
                    saveActions.busy, saveActions.onExport, saveActions.onImport)
                SheetRow(
                    (g.entry ?: g.dir).path, subtitle = if (g.external) "Game có sẵn trong máy" else "Thư mục game của Monika",
                    icon = R.drawable.ic_fluent_folder_open_24_regular,
                )
            }
        }),
    )
    GameAchievementsSheet(raOpen) { raOpen = null }
}
