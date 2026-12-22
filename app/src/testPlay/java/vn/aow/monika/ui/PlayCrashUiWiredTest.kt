package vn.aow.monika.ui

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * V212 · flavor `play`: màn chính phải gắn [CrashUi], nếu không nút "Mở nhật ký lỗi" trong Cài đặt
 * bấm không ra gì và người chơi bản Play (tắt tự gửi) mất đường gửi báo lỗi.
 */
class PlayCrashUiWiredTest {
    private fun appModule(): File {
        var dir: File? = File("").absoluteFile
        while (dir != null && !File(dir, "src/play").isDirectory) dir = dir.parentFile
        return dir ?: error("Không tìm thấy thư mục app/src/play từ ${File("").absolutePath}")
    }

    @Test fun playMainActivityHostsCrashUi() {
        val main = File(appModule(), "src/play/java/vn/aow/monika/ui/MainActivity.kt").readText()
        val code = main.lines().filterNot { it.trimStart().startsWith("//") }.joinToString("\n")
        assertTrue("MainActivity bản Play phải gọi CrashUi()", Regex("""\bCrashUi\(\)""").containsMatchIn(code))
    }
}
