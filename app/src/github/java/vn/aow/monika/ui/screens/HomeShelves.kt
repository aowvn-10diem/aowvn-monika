package vn.aow.monika.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import vn.aow.monika.R
import vn.aow.monika.config.CommunityChannel
import vn.aow.monika.feed.Post
import vn.aow.monika.feed.Thumbs
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameInfoResolver
import vn.aow.monika.ui.theme.LocalWindowKind
import vn.aow.monika.ui.theme.Monika
import vn.aow.monika.ui.theme.Radius
import vn.aow.monika.ui.theme.SectionHeader
import vn.aow.monika.ui.theme.SoftPillButton
import vn.aow.monika.ui.theme.Tag
import vn.aow.monika.ui.theme.WindowKind
import vn.aow.monika.ui.theme.artworkScrim
import vn.aow.monika.ui.theme.pressable
import vn.aow.monika.ui.theme.primaryGradient
import vn.aow.monika.ui.theme.secondaryGradient

/** Cỡ các mục theo kiểu màn: ngang thấp thì thấp và hẹp hơn để vẫn thấy được mục kế. */
private class HomeSizes(val heroHeight: Dp, val heroPage: PageSize, val card: Dp, val wideCard: Dp, val tile: Dp, val dailyHeight: Dp)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun homeSizes(): HomeSizes = when (LocalWindowKind.current) {
    WindowKind.PORTRAIT -> HomeSizes(300.dp, PageSize.Fill, 136.dp, 256.dp, 264.dp, 208.dp)
    WindowKind.SHORT_LANDSCAPE -> HomeSizes(180.dp, PageSize.Fixed(440.dp), 108.dp, 216.dp, 240.dp, 168.dp)
    WindowKind.WIDE -> HomeSizes(300.dp, PageSize.Fixed(520.dp), 152.dp, 288.dp, 288.dp, 240.dp)
}

/** Kiểu thẻ của một kệ: bìa dọc, ngang 16:9, hoặc hai hàng thẻ nhỏ. */
internal enum class ShelfStyle { COVER, WIDE, GRID }

/** [style] trong config, không khai thì tự xen kẽ theo vị trí kệ (kệ đầu, rồi các kệ lẻ: thẻ ngang). */
internal fun shelfStyle(style: String, position: Int): ShelfStyle = when (style) {
    "cover" -> ShelfStyle.COVER
    "wide" -> ShelfStyle.WIDE
    "grid" -> ShelfStyle.GRID
    else -> if (position == 0 || position % 2 == 1) ShelfStyle.WIDE else ShelfStyle.COVER
}

/** Nền khi bài chưa có ảnh hoặc ảnh đang tải. */
@Composable
private fun placeholderBrush(seed: String) = if (seed.hashCode() and 1 == 0) primaryGradient() else secondaryGradient()

