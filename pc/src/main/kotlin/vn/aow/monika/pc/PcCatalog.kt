package vn.aow.monika.pc

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import vn.aow.monika.config.BoxArtConfig
import vn.aow.monika.config.CoreOptionText
import vn.aow.monika.config.HomeConfig
import vn.aow.monika.config.J2meScreenConfig
import vn.aow.monika.config.SaveTransferConfig

/** Một hệ máy trong `config/monika-config.json` (cùng tệp với Android). */
@Serializable
data class PcSystem(
    val id: String,
    val name: String,
    val core: String? = null,
    val runner: String? = null,
    val extensions: List<String> = emptyList(),
    /** Nhãn bài trên aow.vn của hệ này. */
    val labels: List<String> = emptyList(),
    /** Kho ảnh bìa libretro-thumbnails của hệ này. */
    val thumbnails: List<String> = emptyList(),
) {
    /** Game Java chạy bằng trình riêng ([JavaPlayer]), không qua RetroArch. */
    val isJava: Boolean get() = runner == "j2me"

    /** Thư mục con trong chỗ lưu save: RetroArch tự tạo theo tên lõi, game Java thì Monika tạo. */
    val coreFolder: String get() = if (isJava) JavaPlayer.FOLDER else PcCatalog.CORE_FOLDERS.getValue(core!!)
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
    val pcApp: PcAppInfo = PcAppInfo(),
    val official: OfficialConfig = OfficialConfig(),
    val saveTransfer: SaveTransferConfig = SaveTransferConfig(),
    val j2meScreen: J2meScreenConfig = J2meScreenConfig(),
    val coreOptionText: CoreOptionText = CoreOptionText(),
)

object PcCatalog {
    /** Hệ đã đóng kèm lõi. Thêm hệ: thêm id ở đây và thêm lõi trong dong-goi/chuan-bi-retroarch.py. */
    private val BUNDLED = setOf("nds", "gba", "gbc", "nes", "pce", "lynx", "a2600", "a7800", "ws", "ngp", "ps1", "dc")

    /** Tên mà từng lõi tự khai với RetroArch, dùng làm tên thư mục save. Phép tự chạy của CI báo lỗi khi lõi đổi tên. */
    internal val CORE_FOLDERS = mapOf(
        "melondsds" to "melonDS DS", "mgba" to "mGBA", "gambatte" to "Gambatte", "fceumm" to "FCEUmm", "mednafen_pce_fast" to "Beetle PCE Fast",
        "handy" to "Handy", "stella2014" to "Stella 2014", "prosystem" to "ProSystem", "mednafen_wswan" to "Beetle WonderSwan",
        "mednafen_ngp" to "Beetle NeoPop", "pcsx_rearmed" to "PCSX-ReARMed", "flycast" to "Flycast",
    )

    private val json = Json { ignoreUnknownKeys = true }

    fun parse(text: String): PcConfig = json.decodeFromString(PcConfig.serializer(), text)

    val config: PcConfig by lazy {
        val text = checkNotNull(PcCatalog::class.java.getResourceAsStream("/monika-config.json")) { "Thiếu monika-config.json" }
            .use { it.readBytes().toString(Charsets.UTF_8) }
        parse(text)
    }

    /**
     * Không nhận, để người chơi khỏi mở rồi gặp lỗi: đĩa Famicom cần tệp BIOS mà bản PC chưa có chỗ đặt; `.jad` chỉ là tờ khai,
     * game nằm ở `.jar` bên cạnh.
     */
    private val UNSUPPORTED = setOf("fds", "jad")

    /** Hệ chơi được trên PC lúc này. */
    val systems: List<PcSystem> by lazy { systems(JavaPlayer.RUNNER.isFile) }

    /** @param java gói này có kèm trình chạy game Java. */
    internal fun systems(java: Boolean): List<PcSystem> =
        config.systems.filter { if (it.isJava) java else it.id in BUNDLED && it.core != null }.map { it.copy(extensions = it.extensions - UNSUPPORTED) }

    fun forExtension(ext: String, from: List<PcSystem> = systems): PcSystem? = from.firstOrNull { ext.lowercase() in it.extensions }
}
