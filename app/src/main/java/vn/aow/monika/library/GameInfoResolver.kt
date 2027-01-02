package vn.aow.monika.library

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import vn.aow.monika.feed.FeedRepository
import vn.aow.monika.patch.SeekableSource
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

/**
 * Tự tìm tên + ảnh cho game chưa có thông tin bài viết (game quét trong máy, thêm tay):
 * 1. Đọc ngay trong file game (không cần mạng): NDS → tên + icon 32×32 trong banner; GBA → tên trong header;
 *    JAR → MIDlet-Name + icon trong MANIFEST.
 * 2. Khớp với DANH MỤC toàn bộ bài aow.vn (tải 1 lần/ngày, lưu máy): so tên gần đúng (sai 1-2 chữ vẫn nhận),
 *    ưu tiên bài đúng nhãn hệ máy (NDS/GBA/Java…), phạt bài của hệ khác → lấy ảnh bìa + tên đẹp + link bài.
 * Kết quả lưu vào `filesDir/game-info.json` → mỗi game chỉ tra 1 lần (không khớp thì 3 ngày thử lại,
 * đổi thuật toán [VERSION] thì tra lại hết).
 */
class GameInfoResolver(
    private val context: Context,
    private val feed: FeedRepository,
    private val config: () -> vn.aow.monika.config.MonikaConfig = { vn.aow.monika.AppGraph.config.current },
    /** Nguồn ảnh bìa thứ 2 (kho libretro-thumbnails). Null = tắt. */
    private val boxArts: BoxArts? = null,
) {

    @Serializable
    data class Info(
        val title: String? = null,
        val cover: String? = null,
        val postId: String? = null,
        val postUrl: String? = null,
        /** Đã tra aow.vn xong (có hoặc không có kết quả) lúc nào. 0 = chưa tra được (lỗi mạng). */
        val checkedAt: Long = 0,
        /** Phiên bản thuật toán khớp — tăng [VERSION] là mọi game được tra lại. */
        val v: Int = 0,
        /** Tên / icon đọc trong file game (giữ riêng để lần tra sau không phải đọc lại). */
        val localTitle: String? = null,
        val localIcon: String? = null,
        /** Tra lúc bài viết đang tắt: bật lại thì khớp bài ngay, không chờ [RETRY_MS]. */
        val feedOff: Boolean = false,
    )

    private val file = File(context.filesDir, "game-info.json")
    private val iconDir = File(context.filesDir, "game-icons")
    private val json = Json { ignoreUnknownKeys = true }
    private val ser = MapSerializer(String.serializer(), Info.serializer())
    private val map: MutableMap<String, Info> by lazy {
        runCatching { json.decodeFromString(ser, file.readText()) }.getOrDefault(emptyMap()).toMutableMap()
    }
    private val lock = Mutex()
    private val indexFile = File(context.filesDir, "post-index.json")
    private val postSer = kotlinx.serialization.builtins.ListSerializer(vn.aow.monika.feed.Post.serializer())
    @Volatile private var index: List<vn.aow.monika.feed.Post>? = null

    /** Danh mục bài: bản trên máy nếu còn mới (< 1 ngày), không thì tải lại; mất mạng → dùng bản cũ. */
    suspend fun postIndex(): List<vn.aow.monika.feed.Post>? {
        index?.let { return it }
        val cached = runCatching { json.decodeFromString(postSer, indexFile.readText()) }.getOrNull()
        if (cached != null && System.currentTimeMillis() - indexFile.lastModified() < INDEX_TTL_MS) return cached.also { index = it }
        val fresh = runCatching { feed.fetchIndex() }.getOrNull()
        if (!fresh.isNullOrEmpty()) runCatching { indexFile.writeText(json.encodeToString(postSer, fresh)) }
        return (fresh?.takeIf { it.isNotEmpty() } ?: cached ?: fresh)?.also { index = it }
    }

    /** Tên bài đã tách sẵn của danh mục đang dùng; danh mục đổi thì tách lại. */
    private var titles: Pair<List<vn.aow.monika.feed.Post>, List<GameName>>? = null

    private fun titlesOf(posts: List<vn.aow.monika.feed.Post>): List<GameName> =
        titles?.takeIf { it.first === posts }?.second ?: postNames(posts).also { titles = posts to it }

    /** Tăng mỗi khi có thêm thông tin → Thư viện vẽ lại. */
    val updated = MutableStateFlow(0)

    /** Gắn tên/ảnh đã tìm được vào game. Game tải từ bài viết (đã có ảnh bìa) giữ nguyên. */
    fun apply(g: Game): Game {
        val base = g.meta
        if (base?.cover != null && base.title.isNotBlank()) return g
        val info = synchronized(map) { map[g.key] } ?: return g
        val title = base?.title?.ifBlank { null } ?: info.title
        val meta = (base ?: GameMeta()).copy(
            title = title.orEmpty(),
            cover = base?.cover ?: info.cover,
            postId = base?.postId ?: info.postId,
            postUrl = base?.postUrl ?: info.postUrl,
        )
        return g.copy(name = title ?: g.name, meta = meta)
    }

    private fun needs(g: Game, now: Long): Boolean {
        if (g.system == null || g.locked || g.evicted || g.entry == null) return false
        if (g.meta?.cover != null) return false
        val info = synchronized(map) { map[g.key] } ?: return true
        if (info.v < VERSION || (info.feedOff && feed.isEnabled)) return true
        return info.postId == null && now - info.checkedAt > RETRY_MS
    }

    /** Tra thông tin cho các game còn thiếu (chạy nền, tuần tự, bỏ qua nếu đang chạy). */
    suspend fun resolveAll(games: List<Game>) {
        if (!lock.tryLock()) return
        var changed = 0
        try {
            val now = System.currentTimeMillis()
            var shown = now
            for (g in games.filter { needs(it, now) }.take(MAX_PER_RUN)) {
                val old = synchronized(map) { map[g.key] }
                val info = runCatching { resolve(g, old) }.getOrNull() ?: continue
                synchronized(map) { map[g.key] = info }
                if (info != old) changed++
                // Hiện dần mỗi giây một lần: ghi tệp và vẽ lại sau từng vài game làm thư viện lớn bị giật.
                if (changed > 0 && System.currentTimeMillis() - shown >= SHOW_EVERY_MS) {
                    save(); updated.value++; shown = System.currentTimeMillis()
                }
            }
            if (changed > 0) save()
        } finally {
            lock.unlock()
        }
        // Báo sau khi nhả khóa: màn Thư viện nhận tin này là gọi tra tiếp [MAX_PER_RUN] game sau ngay.
        if (changed > 0) updated.value++
    }

    private suspend fun resolve(g: Game, old: Info?): Info {
        val entry = g.entry!!
        val local = if (old != null && (old.localTitle != null || old.localIcon != null)) Info(title = old.localTitle, cover = old.localIcon) else readLocal(entry)
        // Tên để khớp: tên file/thư mục (thường là tên Việt hóa) + tên trong ROM (NDS/GBA/JAR).
        val fromName = cleanName(if (g.external) entry.nameWithoutExtension else g.meta?.title?.ifBlank { null } ?: g.dir.name)
        val candidates = listOfNotNull(fromName, local?.title?.let(::cleanName))
            // Bỏ tên vô nghĩa ("0001", "rom") — tên file ROM tải về hay chỉ là số.
            .filter { q -> tokens(q).any { t -> t.length >= 2 && t.any(Char::isLetter) } }
            .distinctBy { tokens(it) }
        val posts = postIndex()
        val own = g.system?.labels.orEmpty()
        // Nhãn của các hệ máy khác (bỏ nhãn chung như "Game Android Việt Hóa" của hệ APK — bài nào cũng có).
        val others = config().systems.filter { it.runner != "apk" }.flatMap { it.labels }.toSet() - own.toSet()
        val best = posts?.let { match(candidates, own, it, others, titlesOf(it)) }
        val now = System.currentTimeMillis()
        if (best != null) {
            return Info(
                title = GameMeta.cleanTitle(best.title),
                cover = GameMeta.largeCover(best.thumbnail) ?: local?.cover,
                postId = best.id, postUrl = best.url, checkedAt = now, v = VERSION,
                localTitle = local?.title, localIcon = local?.cover,
            )
        }
        // Mất mạng khi tra lại: giữ nguyên bài đã khớp lần trước.
        if (posts == null && old?.postId != null) return old
        // Không có bài trên aow.vn → ảnh bìa gốc của game từ kho libretro (như Daijishō).
        val sys = g.system
        // Chưa lấy được danh sách tên thì chưa phải "đã tra xong" (names() tự chờ rồi mới tải lại).
        var namesMissing = false
        if (boxArts != null && sys != null) {
            for (repo in boxArts.reposFor(sys.id, sys.thumbnails)) {
                val names = boxArts.names(repo)
                if (names == null) {
                    namesMissing = true
                    continue
                }
                val hit = boxArts.find(repo, candidates, names) ?: continue
                return Info(
                    title = if (g.meta?.title.isNullOrBlank() && (junkName(fromName) || local?.title != null)) cleanName(hit) else null,
                    cover = boxArts.url(repo, hit), checkedAt = now, v = VERSION,
                    localTitle = local?.title, localIcon = local?.cover, feedOff = posts == null && !feed.isEnabled,
                )
            }
        }
        // Nguồn ảnh bìa đang hỏng: giữ ảnh đã tìm được lần trước.
        val kept = old?.takeIf { o -> o.cover?.let { BoxArts.alternatives(config().boxArt.imageSources, it) } != null }
        // Header GBA chỉ chứa 12 ký tự nên tên bị cắt ("THI TRAN TRO"): tên tệp đọc được thì giữ tên tệp.
        val cutTitle = entry.extension.equals("gba", ignoreCase = true) && !junkName(fromName)
        val title = kept?.title ?: local?.title?.takeIf { !cutTitle && (g.external || g.meta == null) }?.let(::pretty)
        // Bài viết tắt (bản Play) là đã tra xong, hẹn lần sau; mất mạng thì lần mở kế tiếp tra lại.
        val off = posts == null && !feed.isEnabled
        return Info(
            title = title, cover = kept?.cover ?: local?.cover, checkedAt = if (!namesMissing && (posts != null || off)) now else 0, v = VERSION,
            localTitle = local?.title, localIcon = local?.cover, feedOff = off,
        )
    }

    /** Tên vô nghĩa như "0001": chỉ có số hoặc chữ lẻ. */
    private fun junkName(name: String) = tokens(name).none { t -> t.length >= 2 && t.any(Char::isLetter) }

    private fun save() = runCatching { synchronized(map) { file.writeText(json.encodeToString(ser, map.toMap())) } }

    // ---------- Đọc thông tin nằm sẵn trong file game ----------

    private fun readLocal(f: File): Info? = runCatching {
        when (f.extension.lowercase()) {
            "nds" -> readNds(f)
            "gba" -> readGba(f)
            "jar" -> readJar(f)
            else -> null
        }
    }.getOrNull()

    /** Tên + icon trong banner của ROM NDS ([NdsBanner]). */
    private fun readNds(f: File): Info? = SeekableSource.of(f).use { src ->
        val banner = NdsBanner.read(src) ?: return@use null
        val cover = banner.icon?.let { saveIcon(f, Bitmap.createBitmap(it, NdsBanner.SIDE, NdsBanner.SIDE, Bitmap.Config.ARGB_8888)) }
        Info(title = banner.title, cover = cover)
    }

    /** Header GBA: tên 12 ký tự ASCII ở 0xA0. */
    private fun readGba(f: File): Info? = RandomAccessFile(f, "r").use { raf ->
        if (raf.length() < 0xC0) return@use null
        val b = ByteArray(12).also { raf.seek(0xA0); raf.readFully(it) }
        val t = String(b, Charsets.US_ASCII).trim('\u0000', ' ')
        Info(title = t.takeIf { s -> s.length >= 3 && s.all { it in ' '..'~' } })
    }

    /** MANIFEST của game Java: MIDlet-Name + MIDlet-Icon (hoặc icon trong MIDlet-1: "Tên, /icon.png, Lớp"). */
    private fun readJar(f: File): Info? = ZipFile(f).use { zip ->
        val mf = zip.getEntry("META-INF/MANIFEST.MF") ?: return@use null
        val attrs = zip.getInputStream(mf).bufferedReader(Charsets.UTF_8).readText()
            .replace("\r\n", "\n").replace("\n ", "").lines()
            .mapNotNull { l -> l.indexOf(':').takeIf { it > 0 }?.let { l.substring(0, it).trim() to l.substring(it + 1).trim() } }.toMap()
        val name = attrs["MIDlet-Name"] ?: attrs["MIDlet-1"]?.substringBefore(',')?.trim()
        val iconPath = (attrs["MIDlet-Icon"]?.takeIf { it.isNotBlank() } ?: attrs["MIDlet-1"]?.split(',')?.getOrNull(1)?.trim())?.trimStart('/')
        val cover = iconPath?.takeIf { it.isNotBlank() }?.let { zip.getEntry(it) }?.let { e ->
            val bytes = zip.getInputStream(e).use { it.readBytes() }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { saveIcon(f, it) }
        }
        Info(title = name?.takeIf { it.isNotBlank() }, cover = cover)
    }

    private fun saveIcon(f: File, bmp: Bitmap): String? = runCatching {
        iconDir.mkdirs()
        val out = File(iconDir, f.path.hashCode().toUInt().toString(16) + ".png")
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        "file://" + out.path
    }.getOrNull()

    companion object {
        private const val RETRY_MS = 3L * 24 * 3600 * 1000
        private const val INDEX_TTL_MS = 24L * 3600 * 1000
        /** Tăng khi đổi cách khớp → tra lại mọi game. */
        const val VERSION = 4
        private const val MAX_PER_RUN = 40
        private const val SHOW_EVERY_MS = 1_000L
        private const val MIN_SCORE = 0.6

        /** Ảnh là icon nhỏ đọc từ file game (vẽ giữa ô, giữ nét pixel) chứ không phải ảnh bìa. */
        fun isIcon(cover: String?) = cover?.startsWith("file://") == true

        /** Phần so tên nằm ở [GameNames] vì bản PC cũng dùng. */
        fun cleanName(s: String): String = GameNames.cleanName(s)
        fun pretty(s: String): String = GameNames.pretty(s)
        fun tokens(s: String): Set<String> = GameNames.tokens(s)
        fun score(query: String, title: String): Double = GameNames.score(query, title)

        /** Chọn bài khớp nhất cho 1 game, xem [GameNames.bestPost]. */
        fun match(names: List<String>, systemLabels: List<String>, posts: List<vn.aow.monika.feed.Post>, otherLabels: Set<String> = emptySet()): vn.aow.monika.feed.Post? =
            match(names, systemLabels, posts, otherLabels, postNames(posts))

        private fun postNames(posts: List<vn.aow.monika.feed.Post>) = posts.map { GameName(GameMeta.cleanTitle(it.title)) }

        private fun match(
            names: List<String>, systemLabels: List<String>, posts: List<vn.aow.monika.feed.Post>, otherLabels: Set<String>, titles: List<GameName>,
        ): vn.aow.monika.feed.Post? =
            GameNames.bestPost(names, systemLabels, otherLabels, titles) { posts[it].labels }?.let(posts::get)
    }
}
