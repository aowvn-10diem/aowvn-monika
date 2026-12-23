package vn.aow.monika.pc

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Immutable
data class HomeState(
    val folder: String? = null,
    val games: List<PcGame> = emptyList(),
    val scanning: Boolean = false,
    val playing: PcGame? = null,
    val error: String? = null,
)

private const val KEYS = "Bàn phím: mũi tên di chuyển · X = A · Z = B · S = X · A = Y · Q/W = L/R · Enter = Start · Shift phải = Select"
private const val KEYS_MORE = "Chuột = bút cảm ứng NDS · F1 mở menu · F2 lưu nhanh · F4 mở lưu nhanh · bấm Esc hai lần để thoát game"

@Composable
fun HomeScreen(state: HomeState, onPickFolder: () -> Unit, onRescan: () -> Unit, onPlay: (PcGame) -> Unit) {
    val c = LocalPcColors.current
    Column(Modifier.fillMaxSize().background(c.bg).padding(horizontal = 32.dp, vertical = 24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painterResource(if (c.isDark) "monika_wordmark_on_dark.webp" else "monika_wordmark_on_light.webp"),
                contentDescription = "AowVN Monika", modifier = Modifier.height(48.dp),
            )
            Spacer(Modifier.weight(1f))
            if (state.folder != null) {
                SoftButton("Quét lại", enabled = !state.scanning && state.playing == null, onClick = onRescan)
                SoftButton("Đổi thư mục", enabled = state.playing == null, onClick = onPickFolder)
            }
        }
        Spacer(Modifier.height(20.dp))
        state.error?.let {
            Text(it, style = PcType.body, color = c.danger)
            Spacer(Modifier.height(12.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                state.playing != null -> Message("Đang chơi ${state.playing.title}", "Thoát game để quay lại danh sách.")
                state.folder == null -> Message("Chọn thư mục chứa game", "Monika tìm game NDS và GBA trong thư mục đó, kể cả tệp .zip.") {
                    PrimaryButton("Chọn thư mục", onPickFolder)
                }
                state.scanning -> Message("Đang tìm game", state.folder)
                state.games.isEmpty() -> Message("Chưa thấy game nào", "Thư mục ${state.folder} không có tệp .nds, .gba hoặc .zip chứa game.") {
                    PrimaryButton("Chọn thư mục khác", onPickFolder)
                }
                else -> GameGrid(state, onPlay)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(KEYS, style = PcType.caption, color = c.textSecondary)
        Text(KEYS_MORE, style = PcType.caption, color = c.textSecondary)
    }
}

@Composable
private fun GameGrid(state: HomeState, onPlay: (PcGame) -> Unit) {
    val c = LocalPcColors.current
    Column {
        Text("${state.games.size} game", style = PcType.sectionTitle, color = c.text)
        Text(state.folder.orEmpty(), style = PcType.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(16.dp))
        LazyVerticalGrid(
            GridCells.Adaptive(220.dp), contentPadding = PaddingValues(bottom = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(state.games, key = { it.file.path }) { GameCard(it) { onPlay(it) } }
        }
    }
}

@Composable
private fun GameCard(game: PcGame, onClick: () -> Unit) {
    val c = LocalPcColors.current
    Column(
        Modifier.fillMaxWidth().clip(PcRadius.medium).background(c.surface).border(1.dp, c.track, PcRadius.medium)
            .clickable(role = Role.Button, onClickLabel = "Chơi ${game.title}", onClick = onClick).padding(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(96.dp).clip(PcRadius.thumb).background(primaryGradient()), contentAlignment = Alignment.Center) {
            // Chữ đậm trên nền cam hồng để đủ tương phản.
            Text(game.system.id.uppercase(), style = PcType.sectionTitle, color = Color(0xFF181719))
        }
        Spacer(Modifier.height(10.dp))
        Text(game.title, style = PcType.cardTitle, color = c.text, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(game.system.name, style = PcType.caption, color = c.textSecondary)
    }
}

@Composable
private fun Message(title: String, detail: String, action: (@Composable () -> Unit)? = null) {
    val c = LocalPcColors.current
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, style = PcType.sectionTitle, color = c.text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(detail, style = PcType.body, color = c.textSecondary, textAlign = TextAlign.Center)
        action?.let {
            Spacer(Modifier.height(20.dp))
            it()
        }
    }
}

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(PcRadius.pill).background(primaryGradient()).clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 28.dp, vertical = 14.dp),
    ) { Text(label, style = PcType.button, color = Color(0xFF181719)) }
}

@Composable
private fun SoftButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    val c = LocalPcColors.current
    Box(
        Modifier.clip(PcRadius.pill).background(c.chip).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 10.dp),
    ) { Text(label, style = PcType.button, color = if (enabled) c.chipText else c.textSecondary) }
}
