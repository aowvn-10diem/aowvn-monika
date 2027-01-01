package vn.aow.monika.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

class CitraSaveDirTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun names(dir: File) = dir.walkTopDown().drop(1).map { it.relativeTo(dir).invariantSeparatorsPath }.toList()

    @Test fun writableSaveDirPassesAndLeavesNothingBehind() {
        val save = tmp.newFolder("saves")
        File(save, "game.srm").writeText("cu")
        assertNull(CitraSaveDir.check(save))
        // Không được tạo sẵn cây NAND của lõi, kẻo lõi bỏ qua bước định dạng.
        assertEquals(listOf("game.srm"), names(save))
    }

    @Test fun probeGoesIntoTheDeepestExistingCoreDir() {
        val save = tmp.newFolder("saves")
        File(save, "Citra/nand/data").mkdirs()
        var probed: File? = null
        assertNull(CitraSaveDir.check(save) { probed = it })
        assertEquals(File(save, "Citra/nand/data/.monika-probe/thu"), probed)
        assertEquals(listOf("Citra", "Citra/nand", "Citra/nand/data"), names(save))
    }

    @Test fun fullStorageIsReportedAsNoSpace() {
        val save = tmp.newFolder("saves")
        val problem = CitraSaveDir.check(save) { throw IOException("write failed: ENOSPC (No space left on device)") }!!
        assertEquals("no-space", problem.code)
        assertTrue(problem.message.contains("đầy"))
        assertTrue(problem.cause.message!!.contains("No space left"))
        assertEquals(emptyList<String>(), names(save))
    }

    @Test fun otherErrorKeepsTheReasonButNoPath() {
        val save = tmp.newFolder("saves")
        val problem = CitraSaveDir.check(save) { throw java.nio.file.AccessDeniedException(it.path, null, "Permission denied") }!!
        assertEquals("no-access", problem.code)
        assertTrue(problem.cause.message!!.contains("Permission denied"))
        assertFalse(problem.cause.message!!.contains(save.path))
    }

    @Test fun fileWithTheSameNameBlocksAndIsKept() {
        val save = tmp.newFolder("saves")
        File(save, "Citra").mkdirs()
        val inTheWay = File(save, "Citra/nand").apply { writeText("du lieu") }
        val problem = CitraSaveDir.check(save)!!
        assertEquals("blocked-by-file", problem.code)
        assertTrue(problem.message.contains("Citra/nand"))
        assertFalse(problem.message.contains(save.path))
        assertEquals("du lieu", inTheWay.readText())
    }

    @Test fun savePathOptionIsLockedOnlyForCitra() {
        assertEquals("LibRetro Default", CoreOptions.locked("citra")[CitraSaveDir.SAVE_PATH_OPTION])
        assertTrue(CoreOptions.locked("mgba").isEmpty())
    }

    /** #776: bật "GDB stub" thì lõi đứng chờ máy gỡ lỗi kết nối, game treo mãi và lần sau mở lại vẫn treo. */
    @Test fun gdbStubIsLockedOff() {
        assertEquals("disabled", CoreOptions.locked("citra")["citra_use_gdbstub"])
    }
}
