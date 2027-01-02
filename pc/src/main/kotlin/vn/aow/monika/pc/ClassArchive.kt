package vn.aow.monika.pc

import com.sun.jna.Function
import com.sun.jna.Pointer
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Kho lớp ghi sẵn của máy Java (CDS) cho MonikaGame.exe, tiến trình chơi game Java. Không có kho thì mỗi lần mở game phải đọc, kiểm lại hàng nghìn
 * lớp từ các tệp .jar: mở chậm hơn nhiều và tốn thêm RAM. Kho nhớ nguyên đường dẫn và giờ của từng tệp .jar, nên phải ghi ngay trên máy người dùng,
 * ở đúng chỗ app nằm: bộ cài gọi `MonikaGame.exe --ghi-kho` lúc cài, còn bản giải nén từ .zip thì app tự ghi ở lần mở đầu. Kho không khớp thì máy
 * Java bỏ qua, game vẫn chạy.
 *
 * Danh sách lớp cần ghi (`lop-game.txt`) có từ lúc đóng gói, do dong-goi/tao-lop.py chơi thử mà ra.
 *
 * @param dir thư mục `app` của gói, chứa các tệp .jar.
 */
internal class ClassArchive(private val dir: File, private val run: (List<String>, File) -> Boolean = ::dump) {
    private val stamp = File(dir, "kho-lop.txt")
    private val list = File(dir, LIST)

    /** Chỗ nằm, cỡ và giờ của các tệp mà kho phụ thuộc; đổi một thứ là kho hết dùng được. */
    private fun place() = (listOf(dir.absolutePath) + dir.listFiles { f -> f.extension == "jar" || f.name == LIST }.orEmpty().sortedBy { it.name }.map { "${it.name} ${it.length()} ${it.lastModified()}" })
        .joinToString("\n")

    /** Gói có danh sách lớp mà kho chưa ghi, hoặc ghi cho chỗ khác. */
    fun isMissing(): Boolean = list.isFile && (runCatching { stamp.readText() }.getOrNull() != place())

    /** @return false khi kho không ghi được, thường là vì thư mục app chỉ cho đọc. */
    fun write(): Boolean = runCatching {
        if (!list.isFile) return true
        stamp.delete()
        val made = File(dir, "$ARCHIVE.moi").apply { delete() }
        // Tên tệp trần, chạy ngay trong [dir]: máy Java tách các tùy chọn bằng dấu cách, mà đường dẫn có thể có dấu cách và chữ có dấu.
        val ok = run(listOf("-Xshare:dump", "-XX:SharedClassListFile=$LIST", "-XX:SharedArchiveFile=${made.name}"), dir)
        val kept = File(dir, ARCHIVE)
        val done = ok && made.isFile && (!kept.exists() || kept.delete()) && made.renameTo(kept)
        if (done) stamp.writeText(place())
        done
    }.onFailure { note(dir, it.stackTraceToString()) }.getOrDefault(false)

    companion object {
        private const val LIST = "lop-game.txt"
        private const val ARCHIVE = "game.jsa"

        /** Lời máy Java kể ở lần ghi cuối, để biết vì sao không ghi được. */
        private const val LOG = "kho-lop-nhat-ky.txt"
        private fun note(dir: File, text: String) { runCatching { File(dir, LOG).appendText(text) } }

        /** Thư mục `app` của gói đang chạy; null khi chạy từ Gradle. */
        fun ofThisApp(): ClassArchive? = System.getProperty("jpackage.app-path")?.let { ClassArchive(File(File(it).parentFile, "app")) }

        private fun dump(options: List<String>, dir: File): Boolean {
            val process = ProcessBuilder(File(dir.parentFile, "MonikaGame.exe").path).directory(dir).redirectErrorStream(true)
                .redirectOutput(File(dir, LOG)).apply { environment()["_JAVA_OPTIONS"] = options.joinToString(" ") }.start()
            yieldToGames(process)
            if (!process.waitFor(3, TimeUnit.MINUTES)) { process.destroyForcibly(); note(dir, "Quá 3 phút chưa xong\n"); return false }
            if (process.exitValue() != 0) note(dir, "Mã thoát ${process.exitValue()}, tùy chọn $options\n")
            return process.exitValue() == 0
        }

        /** Chạy ở mức ưu tiên thấp, để không giành máy với game vừa mở. */
        private fun yieldToGames(process: Process) = runCatching {
            val handle = Function.getFunction("kernel32", "OpenProcess").invokePointer(arrayOf(SET_INFORMATION, 0, process.pid().toInt())) ?: return@runCatching
            Function.getFunction("kernel32", "SetPriorityClass").invokeInt(arrayOf<Any>(handle, BELOW_NORMAL))
            Function.getFunction("kernel32", "CloseHandle").invokeInt(arrayOf<Pointer>(handle))
        }

        private const val SET_INFORMATION = 0x200
        private const val BELOW_NORMAL = 0x4000
    }
}
