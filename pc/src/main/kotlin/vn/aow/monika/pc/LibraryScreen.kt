package vn.aow.monika.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Immutable
data class LibraryState(
    val folder: String? = null,
    val games: List<PcGame> = emptyList(),
    val scanning: Boolean = false,
    val playing: PcGame? = null,
    val error: String? = null,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(state: LibraryState, onPickFolder: () -> Unit, onRescan: () -> Unit, onPlay: (PcGame) -> Unit) {
    val c = Monika.colors
    Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 12.dp, top = 24.dp)) {
        FlowRow(
            Modifier.fillMaxWidth().padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column {
                Text("Thư viện", style = Monika.type.pageTitle, color = c.text)
                if (state.folder != null && !state.scanning) Text(
                    "${state.games.size} game trong ${state.folder}", style = Monika.type.caption, color = c.textSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.folder != null) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SoftButton("Quét lại", enabled = !state.scanning && state.playing == null, onClick = onRescan)
                SoftButton("Đổi thư mục", enabled = state.playing == null, onClick = onPickFolder)
            }
        }
        Spacer(Modifier.height(16.dp))
        state.error?.let { Text(it, Modifier.padding(end = 16.dp, bottom = 12.dp), style = Monika.type.body, color = c.danger) }
        when {
            state.playing != null -> Message("Đang chơi ${state.playing.title}", "Thoát game để quay lại danh sách.")
            state.folder == null -> Message("Chọn thư mục chứa game", "Monika tìm game NDS và GBA trong thư mục đó, kể cả tệp .zip.") {
                PrimaryButton("Chọn thư mục", onPickFolder)
            }
            state.scanning -> Message("Đang tìm game", state.folder)
            state.games.isEmpty() -> Message("Chưa thấy game nào", "Thư mục ${state.folder} không có tệp .nds, .gba hoặc .zip chứa game.") {
                PrimaryButton("Chọn thư mục khác", onPickFolder)
            }
            else -> GameGrid(state.games, onPlay)
        }
    }
}

@Composable
private fun GameGrid(games: List<PcGame>, onPlay: (PcGame) -> Unit) {
    val grid = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Adaptive(180.dp), state = grid, contentPadding = PaddingValues(end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(games, key = { it.file.path }) { GameCard(it) { onPlay(it) } }
        }
        MonikaScrollbar(rememberScrollbarAdapter(grid))
    }
}

@Composable
private fun GameCard(game: PcGame, onClick: () -> Unit) {
    val c = Monika.colors
    Column(
        Modifier.fillMaxWidth().background(c.surface, Radius.medium).border(1.dp, c.track, Radius.medium)
            .tap(Radius.medium, label = "Chơi ${game.title}", onClick = onClick).padding(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(96.dp).clip(Radius.thumb).background(primaryGradient()), contentAlignment = Alignment.Center) {
            Text(game.system.id.uppercase(), style = Monika.type.sectionTitle, color = c.controlInk)
        }
        Spacer(Modifier.height(10.dp))
        Text(game.title, style = Monika.type.cardTitle, color = c.text, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(game.system.name, style = Monika.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Cửa sổ thấp thì cuộn được, không cắt mất nút. */
@Composable
private fun Message(title: String, detail: String, action: (@Composable () -> Unit)? = null) {
    val c = Monika.colors
    Box(Modifier.fillMaxSize().padding(end = 16.dp, bottom = 24.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, style = Monika.type.sectionTitle, color = c.text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(detail, style = Monika.type.body, color = c.textSecondary, textAlign = TextAlign.Center)
            action?.let {
                Spacer(Modifier.height(20.dp))
                it()
            }
        }
    }
}
