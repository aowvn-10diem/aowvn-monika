package vn.aow.monika.pc

import vn.aow.monika.library.NdsContent
import java.io.File
import kotlin.concurrent.thread

/** Chạy game bằng RetroArch đóng kèm, như một chương trình riêng. */
class RetroArch(
    private val home: File = File(System.getProperty("compose.application.resources.dir") ?: "build/kem-theo/windows", "retroarch"),
    private val data: PcData,
    private val cores: CoreStore = CoreStore(File(home, "cores"), File(data.dir, "loi"), File(data.dir, SYSTEM), PcCatalog.config.pcCores),
) {
    private val exe = File(home, "retroarch.exe")

    /** Cấu hình người chơi tự chỉnh trong RetroArch được giữ ở đây; mục bắt buộc nằm ở tệp ghi đè. */
    private val userConfig = File(data.dir, "retroarch.cfg")
    private val forcedConfig = File(data.dir, "retroarch-monika.cfg")
    val slots = SaveSlots(data)

    sealed interface Result {
        data object Played : Result
        data class Failed(val message: String) : Result
    }

    /**
     * Chặn tới khi người chơi thoát game. [library] để biết game nào trùng tên tệp với [game];
     * [onDownload] báo số byte đã tải khi hệ này còn thiếu lõi, null khi tải xong.
     */
    fun play(game: PcGame, library: List<PcGame>, extraArgs: List<String> = emptyList(), onDownload: (Long?) -> Unit = {}): Result {
        val id = game.system.pcCore.orEmpty()
        if (exe.isFile && cores.canDownload(id)) {
            onDownload(0)
            runCatching { cores.fetch(id, onDownload) }.onFailure {
                return Result.Failed("Chưa tải được phần chạy ${game.system.name}. Hãy kiểm tra mạng rồi bấm Chơi lại. (${it.message})")
            }
            onDownload(null)
        }
        val core = cores.find(id)
        if (!exe.isFile || core == null) return Result.Failed("Thiếu tệp của Monika PC. Hãy giải nén lại toàn bộ tệp .zip rồi mở lại.")
        if (!game.file.isFile) return Result.Failed("Không còn thấy tệp game: ${game.file.name}. Bấm Quét lại.")
        val rom = runCatching { romFile(game) }.getOrElse { return Result.Failed("Không giải nén được game: ${it.message}") }
        if (game.system.core == NdsContent.CORE) NdsContent.inspect(rom)?.let { return Result.Failed(it.message) }

        // Không ghi được sổ save thì dừng, không mở game rồi ghi đè save của game khác.
        val slot = runCatching { slots.slotOf(game, library) }.getOrElse { return Result.Failed("Không chuẩn bị được chỗ lưu save: ${it.message}") }
        writeConfigs(slot, core)
        // Hỏng ở đây không ảnh hưởng ván đang chơi; lần mở sau tính lại.
        thread(isDaemon = true, name = "bam-game") { runCatching { slots.remember(game) } }
        val out = File(data.logs, "lan-choi-cuoi.txt")
        val code = runCatching {
            ProcessBuilder(command(core, rom, extraArgs)).directory(home).redirectErrorStream(true).redirectOutput(out).start().waitFor()
        }.getOrElse { return Result.Failed("Không mở được RetroArch: ${it.message}") }
        return if (code == 0) Result.Played else Result.Failed("Game dừng đột ngột (mã $code). Nhật ký: ${out.path}")
    }

    internal fun command(core: File, rom: File, extraArgs: List<String>) =
        listOf(exe.path, "--config", userConfig.path, "--appendconfig", forcedConfig.path, "-L", core.path, "--verbose") + extraArgs + rom.path

    /**
     * Game trong .zip: giải nén ra thư mục tạm, đặt theo tên tệp .zip vì RetroArch đặt tên save theo tên ROM.
     * Lấy tên bên trong thì hai tệp nén cùng chứa game.gba sẽ đè save của nhau.
     */
    internal fun romFile(game: PcGame): File {
        val entryName = game.inZip ?: return game.file
        val temp = File(data.dir, "tam").apply { deleteRecursively(); mkdirs() }
        val target = File(temp, "${game.file.nameWithoutExtension}.${entryName.substringAfterLast('.')}")
        openZip(game.file).use { zip -> zip.getInputStream(zip.getEntry(entryName)).use { input -> target.outputStream().use { input.copyTo(it) } } }
        return target
    }

    internal fun writeConfigs(slot: String, core: File) {
        if (!userConfig.isFile) userConfig.writeText(render(DEFAULTS))
        forcedConfig.writeText(
            render(
                mapOf(
                    "savefile_directory" to File(data.saves, slot).apply { mkdirs() }.path,
                    "savestate_directory" to File(data.states, slot).apply { mkdirs() }.path,
                    // Mặc định RetroArch ghi mấy thứ này cạnh tệp .exe: thay bản mới là mất.
                    "rgui_config_directory" to own("tuy-chon-loi"),
                    "system_directory" to own(SYSTEM),
                    "playlist_directory" to own("lich-su"),
                    "runtime_log_directory" to own("lich-su/thoi-gian-choi"),
                    "screenshot_directory" to own("anh-chup"),
                    "cache_directory" to own("tam-retroarch"),
                    "assets_directory" to File(home, "assets").path,
                    "joypad_autoconfig_dir" to File(home, "autoconfig").path,
                    // Lõi tải thêm có tệp .info nằm cùng thư mục.
                    "libretro_info_path" to (File(home, "info").takeIf { core.parentFile.parentFile == home } ?: core.parentFile).path,
                    "libretro_directory" to core.parentFile.path,
                ),
            ),
        )
    }

    private fun own(name: String): String = File(data.dir, name).apply { mkdirs() }.path

    internal companion object {
        const val SYSTEM = "he-thong"

        fun render(values: Map<String, String>) = values.entries.joinToString("\n", postfix = "\n") { (k, v) -> "$k = \"$v\"" }

        val DEFAULTS = mapOf(
            "user_language" to "15", // tiếng Việt (RETRO_LANGUAGE_VIETNAMESE)
            "video_driver" to "d3d11",
            "video_fullscreen" to "true",
            "video_windowed_fullscreen" to "true",
            "menu_driver" to "ozone",
            "autosave_interval" to "10", // ghi save xuống đĩa mỗi 10 giây, phòng mất điện
            "input_autodetect_enable" to "true",
            "input_menu_toggle_gamepad_combo" to "4", // Start + Select mở menu
            "quit_press_twice" to "true",
            "savestate_thumbnail_enable" to "true",
        )
    }
}
