package vn.aow.monika.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.io.File
import java.text.Normalizer

@Immutable
data class LibraryState(
    val folders: List<String> = emptyList(),
    val games: List<PcGame> = emptyList(),
    val scanning: Boolean = false,
    val playing: PcGame? = null,
    /** Số byte đã tải của lõi còn thiếu cho [playing]; null khi không phải tải. */
    val downloaded: Long? = null,
    val error: String? = null,
)

enum class LibrarySort(val label: String) { NAME("Tên"), RECENT("Chơi gần đây"), ADDED("Mới thêm") }

/** Bỏ dấu và chữ hoa để gõ "phuong hoang" cũng ra "Phượng Hoàng". */
internal fun plain(text: String): String =
    Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").replace('đ', 'd').replace('Đ', 'D').lowercase()

private val MARKS = Regex("\\p{M}+")

/** Mọi từ trong [query] đều phải có trong tên game. Game chưa chơi xếp sau, theo tên. */
fun filterGames(games: List<PcGame>, query: String, system: String?, sort: LibrarySort, lastPlayed: (PcGame) -> Long): List<PcGame> {
    val words = plain(query).split(' ').filter { it.isNotBlank() }
    val hits = games.filter { g -> (system == null || g.system.id == system) && plain(g.title).let { t -> words.all { it in t } } }
    return when (sort) {
        LibrarySort.NAME -> hits
        LibrarySort.RECENT -> hits.sortedByDescending(lastPlayed)
        LibrarySort.ADDED -> hits.sortedByDescending { it.added }
    }
}

/** Lựa chọn của người dùng trong Thư viện; sống ngoài màn nên sang màn khác rồi quay lại vẫn còn. */
class LibraryView {
    /** Đường dẫn game đang mở trang riêng. */
    var open by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var system by mutableStateOf<String?>(null)
    var sort by mutableStateOf(LibrarySort.NAME)

    fun back(): Boolean = when {
        open != null -> { open = null; true }
        query.isNotEmpty() -> { query = ""; true }
        else -> false
    }
}

