package vn.aow.monika.pc

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import vn.aow.monika.config.HomeConfig
import vn.aow.monika.config.HomeSection
import vn.aow.monika.feed.Thumbs

/** Dữ liệu và việc của Trang chủ. [openPost], [openLabel] mở trình duyệt: bản PC chưa ký số nên không tự tải game. */
class HomeActions(
    val load: (label: String?) -> Unit,
    val retry: () -> Unit,
    val turnOnFeed: () -> Unit,
    val nextDaily: () -> Unit,
    val openPost: (Post) -> Unit,
    val openLabel: (String?) -> Unit,
    val openChannel: (PcChannel) -> Unit,
    /** Mở Thư viện, vào thẳng trang của game nếu có. */
    val openLibrary: (PcGame?) -> Unit,
    val play: (PcGame) -> Unit,
)

class HomeUi(
    val config: HomeConfig,
    /** Đã xếp thứ tự, xem [orderSections]. */
    val sections: List<HomeSection>,
    val feedOn: Boolean,
    val list: (label: String?) -> HomeList,
    val daily: Post?,
    val continueGame: PcGame?,
    val unplayed: List<PcGame>,
    val labels: List<String>,
    val channels: List<PcChannel>,
    val playing: Boolean = false,
)

/** Mục chưa có trên PC (điểm danh, thông báo, ủng hộ) bị bỏ qua, như app Android bỏ qua loại mục chưa biết. */
@Composable
fun HomeScreen(ui: HomeUi, actions: HomeActions) {
    val state = rememberLazyListState()
    val latest = ui.list(null)
    val shelves = ui.sections.filter { it.type == "shelf" && it.label.isNotBlank() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), state, contentPadding = PaddingValues(top = 24.dp, bottom = 32.dp), verticalArrangement = Arrangement.spacedBy(28.dp)) {
            if (!ui.feedOn) item(key = "feed-off") {
                Notice("fluent3d_newspaper", "Xem game Việt hóa mới từ aow.vn", "Monika tải danh sách bài và ảnh từ aow.vn. Tắt lại được trong Cài đặt.", "Bật bài viết", actions.turnOnFeed)
            }
            ui.sections.forEach { section -> section(section, ui, latest, shelves, actions) }
        }
        MonikaScrollbar(rememberScrollbarAdapter(state))
    }
}

private fun LazyListScope.section(section: HomeSection, ui: HomeUi, latest: HomeList, shelves: List<HomeSection>, actions: HomeActions) {
    fun title(default: String) = section.title.ifBlank { default }
    when (section.type) {
        "continue" -> ui.continueGame?.let { game -> item(key = "continue") { ContinueCard(title("Tiếp tục chơi"), game, !ui.playing) { actions.play(game) } } }
        "unplayed" -> if (ui.unplayed.isNotEmpty()) item(key = "unplayed") {
            Shelf(title("Có trong máy, chưa chơi"), "Thư viện", { actions.openLibrary(null) }) {
                items(ui.unplayed, key = { it.file.path }) { g -> GameCover(g) { actions.openLibrary(g) } }
            }
        }
        "community" -> if (ui.channels.isNotEmpty()) item(key = "community") { Community(title("Cộng đồng AowVN"), ui.channels, actions.openChannel) }
        else -> if (ui.feedOn) postSection(section, ui, latest, shelves.indexOf(section), ::title, actions)
    }
}

/** Các mục lấy từ bài viết trên aow.vn, chỉ có khi người chơi bật bài viết. */
private fun LazyListScope.postSection(section: HomeSection, ui: HomeUi, latest: HomeList, position: Int, title: (String) -> String, actions: HomeActions) {
    val hero = ui.config.heroCount
    val size = ui.config.shelfSize
    when (section.type) {
        "hero" -> item(key = "hero") {
            LaunchedEffect(Unit) { actions.load(null) }
            HeroOrNotice(latest, hero, actions)
        }
        "chips" -> if (ui.labels.isNotEmpty()) item(key = "chips") { LabelChips(ui.labels, actions.openLabel) }
        "latest" -> latest.posts.orEmpty().drop(hero).take(size).takeIf { it.isNotEmpty() }?.let { posts ->
            item(key = "latest") { PostShelf(title("Mới đăng"), posts, ShelfStyle.COVER, actions.openPost) { actions.openLabel(null) } }
        }
        "daily" -> ui.daily?.let { post -> item(key = "daily") { DailyCard(title("Hôm nay chơi gì"), post, actions.nextDaily) { actions.openPost(post) } } }
        "shelf" -> {
            val list = ui.list(section.label)
            val empty = list.failed || list.posts?.isEmpty() == true // không có mục nào, không để khung trống
            if (!empty && position in 0 until ui.config.maxShelves) item(key = "shelf:${section.label}") {
                LaunchedEffect(section.label) { actions.load(section.label) }
                PostShelf(title(shortLabel(section.label)), list.posts?.take(size), shelfStyle(section.style, position), actions.openPost) { actions.openLabel(section.label) }
            }
        }
    }
}

