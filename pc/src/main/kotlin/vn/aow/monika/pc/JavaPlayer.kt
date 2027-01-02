package vn.aow.monika.pc

import vn.aow.monika.config.J2meScreenConfig
import vn.aow.monika.runner.J2meScreenDetector
import java.awt.Robot
import java.awt.event.KeyEvent
import java.io.File
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/** Mở game Java (J2ME) từ Thư viện: kiểm tệp, rồi chạy [runJavaGame] ở một tiến trình khác của chính Monika. */
class JavaPlayer(
    private val data: PcData,
    private val screen: J2meScreenConfig = PcCatalog.config.j2meScreen,
    private val pad: (Int) -> PadState? = Windows::pad,
) {
    /** Lỗi thấy được trước khi mở; null là mở được. Trình chạy gặp tệp hỏng thì chỉ đứng im. */
    internal fun problem(jar: File): String? {
        val broken = "Tệp game ${jar.name} bị hỏng hoặc tải chưa xong. Hãy tải lại rồi bấm Chơi."
        return runCatching {
            openZip(jar).use { zip ->
                val main = midletClass(zip) ?: return "${jar.name} không phải game Java cho điện thoại, hoặc là loại Monika PC chưa chơi được."
                val code = zip.getEntry(main.replace('.', '/') + ".class") ?: return broken
                if (zip.getInputStream(code).use { it.readNBytes(4) }.contentEquals(CLASS_FILE)) null else broken
            }
        }.getOrDefault(broken)
    }

    /**
     * Chặn tới khi người chơi thoát game. [home] là nơi duy nhất game được ghi. [onSession] khác null thì game hiện trong khung Monika,
     * null thì trình chạy mở cửa sổ riêng của nó.
     */
    internal fun play(game: PcGame, jar: File, home: File, log: File, onSession: ((CoreSession?) -> Unit)? = null): RetroArch.Result {
        val size = J2meScreenDetector.detect(jar, screen)
        val process = runCatching {
            ProcessBuilder(monika() + listOf("--choi-java", RUNNER.absolutePath, jar.absolutePath, home.absolutePath, "${size.width}", "${size.height}", if (onSession != null) "khung" else "cua-so"))
                .directory(home).apply { if (onSession != null) redirectError(log) else redirectErrorStream(true).redirectOutput(log) }
                // Trình chạy đòi bảng mã này của máy Java đời cũ, không đúng thì nó tự mở lại chính nó, mà rào cấm mở chương trình.
                .apply { environment()["JAVA_TOOL_OPTIONS"] = "-Dfile.encoding=ISO_8859_1 $SMALL_HEAP" }.start()
        }.getOrElse { return RetroArch.Result.Failed("Không mở được trình chạy game Java: ${it.message}") }
        if (onSession != null) {
            val nothing = File(home, "khong-dung") // game Java tự ghi save, không có ô lưu, mã cheat hay tùy chọn lõi
            val session = CoreSession(game, SessionFiles(nothing, nothing, game.title, nothing, nothing), process, emptyMap())
            onSession(session)
            return try { result(game, session.run().also { runCatching { log.appendText("[khung] ${session.stats}\n") } }, log) } finally { onSession(null); session.close() }
        }
        thread(isDaemon = true, name = "tay-cam-java") { runCatching { JavaPad(process, pad).run() } }
        return result(game, process.waitFor(), log)
    }

    internal fun result(game: PcGame, code: Int, log: File): RetroArch.Result = when {
        code == NO_FENCE -> "Chưa mở ${game.title}: Monika không bật được lớp bảo vệ dành cho game Java, nên không chạy game để giữ an toàn cho máy. " +
            "Hãy cài lại Monika PC. Nhật ký: ${log.path}"
        code == NOT_LOADED -> "Không mở được ${game.title}. Tệp game có thể bị hỏng hoặc là loại Monika PC chưa chơi được. Nhật ký: ${log.path}"
        code != 0 -> "Game dừng đột ngột (mã $code). Nhật ký: ${log.path}"
        START_FAILED in log.head() -> "${game.title} gặp lỗi ngay lúc khởi động. Monika PC có thể chưa chơi được game này. Nhật ký: ${log.path}"
        else -> null
    }?.let { RetroArch.Result.Failed(it) } ?: RetroArch.Result.Played

    /** Game có thể ghi nhật ký không ngừng, nên chỉ xem phần đầu. */
    private fun File.head() = runCatching { inputStream().use { it.readNBytes(1 shl 18) }.decodeToString() }.getOrDefault("")

    /** Lệnh mở lại chính Monika: tệp .exe của gói, hoặc `java` khi chạy từ Gradle. */
    private fun monika(): List<String> {
        val exe = ProcessHandle.current().info().command().get()
        // MonikaGame.exe y hệt MonikaPC.exe, chỉ khác là không hiện màn chào (monika-pc.yml tạo lúc đóng gói).
        if (File(exe).nameWithoutExtension.lowercase() !in setOf("java", "javaw")) return listOf(File(File(exe).parentFile, "MonikaGame.exe").takeIf { it.isFile }?.path ?: exe)
        return listOf(exe, "-Djava.security.manager=allow", "-cp", System.getProperty("java.class.path"), "vn.aow.monika.pc.MainKt")
    }

    companion object {
        /** Trình chạy FreeJ2ME-Plus đóng kèm; gói không có tệp này thì Monika không nhận game Java. */
        internal val RUNNER = File(System.getProperty("compose.application.resources.dir") ?: "build/kem-theo/windows", "java/freej2me.jar")

        /** Game điện thoại cần vài MB, còn máy Java tự để dành theo cỡ RAM của máy tính. */
        private const val SMALL_HEAP = "-XX:+UseSerialGC -Xms16m -Xmx512m"

        /** Thư mục save của game Java, ngang hàng với thư mục của từng lõi. */
        internal const val FOLDER = "Java"

        /** Mã thoát của [runJavaGame]; tránh 0, 1 và các mã Windows dùng. */
        internal const val NO_FENCE = 90
        internal const val NOT_LOADED = 91
        private const val START_FAILED = "Can't invoke startApp Method"
        private val CLASS_FILE = byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte())
        private val MIDLET = Regex("""^MIDlet-1\s*:[^,\n]*,[^,\n]*,\s*([^\s,]+)""", setOf(RegexOption.MULTILINE, RegexOption.IGNORE_CASE))

        /** Lớp mở đầu của game, ghi ở mục thứ ba của dòng `MIDlet-1`. */
        private fun midletClass(zip: ZipFile): String? {
            val entry = zip.entries().asSequence().firstOrNull { it.name.equals("META-INF/MANIFEST.MF", ignoreCase = true) } ?: return null
            val text = zip.getInputStream(entry).use { it.readBytes() }.decodeToString()
            return MIDLET.find(text.replace("\r\n", "\n").replace("\n ", ""))?.groupValues?.get(1)
        }

        /**
         * `.jar` của chương trình máy tính nằm lẫn trong thư mục game thì không hiện. Tệp hỏng, hoặc có `.jad` đi kèm, thì vẫn hiện để
         * bấm Chơi là biết vì sao không mở được.
         */
        internal fun isOtherProgram(jar: File): Boolean =
            runCatching { openZip(jar).use { midletClass(it) == null } }.getOrDefault(false) && !File(jar.parentFile, "${jar.nameWithoutExtension}.jad").isFile
    }
}