@Composable
fun LibraryScreen(
    state: LibraryState, view: LibraryView, plays: PlayLog, savesOf: (PcGame) -> List<File>,
    onPickFolder: () -> Unit, onRescan: () -> Unit, onPlay: (PcGame) -> Unit, onOpenFolder: (File) -> Unit,
) {
    val shell = LocalShell.current
    val search = remember { FocusRequester() }
    val open = state.games.find { it.file.path == view.open }
    DisposableEffect(shell) {
        val back = view::back
        val find = { view.open = null; runCatching { search.requestFocus() }; Unit }
        shell.onBack = back
        shell.onFind = find
        onDispose {
            if (shell.onBack === back) shell.onBack = null
            if (shell.onFind === find) shell.onFind = null
        }
    }
    when {
        state.playing != null && state.downloaded != null -> Message(
            "Đang tải phần chạy ${state.playing.system.name}",
            "Đã tải ${sizeText(state.downloaded)}. Chỉ phải tải một lần, xong là game tự mở.",
        )
        state.playing != null -> Message("Đang chơi ${state.playing.title}", "Thoát game để quay lại danh sách.")
        open != null -> GamePage(open, plays[open], savesOf, state.error, { view.open = null }, { onPlay(open) }, onOpenFolder)
        else -> Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 12.dp, top = 24.dp)) {
            Header(state, onPickFolder, onRescan)
            Spacer(Modifier.height(16.dp))
            state.error?.let { Text(it, Modifier.padding(end = 16.dp, bottom = 12.dp), style = Monika.type.body, color = Monika.colors.danger) }
            when {
                state.folders.isEmpty() -> Message("Chọn thư mục chứa game", "Monika tìm game NDS, GBA, Game Boy, NES và các máy cũ khác trong thư mục đó, kể cả tệp .zip.") {
                    PrimaryButton("Chọn thư mục", onClick = onPickFolder)
                }
                state.games.isEmpty() && state.scanning -> Message("Đang tìm game", state.folders.joinToString("\n"))
                state.games.isEmpty() -> Message("Chưa thấy game nào", "Các thư mục đã chọn không có tệp game nào Monika mở được. Bản PC nhận: ${PcCatalog.systems.flatMap { it.extensions }.joinToString { ".$it" }} và .zip.") {
                    PrimaryButton("Thêm thư mục khác", onClick = onPickFolder)
                }
                else -> {
                    val systems = remember(state.games) { state.games.groupingBy { it.system }.eachCount().toList().sortedBy { it.first.name } }
                    Filters(view, search, systems)
                    Spacer(Modifier.height(14.dp))
                    val shown = remember(state.games, state.playing, view.query, view.system, view.sort) { filterGames(state.games, view.query, view.system, view.sort) { plays[it].last } }
                    if (shown.isEmpty()) Message("Không có game nào khớp", "Thử từ khác hoặc chọn Tất cả.") { SoftButton("Xóa bộ lọc") { view.query = ""; view.system = null } }
                    else GameGrid(shown, { view.open = it.file.path }, onPlay)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Header(state: LibraryState, onPickFolder: () -> Unit, onRescan: () -> Unit) {
    val c = Monika.colors
    FlowRow(
        Modifier.fillMaxWidth().padding(end = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column {
            Text("Thư viện", style = Monika.type.pageTitle, color = c.text)
            if (state.folders.isNotEmpty()) Text(
                if (state.scanning) "Đang tìm game" else "${state.games.size} game trong " + (state.folders.singleOrNull() ?: "${state.folders.size} thư mục"),
                style = Monika.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (state.folders.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SoftButton("Quét lại", enabled = !state.scanning, onClick = onRescan)
            SoftButton("Thêm thư mục", onClick = onPickFolder)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(view: LibraryView, search: FocusRequester, systems: List<Pair<PcSystem, Int>>) = FlowRow(Modifier.fillMaxWidth().padding(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    SearchBox(view.query, { view.query = it }, search)
    if (systems.size > 1) {
        ChoiceChip("Tất cả", view.system == null) { view.system = null }
        systems.forEach { (s, count) -> ChoiceChip("${s.name} ($count)", view.system == s.id) { view.system = s.id } }
    }
    // Một nút bấm lần lượt qua ba cách xếp, để không lẫn với hàng chọn hệ máy.
    SoftButton("Xếp theo: ${view.sort.label}") { view.sort = LibrarySort.entries[(view.sort.ordinal + 1) % LibrarySort.entries.size] }
}

@Composable
private fun SearchBox(query: String, onQuery: (String) -> Unit, focus: FocusRequester) {
    val c = Monika.colors
    Row(
        Modifier.width(260.dp).height(41.dp).background(c.surface, Radius.pill).border(1.dp, c.track, Radius.pill).padding(start = 14.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(painterResource("icon/ic_fluent_search_24_regular.xml"), null, Modifier.size(18.dp), tint = c.textSecondary)
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) Text("Tìm game", style = Monika.type.body, color = c.textSecondary)
            BasicTextField(query, onQuery, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true, textStyle = Monika.type.body.copy(color = c.text), cursorBrush = SolidColor(c.accentCoral))
        }
        if (query.isNotEmpty()) Box(Modifier.size(30.dp).tap(Radius.pill, label = "Xóa chữ đang tìm") { onQuery("") }, contentAlignment = Alignment.Center) {
            Icon(painterResource("icon/ic_fluent_dismiss_24_regular.xml"), "Xóa chữ đang tìm", Modifier.size(16.dp), tint = c.textSecondary)
        }
    }
}

@Composable
private fun GameGrid(games: List<PcGame>, onOpen: (PcGame) -> Unit, onPlay: (PcGame) -> Unit) {
    val grid = rememberLazyGridState()
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            GridCells.Adaptive(180.dp), state = grid, contentPadding = PaddingValues(end = 16.dp, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(games, key = { it.file.path }) { g -> GameCard(g, { onOpen(g) }, { onPlay(g) }) }
        }
        MonikaScrollbar(rememberScrollbarAdapter(grid))
    }
}

/** Bấm thẻ thì mở trang game; rê chuột thì hiện nút chơi ngay. */
@Composable
private fun GameCard(game: PcGame, onOpen: () -> Unit, onPlay: () -> Unit) {
    val c = Monika.colors
    val hover = remember { MutableInteractionSource() }
    val hovered by hover.collectIsHoveredAsState()
    Box(Modifier.hoverable(hover)) {
        Column(
            Modifier.fillMaxWidth().background(c.surface, Radius.medium).border(1.dp, c.track, Radius.medium)
                .tap(Radius.medium, label = "Mở ${game.title}", onClick = onOpen).padding(12.dp),
        ) {
            SystemArt(game, Modifier.fillMaxWidth().height(150.dp))
            Spacer(Modifier.height(10.dp))
            Text(game.title, style = Monika.type.cardTitle, color = c.text, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(game.system.name, style = Monika.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        // Chỉ dành cho chuột: phím và tay cầm bấm Chơi ở trang game.
        if (hovered) Box(
            Modifier.align(Alignment.TopEnd).padding(18.dp).focusProperties { canFocus = false }.size(40.dp).background(c.surface, Radius.pill)
                .tap(Radius.pill, label = "Chơi ${game.title}", onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource("icon/ic_fluent_play_24_filled.xml"), "Chơi ${game.title}", Modifier.size(20.dp), tint = c.text) }
    }
}

/** Ảnh bìa game; chưa có thì là ô màu ghi tên hệ. */
@Composable
internal fun SystemArt(game: PcGame, modifier: Modifier) = Box(modifier.clip(Radius.thumb).background(primaryGradient()), contentAlignment = Alignment.Center) {
    Text(game.system.id.uppercase(), style = Monika.type.sectionTitle, color = Monika.colors.controlInk)
    RemoteImage(LocalCovers.current?.get(game), Modifier.matchParentSize())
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
