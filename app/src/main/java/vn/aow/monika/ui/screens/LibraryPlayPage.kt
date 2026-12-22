package vn.aow.monika.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import vn.aow.monika.ui.theme.LocalGamepadMode
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.FocusDirection
import vn.aow.monika.ui.theme.focusRing
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameInfoResolver
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.theme.ChipBar
import vn.aow.monika.ui.theme.DarkButton
import vn.aow.monika.ui.theme.EmptyState
import vn.aow.monika.ui.theme.GradientButton
import vn.aow.monika.ui.theme.LocalWindowKind
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.Spinner
import vn.aow.monika.ui.theme.WindowKind
import vn.aow.monika.ui.theme.artworkScrim
import vn.aow.monika.ui.theme.dockContentClearance
import vn.aow.monika.ui.theme.primaryGradient

/** Những gì mục "Chơi" cần để vẽ; mỗi bản (GitHub / Play) tự gom từ trạng thái của mình. */
internal class LibraryPlayState(
    /** false = đang quét lần đầu. */
    val loaded: Boolean,
    val games: List<Game>,
    /** Danh sách sau khi lọc và tìm. */
    val shown: List<Game>,
    val lastPlayed: Game?,
    val query: String,
    val filter: String,
    val systemFilter: String?,
    /** Số game của lần cài trước còn cần người dùng xử lý. */
    val lockedCount: Int,
    val hasTasks: Boolean,
)

internal class LibraryPlayActions(
    val onQuery: (String) -> Unit,
    val onFilter: (String) -> Unit,
    val onPickSystem: () -> Unit,
    val onPlay: (Game) -> Unit,
    val onExtract: (Game) -> Unit,
    val onMenu: (Game) -> Unit,
    val onRedownload: (Game) -> Unit,
    val onRequestAccess: () -> Unit,
    val onAddGame: () -> Unit,
)

/** Bản vá tạo thư mục "<tên> (Việt hóa)" — kệ Việt hóa lấy đúng những game đó. */
internal fun isTranslated(g: Game): Boolean =
    g.dir.name.contains("(Việt hóa") || g.meta?.title?.contains("(Việt hóa") == true

private val HeroColumnMaxWidth = 300.dp
private val HeroColumnMinWidth = 232.dp
/** Phần lưới cần để 4 cột còn đủ rộng cho nút "Chơi" (mỗi ô khoảng 112dp). */
private val WideGridMinWidth = 520.dp
private val ShelfTileWidth = 128.dp

/**
 * Mục "Chơi" (V211): bìa "Tiếp tục chơi", kệ ngang, lưới thích ứng.
 * Dọc: bìa to trên đầu lưới. Ngang thấp: bìa thu thành một dải. Ngang rộng: bìa thành cột trái.
 */
