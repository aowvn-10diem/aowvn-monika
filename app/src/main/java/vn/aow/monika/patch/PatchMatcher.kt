package vn.aow.monika.patch

/** Khớp manifest với ROM đã quét (đặc tả mục 4). Hàm thuần, không I/O. */
object PatchMatcher {
    /** Hiệu kích thước hợp lệ giữa tệp có header và bản đã bỏ header (NES iNES 16, SNES 512). */
    private val HEADER_SIZES = setOf(RomHash.NES_HEADER.toLong(), RomHash.SNES_HEADER.toLong())

    /**
     * Một đĩa: 1 tệp khớp → [MatchResult.Found], nhiều tệp → [MatchResult.Ambiguous], không có → [MatchResult.NotFound].
     * Game nhiều đĩa: thiếu đĩa nào thì NotFound kèm các mục `sources` của đĩa còn thiếu; đĩa nào nhiều tệp thì
     * Ambiguous; đủ cả thì Found của đĩa 1 (bộ nối lấy đủ các đĩa qua [matchDiscs]).
     */
    fun match(manifest: PatchManifest, roms: List<RomInfo>): MatchResult {
        val byDisc = matchDiscs(manifest, roms)
        val missing = byDisc.values.filterIsInstance<MatchResult.NotFound>()
        if (missing.isNotEmpty()) return MatchResult.NotFound(missing.flatMap { it.wanted })
        byDisc.values.firstOrNull { it is MatchResult.Ambiguous }?.let { return it }
        return byDisc.values.first()
    }

    /** Kết quả theo từng đĩa, xếp theo số đĩa tăng dần. */
    fun matchDiscs(manifest: PatchManifest, roms: List<RomInfo>): Map<Int, MatchResult> =
        manifest.sources.groupBy { it.disc }.toSortedMap().mapValues { (_, sources) ->
            val hits = roms.distinctBy { it.uri }.mapNotNull { rom -> sources.firstOrNull { matches(it, rom) }?.let { rom to it } }
            when (hits.size) {
                0 -> MatchResult.NotFound(sources)
                1 -> MatchResult.Found(hits[0].first, hits[0].second)
                else -> MatchResult.Ambiguous(hits.map { it.first })
            }
        }

    /** Khớp khi mọi hash mục khai báo đều đúng theo biến thể `headerless`, và `size` khớp (nếu có). */
    fun matches(source: RomSource, rom: RomInfo): Boolean {
        val wantCrc = source.crc32?.let(::norm)
        val wantSha = source.sha1?.trim()?.lowercase()
        if (wantCrc == null && wantSha == null) return false
        val crc = if (source.headerless) rom.headerlessCrc32 else rom.crc32
        val sha = if (source.headerless) rom.headerlessSha1 else rom.sha1
        if (crc == null || sha == null) return false
        if (wantCrc != null && wantCrc != norm(crc)) return false
        if (wantSha != null && wantSha != sha.lowercase()) return false
        val size = source.size ?: return true
        return if (source.headerless) (rom.size - size) in HEADER_SIZES else rom.size == size
    }

    /**
     * Bộ lọc rẻ cho [RomIndex.scan]: chỉ băm tệp có kích thước có thể khớp một mục `sources`
     * (tránh băm cả bộ nhớ máy). Mục không khai `size` thì nhận mọi tệp.
     */
    fun accepts(manifest: PatchManifest): (name: String, size: Long) -> Boolean {
        if (manifest.sources.any { it.size == null }) return { _, size -> size > 0 }
        val sizes = manifest.sources.flatMap { s ->
            val base = s.size!!
            if (s.headerless) HEADER_SIZES.map { base + it } else listOf(base)
        }.toSet()
        return { _, size -> size in sizes }
    }

    /** CRC32 chuẩn hóa: chữ thường, đủ 8 ký tự (một số công cụ bỏ số 0 đầu). */
    private fun norm(crc: String): String = crc.trim().lowercase().padStart(8, '0')
}
