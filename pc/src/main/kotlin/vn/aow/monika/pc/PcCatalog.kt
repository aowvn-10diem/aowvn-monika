package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Một hệ máy trong `config/monika-config.json` (cùng tệp với Android). */
@Serializable
data class PcSystem(
    val id: String,
    val name: String,
    val core: String? = null,
    val extensions: List<String> = emptyList(),
)

@Serializable
private data class PcConfig(val systems: List<PcSystem> = emptyList())

object PcCatalog {
    /** Hệ đã đóng kèm lõi ở bản chạy thử. Thêm hệ: thêm id ở đây và thêm lõi trong dong-goi/chuan-bi-retroarch.py. */
    private val BUNDLED = setOf("nds", "gba")

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): List<PcSystem> =
        json.decodeFromString(PcConfig.serializer(), text).systems.filter { it.id in BUNDLED && it.core != null }

    val systems: List<PcSystem> by lazy {
        val text = checkNotNull(PcCatalog::class.java.getResourceAsStream("/monika-config.json")) { "Thiếu monika-config.json" }
            .use { it.readBytes().toString(Charsets.UTF_8) }
        parse(text)
    }

    fun forExtension(ext: String, from: List<PcSystem> = systems): PcSystem? = from.firstOrNull { ext.lowercase() in it.extensions }
}
