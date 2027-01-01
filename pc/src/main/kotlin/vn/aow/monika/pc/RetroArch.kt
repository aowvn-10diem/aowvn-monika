package vn.aow.monika.pc

import vn.aow.monika.library.DiscSet
import vn.aow.monika.library.NdsContent
import vn.aow.monika.library.SaveTransferException
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** Chạy game như một chương trình riêng: bằng RetroArch đóng kèm, còn game Java thì qua [JavaPlayer]. */
class RetroArch(
    private val home: File = File(System.getProperty("compose.application.resources.dir") ?: "build/kem-theo/windows", "retroarch"),
    private val data: PcData,
    private val java: JavaPlayer = JavaPlayer(data),
) {
    private val exe = File(home, "retroarch.exe")

    /** Cấu hình người chơi tự chỉnh trong RetroArch được giữ ở đây; mục bắt buộc nằm ở tệp ghi đè. */
    private val userConfig = File(data.dir, "retroarch.cfg")
    private val forcedConfig = File(data.dir, "retroarch-monika.cfg")
    val slots = SaveSlots(data)

    /** Giữ suốt lúc game chạy, để không ai đọc hay thay save giữa chừng. */
    private val gate = ReentrantLock()

    sealed interface Result {
        data object Played : Result
        data class Failed(val message: String) : Result
    }

    /** Chặn tới khi người chơi thoát game. [library] để biết game nào trùng tên tệp với [game]. */
    fun play(game: PcGame, library: List<PcGame>, extraArgs: List<String> = emptyList()): Result = gate.withLock { start(game, library, extraArgs) }

    /** Chỉ chạy [work] khi không có game nào đang mở, kể cả game mở từ một cửa sổ Monika khác. Trong lúc đó bấm Chơi thì phải chờ. */
    fun <T> whileIdle(work: () -> T): T {
        if (!gate.tryLock()) throw SaveTransferException(BUSY)
        try {
            if (isRunning()) throw SaveTransferException(BUSY)
            return work()
        } finally {
            gate.unlock()
        }
    }

    private fun isRunning(): Boolean {
        val mine = exe.canonicalFile
        return ProcessHandle.allProcesses().anyMatch { p -> p.info().command().map { runCatching { File(it).canonicalFile == mine }.getOrDefault(false) }.orElse(false) }
    }

    private fun start(game: PcGame, library: List<PcGame>, extraArgs: List<String>): Result {
        val core = File(home, "cores/${game.system.core}_libretro.dll")
        if (if (game.system.isJava) !JavaPlayer.RUNNER.isFile else !exe.isFile || !core.isFile) return Result.Failed("Thiếu tệp của Monika PC. Hãy giải nén lại toàn bộ tệp .zip rồi mở lại.")
        if (!game.file.isFile) return Result.Failed("Không còn thấy tệp game: ${game.file.name}. Bấm Quét lại.")
        val rom = runCatching { romFile(game) }.getOrElse { return Result.Failed("Không giải nén được game: ${it.message}") }
        if (game.system.isJava) java.problem(rom)?.let { return Result.Failed(it) }
        missingDiscFiles(rom)?.let { return Result.Failed(it) }
        if (game.system.core == NdsContent.CORE) NdsContent.inspect(rom)?.let { return Result.Failed(it.message) }

        // Không ghi được sổ save thì dừng, không mở game rồi ghi đè save của game khác.
        val noSaves = { e: Throwable -> Result.Failed("Không chuẩn bị được chỗ lưu save: ${e.message}") }
        val slot = runCatching { slots.slotOf(game, library) }.getOrElse { return noSaves(it) }
        // Hỏng ở đây không ảnh hưởng ván đang chơi; lần mở sau tính lại.
        thread(isDaemon = true, name = "bam-game") { runCatching { slots.remember(game) } }
        val out = File(data.logs, "lan-choi-cuoi.txt")
        if (game.system.isJava) return java.play(game, rom, runCatching { slots.javaDir(game, library).also { Files.createDirectories(it.toPath()) } }.getOrElse { return noSaves(it) }, out)
        writeConfigs(slot)
        val code = runCatching {
            ProcessBuilder(command(core, rom, extraArgs)).directory(home).redirectErrorStream(true).redirectOutput(out).start().waitFor()
        }.getOrElse { return Result.Failed("Không mở được RetroArch: ${it.message}") }
        return if (code == 0) Result.Played else Result.Failed(failure(game, code, out))
    }

    /** RetroArch tự thoát với mã 1 khi không nạp được game hay không mở được đồ họa; mã khác là hỏng giữa chừng. */
    internal fun failure(game: PcGame, code: Int, log: File): String =
        if (code == 1) "Không mở được ${game.title}. Tệp game có thể bị hỏng hoặc không phải game ${game.system.name}. " +
            "Nếu game khác của hệ này cũng không mở được, hãy cập nhật trình điều khiển card đồ họa. Nhật ký: ${log.path}"
        else "Game dừng đột ngột (mã $code). Nhật ký: ${log.path}"

    /** Game đĩa thiếu tệp thì lõi chỉ báo lỗi chung chung, nên kiểm trước. Cùng cách đọc `.cue`, `.m3u` với Android. */
    internal fun missingDiscFiles(rom: File): String? {
        val missing = if (rom.extension.lowercase() == "gdi") missingTracks(rom) else
            DiscSet.inspect(rom)?.takeIf { it.certain }?.message?.lines()?.filter { it.startsWith("• ") }?.map { it.removePrefix("• ") }.orEmpty()
        if (missing.isEmpty()) return null
        return "Thiếu tệp đĩa của game: ${missing.joinToString(", ")}. Hãy chép tệp đó vào cùng thư mục với ${rom.name} rồi bấm Chơi lại."
    }

    /** Dòng của `.gdi`: số rãnh, vị trí, loại, cỡ sector, tên tệp, độ lệch. */
    private fun missingTracks(gdi: File): List<String> =
        runCatching { gdi.readLines() }.getOrDefault(emptyList()).drop(1).mapNotNull { TRACK.find(it) }.map { it.groupValues[1].ifEmpty { it.groupValues[2] } }
            // Tên không đọc được theo UTF-8 thì không chắc là thiếu: để lõi tự báo.
            .filterNot { '\uFFFD' in it || File(gdi.parentFile, it).isFile }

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
        // Game đĩa gồm nhiều tệp: lấy cả gói, vì tệp danh sách trỏ tới các tệp còn lại.
        if (target.extension.lowercase() in DISC_LISTS) return unpackDisc(game.file, entryName, temp, target.name)
        openZip(game.file).use { zip -> zip.getInputStream(zip.getEntry(entryName)).use { input -> target.outputStream().use { input.copyTo(it) } } }
        return target
    }

    private fun unpackDisc(zip: File, list: String, temp: File, name: String): File = openZip(zip).use { z ->
        z.entries().asSequence().filter { !it.isDirectory }.forEach { entry ->
            val out = File(temp, entry.name)
            if (!out.canonicalFile.toPath().startsWith(temp.canonicalFile.toPath())) throw IOException("tệp nén có đường dẫn lạ")
            out.parentFile.mkdirs()
            z.getInputStream(entry).use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        val from = File(temp, list)
        File(from.parentFile, name).also { if (it != from && !from.renameTo(it)) throw IOException("không đổi được tên tệp") }
    }

    internal fun writeConfigs(slot: String) {
        if (!userConfig.isFile) userConfig.writeText(render(DEFAULTS))
        forcedConfig.writeText(
            render(
                mapOf(
                    "savefile_directory" to File(data.saves, slot).apply { mkdirs() }.path,
                    "savestate_directory" to File(data.states, slot).apply { mkdirs() }.path,
                    // Trang game và phần chuyển save tìm save theo đúng cách xếp mặc định này.
                    "sort_savefiles_enable" to "true",
                    "sort_savestates_enable" to "true",
                    "sort_savefiles_by_content_enable" to "false",
                    "sort_savestates_by_content_enable" to "false",
                    "savefiles_in_content_dir" to "false",
                    "savestates_in_content_dir" to "false",
                    // Mặc định RetroArch ghi mấy thứ này cạnh tệp .exe: thay bản mới là mất.
                    "rgui_config_directory" to own("tuy-chon-loi"),
                    "system_directory" to own("he-thong"),
                    "playlist_directory" to own("lich-su"),
                    "runtime_log_directory" to own("lich-su/thoi-gian-choi"),
                    "screenshot_directory" to own("anh-chup"),
                    "cache_directory" to own("tam-retroarch"),
                    "assets_directory" to File(home, "assets").path,
                    "joypad_autoconfig_dir" to File(home, "autoconfig").path,
                    "libretro_info_path" to File(home, "info").path,
                    "libretro_directory" to File(home, "cores").path,
                ),
            ),
        )
    }

    private fun own(name: String): String = File(data.dir, name).apply { mkdirs() }.path

    internal companion object {
        private const val BUSY = "Đang có game chạy. Hãy thoát game rồi làm lại."
        private val DISC_LISTS = setOf("cue", "gdi", "m3u")
        private val TRACK = Regex("""^\s*\d+\s+\d+\s+\d+\s+\d+\s+(?:"([^"]+)"|(\S+(?: \S+)*?))(?:\s+-?\d+)?\s*$""")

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
