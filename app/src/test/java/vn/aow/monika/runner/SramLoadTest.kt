package vn.aow.monika.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * #714 (phòng ngừa): đọc .srm hỏng không được ném ra ngoài — trước đây IOException thoát khỏi
 * lifecycleScope.launch (không có CoroutineExceptionHandler) và giết tiến trình khi mở game.
 */
class SramLoadTest {
    @get:Rule val tmp = TemporaryFolder()

    @Test fun missingFileIsAbsentNotError() {
        val file = File(tmp.newFolder("sram-none"), "game.srm")
        assertEquals(SramLoad.Outcome.Absent, SramLoad.read(file))
    }

    @Test fun unreadableFileReturnsUnreadable() {
        // Thay tệp .srm bằng thư mục: exists() = true nhưng readBytes() ném lỗi — mô phỏng .srm hỏng quyền.
        val file = File(tmp.newFolder("sram-bad"), "game.srm").apply { mkdirs() }
        val outcome = SramLoad.read(file)
        assertTrue(outcome is SramLoad.Outcome.Unreadable)
        assertTrue((outcome as SramLoad.Outcome.Unreadable).reason.startsWith("game.srm: "))
    }

    @Test fun validFileLoadsBytes() {
        val file = File(tmp.newFolder("sram-ok"), "game.srm").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
        val outcome = SramLoad.read(file)
        assertTrue(outcome is SramLoad.Outcome.Loaded)
        assertEquals(listOf<Byte>(1, 2, 3, 4), (outcome as SramLoad.Outcome.Loaded).bytes.toList())
    }
}
