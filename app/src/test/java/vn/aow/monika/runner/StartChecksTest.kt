package vn.aow.monika.runner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** Kiểm trước khi nạp lõi: dừng đúng chỗ với đúng bước chẩn đoán, và không chặn game bình thường. */
class StartChecksTest {
    @get:Rule val tmp = TemporaryFolder()
    private val crumbs = mutableListOf<String>()
    private val saves by lazy { tmp.newFolder("saves") }

    private fun check(core: String, game: File) = StartChecks.first(core, game, saves, { "Kho" }) { tag, _ -> crumbs += tag }

    @Test fun ordinaryGamePasses() {
        val rom = tmp.newFile("game.gba").apply { writeBytes(ByteArray(64)) }
        assertNull(check("mgba", rom))
        assertTrue(crumbs.isEmpty())
    }

    @Test fun discWithMissingTrackStops() {
        val cue = tmp.newFile("game.cue").apply { writeText("FILE \"track 1.bin\" BINARY\n  TRACK 01 MODE2/2352\n") }
        val block = check("pcsx_rearmed", cue)!!
        assertEquals("disc-set-incomplete", block.stage)
        assertTrue(block.message.contains("track 1.bin"))
        assertEquals(listOf("disc-set"), crumbs)
    }

    @Test fun saveFileOpenedAsNdsGameStopsOnlyForTheNdsCore() {
        val save = tmp.newFile("game.sav").apply { writeBytes(ByteArray(512)) }
        assertEquals("nds-rom-invalid", check("melondsds", save)!!.stage)
        assertNull(check("mgba", save))
    }

    @Test fun blockedCitraSaveFolderCarriesTheProblem() {
        File(saves, "Citra").writeText("chan")
        val rom = tmp.newFile("game.3ds")
        val block = check(CitraSaveDir.CORE, rom)!!
        assertEquals("citra-save-blocked", block.stage)
        assertEquals("blocked-by-file", block.save!!.code)
        assertNull(check("mgba", rom))
    }
}