@Composable
internal fun LibraryPlayPage(
    state: LibraryPlayState,
    actions: LibraryPlayActions,
    lockedHint: String,
    lockedAction: String,
    emptyMessage: String,
    modifier: Modifier = Modifier,
) {
    val c = Monika.colors
    val context = LocalContext.current
    val kind = LocalWindowKind.current
    val grid = rememberLazyGridState()
    val browsing = state.query.isBlank()
    val hero = state.lastPlayed?.takeIf { browsing }
    val sideHero = hero != null && kind == WindowKind.WIDE
    val bottom = dockContentClearance() + taskBarClearance(state.hasTasks)

    BoxWithConstraints(modifier.fillMaxSize()) {
    // Màn ngang hẹp (840–960dp) thì thu cột bìa, nhường chỗ cho lưới.
    val heroWidth = (maxWidth - WideGridMinWidth).coerceIn(HeroColumnMinWidth, HeroColumnMaxWidth)
        Row(Modifier.fillMaxSize()) {
            if (sideHero) LibraryHero(
                hero!!, { actions.onPlay(hero) },
                Modifier.width(heroWidth).fillMaxHeight().padding(start = 16.dp, bottom = bottom),
            )
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val columns = if (kind == WindowKind.PORTRAIT) (maxWidth / 170.dp).toInt().coerceAtLeast(2)
                    else (maxWidth / 150.dp).toInt().coerceAtLeast(4)
                // Kệ ngang chỉ hiện khi đang xem tất cả và thư viện đủ lớn để kệ không lặp y hệt lưới.
                val shelves = browsing && state.filter == FILTER_ALL && state.games.size > columns
                val recent = if (!shelves) emptyList() else state.games
                    .filter { AppGraph.prefs.lastPlayed(it.key) > 0 && it.key != hero?.key }
                    .sortedByDescending { AppGraph.prefs.lastPlayed(it.key) }.take(10)
                val translated = if (!shelves) emptyList() else state.games.filter(::isTranslated)

                LazyVerticalGrid(
                    GridCells.Fixed(columns), Modifier.fillMaxSize(), grid,
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val full: androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }
                    if (state.lockedCount > 0) item(key = "locked", span = full) {
                        LockedStrip("${state.lockedCount} game từ lần cài trước chưa mở được", lockedHint, lockedAction, actions.onRequestAccess)
                    }
                    if (hero != null && !sideHero) item(key = "hero", span = full) {
                        if (kind == WindowKind.SHORT_LANDSCAPE) LibraryHeroStrip(hero) { actions.onPlay(hero) }
                        else LibraryHero(hero, { actions.onPlay(hero) }, Modifier.fillMaxWidth().height(208.dp))
                    }
                    if (state.games.isNotEmpty()) item(key = "chips", span = full) {
                        ChipBar(
                            listOf(FILTER_ALL, FILTER_RECENT, FILTER_FREQUENT, FILTER_SYSTEM), state.filter,
                            {
                                if (it == FILTER_SYSTEM) (if (state.filter == FILTER_SYSTEM) state.systemFilter else null)?.let { s -> "$s ▾" } ?: "Theo hệ máy ▾"
                                else it
                            },
                            { if (it == FILTER_SYSTEM) actions.onPickSystem() else actions.onFilter(it) },
                            accent = true, contentPadding = PaddingValues(0.dp),
                        )
                    }
                    if (state.games.isNotEmpty()) item(key = "search", span = full) {
                        OutlinedTextField(
                            state.query, actions.onQuery, Modifier.fillMaxWidth().leaveWithUpDown(), singleLine = true, shape = Radius.pill,
                        // Tay cầm đi ngang qua ô tìm thì không bật bàn phím; bấm vào ô mới bật.
                        keyboardOptions = KeyboardOptions(showKeyboardOnFocus = !LocalGamepadMode.current),
                            placeholder = { Text("Tìm game trong máy", style = Monika.type.body, color = c.textSecondary) },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_fluent_search_24_regular), null, Modifier.size(20.dp), tint = c.textSecondary) },
                            trailingIcon = if (state.query.isNotEmpty()) ({
                                Icon(painterResource(R.drawable.ic_fluent_dismiss_24_regular), "Xóa", Modifier.size(20.dp).clickable { actions.onQuery("") }, tint = c.textSecondary)
                            }) else null,
                        )
                    }
                    if (recent.size >= 2) item(key = "shelf-recent", span = full) { Shelf("Chơi gần đây", recent, actions) }
                    if (translated.isNotEmpty()) item(key = "shelf-vh", span = full) { Shelf("Việt hóa", translated, actions) }
                    if (!state.loaded) item(key = "loading", span = full) {
                        Box(Modifier.fillMaxWidth().height(240.dp), Alignment.Center) { Spinner() }
                    } else if (state.games.isEmpty()) item(key = "empty", span = full) {
                        EmptyState(R.drawable.fluent3d_video_game, "Chưa có game", emptyMessage) {
                            LibraryFolderLabel(GameStorage.games(context).absolutePath)
                            GradientButton("Thêm game từ máy", actions.onAddGame, icon = R.drawable.ic_fluent_folder_add_24_regular)
                        }
                    } else item(key = "all", span = full) {
                        Text("Thư viện", style = Monika.type.sectionTitle, color = c.text, modifier = Modifier.padding(top = 4.dp))
                    }
                    if (state.shown.isEmpty() && state.games.isNotEmpty()) item(key = "none", span = full) {
                        Text(
                            when {
                                state.query.isNotBlank() -> "Không có game nào khớp \"${state.query}\"."
                                state.filter == FILTER_RECENT -> "Chưa chơi game nào."
                                state.filter == FILTER_FREQUENT -> "Chơi một game vài lần là nó hiện ở đây."
                                else -> "Không có game."
                            },
                            style = Monika.type.body, color = c.textSecondary, modifier = Modifier.padding(vertical = 24.dp),
                        )
                    }
                    items(state.shown, key = { it.key }) { g -> Tile(g, actions) }
                }
            }
        }
    }
}

