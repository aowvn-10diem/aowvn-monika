package vn.aow.monika.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.Writer
import java.nio.charset.Charset
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PcTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(name: String, vararg entries: String) = File(tmp.root, name).also { f ->
        ZipOutputStream(f.outputStream()).use { z -> entries.forEach { z.putNextEntry(ZipEntry(it)); z.write(1); z.closeEntry() } }
    }

    @Test fun configMapsNdsAndGbaToCores() {
        assertEquals(mapOf("nds" to "melondsds", "gba" to "mgba"), PcCatalog.systems.associate { it.id to it.core })
    }

    @Test fun scanFindsFilesFoldersAndZips() {
        File(tmp.root, "Pokemon Việt Hóa.GBA").writeText("x")
        tmp.newFolder("con").resolve("mario_kart.nds").writeText("x")
        zip("Zelda.zip", "doc.txt", "thu muc/zelda.nds")
        zip("anh.zip", "a.png")
        File(tmp.root, "hong.zip").writeText("không phải zip")
        File(tmp.root, "ghi-chu.txt").writeText("x")
        val games = GameScanner.scan(tmp.root)
        assertEquals(listOf("mario kart" to "nds", "Pokemon" to "gba", "Zelda" to "nds"), games.map { it.title to it.system.id })
        assertEquals("thu muc/zelda.nds", games.last().inZip)
    }

    @Test fun zipWithLegacyEncodedNameIsFoundAndExtracted() {
        val file = File(tmp.root, "Pokemon.zip")
        ZipOutputStream(file.outputStream(), Charset.forName("IBM437")).use { it.putNextEntry(ZipEntry("Pokémon Emerald.gba")); it.write(7); it.closeEntry() }
        val game = GameScanner.scan(tmp.root).single()
        assertEquals("gba", game.system.id)
        assertEquals(listOf<Byte>(7), RetroArch(tmp.newFolder("ra"), PcData(tmp.newFolder("d"))).romFile(game).readBytes().toList())
    }

    @Test fun zipsWithSameInnerNameKeepSeparateSaves() {
        zip("A.zip", "game.gba")
        zip("B.zip", "../../game.gba")
        val retro = RetroArch(tmp.newFolder("ra"), PcData(tmp.newFolder("d")))
        val roms = GameScanner.scan(tmp.root).map { retro.romFile(it) }
        assertEquals(listOf("A.gba", "B.gba"), roms.map { it.name })
        assertEquals(roms[0].parentFile, roms[1].parentFile)
    }

    @Test fun remembersVietnameseFolder() {
        val data = PcData(File(tmp.root, "dữ liệu"))
        val games = tmp.newFolder("Trò chơi")
        data.gameDir = games
        assertEquals(games.absoluteFile, PcData(data.dir).gameDir)
        games.delete()
        assertEquals(null, PcData(data.dir).gameDir)
    }

    @Test fun missingRetroArchGivesHelpfulError() {
        val game = PcGame("A", PcCatalog.systems.first(), File(tmp.root, "a.nds"))
        val result = RetroArch(tmp.newFolder("trong"), PcData(tmp.newFolder("d"))).play(game, listOf(game))
        assertTrue((result as RetroArch.Result.Failed).message.contains("giải nén lại"))
    }

    /** Ghi hỏng giữa chừng (tắt máy, đầy ổ) không được làm mất thư mục game đã chọn. */
    @Test fun failedWriteKeepsOldSettings() {
        val file = File(tmp.root, "cai-dat.properties").apply { writeText("thuMucGame=D:/Game") }
        val broken = object : Properties() {
            override fun store(writer: Writer, comments: String?) { writer.write("thu"); throw IOException("đầy ổ") }
        }
        assertTrue(runCatching { broken.storeSafely(file) }.isFailure)
        assertEquals("thuMucGame=D:/Game", file.readText())
        Properties().apply { setProperty("a", "1") }.storeSafely(file)
        assertTrue("a=1" in file.readText())
    }

    private fun game(path: String, bytes: Int = 1) = File(tmp.root, path).let {
        it.parentFile.mkdirs(); it.writeBytes(ByteArray(bytes)); PcGame(it.nameWithoutExtension, PcCatalog.systems.first(), it)
    }

    @Test fun sameNamedFilesGetTheirOwnSave() {
        val data = PcData(File(tmp.root, "dữ liệu"))
        val a = game("A/Zelda.nds")
        val b = game("B/zelda.nds", 2)
        val library = listOf(a, b)
        val slotA = SaveSlots(data).slotOf(a, library)
        File(data.saves, "Zelda.srm").writeText("của A")
        val slotB = SaveSlots(data).slotOf(b, library)
        assertEquals("game mở trước giữ chỗ cũ", "", slotA)
        assertTrue(slotB.isNotEmpty())
        assertEquals("game mới tinh không nhận save của game khác", null, File(data.saves, slotB).list())
        assertEquals("mở lại vẫn đúng chỗ", listOf("", slotB), library.map { SaveSlots(data).slotOf(it, library) })
        assertEquals("của A", File(data.saves, "Zelda.srm").readText())
    }

    /** Save có từ trước khi sửa lỗi: cả hai game đều phải thấy, vì không biết save là của game nào. */
    @Test fun oldSharedSaveReachesBothGamesUntouched() {
        val data = PcData(File(tmp.root, "d"))
        File(data.saves, "Zelda.srm").writeText("cũ")
        File(data.states, "Zelda.state1").writeText("nhanh")
        File(data.saves, "Zelda 2.srm").writeText("game khác")
        val a = game("A/Zelda.nds")
        val b = game("B/Zelda.zip", 2)
        val slots = SaveSlots(data)
        slots.slotOf(b, listOf(a, b))
        File(data.saves, "Zelda.srm").writeText("B chơi tiếp")
        val slotA = slots.slotOf(a, listOf(a, b))
        assertEquals(listOf("Zelda.srm"), File(data.saves, slotA).list()!!.toList())
        assertEquals("cũ", File(data.saves, "$slotA/Zelda.srm").readText())
        assertEquals("nhanh", File(data.states, "$slotA/Zelda.state1").readText())
        assertEquals("B chơi tiếp", File(data.saves, "Zelda.srm").readText())
    }

    @Test fun movedGameKeepsItsSaveButMissingDriveDoesNotLoseIt() {
        val data = PcData(File(tmp.root, "d"))
        val old = game("A/Zelda.nds", 5)
        val slots = SaveSlots(data)
        slots.slotOf(old, listOf(old))
        old.file.delete()
        val other = game("C/Zelda.nds", 9)
        assertTrue("ổ rời của game cũ đang rút: game khác không được chiếm save", slots.slotOf(other, listOf(other)).isNotEmpty())
        val moved = game("B/Zelda.nds", 5)
        assertEquals("dời thư mục thì vẫn là game cũ", "", slots.slotOf(moved, listOf(moved, other)))
    }

    @Test fun retroArchWritesIntoTheSlot() {
        val data = PcData(File(tmp.root, "d"))
        RetroArch(tmp.newFolder("ra"), data).writeConfigs("zelda-1a")
        val cfg = File(data.dir, "retroarch-monika.cfg").readText()
        assertTrue(cfg, "savefile_directory = \"${File(data.saves, "zelda-1a").path}\"" in cfg)
        assertTrue(cfg, "savestate_directory = \"${File(data.states, "zelda-1a").path}\"" in cfg)
    }
}
