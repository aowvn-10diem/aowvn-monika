package vn.aow.monika.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import java.time.LocalDate

/** Số bài tải thêm để "Hôm nay chơi gì" có bài mà chọn, vẫn trong một lượt gọi. */
private const val DAILY_POOL = 15

/** Nối cấu hình, bài viết, thư viện và lượt chơi vào [HomeScreen]. */
@Composable
fun HomePage(
    config: PcConfig, library: LibraryState, plays: PlayLog, feed: HomeFeed, feedOn: Boolean,
    turnOnFeed: () -> Unit, openLibrary: (PcGame?) -> Unit, play: (PcGame) -> Unit, browse: (String) -> Unit = { Web.browse(it) },
    pickFolder: () -> Unit = {},
) {
    val home = config.home
    val games = library.games
    val shown = home.heroCount + home.shelfSize
    val maxAge = home.refreshMinutes * 60_000L
    // Tính lại sau mỗi lần quét và mỗi lần chơi xong.
    val sections = remember(games, library.playing) { orderSections(home.sections, games, config.systems) { plays[it].count } }
    val recent = remember(games, library.playing) { games.filter { plays[it].last > 0 }.maxByOrNull { plays[it].last } }
    val unplayed = remember(games, library.playing) { games.filter { plays[it].count == 0 }.take(home.shelfSize) }
    val shelfLabels = remember(home) { home.sections.filter { it.type == "shelf" }.map { it.label }.toSet() }
    val latest = feed.list(null).posts.orEmpty()
    val loadLatest = { feed.load(null, shown + DAILY_POOL, maxAge) }
    HomeScreen(
        HomeUi(
            config = home, sections = sections, feedOn = feedOn, list = feed::list,
            daily = dailyPick(latest, shelfLabels, latest.take(shown).map { it.id }.toSet(), LocalDate.now().toEpochDay(), feed.dailyShift),
            continueGame = recent, unplayed = unplayed, labels = config.systems.flatMap { it.labels }.distinct(),
            channels = config.community.channels, playing = library.playing != null, newcomer = library.folders.isEmpty(),
        ),
        HomeActions(
            load = { label -> if (label == null) loadLatest() else feed.load(label, home.shelfSize, maxAge) },
            retry = { feed.retryFailed(); loadLatest() }, turnOnFeed = turnOnFeed, nextDaily = { feed.dailyShift++ },
            openPost = { browse(it.url) }, openLabel = { browse(labelPage(config.feed.url, it)) }, openChannel = { browse(it.url) },
            openLibrary = openLibrary, play = play, pickFolder = pickFolder,
        ),
    )
}

/** Trang nhãn trên aow.vn; không có nhãn thì trang chủ. */
internal fun labelPage(feedUrl: String, label: String?): String =
    feedUrl.substringBefore("/feeds/") + (label?.let { "/search/label/" + Web.encode(it) } ?: "/")
