package vn.aow.monika.library

import vn.aow.monika.config.BoxArtConfig
import vn.aow.monika.util.PercentText
import java.io.File
import java.lang.ref.SoftReference
import java.util.concurrent.ConcurrentHashMap

/** Hai việc mạng mà [BoxArts] cần: Android dùng OkHttp ([OkHttpBoxArtWeb]), bản PC dùng máy tải của nó. */
interface BoxArtWeb {
    /** Nội dung chữ của [url]; ném lỗi khi không tải được. */
    fun text(url: String): String
    /** Mã HTTP và Content-Type của [url], không tải nội dung; ném lỗi khi không hỏi được. */
    fun head(url: String): Pair<Int, String?>
}

/**
 * Ảnh bìa theo tên game — cách Daijishō làm: kho libretro-thumbnails đặt tên ảnh đúng theo tên chuẩn No-Intro
 * ("Pokemon - Emerald Version (USA, Europe).png"). Tải danh sách tên của từng hệ máy (1 lần / 30 ngày),
 * khớp gần đúng với tên file / tên trong ROM, rồi dùng thẳng link ảnh. Nguồn tên và ảnh nằm ở config `boxArt`.
 * Dùng khi game KHÔNG có bài trên aow.vn (ưu tiên ảnh bìa Việt hóa của AowVN).
 */
