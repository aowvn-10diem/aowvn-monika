package vn.aow.monika.pc

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import vn.aow.monika.config.HomeSection
import java.io.File
import java.io.IOException

/*
 * Bài viết aow.vn cho Trang chủ. Cùng luật với HomeFeed.kt và FeedRepository.kt của Android; hai tệp đó gắn với
 * ViewModel, Uri và Diagnostics nên chưa dùng thẳng được. Bước tách phần chung sẽ gộp lại.
 */

/** Bài trên Trang chủ: không giữ nội dung bài, bấm vào thì mở trình duyệt. */
@Serializable
data class Post(val id: String, val title: String, val published: String, val url: String, val labels: List<String>, val thumbnail: String? = null)

/** Đọc feed JSON của Blogger. */
class Feed(private val url: String, private val cacheDir: File, private val read: (String) -> String = { Web.read(it, MAX_BYTES).toString(Charsets.UTF_8) }) {
    private fun file(key: String) = File(cacheDir, "feed-${key.hashCode().toUInt().toString(16)}.json")

    fun cached(key: String): List<Post>? = runCatching { file(key).takeIf { it.isFile }?.let { Json.decodeFromString<List<Post>>(it.readText()) } }.getOrNull()

    /** Bản tóm tắt (`summary`) đủ tên, ảnh, nhãn mà nhẹ hơn bản đầy đủ nhiều lần. */
    fun fetch(key: String, label: String?, max: Int): List<Post> {
        val base = url.trimEnd('/').replace("/posts/default", "/posts/summary") + (label?.let { "/-/" + Web.encode(it) } ?: "")
        val posts = parse(read("$base?alt=json&orderby=published&start-index=1&max-results=$max"))
        runCatching { file(key).replaceSafely { it.write(Json.encodeToString(posts)) } }
        return posts
    }

    /** Mọi bài để tìm ảnh bìa cho game trong máy (khoảng 300 bài, 2 đến 3 lượt gọi), dùng lại trong một ngày. Mất mạng thì trả bản cũ. */
    fun index(): List<Post>? {
        val old = cached(INDEX)
        if (old != null && System.currentTimeMillis() - file(INDEX).lastModified() < INDEX_TTL_MS) return old
        val summary = url.trimEnd('/').replace("/posts/default", "/posts/summary")
        val fresh = runCatching {
            buildList {
                for (page in 0 until INDEX_PAGES) {
                    val posts = parse(read("$summary?alt=json&orderby=published&start-index=${page * INDEX_PAGE + 1}&max-results=$INDEX_PAGE"))
                    addAll(posts)
                    if (posts.size < INDEX_PAGE) break
                }
            }
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return old
        runCatching { file(INDEX).replaceSafely { it.write(Json.encodeToString(fresh)) } }
        return fresh
    }

    companion object {
        private const val INDEX = "index"
        private const val INDEX_PAGE = 150
        private const val INDEX_PAGES = 10
        private const val INDEX_TTL_MS = 24L * 3600 * 1000
        private const val MAX_BYTES = 8 * 1024 * 1024

        fun parse(text: String): List<Post> {
            val feed = runCatching { Json.parseToJsonElement(text).jsonObject["feed"] as? JsonObject }.getOrNull() ?: throw IOException("Feed sai định dạng")
            return (feed["entry"] as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::post) }.distinctBy { it.id } // mã bài là khóa của các kệ, trùng là app văng
        }

        private fun post(e: JsonObject): Post? {
            fun text(key: String) = (e[key] as? JsonObject)?.get("\$t")?.jsonPrimitive?.content.orEmpty()
            val link = (e["link"] as? JsonArray).orEmpty().map { it.jsonObject }
                .firstOrNull { it["rel"]?.jsonPrimitive?.content == "alternate" }?.get("href")?.jsonPrimitive?.content ?: return null
            return Post(
                id = text("id").substringAfterLast(".post-"), title = text("title"), published = text("published"), url = link,
                labels = (e["category"] as? JsonArray).orEmpty().mapNotNull { it.jsonObject["term"]?.jsonPrimitive?.content },
                thumbnail = (e["media\$thumbnail"] as? JsonObject)?.get("url")?.jsonPrimitive?.content,
            )
        }
    }
}