/** Thẻ lớn: các bài mới nhất, vuốt ngang; tự chuyển mỗi 4 giây trừ khi đang vuốt hoặc máy tắt hiệu ứng. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun HomeHero(posts: List<Post>, onOpen: (Post) -> Unit) {
    val sizes = homeSizes()
    val pager = rememberPagerState { posts.size }
    val motion = Monika.motion
    val dragging by pager.interactionSource.collectIsDraggedAsState()
    LaunchedEffect(posts.size, dragging, motion.enabled) {
        if (posts.size < 2 || dragging || !motion.enabled) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.delay(4_000)
            // Màn rộng: các trang cuối không cuộn tới mép trái được nên currentPage không bao giờ tới bài cuối.
            val next = if (pager.canScrollForward) pager.currentPage + 1 else 0
            pager.animateScrollToPage(next, animationSpec = androidx.compose.animation.core.tween(motion.slow * 2, easing = motion.easing))
        }
    }
    HorizontalPager(
        pager, Modifier.fillMaxWidth().padding(vertical = 8.dp), pageSize = sizes.heroPage,
        pageSpacing = 12.dp, contentPadding = PaddingValues(horizontal = 16.dp),
    ) { i ->
        val p = posts[i]
        val interaction = remember { MutableInteractionSource() }
        Box(
            Modifier.fillMaxWidth().height(sizes.heroHeight)
                .pressable(interaction, { onOpen(p) }, target = 0.98f, shape = Radius.hero)
                .clip(Radius.hero).background(placeholderBrush(p.id)),
        ) {
            AsyncImage(Thumbs.hero(p.thumbnail), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(artworkScrim()))
            Column(Modifier.align(Alignment.BottomStart).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Tag(if (i == 0) "Mới nhất" else "Bài mới", accent = true)
                Text(p.title, style = Monika.type.sectionTitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(p.labels.firstOrNull()?.let(::shortLabel), formatDate(p.published)).joinToString(" · "),
                    style = Monika.type.caption, color = Color.White.copy(alpha = 0.85f), maxLines = 1,
                )
            }
            Row(Modifier.align(Alignment.TopEnd).padding(16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(posts.size) { dot ->
                    Box(Modifier.size(if (dot == pager.currentPage) 8.dp else 6.dp).clip(Radius.pill).background(Color.White.copy(alpha = if (dot == pager.currentPage) 1f else 0.5f)))
                }
            }
        }
    }
}

@Composable
internal fun HeroPlaceholder() {
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(homeSizes().heroHeight)
            .clip(Radius.hero).background(Monika.colors.chip),
    )
}

/** Giữ chỗ cho kệ đang tải: có chiều cao thật để các kệ phía dưới chưa bị tính là sắp hiện. */
@Composable
internal fun ShelfPlaceholder(title: String, style: ShelfStyle) {
    val sizes = homeSizes()
    val block = Modifier.clip(Radius.medium).background(Monika.colors.chip)
    Column {
        SectionHeader(title)
        LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(12.dp), userScrollEnabled = false) {
            items(6) {
                when (style) {
                    ShelfStyle.COVER -> Box(Modifier.width(sizes.card).aspectRatio(0.8f).then(block))
                    ShelfStyle.WIDE -> Box(Modifier.width(sizes.wideCard).aspectRatio(16f / 9f).then(block))
                    ShelfStyle.GRID -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(2) { Box(Modifier.width(sizes.tile).height(TileHeight).then(block)) }
                    }
                }
            }
        }
        if (style != ShelfStyle.GRID) Spacer(Modifier.height(TextBlockHeight))
    }
}

/** Chỗ cho phần chữ dưới ảnh bìa khi kệ còn đang tải. */
private val TextBlockHeight = 72.dp
private val TileHeight = 88.dp
private val ShelfPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 2.dp)

@Composable
internal fun PostShelf(title: String, posts: List<Post>, style: ShelfStyle, onOpen: (Post) -> Unit, onAll: () -> Unit) {
    val sizes = homeSizes()
    Column {
        SectionHeader(title, "Xem tất cả", onAll)
        LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            when (style) {
                ShelfStyle.COVER -> items(posts, key = { it.id }) { p ->
                    Cover(sizes.card, 0.8f, Thumbs.cover(p.thumbnail), p.id, p.title, formatDate(p.published)) { onOpen(p) }
                }
                ShelfStyle.WIDE -> items(posts, key = { it.id }) { p ->
                    Cover(sizes.wideCard, 16f / 9f, Thumbs.card(p.thumbnail), p.id, p.title, formatDate(p.published), titleLines = 1) { onOpen(p) }
                }
                ShelfStyle.GRID -> items(posts.chunked(2), key = { it.first().id }) { pair ->
                    Column(Modifier.width(sizes.tile), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { p -> Tile(p) { onOpen(p) } }
                    }
                }
            }
        }
    }
}

