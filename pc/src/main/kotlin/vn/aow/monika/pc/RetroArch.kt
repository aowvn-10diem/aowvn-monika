package vn.aow.monika.pc

import vn.aow.monika.library.DiscSet
import vn.aow.monika.library.NdsContent
import vn.aow.monika.library.SaveTransferException
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread
import kotlin.concurrent.withLock

/** Chạy game ở một tiến trình riêng: trong khung Monika ([CoreSession]), hoặc bằng RetroArch đóng kèm; game Java thì qua [JavaPlayer]. */
class RetroArch(
    private val home: File = File(System.getProperty("compose.application.resources.dir") ?: "build/kem-theo/windows", "retroarch"),
    private val data: PcData,
    private val java: JavaPlayer = JavaPlayer(data),
    /** Trình chạy lõi của khung chơi (pc/khung); thiếu tệp này thì mọi game mở bằng RetroArch. */
    private val host: File = File(home.parentFile ?: home, "khung/monika-khung.exe"),
    private val onSession: (CoreSession?) -> Unit = {},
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

    /** CI tự mở game: chạy [frames] khung hình rồi thoát, chụp khung cuối vào [shot]. */
    class Trial(val frames: Int, val shot: File? = null)

    /** Chặn tới khi người chơi thoát game. [library] để biết game nào trùng tên tệp với [game]. */
    fun play(game: PcGame, library: List<PcGame>, trial: Trial? = null, inFrame: Boolean = data.playInside): Result = gate.withLock { start(game, library, trial, inFrame) }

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
        val mine = listOf(exe.canonicalFile, host.canonicalFile)
        return ProcessHandle.allProcesses().anyMatch { p -> p.info().command().map { runCatching { File(it).canonicalFile in mine }.getOrDefault(false) }.orElse(false) }
    }

    private fun start(game: PcGame, library: List<PcGame>, trial: Trial?, inFrame: Boolean): Result {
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
        if (game.system.isJava) {
            val dir = runCatching { slots.javaDir(game, library).also { Files.createDirectories(it.toPath()) } }.getOrElse { return noSaves(it) }
            if (inFrame && host.isFile) playNano(game, rom, dir, out)?.let { return it }
            runCatching { JavaSaves(dir, rom).bring(JavaEngine.MACHINE) }.onFailure { return if (it is SaveHeldException) Result.Failed(it.message!!) else noSaves(it) }
            return java.play(game, rom, dir, out, onSession.takeIf { inFrame })
        }
        runCatching { checkSavesFree(sessionFiles(game, rom, slot).let { listOf(it.save, File(it.save.parentFile, "${it.name}.rtc")) }) }.onFailure { return Result.Failed(it.message!!) }
        writeConfigs(slot)
        if (inFrame && host.isFile) playInside(game, core, rom, slot, out, trial)?.let { return it }
        val code = runCatching {
            ProcessBuilder(command(core, rom, trial)).directory(home).redirectErrorStream(true).redirectOutput(out).start().waitFor()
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

    internal fun command(core: File, rom: File, trial: Trial?) =
        listOf(exe.path, "--config", userConfig.path, "--appendconfig", forcedConfig.path, "-L", core.path, "--verbose") +
            (if (trial == null) emptyList() else listOf("--max-frames=${trial.frames}")) +
            (if (trial?.shot == null) emptyList() else listOf("--max-frames-ss", "--max-frames-ss-path=${trial.shot.path}")) + rom.path

    /** Chơi game Java bằng nano_j2me. Null là phải dùng máy Java: người chơi chọn vậy, hoặc nano_j2me không vào được game này, và từ đó nhớ luôn. */
    private fun playNano(game: PcGame, jar: File, dir: File, log: File): Result? {
        if (JavaEngine.of(dir) != JavaEngine.NANO) return null
        val saves = JavaSaves(dir, jar)
        // Save cũ có chỗ không đọc được thì chơi tiếp bằng máy Java, không để người chơi mất save.
        runCatching { saves.bring(JavaEngine.NANO); Files.createDirectories(saves.nano.toPath()) }.onFailure {
            if (it is SaveHeldException) return Result.Failed(it.message!!)
            log.writeText("Không chuyển được save sang nano_j2me: $it\n")
            JavaEngine.choose(dir, JavaEngine.MACHINE)
            return null
        }
        val process = runCatching { ProcessBuilder(host.path).directory(home).redirectError(log).start() }.getOrElse { return null }
        val nothing = File(dir, "khong-dung") // game tự ghi save, không có ô lưu, mã cheat hay tùy chọn lõi
        val session = CoreSession(game, SessionFiles(nothing, nothing, game.title, nothing, nothing), process, JavaEngine.settings(jar, saves) + mapOf("home" to home.path, "sdl" to File(home, "SDL2.dll").path, "system" to own("he-thong")), hosted = true)
        val started = System.nanoTime()
        onSession(session)
        try {
            val code = session.run()
            runCatching { log.appendText("[khung] ${session.stats}\n") }
            if (code == 0 && !JavaEngine.failed(log.readText())) return Result.Played
            if (System.nanoTime() - started > JUST_OPENED) return Result.Failed("${game.title} dừng đột ngột. Nếu còn bị, hãy đổi sang máy Java ở trang của game rồi chơi tiếp. Nhật ký: ${log.path}")
            runCatching { saves.forgetNano() }.onFailure { log.appendText("Không cất được save dở: $it\n") }
            JavaEngine.choose(dir, JavaEngine.MACHINE)
            return null
        } finally {
            onSession(null)
            session.close()
            process.destroy()
        }
    }

    /** Trình chạy đang dùng cho [game]; null là không phải game Java, hoặc phải chơi một lần rồi mới đổi được. */
    fun engineOf(game: PcGame, library: List<PcGame>): JavaEngine? = if (game.system.isJava && data.playInside && host.isFile) slots.knownJavaDir(game, library)?.let { JavaEngine.of(it) } else null

    fun chooseEngine(game: PcGame, library: List<PcGame>, engine: JavaEngine) { slots.knownJavaDir(game, library)?.let { JavaEngine.choose(it, engine) } }

    /** Chơi trong khung Monika. Null là máy này không chạy được lõi theo cách đó (card đồ họa lạ, thiếu tệp): mở bằng RetroArch thay. */
    private fun playInside(game: PcGame, core: File, rom: File, slot: String, log: File, trial: Trial?): Result? {
        val files = sessionFiles(game, rom, slot)
        val process = runCatching { ProcessBuilder(host.path).directory(home).redirectError(log).start() }.getOrElse { return null }
        val session = CoreSession(game, files, process, settings(core, rom, files) + if (trial == null) emptyMap() else mapOf("max_frames" to "${trial.frames}", "nhanh" to "1"))
        onSession(session)
        try {
            val code = session.run()
            if (trial == null) runCatching { log.appendText("[khung] ${session.stats}\n") }
            if (trial?.shot != null) session.withPicture { it.image.encodeToData(EncodedImageFormat.PNG)?.bytes }?.let(trial.shot::writeBytes)
            return when {
                session.saveTrouble != null -> Result.Failed(session.saveTrouble!!)
                code == 0 -> Result.Played
                code == SAVE_HELD -> Result.Failed(SaveHeldException(files.save).message!!)
                trial == null && (code == CORE_MISSING || session.noGraphics) -> null
                code == GAME_REFUSED || code == CORE_MISSING -> Result.Failed(failure(game, 1, log))
                else -> Result.Failed(failure(game, code, log))
            }
        } finally {
            onSession(null)
            session.close()
            process.destroy()
        }
    }

    internal fun sessionFiles(game: PcGame, rom: File, slot: String): SessionFiles {
        val folder = game.system.coreFolder
        val name = rom.nameWithoutExtension
        return SessionFiles(
            save = File(File(File(data.saves, slot), folder).apply { mkdirs() }, "$name.srm"), states = File(File(data.states, slot), folder), name = name,
            options = File(data.dir, "tuy-chon-loi/$folder/$folder.opt"), cheats = File(File(File(data.dir, "ma-cheat"), slot), "$folder/$name.txt"),
        )
    }

    private fun settings(core: File, rom: File, files: SessionFiles) = mapOf(
        "core" to core.path, "rom" to rom.path, "home" to home.path, "sdl" to File(home, "SDL2.dll").path, "system" to own("he-thong"),
        "savedir" to files.save.parent, "save" to files.save.path, "rtc" to File(files.save.parentFile, "${files.name}.rtc").path,
        "chung" to "1", // hình đi qua vùng nhớ chung
        "truoc" to if (data.quickKeys) "1" else "0",
        "opt.melonds_show_current_layout" to "disabled", // lõi NDS hiện chữ "Layout 1/2" đè lên hình mỗi lần mở game
    ) + CoreSession.readOptions(files.options).mapKeys { "opt.${it.key}" }

    private val unpacked = Unpacked(File(data.dir, "tam"), helper = File(host.parentFile, "monika-giai-nen.exe"))
    internal fun romFile(game: PcGame): File = unpacked.rom(game)

    /**
     * Người chơi vừa mở trang của [game]: làm trước phần lâu nhất của việc mở game, để bấm Chơi là vào. Game trong .zip thì giải nén; còn lại thì
     * đọc qua lõi và game một lượt cho Windows giữ sẵn trong bộ đệm đĩa, máy dùng ổ cứng cơ đỡ chờ. Gọi ở luồng nền, chặn tới khi xong.
     */
    fun prepare(game: PcGame?, library: List<PcGame>) {
        unpacked.prepare(game)
        if (game?.system?.isJava != true) java.forget()
        if (game == null) return
        if (game.system.isJava) return prepareJava(game, library)
        val core = File(home, "cores/${game.system.core}_libretro.dll")
        (listOf(core, host) + listOfNotNull(game.file.takeIf { game.inZip == null && it.length() < READ_AHEAD })).forEach { runCatching { readThrough(it) } }
    }

    /** Game Java: mở sẵn cả tiến trình, vì máy Java và trình chạy mất tới nửa giây mới sẵn sàng. Chưa chắc save nằm đâu thì để lúc bấm Chơi mới tính. */
    private fun prepareJava(game: PcGame, library: List<PcGame>) {
        if (!data.playInside || !JavaPlayer.RUNNER.isFile) return
        val dir = slots.knownJavaDir(game, library) ?: return
        if (host.isFile && JavaEngine.of(dir) == JavaEngine.NANO) return java.forget() // vào game ngay, không cần mở sẵn gì
        runCatching { val jar = romFile(game); JavaSaves(dir, jar).bring(JavaEngine.MACHINE); java.prepare(jar, dir) }
    }

    /** Monika sắp tắt. */
    fun forgetPrepared() = java.forget()

    private fun readThrough(file: File) = file.inputStream().use { input ->
        val block = ByteArray(1 shl 16)
        while (input.read(block) >= 0) if (Thread.interrupted()) return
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
        /** Mã thoát của monika-khung: không nạp được lõi, lõi không nhận game. */
        private const val CORE_MISSING = 3
        private const val GAME_REFUSED = 4
        private const val SAVE_HELD = 7
        /** Hỏng trong khoảng này thì coi là không vào được game. */
        private const val JUST_OPENED = 15_000_000_000L
        private const val READ_AHEAD = 600L shl 20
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