/**
 * Trình chạy cần một chương trình phụ để đọc tay cầm, mà rào cấm mở chương trình. Vì vậy Monika đọc tay cầm rồi bấm phím hộ, chỉ
 * khi cửa sổ game đang được chọn. Phần đọc tay cầm gọi thẳng mã máy nên không được nằm chung tiến trình với game.
 */
internal class JavaPad(private val game: Process, private val pad: (Int) -> PadState?) {
    private val robot = Robot()
    private var held = emptySet<Int>()
    private var ports = emptyList<Int>()
    private var lookAt = 0L

    fun run() {
        try {
            while (game.isAlive) {
                val now = System.nanoTime() / 1_000_000
                if (!focused()) {
                    press(emptySet())
                    Thread.sleep(200)
                    continue
                }
                val scan = now >= lookAt // Windows dò cổng trống rất chậm
                val states = (if (scan) (0..3).toList() else ports).mapNotNull { p -> pad(p)?.let { p to it } }
                if (scan) lookAt = now + 3_000
                ports = states.map { it.first }
                press(states.flatMapTo(HashSet()) { (_, state) -> state.held.map(KEYS::getValue) })
                Thread.sleep(if (ports.isEmpty()) 500 else 16)
            }
        } finally {
            press(emptySet())
        }
    }

    private fun press(keys: Set<Int>) {
        (held - keys).forEach(robot::keyRelease)
        (keys - held).forEach(robot::keyPress)
        held = keys
    }

    /** Tệp .exe của Monika tự mở thêm một tiến trình con, cửa sổ game nằm ở đó. */
    private fun focused(): Boolean {
        if (File.separatorChar == '/') return true // máy phát triển
        val front = Windows.foregroundPid() ?: return false
        return game.pid() == front || game.descendants().anyMatch { it.pid() == front }
    }

    private companion object {
        /** Xem bảng phím trong SettingsScreen.kt. Số thì bấm ở hàng trên: cụm phím số còn tùy đèn Num Lock. */
        val KEYS = mapOf(
            Pad.UP to KeyEvent.VK_UP, Pad.DOWN to KeyEvent.VK_DOWN, Pad.LEFT to KeyEvent.VK_LEFT, Pad.RIGHT to KeyEvent.VK_RIGHT,
            Pad.A to KeyEvent.VK_ENTER, Pad.B to KeyEvent.VK_0, Pad.X to KeyEvent.VK_7, Pad.Y to KeyEvent.VK_9, Pad.LB to KeyEvent.VK_1, Pad.RB to KeyEvent.VK_3,
            Pad.LT to KeyEvent.VK_E, Pad.RT to KeyEvent.VK_R, Pad.BACK to KeyEvent.VK_Q, Pad.START to KeyEvent.VK_W,
        )
    }
}