/** Thẻ nhỏ của kệ hai hàng: ảnh vuông bên trái, ngày và tên bên phải. */
@Composable
private fun Tile(post: Post, onClick: () -> Unit) {
    val c = Monika.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = TileHeight).pressable(interaction, onClick, target = 0.97f, shape = Radius.medium)
            .clip(Radius.medium).background(c.surface).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(72.dp).clip(Radius.small).background(placeholderBrush(post.id))) {
            AsyncImage(Thumbs.cover(post.thumbnail), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f)) {
            Text(formatDate(post.published), style = Monika.type.caption, color = c.textSecondary, maxLines = 1)
            Text(post.title, style = Monika.type.bodyStrong, color = c.text, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun GameShelf(title: String, games: List<Game>, onOpen: (Game) -> Unit, onAll: () -> Unit) {
    val width = homeSizes().card
    Column {
        SectionHeader(title, "Thư viện", onAll)
        LazyRow(contentPadding = ShelfPadding, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(games, key = { it.key }) { g ->
                val cover = g.meta?.cover?.takeUnless { GameInfoResolver.isIcon(it) }
                Cover(width, 0.8f, cover, g.key, g.name, g.system?.name.orEmpty(), game = g) { onOpen(g) }
            }
        }
    }
}

/**
 * Một ô của kệ: ảnh, một dòng phụ, rồi tên tối đa hai dòng. Dòng phụ nằm trên tên để các ô thẳng hàng
 * mà không có khoảng trống giữa tên một dòng và dòng phụ.
 */
@Composable
private fun Cover(width: Dp, ratio: Float, image: String?, seed: String, title: String, subtitle: String, titleLines: Int = 2, game: Game? = null, onClick: () -> Unit) {
    val c = Monika.colors
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(width).pressable(interaction, onClick, target = 0.97f, shape = Radius.medium)) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio).clip(Radius.medium).background(if (game == null) placeholderBrush(seed) else systemGradient(game.system, c))) {
            if (image == null && game != null) CoverPlaceholder(game, waiting = false, Modifier.align(Alignment.Center).padding(8.dp))
            else if (image == null) Box(Modifier.align(Alignment.Center)) { Emoji("fluent3d_video_game", width / 2) }
            else AsyncImage(image, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.padding(top = 8.dp)) {
            Text(subtitle, style = Monika.type.caption, color = c.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Luôn giữ chỗ đủ số dòng tên để kệ không đổi chiều cao khi vuốt ngang.
            Text(title, style = Monika.type.bodyStrong, color = c.text, minLines = titleLines, maxLines = titleLines, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Hôm nay chơi gì": thẻ ngang lớn lấy ảnh bài làm nền, đổi mỗi ngày hoặc bằng nút "Đổi gợi ý". */
@Composable
internal fun DailyCard(title: String, post: Post, onNext: () -> Unit, onOpen: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column {
        // Nút nằm ngoài thẻ để tay cầm đi tới được cả hai.
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeader(title, modifier = Modifier.weight(1f))
            SoftPillButton("Đổi gợi ý", onNext, R.drawable.ic_fluent_arrow_sync_24_regular, Modifier.padding(end = 16.dp))
        }
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(homeSizes().dailyHeight)
                .pressable(interaction, onOpen, target = 0.98f, shape = Radius.large)
                .clip(Radius.large).background(placeholderBrush(post.id)),
        ) {
            AsyncImage(Thumbs.hero(post.thumbnail), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.fillMaxSize().background(artworkScrim()))
            Column(Modifier.align(Alignment.BottomStart).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                post.labels.firstOrNull()?.let { Tag(shortLabel(it), onDark = true) }
                Text(post.title, style = Monika.type.sectionTitle, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Điểm danh gọn một dòng. */
@Composable
internal fun CheckinLine(streak: Int, progress: Int, onClick: () -> Unit) {
    val c = Monika.colors
    val interaction = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).heightIn(min = 48.dp)
            .pressable(interaction, onClick).clip(Radius.pill).background(c.surface).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Emoji("fluent3d_fire", 20.dp)
        Text(
            "Điểm danh · chuỗi $streak ngày · $progress/14", style = Monika.type.caption.copy(fontWeight = Monika.type.bodyStrong.fontWeight),
            color = c.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        Text("Nhận", style = Monika.type.caption.copy(fontWeight = Monika.type.bodyStrong.fontWeight), color = c.accentCoral)
    }
}

/** Cộng đồng ở cuối trang: mỗi kênh một viên gọn. */
@Composable
internal fun CommunityRow(title: String, channels: List<CommunityChannel>, onOpen: (CommunityChannel) -> Unit) {
    val c = Monika.colors
    Column {
        SectionHeader(title)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(channels, key = { it.id }) { channel ->
                val interaction = remember { MutableInteractionSource() }
                Row(
                    Modifier.pressable(interaction, { onOpen(channel) }).clip(Radius.pill).background(c.surface)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Hình "hai người" của Group Facebook màu tím than: nền tối thì lót một đốm sáng cho thấy hình.
                    Box(
                        Modifier.size(32.dp).clip(Radius.pill).background(if (c.isDark) Color.White.copy(alpha = 0.85f) else Color.Transparent),
                        contentAlignment = Alignment.Center,
                    ) { Emoji(channel.emoji, 24.dp) }
                    Text(channel.name, style = Monika.type.bodyStrong, color = c.text, maxLines = 1)
                }
            }
        }
    }
}