/** Ô chữ giữ phím mũi tên để dời con trỏ; lên/xuống phải thoát ra được, không thì tay cầm bị kẹt ở ô tìm. */
@Composable
private fun Modifier.leaveWithUpDown(): Modifier {
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            else -> return@onPreviewKeyEvent false
        }
        if (event.type == KeyEventType.KeyDown) focus.moveFocus(direction)
        true
    }
}

@Composable
private fun Tile(g: Game, actions: LibraryPlayActions) = GameTile(
    g, onPlay = { actions.onPlay(g) }, onExtract = { actions.onExtract(g) }, onMenu = { actions.onMenu(g) },
    onRedownload = { actions.onRedownload(g) }, onRequestAccess = actions.onRequestAccess,
)

@Composable
private fun Shelf(title: String, games: List<Game>, actions: LibraryPlayActions) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = Monika.type.sectionTitle, color = Monika.colors.text)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(games, key = { it.key }) { g -> Box(Modifier.width(ShelfTileWidth)) { Tile(g, actions) } }
        }
    }
}

private fun heroLine(g: Game): String {
    val played = AppGraph.prefs.playTime(g.key)
    return listOfNotNull(g.system?.name, if (played > 0) "đã chơi ${formatPlayTime(played)}" else null).joinToString(" · ")
}

private fun heroCover(g: Game): String? = g.meta?.cover?.takeUnless { GameInfoResolver.isIcon(it) }

/** Bìa "Tiếp tục chơi" to. Nền tối cố định để chữ trắng đọc được cả khi chưa có ảnh bìa. */
@Composable
internal fun LibraryHero(g: Game, onPlay: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clip(Radius.hero).background(Color(0xFF2A292D)).focusRing(Radius.hero).clickable(onClick = onPlay)) {
        heroCover(g)?.let {
            AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
            Box(Modifier.matchParentSize().background(artworkScrim()))
        }
        Column(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("TIẾP TỤC CHƠI", style = Monika.type.caption, color = Monika.colors.accentOrange)
            Text(g.name, style = Monika.type.sectionTitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            ExperimentalTag(gameIsExperimental(g), onDark = true)
            Text(heroLine(g), style = Monika.type.caption, color = Color(0xFFC8C5CB), maxLines = 1, overflow = TextOverflow.Ellipsis)
            GradientButton("Chơi tiếp", onPlay, icon = R.drawable.ic_fluent_play_24_filled, height = 44.dp)
        }
    }
}

/** Điện thoại xoay ngang: "Tiếp tục chơi" thu thành một dải để lưới còn chỗ. */
@Composable
private fun LibraryHeroStrip(g: Game, onPlay: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Radius.medium).background(Color(0xFF2A292D)).focusRing(Radius.medium).clickable(onClick = onPlay).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(48.dp).clip(Radius.thumb).background(primaryGradient())) {
            g.meta?.cover?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        }
        Column(Modifier.weight(1f)) {
            Text("TIẾP TỤC CHƠI", style = Monika.type.caption, color = Monika.colors.accentOrange)
            Text(g.name, style = Monika.type.bodyStrong, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GradientButton("Chơi tiếp", onPlay, icon = R.drawable.ic_fluent_play_24_filled, height = 44.dp)
    }
}

/** Dải cảnh báo mỏng thay cho thẻ lớn đầu trang. */
@Composable
private fun LockedStrip(title: String, hint: String, action: String, onAction: () -> Unit) {
    val c = Monika.colors
    Row(
        Modifier.fillMaxWidth().clip(Radius.medium).background(c.surface).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Monika.type.bodyStrong, color = c.text)
            Text(hint, style = Monika.type.caption, color = c.textSecondary)
        }
        DarkButton(action, onAction)
    }
}
