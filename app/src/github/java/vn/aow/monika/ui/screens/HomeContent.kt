package vn.aow.monika.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import vn.aow.monika.config.CommunityChannel
import vn.aow.monika.config.HomeSection
import vn.aow.monika.feed.Post
import vn.aow.monika.library.Game
import vn.aow.monika.ui.theme.SectionHeader
import vn.aow.monika.ui.theme.SoftPillButton

/** Dữ liệu Trang chủ đã gom sẵn; [HomeContent] chỉ vẽ. */
internal class HomeUi(
    /** Đã sắp kệ theo thói quen chơi, xem [orderSections]. */
    val sections: List<HomeSection>,
    val feedOn: Boolean,
    val heroCount: Int,
    val shelfSize: Int,
    val maxShelves: Int,
    /** Danh sách bài mới nhất, dùng chung cho thẻ lớn và "Mới đăng". */
    val home: HomeList,
    val shelf: (String) -> HomeList,
    val continueGame: Game? = null,
    val unplayed: List<Game> = emptyList(),
    val daily: Post? = null,
    val channels: List<CommunityChannel> = emptyList(),
)

internal class HomeActions(
    val openPost: (Post) -> Unit,
    /** "Xem tất cả" của một kệ; null = xem mọi bài. */
    val openShelf: (String?) -> Unit,
    val openLibrary: () -> Unit,
    val playGame: (Game) -> Unit,
    val openGame: (Game) -> Unit,
    /** "Đổi gợi ý" ở "Hôm nay chơi gì". */
    val nextDaily: () -> Unit,
    val openChannel: (CommunityChannel) -> Unit,
    /** Mục bài mới nhất sắp hiện. */
    val loadHome: () -> Unit,
    /** Kệ theo nhãn sắp hiện. */
    val loadShelf: (String) -> Unit,
)

/** Các mục có sẵn của Trang chủ mà màn chính tự cung cấp. */
internal class HomeSlots(
    val header: @Composable () -> Unit = {},
    val warning: @Composable () -> Unit = {},
    /** Bài đang tắt, hoặc chưa tải được. */
    val feedNotice: @Composable () -> Unit = {},
    val support: @Composable () -> Unit = {},
    val checkin: @Composable () -> Unit = {},
    val chips: @Composable () -> Unit = {},
    /** Mời bật thông báo bài mới; tự ẩn khi không cần. */
    val notify: @Composable () -> Unit = {},
)

private const val FEED_OFF_SECTION = "feed-off"

/** Mục lấy từ game trong máy, không cần bài viết. */
private val OWN_GAME_SECTIONS = setOf("continue", "unplayed")

@Composable
internal fun HomeContent(
    ui: HomeUi,
    actions: HomeActions,
    slots: HomeSlots,
    bottomClearance: Dp,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
) {
    val gap = Modifier.padding(top = 8.dp)
    val latest = ui.home.posts.orEmpty().drop(ui.heroCount)
    val shelves = ui.sections.filter { it.type == "shelf" && it.label.isNotBlank() }
    LazyColumn(modifier.fillMaxSize(), state, contentPadding = PaddingValues(bottom = bottomClearance)) {
        item(key = "header") { slots.header(); slots.warning() }
        // Bài viết đang tắt: game có trong máy đứng đầu trang, lời mời bật bài viết đứng sau.
        val sections = if (ui.feedOn) ui.sections else {
            val (mine, rest) = ui.sections.partition { it.type in OWN_GAME_SECTIONS }
            mine + HomeSection(FEED_OFF_SECTION) + rest
        }
        sections.forEach { section ->
            when (section.type) {
                FEED_OFF_SECTION -> item(key = "feed-off") { slots.feedNotice() }
                "hero" -> if (ui.feedOn) item(key = "hero") {
                    LaunchedEffect(Unit) { actions.loadHome() }
                    val posts = ui.home.posts
                    when {
                        !posts.isNullOrEmpty() -> HomeHero(posts.take(ui.heroCount), actions.openPost)
                        ui.home.failed || posts != null -> slots.feedNotice()
                        else -> HeroPlaceholder()
                    }
                }
                "latest" -> if (ui.feedOn && latest.isNotEmpty()) item(key = "latest") {
                    Box(gap) {
                        PostShelf(section.title.ifBlank { "Mới đăng" }, latest.take(ui.shelfSize), ShelfStyle.COVER, actions.openPost) { actions.openShelf(null) }
                    }
                }
                "shelf" -> if (ui.feedOn) {
                    val position = shelves.indexOf(section)
                    if (position in 0 until ui.maxShelves) {
                        val list = ui.shelf(section.label)
                        // Kệ hỏng hoặc rỗng thì không có mục nào, không để khung trống.
                        if (!list.failed && list.posts?.isEmpty() != true) item(key = "shelf:" + section.label) {
                            LaunchedEffect(section.label) { actions.loadShelf(section.label) }
                            val title = section.title.ifBlank { shortLabel(section.label) }
                            val style = shelfStyle(section.style, position)
                            Box(gap) {
                                val posts = list.posts
                                if (posts == null) ShelfPlaceholder(title, style)
                                else PostShelf(title, posts.take(ui.shelfSize), style, actions.openPost) { actions.openShelf(section.label) }
                            }
                        }
                    }
                    if (position >= 0 && position == ui.maxShelves - 1 && shelves.size > ui.maxShelves) item(key = "all-shelves") {
                        Box(gap.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            SoftPillButton("Xem tất cả hệ máy", { actions.openShelf(null) })
                        }
                    }
                }
                "continue" -> ui.continueGame?.let { game ->
                    item(key = "continue") {
                        androidx.compose.foundation.layout.Column(gap) {
                            SectionHeader(section.title.ifBlank { "Tiếp tục chơi" }, "Thư viện", actions.openLibrary)
                            Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { ContinueCard(game) { actions.playGame(game) } }
                        }
                    }
                }
                "daily" -> if (ui.feedOn) ui.daily?.let { post ->
                    item(key = "daily") {
                        Box(gap) { DailyCard(section.title.ifBlank { "Hôm nay chơi gì" }, post, actions.nextDaily) { actions.openPost(post) } }
                    }
                }
                "unplayed" -> if (ui.unplayed.isNotEmpty()) item(key = "unplayed") {
                    Box(gap) {
                        GameShelf(section.title.ifBlank { "Có trong máy, chưa chơi" }, ui.unplayed, actions.openGame, actions.openLibrary)
                    }
                }
                "community" -> if (ui.channels.isNotEmpty()) item(key = "community") {
                    Box(gap) { CommunityRow(section.title.ifBlank { "Cộng đồng AowVN" }, ui.channels, actions.openChannel) }
                }
                "support" -> item(key = "support") { Box(gap.padding(horizontal = 16.dp, vertical = 8.dp)) { slots.support() } }
                "checkin" -> item(key = "checkin") { slots.checkin() }
                "notify" -> if (ui.feedOn) item(key = "notify") { slots.notify() }
                // Chip mở danh sách bài theo hệ máy; bài viết tắt thì bấm vào chỉ gặp trang trống.
                "chips" -> if (ui.feedOn) item(key = "chips") { Box(Modifier.padding(top = 12.dp)) { slots.chips() } }
            }
        }
    }
}
