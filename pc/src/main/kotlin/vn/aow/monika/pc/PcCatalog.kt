package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.aow.monika.config.BoxArtConfig
import vn.aow.monika.config.HomeConfig

/** Một hệ máy trong `config/monika-config.json` (cùng tệp với Android). */
@Serializable
data class PcSystem(
    val id: String,
    val name: String,
    val core: String? = null,
    val extensions: List<String> = emptyList(),
    /** Nhãn bài trên aow.vn của hệ này. */
    val labels: List<String> = emptyList(),
    /** Kho ảnh bìa libretro-thumbnails của hệ này. */
    val thumbnails: List<String> = emptyList(),
) {
    /** Tên lõi trên Windows. `_gles3` là bản cho đồ họa Android, Windows chỉ có một bản. */
    val pcCore: String? get() = core?.removeSuffix("_gles3")
}

@Serializable
data class PcFeedConfig(val enabled: Boolean = false, val url: String = "https://www.aow.vn/feeds/posts/default")

@Serializable
data class PcChannel(val id: String, val name: String, val url: String, val emoji: String = "")

@Serializable
data class PcCommunity(val channels: List<PcChannel> = emptyList())

/** Phần của `config/monika-config.json` mà bản PC dùng. */
@Serializable
data class PcConfig(
    val systems: List<PcSystem> = emptyList(),
    val home: HomeConfig = HomeConfig(),
    val feed: PcFeedConfig = PcFeedConfig(),
    val community: PcCommunity = PcCommunity(),
    val boxArt: BoxArtConfig = BoxArtConfig(),
    /** Lõi Windows tải khi cần; lõi đóng kèm không nằm ở đây. */
    val pcCores: Map<String, PcCore> = emptyMap(),
)

object PcCatalog {
    /** Hệ đã đóng kèm lõi. Thêm hệ: thêm id ở đây và thêm lõi trong dong-goi/chuan-bi-retroarch.py. */
    private val BUNDLED = setOf("nds", "gba", "gbc", "nes", "pce", "lynx", "a2600", "a7800", "ws", "ngp", "ps1", "n64", "dc")

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): PcConfig = json.decodeFromString(PcConfig.serializer(), text)

    val config: PcConfig by lazy {
        val text = checkNotNull(PcCatalog::class.java.getResourceAsStream("/monika-config.json")) { "Thiếu monika-config.json" }
            .use { it.readBytes().toString(Charsets.UTF_8) }
        parse(text)
    }

    /** Hệ chơi được trên PC lúc này: lõi đóng kèm, hoặc tải được theo `pcCores`. */
    val systems: List<PcSystem> by lazy { playable(config) }

    internal fun playable(config: PcConfig) = config.systems.filter { it.core != null && (it.id in BUNDLED || config.pcCores[it.pcCore]?.valid == true) }

    fun forExtension(ext: String, from: List<PcSystem> = systems): PcSystem? = from.firstOrNull { ext.lowercase() in it.extensions }
}