class BoxArts(
    private val web: BoxArtWeb,
    private val dir: File,
    private val config: () -> BoxArtConfig = { BoxArtConfig() },
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** Kho vừa tải danh sách hỏng ở mọi nguồn → chờ [RETRY_MS] mới thử lại. */
    private val failedAt = ConcurrentHashMap<String, Long>()

    /** Danh sách tên đang giữ trong RAM, theo kho; máy thiếu RAM thì tự nhả, lần sau đọc lại từ tệp. */
    private class Loaded(val names: NameIndex, val stamp: Long)
    private val loaded = ConcurrentHashMap<String, SoftReference<Loaded>>()

    private fun stamp(f: File) = f.lastModified() xor (f.length() shl 20)

    private fun saved(repo: String, f: File): List<String>? {
        if (!f.isFile) return null
        val stamp = stamp(f)
        loaded[repo]?.get()?.takeIf { it.stamp == stamp }?.let { return it.names }
        return NameIndex(f.readLines().filter { it.isNotBlank() }).also { loaded[repo] = SoftReference(Loaded(it, stamp)) }
    }

    /** Tên kho libretro theo hệ máy của Monika (config `systems[].thumbnails` ghi đè được). */
    fun reposFor(systemId: String, override: List<String>): List<String> = override.ifEmpty { DEFAULT[systemId].orEmpty() }

    /** Danh sách tên ảnh bìa của 1 kho (đã bỏ đuôi .png). Null = lỗi mạng và chưa có bản lưu. */
    fun names(repo: String): List<String>? {
        val f = File(dir, repo.replace(Regex("[^A-Za-z0-9]+"), "_") + ".txt")
        val cached = saved(repo, f)
        if (cached != null && now() - f.lastModified() < TTL_MS) return cached
        if (failedAt[repo]?.let { now() - it < RETRY_MS } == true) return cached
        val fresh = config().nameSources.ifEmpty { BoxArtConfig().nameSources }.firstNotNullOfOrNull { fetchNames(fill(it, repo, "")) }
        if (fresh == null) { failedAt[repo] = now(); return cached }
        val index = NameIndex(fresh)
        // diag: bỏ qua — không lưu được thì vẫn dùng danh sách vừa tải, lần sau tải lại
        runCatching { dir.mkdirs(); f.writeText(fresh.joinToString("\n")); loaded[repo] = SoftReference(Loaded(index, stamp(f))) }
        return index
    }

    // diag: bỏ qua một nguồn hỏng thì thử nguồn kế, hỏng hết thì chờ rồi thử lại
    private fun fetchNames(url: String): List<String>? = runCatching { parseNames(web.text(url)) }.getOrNull()?.takeIf { it.isNotEmpty() }

    fun url(repo: String, name: String): String = imageUrls(config().imageSources, repo, name).first()

    /**
     * Tên ảnh khớp nhất mà nguồn thật sự có ảnh (danh sách tên rộng hơn kho ảnh), thử cả vài bản cùng game.
     * Không hỏi được vì mạng thì vẫn nhận, để màn hình tự thử lại.
     */
    fun find(repo: String, queries: List<String>, names: List<String>): String? {
        val best = best(queries, names) ?: return null
        val index = NameIndex.of(names)
        val key = GameName(GameNames.cleanName(best))
        val same = index.filterIndexed { i, name -> name != best && index.entries[i].sameKeys(key) }
        return (listOf(best) + same.sortedByDescending(::regionBonus)).take(MAX_PROBES).firstOrNull { exists(repo, it) != false }
    }

    /** true = có ảnh; false = mọi nguồn đều báo không có; null = chưa biết (mất mạng, máy chủ lỗi). */
    private fun exists(repo: String, name: String): Boolean? {
        var unknown = false
        for (url in imageUrls(config().imageSources, repo, name)) {
            // diag: bỏ qua hỏi không được (mất mạng) là chuyện thường, kết quả "chưa biết"
            val reply = runCatching { web.head(url) }.getOrNull()
            // 200 mà là chữ (tệp liên kết trong kho git) thì không phải ảnh.
            if (reply != null && reply.first in 200..299) {
                if (reply.second?.startsWith("text/") != true) return true
            } else if (reply?.first != 404) unknown = true
        }
        return if (unknown) null else false
    }

    companion object {
        private const val TTL_MS = 30L * 24 * 3600 * 1000
        private const val RETRY_MS = 3600L * 1000
        private const val MAX_PROBES = 4
        private val HREF = Regex("""href="([^"/?]+)\.png"""")
        private val SLOT = Regex("""\{(repo_|repo|name)\}""")
        /** Ký tự libretro đổi thành "_" trong tên tệp ảnh. */
        private val ILLEGAL = Regex("""[&*/:`<>?\\|"]""")

        /** Đọc tên từ tệp DAT (mỗi khối `game (` lấy dòng `name` đầu) hoặc trang liệt kê HTML kiểu cũ. */
        fun parseNames(body: String): List<String> {
            if (!body.startsWith("clrmamepro")) return HREF.findAll(body).map { PercentText.decode(it.groupValues[1]) }.toList()
            val names = LinkedHashSet<String>()
            var inGame = false
            body.lineSequence().forEach { line ->
                if (line.startsWith("game (")) inGame = true
                else if (inGame && line.startsWith("\tname \"")) {
                    names += line.substringAfter('"').substringBeforeLast('"').replace(ILLEGAL, "_")
                    inGame = false
                }
            }
            return names.toList()
        }

        private fun fill(template: String, repo: String, name: String) = template
            .replace("{repo_}", PercentText.encode(repo.replace(' ', '_')))
            .replace("{repo}", PercentText.encode(repo))
            .replace("{name}", PercentText.encode(name))

        /** Chỗ duy nhất dựng link ảnh bìa: theo thứ tự nguồn trong config. */
        fun imageUrls(sources: List<String>, repo: String, name: String): List<String> =
            sources.ifEmpty { BoxArtConfig().imageSources }.map { fill(it, repo, name.replace(ILLEGAL, "_")) }

        /** Link ảnh bìa đã lưu (nguồn cũ hay mới) → các link cần thử theo config. Null = không phải ảnh bìa libretro. */
        fun alternatives(sources: List<String>, url: String): List<String>? =
            (sources + BoxArtConfig().imageSources).firstNotNullOfOrNull { parseUrl(it, url) }
                ?.let { (repo, name) -> imageUrls(sources, repo, name) }

        private fun parseUrl(template: String, url: String): Pair<String, String>? {
            val slots = mutableListOf<String>()
            val pattern = StringBuilder()
            var at = 0
            SLOT.findAll(template).forEach { m ->
                pattern.append(Regex.escape(template.substring(at, m.range.first))).append("([^/]+)")
                slots += m.groupValues[1]
                at = m.range.last + 1
            }
            pattern.append(Regex.escape(template.substring(at)))
            val hit = Regex(pattern.toString()).matchEntire(url) ?: return null
            val values = slots.zip(hit.groupValues.drop(1).map { PercentText.decode(it) }).toMap()
            val repo = values["repo"] ?: values["repo_"]?.replace('_', ' ') ?: return null
            return repo to (values["name"] ?: return null)
        }
        private val DEFAULT = mapOf(
            "nds" to listOf("Nintendo - Nintendo DS"),
            "gba" to listOf("Nintendo - Game Boy Advance"),
            "gbc" to listOf("Nintendo - Game Boy Color", "Nintendo - Game Boy"),
            "ps1" to listOf("Sony - PlayStation"),
            "psp" to listOf("Sony - PlayStation Portable"),
        )

        /** Bản phát hành "chuẩn" được ưu tiên; bản hack / thử nghiệm / Nhật bị trừ điểm (vẫn dùng nếu chỉ có nó). */
        private fun regionBonus(name: String): Double {
            val n = name.lowercase()
            var b = 0.0
            if ("(usa" in n) b += 0.06 else if ("europe" in n || "(world" in n) b += 0.05
            if ("(japan)" in n || "(korea)" in n || "(china)" in n) b -= 0.03
            if ("hack" in n || "(beta" in n || "(proto" in n || "(demo" in n || "(alternate" in n || "(sample" in n || "(kiosk" in n) b -= 0.08
            return b
        }

        /** Tên ảnh khớp nhất với các tên của game (ngưỡng cao hơn aow.vn vì kho có hàng nghìn tên gần giống nhau). */
        fun best(names: List<String>, boxarts: List<String>): String? {
            if (names.isEmpty()) return null
            val queries = names.map { GameName(GameNames.cleanName(it)) }.filter { it.keys.isNotEmpty() }
            if (queries.isEmpty()) return null
            var bestName: String? = null
            var bestScore = 0.0
            NameIndex.of(boxarts).entries.forEachIndexed { i, name ->
                val b = boxarts[i]
                val sc = queries.maxOf { q ->
                    val s = GameNames.score(q, name)
                    // Trùng khít cả bộ từ khóa → chắc chắn đúng game.
                    if (s > 0 && q.sameKeys(name)) s + 0.2 else s
                }
                if (sc <= 0) return@forEachIndexed
                val total = sc + regionBonus(b)
                if (total > bestScore) { bestScore = total; bestName = b }
            }
            return bestName?.takeIf { bestScore >= 0.8 }
        }
    }
}
