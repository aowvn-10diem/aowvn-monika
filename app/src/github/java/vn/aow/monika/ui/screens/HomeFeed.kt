package vn.aow.monika.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import vn.aow.monika.AppGraph
import vn.aow.monika.config.HomeSection
import vn.aow.monika.config.SystemDef
import vn.aow.monika.feed.FeedSource
import vn.aow.monika.feed.Post
import vn.aow.monika.library.Game

/** Một danh sách bài của Trang chủ: [posts] = null là chưa có gì (đang tải hoặc đã hỏng). */
internal data class HomeList(val posts: List<Post>? = null, val failed: Boolean = false)

/** Trang chủ chỉ cần thẻ bài: bỏ HTML để không giữ hàng chục bài trong RAM khi đang chơi game. */
private fun List<Post>.withoutHtml() = map { it.copy(contentHtml = "") }

/** Khóa bản lưu của kệ theo nhãn. */
internal fun shelfKey(label: String) = "$HOME_KEY:$label"

/**
 * Tải các danh sách của Trang chủ: mỗi danh sách một lượt gọi feed, chỉ khi mục đó sắp hiện,
 * bản đã lưu hiện trước. Sống theo màn Trang chủ nên cuộn qua lại không gọi lại.
 */
internal class HomeFeed(
    private val source: FeedSource = AppGraph.feed,
    private val now: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : ViewModel() {
    private val lists = mutableStateMapOf<String, HomeList>()
    private val asked = HashMap<String, Long>()

    /** Số lần bấm "Đổi gợi ý", xem [dailyPick]. */
    var dailyShift by mutableIntStateOf(0)

    fun list(key: String): HomeList = lists[key] ?: HomeList()

    /** Gọi lại thoải mái: trong [maxAgeMs] kể từ lượt trước thì không làm gì. */
    fun load(key: String, label: String?, max: Int, maxAgeMs: Long, onFresh: (List<Post>) -> Unit = {}) {
        val last = asked[key]
        if (last != null && now() - last < maxAgeMs) return
        asked[key] = now()
        viewModelScope.launch {
            if (lists[key]?.posts == null) {
                withContext(io) { source.cachedList(key)?.withoutHtml() }?.let { lists[key] = HomeList(it) }
            }
            try {
                val fresh = source.fetchList(key, label, max).withoutHtml()
                lists[key] = HomeList(fresh)
                onFresh(fresh)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Có bản lưu thì giữ; chưa có thì mục này ẩn. Lỗi đã được FeedRepository ghi nhận.
                if (lists[key]?.posts == null) lists[key] = HomeList(failed = true)
            }
        }
    }

    /** Các mục đã ẩn vì tải hỏng được thử lại khi sắp hiện lần sau. */
    fun retryFailed() = lists.filterValues { it.failed }.keys.toList().forEach(::retry)

    /** "Thử lại": quên các lượt đã gọi để mục đang hiện tải lại. */
    fun retry(key: String) {
        asked.remove(key)
        if (lists[key]?.failed == true) lists.remove(key)
    }
}

/** Hệ máy trong Thư viện tính cho một kệ. */
private fun shelfSystems(section: HomeSection, systems: List<SystemDef>): Set<String> =
    section.systems.ifEmpty { systems.filter { section.label in it.labels }.map { it.id } }.toSet()

/**
 * Các kệ hệ máy người chơi hay chơi được đưa lên trước, chỉ đổi chỗ giữa các kệ với nhau;
 * mục khác giữ nguyên vị trí. Chơi ngang nhau thì theo thứ tự khai trong config.
 */
internal fun orderSections(
    sections: List<HomeSection>,
    games: List<Game>,
    systems: List<SystemDef>,
    playCount: (String) -> Int,
): List<HomeSection> {
    val bySystem = games.filter { it.system != null }
        .groupBy { it.system!!.id }
        .mapValues { (_, list) -> list.sumOf { playCount(it.key) } }
    val shelves = sections.filter { it.type == "shelf" }
        .sortedByDescending { s -> shelfSystems(s, systems).sumOf { bySystem[it] ?: 0 } }
        .iterator()
    return sections.map { if (it.type == "shelf") shelves.next() else it }
}

/** "Có trong máy, chưa chơi": game chạy được mà chưa mở lần nào. */
internal fun unplayedGames(games: List<Game>, playCount: (String) -> Int, lastPlayed: (String) -> Long, max: Int): List<Game> =
    games.filter { it.system != null && !it.locked && !it.evicted && playCount(it.key) == 0 && lastPlayed(it.key) == 0L }.take(max)

/**
 * "Hôm nay chơi gì": cùng một ngày ra cùng một bài, sang ngày khác đổi bài; mỗi [shift] là bài kế tiếp
 * nên "Đổi gợi ý" không ra lại bài vừa bỏ. Không lấy bài trong [exclude].
 */
internal fun dailyPick(pool: List<Post>, shelfLabels: Set<String>, exclude: Set<String>, day: Long, shift: Int = 0): Post? {
    val games = pool.filter { p -> p.labels.any { it in shelfLabels } }.distinctBy { it.id }
    val fresh = games.filterNot { it.id in exclude }.ifEmpty { games }
    if (fresh.isEmpty()) return null
    // Đi lần lượt cả danh sách: Random(ngày) cho cùng một số ở các ngày liền nhau khi có 2, 4, 8 bài.
    return fresh.sortedBy { it.id }[(day + shift).mod(fresh.size)]
}
