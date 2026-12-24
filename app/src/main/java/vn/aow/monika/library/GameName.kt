package vn.aow.monika.library

import java.text.Normalizer

/**
 * Tên đã tách sẵn thành từ khóa để so khớp nhiều lần. Một kho ảnh bìa có hàng nghìn tên; tách lại cho từng game
 * làm Thư viện 500 game chạy hết công suất một nhân CPU trong nhiều phút.
 */
internal class GameName(clean: String) {
    /** Một từ khóa (chỉ gồm a-z, 0-9) và tập ký tự của nó, để loại nhanh hai từ khác hẳn nhau trước khi so từng chữ. */
    data class Word(val text: String) {
        private val letters: Long = text.fold(0L) { set, c -> set or (1L shl (if (c in 'a'..'z') c - 'a' else 26 + (c - '0'))) }
        val hasDigit get() = letters ushr 26 != 0L

        /** Sai tối đa [edits] chữ thì tập ký tự lệch nhau nhiều nhất hai lần số đó. */
        fun mayDifferBy(edits: Int, other: Word) = java.lang.Long.bitCount(letters xor other.letters) <= 2 * edits
    }

    /** Từ khóa theo đúng thứ tự trong tên. */
    val words: List<Word> = GameNames.tokenList(clean).map(::Word)
    /** Từ khóa không trùng nhau. Danh sách ngắn (vài từ) nên không cần tập băm. */
    val keys: List<Word> = words.distinct()
    /** Hai từ liền nhau ghép lại: "Mega Man" ≈ "Megaman". */
    val joined: List<Word> = words.zipWithNext { x, y -> Word(x.text + y.text) }

    fun sameKeys(other: GameName) = keys.size == other.keys.size && other.keys.containsAll(keys)
}

/** Danh sách tên ảnh bìa kèm [entries] đã tách sẵn, chỉ tách khi có người hỏi tới. */
internal class NameIndex(private val names: List<String>) : List<String> by names {
    val entries: List<GameName> by lazy { names.map { GameName(GameNames.cleanName(it)) } }

    override fun equals(other: Any?) = names == other
    override fun hashCode() = names.hashCode()
    override fun toString() = names.toString()

    companion object {
        fun of(names: List<String>): NameIndex = names as? NameIndex ?: NameIndex(names)
    }
}

/** Dọn và so tên game. Kotlin thuần: bản PC biên dịch thẳng tệp này. */
object GameNames {
    private val STOP = setOf(
        "game", "viet", "hoa", "the", "of", "a", "an", "and", "ban", "full", "rom", "nds", "gba", "gbc", "gb", "psp", "ps1", "jar", "java",
        "usa", "europe", "japan", "eur", "jpn", "en", "vn", "v", "version", "fan", "hot", "moi", "sieu", "100", "pc", "android", "ios",
    )
    private val ROMAN = mapOf("ii" to "2", "iii" to "3", "iv" to "4")

    // Dựng một lần: các hàm dưới chạy cho hàng nghìn tên ảnh bìa.
    private val NUMBER_PREFIX = Regex("""^\s*\d{3,5}\s*[-–]\s*""")
    private val DASH = Regex("""\s+[-–]\s+(?=\p{L})""")
    private val BRACKETS = Regex("""[\[(][^\])]*[\])]""")
    private val VERSION_MARK = Regex("""(?i)\bv\d+(\s\d+)*\b""")
    private val SPACES = Regex("""\s+""")
    private val MARKS = Regex("""\p{M}+""")
    private val NOT_WORD = Regex("""[^a-z0-9]+""")

    /** "1234 - Pokemon_Fire_Red (USA) [v1.1]" → "Pokemon Fire Red". */
    fun cleanName(s: String): String = GameMeta.cleanTitle(
        // Tên file dạng "Pokemon - HeartGold Version": " - " là 1 phần tên, không phải phần mô tả như tiêu đề bài.
        s.replace('_', ' ').replace('.', ' ')
            .replace(NUMBER_PREFIX, "")
            .replace(DASH, " ")
            .replace(BRACKETS, " ")
            .replace(VERSION_MARK, " ")
    ).replace(SPACES, " ").trim()

