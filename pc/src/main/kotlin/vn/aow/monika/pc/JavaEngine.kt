package vn.aow.monika.pc

import vn.aow.monika.runner.J2meScreenDetector
import java.io.File

/**
 * Hai trình chạy game Java. [NANO] là nano_j2me, một lõi chạy trong `monika-khung` như các hệ khác: nhẹ hơn máy Java khoảng mười lần và vào game ngay.
 * [MACHINE] là FreeJ2ME-Plus trên máy Java ([JavaPlayer]), cho game mà nano_j2me chạy chưa đúng. Lựa chọn nhớ theo từng game, ngay trong thư mục save của nó.
 */
enum class JavaEngine(val label: String) {
    NANO("Trình chạy nhẹ"), MACHINE("Máy Java");

    val other: JavaEngine get() = if (this == NANO) MACHINE else NANO

    companion object {
        private val CORE = File(System.getProperty("compose.application.resources.dir") ?: "build/kem-theo/windows", "nano/nano_j2me_libretro.dll")
        private const val MARK = "dung-may-java.txt"

        /** [home] là thư mục save của game; [core] không có thì chỉ còn máy Java. */
        internal fun of(home: File, core: File = CORE) = if (!core.isFile || File(home, MARK).isFile) MACHINE else NANO

        internal fun choose(home: File, engine: JavaEngine) {
            val mark = File(home, MARK)
            if (engine == NANO) mark.delete() else { home.mkdirs(); mark.writeText("Game này chạy bằng máy Java. Xóa tệp này để dùng lại trình chạy nhẹ.\n") }
        }

        /** Game không vào được thì lõi chỉ ghi lý do ở đây rồi tự thoát. */
        private val NOT_STARTED = Regex("""cannot instantiate |startApp\(\) failed|installed no Displayable|run ended: .*\(exit code -?[1-9]""")
        internal fun failed(log: String) = NOT_STARTED.containsMatchIn(log)

        /** Lời dặn cho `monika-khung`. */
        internal fun settings(jar: File, saves: JavaSaves, core: File = CORE): Map<String, String> {
            val size = J2meScreenDetector.detect(jar, PcCatalog.config.j2meScreen)
            return mapOf(
                "core" to core.path, "rom" to jar.path, "rao" to saves.nano.path, "savedir" to ".", // trong rào, thư mục đang đứng là thư mục save
                "tay_cam" to "monika", "chung" to "1",
                "opt.nano_j2me_screen" to "${size.width}x${size.height}", "opt.nano_j2me_heap" to "32", "opt.nano_j2me_fps" to "60",
            )
        }
    }
}
