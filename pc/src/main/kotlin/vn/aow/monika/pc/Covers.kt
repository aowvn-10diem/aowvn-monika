package vn.aow.monika.pc

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import vn.aow.monika.feed.Thumbs
import vn.aow.monika.library.BoxArtWeb
import vn.aow.monika.library.BoxArts
import vn.aow.monika.library.GameMeta
import vn.aow.monika.library.GameName
import vn.aow.monika.library.GameNames
import vn.aow.monika.library.NdsBanner
import vn.aow.monika.patch.SeekableSource
import java.io.File
import java.io.RandomAccessFile

/**
 * Ảnh bìa cho game trong Thư viện, cùng luật với `GameInfoResolver` của Android: bài aow.vn khớp tên thì lấy ảnh bài
 * (khi bài viết đang bật), không thì ảnh bìa gốc trong kho libretro-thumbnails (`boxArt` trong config).
 */
class Covers(
    private val file: File, private val boxArts: BoxArts, private val systems: List<PcSystem>,
    private val posts: () -> List<Post>?, private val now: () -> Long = System::currentTimeMillis,
) {
    /** @param url null là đã tìm mà không có. [withPosts]: lúc tìm có xem bài aow.vn. */
    @Serializable
    data class Cover(val url: String? = null, val checked: Long = 0, val withPosts: Boolean = false)

    private val found = mutableStateMapOf<String, Cover>().apply {
        runCatching { if (file.isFile) putAll(Json.decodeFromString<Map<String, Cover>>(file.readText())) }
    }

    operator fun get(game: PcGame): String? = found[key(game)]?.url

    /** Tìm lần lượt cho game còn thiếu; hủy được giữa chừng, lần sau làm tiếp. */
    suspend fun resolve(games: List<PcGame>, feedOn: Boolean) = withContext(Dispatchers.IO) {
        if (games.none { needs(it, feedOn) }) return@withContext
        val list = if (feedOn) runCatching(posts).getOrNull() else null
        // Không lấy được danh sách bài thì giữ ảnh đã có, không tìm lại cả thư viện mỗi lần mở app.
        val missing = games.filter { needs(it, list != null) }
        val titles = list.orEmpty().map { GameName(GameMeta.cleanTitle(it.title)) }
        try {
            for (game in missing) {
                ensureActive()
                // Tệp danh sách tên bị khóa hay ổ đĩa lỗi: game này giữ ô màu, lần mở sau tìm lại.
                runCatching { find(game, list, titles) }.getOrNull()?.let { found[key(game)] = it }
            }
        } finally {
            runCatching { file.replaceSafely { it.write(Json.encodeToString(found.toMap())) } }
        }
    }

    private fun needs(game: PcGame, hasPosts: Boolean): Boolean {
        val old = found[key(game)] ?: return true
        return (hasPosts && !old.withPosts) || (old.url == null && now() - old.checked > RETRY_MS)
    }

    /** Null khi chưa tìm xong được vì mất mạng: lần mở sau tìm lại. */
    private fun find(game: PcGame, posts: List<Post>?, titles: List<GameName>): Cover? {
        val names = names(game)
        val others = systems.filter { it.id != "apk" }.flatMap { it.labels }.toSet() - game.system.labels.toSet()
        if (posts != null) GameNames.bestPost(names, game.system.labels, others, titles) { posts[it].labels }
            ?.let { Thumbs.cover(posts[it].thumbnail) }?.let { return Cover(it, now(), withPosts = true) }
        var offline = false
        for (repo in boxArts.reposFor(game.system.id, game.system.thumbnails)) {
            val list = boxArts.names(repo)
            if (list == null) { offline = true; continue }
            boxArts.find(repo, names, list)?.let { return Cover(boxArts.url(repo, it), now(), posts != null) }
        }
        return if (offline) null else Cover(null, now(), posts != null)
    }

    /** Tên để khớp: tên hiện trên thẻ, tên tệp, tên ghi trong ROM. Bỏ tên vô nghĩa như "0001". */
    private fun names(game: PcGame): List<String> =
        listOfNotNull(game.title, game.file.nameWithoutExtension, game.inZip?.substringAfterLast('/')?.substringBeforeLast('.'), romTitle(game))
            .map(GameNames::cleanName).filter { n -> GameNames.tokens(n).any { it.length >= 2 && it.any(Char::isLetter) } }
            .distinctBy(GameNames::tokens)

    private fun romTitle(game: PcGame): String? = if (game.inZip != null) null else runCatching {
        when (game.file.extension.lowercase()) {
            "nds" -> SeekableSource.of(game.file).use { NdsBanner.read(it)?.title }
            "gba" -> RandomAccessFile(game.file, "r").use { rom ->
                val name = ByteArray(12).also { rom.seek(0xA0); rom.readFully(it) }
                String(name, Charsets.US_ASCII).trim('\u0000', ' ').takeIf { it.length >= 3 && it.all { c -> c in ' '..'~' } }
            }
            else -> null
        }
    }.getOrNull()

    private fun key(game: PcGame) = game.file.absolutePath

    companion object {
        private const val RETRY_MS = 3L * 24 * 3600 * 1000

        val web = object : BoxArtWeb {
            override fun text(url: String) = Web.read(url, MAX_NAMES).toString(Charsets.UTF_8)
            override fun head(url: String) = Web.head(url)
        }
        private const val MAX_NAMES = 32 * 1024 * 1024
    }
}

/** Ảnh bìa đang có; null khi vẽ thử không cần ảnh. */
val LocalCovers = staticCompositionLocalOf<Covers?> { null }