@Composable
private fun HeroOrNotice(latest: HomeList, count: Int, actions: HomeActions) {
    val posts = latest.posts
    when {
        !posts.isNullOrEmpty() -> Hero(posts.take(count), actions.openPost)
        latest.failed || posts != null -> Notice("fluent3d_globe_with_meridians", "Chưa tải được bài viết", "Kiểm tra mạng rồi thử lại. Game trong máy vẫn chơi được.", "Thử lại", actions.retry)
        else -> Box(Modifier.padding(horizontal = SIDE).fillMaxWidth().height(HERO_HEIGHT).background(Monika.colors.chip, Radius.hero))
    }
}

private val SIDE = 28.dp
private val HERO_HEIGHT = 340.dp
private val HERO_WIDE = 800.dp

/** Kiểu thẻ của kệ: bìa dọc, ngang 16:9, hoặc hai hàng thẻ nhỏ. Cùng luật xen kẽ với Android. */
enum class ShelfStyle { COVER, WIDE, GRID }

fun shelfStyle(style: String, position: Int): ShelfStyle = when (style) {
    "cover" -> ShelfStyle.COVER
    "wide" -> ShelfStyle.WIDE
    "grid" -> ShelfStyle.GRID
    else -> if (position == 0 || position % 2 == 1) ShelfStyle.WIDE else ShelfStyle.COVER
}

private fun placeholder(seed: String) = if (seed.hashCode() and 1 == 0) primaryGradient() else secondaryGradient()

@Composable
private fun Emoji(name: String, size: Dp) =
    Image(painterResource("emoji/${name.takeIf { EMOJI.matches(it) && HomeUi::class.java.getResource("/emoji/$it.webp") != null } ?: "fluent3d_speech_balloon"}.webp"), null, Modifier.size(size))

/** Tên emoji lấy từ config nên chỉ nhận đúng dạng tên tệp. */
private val EMOJI = Regex("fluent3d_[a-z0-9_]+")

/** Các bài mới nhất. Cửa sổ rộng: một thẻ lớn và bốn thẻ nhỏ, thấy hết không phải lật trang. Hẹp: hàng ngang cuộn được. */
@Composable
private fun Hero(posts: List<Post>, onOpen: (Post) -> Unit) = BoxWithConstraints {
    if (maxWidth >= HERO_WIDE && posts.size >= 5) {
        Row(Modifier.padding(horizontal = SIDE).fillMaxWidth().height(HERO_HEIGHT), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            HeroCard(posts[0], "Mới nhất", Radius.hero, big = true, Modifier.weight(1f).fillMaxHeight()) { onOpen(posts[0]) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                posts.drop(1).take(4).chunked(2).forEach { pair ->
                    Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        pair.forEach { p -> HeroCard(p, null, Radius.medium, big = false, Modifier.weight(1f).fillMaxHeight()) { onOpen(p) } }
                    }
                }
            }
        }
    } else {
        val card = minOf(maxWidth - SIDE * 2, 460.dp)
        LazyRow(contentPadding = PaddingValues(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(posts, key = { it.id }) { p -> HeroCard(p, if (p == posts[0]) "Mới nhất" else null, Radius.large, big = true, Modifier.width(card).height(240.dp)) { onOpen(p) } }
        }
    }
}

