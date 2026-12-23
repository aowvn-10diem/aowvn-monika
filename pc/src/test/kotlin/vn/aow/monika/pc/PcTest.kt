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
        val result = RetroArch(tmp.newFolder("trong"), PcData(tmp.newFolder("d"))).play(game)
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
}