    /** Chữ HOA toàn bộ → Viết Hoa Đầu Từ. */
    fun pretty(s: String): String = if (s.any { it.isLowerCase() }) s
    else s.lowercase().split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

    fun tokens(s: String): Set<String> = tokenList(s).toSet()

    internal fun tokenList(s: String): List<String> =
        Normalizer.normalize(s.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
            .replace(MARKS, "").lowercase()
            .split(NOT_WORD).map { ROMAN[it] ?: it }.filter { it.isNotEmpty() && it !in STOP }

    /** 2 từ coi là giống nhau: trùng hẳn, hoặc từ dài sai 1 chữ (≥5 ký tự) / 2 chữ (≥8) — "Plantium" ≈ "Platinum". Số phải trùng hẳn. */
    private fun same(x: GameName.Word, y: GameName.Word): Boolean {
        val a = x.text
        val b = y.text
        if (a == b) return true
        if (x.hasDigit || y.hasDigit) return false
        val n = minOf(a.length, b.length)
        val limit = when { n >= 8 -> 2; n >= 5 -> 1; else -> return false }
        if (kotlin.math.abs(a.length - b.length) > limit) return false
        return x.mayDifferBy(limit, y) && levenshtein(a, b) <= limit
    }

    private fun levenshtein(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1).also { it[0] = i }
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    /**
     * Điểm khớp tên game ↔ tên bài (0..1): chủ yếu là tỉ lệ từ khóa của tên game có trong tên bài (phải ≥ 60%),
     * cộng độ trùng 2 chiều để bài đúng game xếp trên bài tổng hợp / bản mod.
     */
    fun score(query: String, title: String): Double = score(GameName(query), GameName(title))

    internal fun score(query: GameName, title: GameName): Double {
        val q = query.keys
        if (q.isEmpty() || (q.size == 1 && q.first().text.length < 4)) return 0.0
        val t = title.keys
        if (t.isEmpty()) return 0.0
        // "Mega Man" ≈ "Megaman": ghép 2 từ liền nhau của mỗi bên để so.
        val joinedHits = query.joined.flatMapIndexed { i, both -> if (both in t) listOf(query.words[i], query.words[i + 1]) else emptyList() }
        val hit = q.count { a -> a in joinedHits || t.any { b -> same(a, b) } || title.joined.any { b -> same(a, b) } }
        val recall = hit.toDouble() / q.size
        // Tên file dài hơn tên bài ("Ghost Trick Phantom Detective" ↔ "Ghost Trick"): đủ mọi từ của tên bài (≥ 2 từ) cũng tính là khớp.
        val hitT = t.count { b -> q.any { a -> same(a, b) } }
        val cover = if (t.size >= 2 && hitT == t.size) 1.0 else 0.0
        if (hit == 0 || maxOf(recall, cover) < 0.6) return 0.0
        // Tên 1 từ ("Pokemon") chỉ khớp bài tên cũng ngắn — tránh gắn bừa ảnh 1 bài Pokemon bất kỳ.
        if (q.size == 1 && t.size > 2) return 0.0
        val dice = 2.0 * hit / (q.size + t.size)
        return maxOf(recall, cover) * 0.7 + dice * 0.3
    }

    /**
     * Vị trí bài khớp nhất cho 1 game, [titles] là tên các bài. Bài có nhãn đúng hệ máy +0.15; bài mang nhãn của hệ máy KHÁC
     * ([otherLabels]) −0.5. Ngưỡng 0.62 → thà để trống còn hơn gắn nhầm ảnh.
     */
    internal fun bestPost(
        names: List<String>, systemLabels: List<String>, otherLabels: Set<String>, titles: List<GameName>, labels: (Int) -> List<String>,
    ): Int? {
        if (names.isEmpty()) return null
        val queries = names.map(::GameName)
        return titles.mapIndexed { i, title ->
            var sc = queries.maxOf { score(it, title) }
            if (sc > 0) when {
                labels(i).any { it in systemLabels } -> sc += 0.15
                labels(i).any { it in otherLabels } -> sc -= 0.5
            }
            i to sc
        }.filter { it.second >= 0.62 }.maxByOrNull { it.second }?.first
    }
}
