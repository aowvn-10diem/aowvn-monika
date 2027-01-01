package vn.aow.monika.library

import java.io.File
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** #957: chuyển tệp vừa giải nén ra thư mục game khi đích đã có sẵn một phần. */
class ExtractMoveTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var dir: File
    private lateinit var work: File
    private lateinit var archive: File

    @Before fun setUp() {
        dir = tmp.newFolder("game")
        work = File(dir, ".dang-giai-nen").apply { mkdirs() }
        archive = File(dir, "game.zip").apply { writeText("file nen") }
    }

    private fun put(root: File, path: String, text: String) =
        File(root, path).apply { parentFile!!.mkdirs() }.writeText(text)

    @Test fun thuMucDaCoTepTuLuotTruocThiTronVao() {
        put(dir, "data/anh/1.png", "cu")
        put(dir, "data/ghi-chu.txt", "giu")
        put(work, "data/anh/1.png", "moi")
        put(work, "data/anh/2.png", "hai")

        ExtractMove.moveAll(work, dir, archive)

        assertEquals("moi", File(dir, "data/anh/1.png").readText())
        assertEquals("hai", File(dir, "data/anh/2.png").readText())
        assertEquals("giu", File(dir, "data/ghi-chu.txt").readText())
        assertFalse(archive.exists())
    }

    @Test fun tepTrungTenFileNenKhongBiXoaTheoFileNen() {
        put(work, "game.zip", "tep cua nguoi choi")

        ExtractMove.moveAll(work, dir, archive)

        assertEquals("tep cua nguoi choi", File(dir, "game.zip").readText())
    }

    @Test fun thuMucTrungTenFileNenVanChuyenDuoc() {
        put(work, "game.zip/rom.gba", "rom")

        ExtractMove.moveAll(work, dir, archive)

        assertEquals("rom", File(dir, "game.zip/rom.gba").readText())
    }

    @Test fun tepKhongDeDuocThuMucThiGiuFileNenVaPhanConLai() {
        put(dir, "rom.gba/giu-cho.txt", "x")
        put(work, "rom.gba", "rom")

        assertThrows(IOException::class.java) { ExtractMove.moveAll(work, dir, archive) }

        assertTrue(archive.exists())
        assertEquals("rom", File(work, "rom.gba").readText())
    }
}