/** Một danh sách bài: [posts] null là chưa có gì (đang tải hoặc đã hỏng). */
data class HomeList(val posts: List<Post>? = null, val failed: Boolean = false)

/** Các danh sách của Trang chủ. Mỗi danh sách một lượt gọi, chỉ khi mục đó sắp hiện; bản đã lưu hiện trước. */
class HomeFeed(private val feed: Feed, private val scope: CoroutineScope, private val now: () -> Long = System::currentTimeMillis, private val onError: (Exception) -> Unit = {}) {
    private val lists = mutableStateMapOf<String, HomeList>()
    private val asked = HashMap<String, Long>()

    /** Số lần bấm "Đổi gợi ý". */
    var dailyShift by mutableIntStateOf(0)

    fun list(label: String?): HomeList = lists[key(label)] ?: HomeList()

    /** Gọi lại thoải mái: trong [maxAgeMs] kể từ lượt trước thì không làm gì. */
    fun load(label: String?, max: Int, maxAgeMs: Long) {
        val key = key(label)
        val last = asked[key]
        if (last != null && now() - last < maxAgeMs) return
        asked[key] = now()
        scope.launch {
            if (lists[key]?.posts == null) withContext(Dispatchers.IO) { feed.cached(key) }?.let { lists[key] = HomeList(it) }
            try {
                lists[key] = HomeList(withContext(Dispatchers.IO) { feed.fetch(key, label, max) })
                if (label == null) retryFailed(except = key) // mạng đã có lại
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                runCatching { onError(e) }
                // Có bản lưu thì giữ; chưa có thì mục này báo hỏng.
                if (lists[key]?.posts == null) lists[key] = HomeList(failed = true)
            }
        }
    }

    fun retryFailed(except: String? = null) = lists.filterValues { it.failed }.keys.filter { it != except }.forEach {
        asked.remove(it)
        lists.remove(it)
    }

    private fun key(label: String?) = label ?: "home"
}

/** Kệ hệ máy hay chơi lên trước, chỉ đổi chỗ giữa các kệ với nhau; mục khác giữ nguyên vị trí. */
fun orderSections(sections: List<HomeSection>, games: List<PcGame>, systems: List<PcSystem>, playCount: (PcGame) -> Int): List<HomeSection> {
    val plays = games.groupBy { it.system.id }.mapValues { (_, list) -> list.sumOf(playCount) }
    fun score(s: HomeSection) = s.systems.ifEmpty { systems.filter { s.label in it.labels }.map { it.id } }.sumOf { plays[it] ?: 0 }
    val shelves = sections.filter { it.type == "shelf" }.sortedByDescending(::score).iterator()
    return sections.map { if (it.type == "shelf") shelves.next() else it }
}

/** "Hôm nay chơi gì": cùng một ngày ra cùng một bài; mỗi [shift] là bài kế tiếp. Ưu tiên bài chưa hiện ở trên. */
fun dailyPick(pool: List<Post>, shelfLabels: Set<String>, exclude: Set<String>, day: Long, shift: Int): Post? {
    val games = pool.filter { p -> p.labels.any { it in shelfLabels } }.distinctBy { it.id }
    val fresh = games.filterNot { it.id in exclude }.ifEmpty { games }
    return if (fresh.isEmpty()) null else fresh.sortedBy { it.id }[(day + shift).mod(fresh.size)]
}

/** "Game NDS Việt Hóa" thành "NDS". */
fun shortLabel(label: String): String = label.removePrefix("Game ").removeSuffix(" Việt Hóa").removeSuffix(" Việt Hoá").ifBlank { label }

/** "2026-09-03T05:49:26..." thành "03/09/2026". */
fun formatDate(iso: String): String = iso.take(10).split("-").takeIf { it.size == 3 }?.let { (y, m, d) -> "$d/$m/$y" } ?: iso
