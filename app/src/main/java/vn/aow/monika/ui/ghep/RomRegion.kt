package vn.aow.monika.ui.ghep

/** Tên nước phát hành ROM bằng tiếng Việt, để người chơi biết tải đúng bản nào. */
object RomRegion {
    private val NAMES = mapOf(
        "usa" to "Mỹ (USA)", "us" to "Mỹ (USA)",
        "europe" to "Châu Âu (Europe)", "eur" to "Châu Âu (Europe)", "eu" to "Châu Âu (Europe)",
        "uk" to "Anh (UK)",
        "japan" to "Nhật (Japan)", "jpn" to "Nhật (Japan)", "jp" to "Nhật (Japan)",
        "korea" to "Hàn Quốc (Korea)",
        "china" to "Trung Quốc (China)",
        "france" to "Pháp (France)",
        "germany" to "Đức (Germany)",
        "spain" to "Tây Ban Nha (Spain)",
        "italy" to "Ý (Italy)",
        "australia" to "Úc (Australia)",
        "world" to "Quốc tế (World)",
    )

    /** [region] khai trong gói được ưu tiên; không có thì đọc từ tên tệp kiểu No-Intro "Game (USA, Europe).nds". */
    fun label(region: String, nameHint: String): String {
        if (region.isNotBlank()) return names(region) ?: region.trim()
        return Regex("""\(([^()]*)\)""").findAll(nameHint).firstNotNullOfOrNull { names(it.groupValues[1]) }.orEmpty()
    }

    private fun names(list: String): String? {
        val parts = list.split(',').map { NAMES[it.trim().lowercase()] ?: return null }
        return parts.distinct().joinToString(", ")
    }
}