@Composable
private fun HeroCard(post: Post, tag: String?, shape: Shape, big: Boolean, modifier: Modifier, onClick: () -> Unit) {
    // Khung chọn vẽ đè lên ảnh nên thấy được trên mọi ảnh bìa.
    Box(modifier.clip(shape).background(placeholder(post.id))) {
        RemoteImage(if (big) Thumbs.sized(post.thumbnail, 1200, 720) else Thumbs.card(post.thumbnail), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(artworkScrim()))
        Column(Modifier.align(Alignment.BottomStart).padding(if (big) 22.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            tag?.let { Tag(it) }
            Text(post.title, style = if (big) Monika.type.sectionTitle else Monika.type.bodyStrong, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(post.labels.firstOrNull()?.let(::shortLabel), formatDate(post.published)).joinToString(" · "),
                style = Monika.type.caption, color = Color.White.copy(alpha = 0.85f), maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Box(Modifier.fillMaxSize().tap(shape, label = "Mở bài ${post.title}", onImage = true, onClick = onClick))
    }
}

@Composable
private fun Tag(text: String) =
    Text(text, Modifier.background(primaryGradient(), Radius.pill).padding(horizontal = 10.dp, vertical = 4.dp), style = Monika.type.caption, color = Monika.colors.controlInk, maxLines = 1)

/** Kệ ngang có nút trái, phải cho chuột. Phím và tay cầm đi thẳng qua các thẻ nên không dừng ở hai nút này. */
@Composable
private fun Shelf(title: String, action: String, onAction: () -> Unit, content: LazyListScope.() -> Unit) {
    val state = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val c = Monika.colors
    fun turn(direction: Int) { scope.launch { state.animateScrollBy(direction * state.layoutInfo.viewportSize.width * 0.8f) } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = SIDE), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = Monika.type.sectionTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Box(Modifier.tap(Radius.pill, label = "$action: $title", onClick = onAction).padding(horizontal = 12.dp, vertical = 7.dp)) {
                Text(action, style = Monika.type.bodyStrong, color = c.textSecondary, maxLines = 1)
            }
            if (state.canScrollForward || state.canScrollBackward) {
                Arrow("Cuộn sang trái", 180f, state.canScrollBackward) { turn(-1) }
                Arrow("Cuộn sang phải", 0f, state.canScrollForward) { turn(1) }
            }
        }
        // Thẻ có viền trống 6 dp để hiện nền khi rê chuột, nên lề ngoài bớt đi chừng đó cho thẳng hàng với tiêu đề.
        LazyRow(state = state, contentPadding = PaddingValues(horizontal = SIDE - CARD_PAD), horizontalArrangement = Arrangement.spacedBy(4.dp), content = content)
    }
}

private val CARD_PAD = 6.dp

@Composable
private fun Arrow(label: String, angle: Float, enabled: Boolean, onClick: () -> Unit) {
    val c = Monika.colors
    Box(
        Modifier.focusProperties { canFocus = false }.size(32.dp).background(c.chip, Radius.pill).tap(Radius.pill, label = label, enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(painterResource("icon/ic_fluent_chevron_right_24_regular.xml"), label, Modifier.size(18.dp).rotate(angle), tint = if (enabled) c.chipText else c.textSecondary.copy(alpha = 0.4f)) }
}

/** @param posts null là đang tải: giữ chỗ đúng chiều cao để các kệ dưới chưa bị tính là sắp hiện. */
@Composable
private fun PostShelf(title: String, posts: List<Post>?, style: ShelfStyle, onOpen: (Post) -> Unit, onAll: () -> Unit) = Shelf(title, "Xem tất cả", onAll) {
    val width = when (style) { ShelfStyle.COVER -> 156.dp; ShelfStyle.WIDE -> 264.dp; ShelfStyle.GRID -> 300.dp }
    val ratio = if (style == ShelfStyle.COVER) 0.8f else 16f / 9f
    when {
        posts == null -> items(6) {
            if (style == ShelfStyle.GRID) Box(Modifier.padding(CARD_PAD).width(width).height(TILE * 2 + 12.dp).background(Monika.colors.chip, Radius.medium))
            else CardFrame(width, ratio, " ", " ", if (style == ShelfStyle.COVER) 2 else 1, null) { Box(Modifier.fillMaxSize().background(Monika.colors.chip)) }
        }
        style == ShelfStyle.GRID -> items(posts.chunked(2), key = { it.first().id }) { pair -> Column { pair.forEach { p -> Tile(p, width) { onOpen(p) } } } }
        else -> items(posts, key = { it.id }) { p ->
            CardFrame(width, ratio, p.title, formatDate(p.published), if (style == ShelfStyle.COVER) 2 else 1, { onOpen(p) }) {
                Box(Modifier.fillMaxSize().background(placeholder(p.id)))
                RemoteImage(if (style == ShelfStyle.COVER) Thumbs.cover(p.thumbnail) else Thumbs.card(p.thumbnail), Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun CardFrame(width: Dp, ratio: Float, title: String, subtitle: String, titleLines: Int, onClick: (() -> Unit)?, image: @Composable () -> Unit) {
    val c = Monika.colors
    Column(Modifier.then(if (onClick != null) Modifier.tap(Radius.medium, label = title, onClick = onClick) else Modifier).padding(CARD_PAD).width(width)) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(Radius.thumb)) { image() }
        Spacer(Modifier.height(8.dp))
        Text(subtitle, style = Monika.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // Luôn giữ đủ số dòng tên để kệ không đổi chiều cao khi cuộn ngang.
        Text(title, style = Monika.type.bodyStrong, color = c.text, minLines = titleLines, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
    }
}

private val TILE = 84.dp

@Composable
private fun Tile(post: Post, width: Dp, onClick: () -> Unit) {
    val c = Monika.colors
    Row(
        Modifier.padding(CARD_PAD).width(width).height(TILE).background(c.surface, Radius.medium).border(1.dp, c.track, Radius.medium)
            .tap(Radius.medium, label = post.title, onClick = onClick).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(68.dp).clip(Radius.thumb).background(placeholder(post.id))) { RemoteImage(Thumbs.sized(post.thumbnail, 240, 240), Modifier.fillMaxSize()) }
        Column(Modifier.weight(1f)) {
            Text(formatDate(post.published), style = Monika.type.caption, color = c.textSecondary, maxLines = 1)
            Text(post.title, style = Monika.type.bodyStrong, color = c.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun GameCover(game: PcGame, onClick: () -> Unit) = CardFrame(156.dp, 0.8f, game.title, game.system.name, 2, onClick) {
    Box(Modifier.fillMaxSize().background(systemGradient(game.system.id)), contentAlignment = Alignment.Center) {
        Emoji("fluent3d_video_game", 72.dp)
        RemoteImage(LocalCovers.current?.get(game), Modifier.fillMaxSize())
    }
}

@Composable
private fun ContinueCard(title: String, game: PcGame, enabled: Boolean, onPlay: () -> Unit) {
    val c = Monika.colors
    Column(Modifier.padding(horizontal = SIDE), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = Monika.type.sectionTitle, color = c.text)
        Row(
            Modifier.fillMaxWidth().background(c.surface, Radius.medium).border(1.dp, c.track, Radius.medium).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(64.dp).clip(Radius.thumb).background(systemGradient(game.system.id)), contentAlignment = Alignment.Center) {
                Emoji("fluent3d_video_game", 40.dp)
                RemoteImage(LocalCovers.current?.get(game), Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(game.title, style = Monika.type.cardTitle, color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(game.system.name, style = Monika.type.caption, color = c.textSecondary, maxLines = 1)
            }
            if (enabled) PrimaryButton("Chơi tiếp", onClick = onPlay) else Text("Đang chơi", style = Monika.type.bodyStrong, color = c.textSecondary)
        }
    }
}

@Composable
private fun DailyCard(title: String, post: Post, onNext: () -> Unit, onOpen: () -> Unit) {
    Column(Modifier.padding(horizontal = SIDE), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = Monika.type.sectionTitle, color = Monika.colors.text, modifier = Modifier.weight(1f))
            SoftButton("Đổi gợi ý", onClick = onNext)
        }
        HeroCard(post, null, Radius.large, big = true, Modifier.fillMaxWidth().height(230.dp), onOpen)
    }
}

/** "Duyệt theo hệ máy": mở trang nhãn trên aow.vn. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LabelChips(labels: List<String>, onPick: (String) -> Unit) {
    val c = Monika.colors
    FlowRow(Modifier.padding(horizontal = SIDE), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEach { label ->
            Box(Modifier.background(c.chip, Radius.pill).tap(Radius.pill, label = "Xem $label trên aow.vn") { onPick(label) }.padding(horizontal = 16.dp, vertical = 9.dp)) {
                Text(shortLabel(label), style = Monika.type.bodyStrong, color = c.chipText, maxLines = 1)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Community(title: String, channels: List<PcChannel>, onOpen: (PcChannel) -> Unit) {
    val c = Monika.colors
    Column(Modifier.padding(horizontal = SIDE), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(title, style = Monika.type.sectionTitle, color = c.text)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            channels.forEach { channel ->
                Row(
                    Modifier.background(c.surface, Radius.pill).border(1.dp, c.track, Radius.pill).tap(Radius.pill, label = "Mở ${channel.name}") { onOpen(channel) }.padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Hình kênh có cái màu tím than, có cái trắng: nền tối thì lót một đốm tím vừa.
                    Box(Modifier.size(32.dp).background(if (c.isDark) Color(0xFF9975FF) else Color.Transparent, Radius.pill), contentAlignment = Alignment.Center) {
                        Emoji(channel.emoji, 24.dp)
                    }
                    Text(channel.name, style = Monika.type.bodyStrong, color = c.text, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun Notice(emoji: String, title: String, detail: String, action: String, onAction: () -> Unit) {
    val c = Monika.colors
    Row(
        Modifier.padding(horizontal = SIDE).fillMaxWidth().background(c.surface, Radius.hero).border(1.dp, c.track, Radius.hero).padding(24.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        Emoji(emoji, 56.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = Monika.type.cardTitle, color = c.text)
            Text(detail, style = Monika.type.body, color = c.textSecondary)
        }
        PrimaryButton(action, onClick = onAction)
    }
}
