package vn.aow.monika.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    /** Lõi của mỗi hệ phải nằm trong danh sách mà bước đóng gói tách ra, nếu không hệ đó mở game là báo thiếu tệp. */
    @Test fun everySystemHasItsCorePackaged() {
        val packaged = Regex("""CORES = \(([^)]*)\)""").find(File("dong-goi/chuan-bi-retroarch.py").readText())!!.groupValues[1]
        val cores = Regex("\"(\\w+)\"").findAll(packaged).map { it.groupValues[1] }.toSet()
        val systems = PcCatalog.systems(java = false)
        assertEquals(cores, systems.map { it.core }.toSet())
        assertEquals(12, systems.size)
    }

    @Test fun famicomDisksAreLeftOutBecauseTheyNeedABios() {
        assertTrue("fds" !in PcCatalog.systems.flatMap { it.extensions })
        assertTrue("fds" in PcCatalog.config.systems.first { it.id == "nes" }.extensions)
    }

    @Test fun missingDiscFilesAreNamedBeforeTheGameStarts() {
        val retro = RetroArch(tmp.newFolder("ra"), PcData(tmp.newFolder("d")))
        val dir = tmp.newFolder("đĩa")
        val cue = File(dir, "Game.cue").apply { writeText("FILE \"Trò chơi.bin\" BINARY\n  TRACK 01 MODE2/2352\n") }
        val gdi = File(dir, "Game.gdi").apply { writeText("3\n1 0 4 2352 track01.bin 0\n2 756 0 2352 \"track 02.raw\" 0\n3 45000 4 2352 track 03.bin 0\n") }
        assertTrue(retro.missingDiscFiles(cue)!!.contains("Trò chơi.bin"))
        val message = retro.missingDiscFiles(gdi)!!
        for (name in listOf("track01.bin", "track 02.raw", "track 03.bin")) assertTrue(message, message.contains(name))
        for (name in listOf("Trò chơi.bin", "track01.bin", "track 02.raw", "track 03.bin")) File(dir, name).writeText("x")
        assertNull(retro.missingDiscFiles(cue))
        assertNull(retro.missingDiscFiles(gdi))
        assertNull(retro.missingDiscFiles(File(dir, "a.nes").apply { writeText("x") }))
    }

    @Test fun zippedDiscGameIsUnpackedWithAllItsFiles() {
        val zip = File(tmp.root, "Game đĩa.zip")
        ZipOutputStream(zip.outputStream()).use { z ->
            for ((n, t) in listOf("cd/game.cue" to "FILE \"game.bin\" BINARY", "cd/game.bin" to "du lieu")) { z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() }
        }
        val game = GameScanner.scan(tmp.root).single()
        assertEquals("ps1", game.system.id)
        val rom = RetroArch(tmp.newFolder("ra"), PcData(tmp.newFolder("d"))).romFile(game)
        assertEquals("Game đĩa.cue", rom.name) // save đặt theo tên này
        assertEquals("du lieu", File(rom.parentFile, "game.bin").readText())
    }

    @Test fun discsInsideAPlaylistAreNotListedTwice() {
        for (n in listOf("FF7 (Disc 1).cue", "FF7 (Disc 2).cue", "Khac.cue")) File(tmp.root, n).writeText("x")
        File(tmp.root, "FF7.m3u").writeText("# bộ đĩa\nFF7 (Disc 1).cue\nFF7 (Disc 2).cue\n")
        assertEquals(listOf("FF7.m3u", "Khac.cue"), GameScanner.scan(tmp.root).map { it.file.name }.sorted())
    }

    @Test fun playlistBelongsToTheMachineOfItsDiscs() {
        for (n in listOf("Shenmue (Disc 1).gdi", "Shenmue (Disc 2).gdi", "Khac.gdi")) File(tmp.root, n).writeText("x")
        File(tmp.root, "Shenmue.m3u").writeText("Shenmue (Disc 1).gdi\nShenmue (Disc 2).gdi\n")
        File(tmp.root, "Lạ.m3u").writeText("nhac.mp3\nKhac.gdi\n")
        val games = GameScanner.scan(tmp.root)
        // "Lạ.m3u" không nói rõ máy nào nên không được giấu đĩa của máy khác.
        assertEquals(mapOf("Shenmue.m3u" to "dc", "Khac.gdi" to "dc", "Lạ.m3u" to "ps1"), games.associate { it.file.name to it.system.id })
    }

    @Test fun unreadableTrackNameIsNotReportedAsMissing() {
        val gdi = tmp.newFile("Game.gdi").apply { writeBytes("1\n1 0 4 2352 ".toByteArray() + byteArrayOf(0x83.toByte(), 0x51, 0x81.toByte()) + ".bin 0\n".toByteArray()) }
        assertNull(RetroArch(tmp.newFolder("ra"), PcData(tmp.newFolder("d"))).missingDiscFiles(gdi))
    }

    @Test fun loadFailureTalksAboutTheGameFile() {
        val retro = RetroArch(tmp.newFolder("ra"), PcData(tmp.newFolder("d")))
        val game = PcGame("Tekken", PcCatalog.systems.first { it.id == "ps1" }, File("t.chd"))
        assertTrue(retro.failure(game, 1, File("log.txt")).startsWith("Không mở được Tekken"))
        assertTrue(retro.failure(game, -1073741819, File("log.txt")).startsWith("Game dừng đột ngột"))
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
        assertEquals(2, roms.map { it.path }.toSet().size)
    }

    @Test fun remembersVietnameseFoldersAndReadsOldSetting() {
        val data = PcData(File(tmp.root, "dữ liệu"))
        val games = listOf(tmp.newFolder("Trò chơi"), tmp.newFolder("Ổ rời"))
        data.gameDirs = games
        assertEquals(games.map { it.absoluteFile }, PcData(data.dir).gameDirs)
        data.gameDirs = emptyList()
        assertEquals(emptyList<File>(), PcData(data.dir).gameDirs)
        File(data.dir, "cai-dat.properties").writeText("thuMucGame=D:/Game")
        assertEquals("cài đặt của bản trước", listOf(File("D:/Game")), PcData(data.dir).gameDirs)
    }

    /** Ổ rời đã rút vẫn nằm trong danh sách nhưng không được chọn để ghi bản ghép. */
    @Test fun patchedGameNeverGoesToAnUnpluggedDrive() {
        val data = PcData(File(tmp.root, "d"))
        val gone = File(tmp.root, "đã rút").absoluteFile
        val here = tmp.newFolder("còn đây").absoluteFile
        data.gameDirs = listOf(gone, here)
        assertEquals(here, data.gameDir)
        assertEquals(here, data.patchedDir)
        data.addGameDir(here)
        assertEquals(listOf(gone, here), data.gameDirs)

        data.gameDirs = listOf(gone)
        assertEquals(null, data.gameDir)
        val own = File(data.dir, "Game").absoluteFile
        assertEquals(own, data.patchedDir.absoluteFile)
        data.addGameDir(data.patchedDir)
        assertEquals("giữ mục cũ, thêm mục mới", listOf(gone, own), data.gameDirs)
    }

    @Test fun nestedAndMissingFoldersAreScannedOnce() {
        game("A/B/x.nds")
        val found = GameScanner.scan(listOf(File(tmp.root, "A"), File(tmp.root, "A/B"), File(tmp.root, "đã rút")))
        assertEquals(1, found.size)
    }

    /** RetroArch xếp save vào thư mục con mang tên lõi: đây là chỗ nó ghi thật trên máy Windows của CI. */
    private fun PcData.save(name: String, slot: String = "") = File(saves, "$slot/melonDS DS/$name").apply { parentFile.mkdirs() }
    private fun PcData.state(name: String, slot: String = "") = File(states, "$slot/melonDS DS/$name").apply { parentFile.mkdirs() }

    @Test fun gamePageListsOnlyItsOwnSaves() {
        val data = PcData(File(tmp.root, "d"))
        listOf("Zelda.srm", "Zelda 2.srm").forEach { data.save(it).writeText("x") }
        listOf("Zelda.state", "Zelda.state3", "Zelda.state.auto").forEach { data.state(it).writeText("x") }
        val files = SaveSlots(data).filesOf(game("A/Zelda.nds"))
        assertEquals(setOf("Save trong game", "Save nhanh 0", "Save nhanh 3", "Save tự động"), files.map(::saveKind).toSet())
        assertEquals(4, files.size)
        // Game trùng tên chưa chơi lần nào không được hiện save của game đã giữ chỗ chung.
        val (first, second) = game("A/Zelda.nds") to game("B/Zelda.nds")
        SaveSlots(data).slotOf(first, listOf(first))
        assertEquals(4, SaveSlots(data).filesOf(first).size)
        assertEquals(emptyList<File>(), SaveSlots(data).filesOf(second))
        assertEquals(listOf("1 KB", "5 MB", "1,5 GB"), listOf(10L, 5L shl 20, 3L shl 29).map(::sizeText))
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
        data.save("Zelda.srm").writeText("của A")
        val slotB = SaveSlots(data).slotOf(b, library)
        assertEquals("game mở trước giữ chỗ cũ", "", slotA)
        assertTrue(slotB.isNotEmpty())
        assertEquals("game mới tinh không nhận save của game khác", null, data.save("", slotB).list())
        assertEquals("mở lại vẫn đúng chỗ", listOf("", slotB), library.map { SaveSlots(data).slotOf(it, library) })
        assertEquals("của A", data.save("Zelda.srm").readText())
    }

    /** Save có từ trước khi sửa lỗi: cả hai game đều phải thấy, vì không biết save là của game nào. */
    @Test fun oldSharedSaveReachesBothGamesUntouched() {
        val data = PcData(File(tmp.root, "d"))
        data.save("Zelda.srm").writeText("cũ")
        data.state("Zelda.state1").writeText("nhanh")
        data.save("Zelda 2.srm").writeText("game khác")
        val a = game("A/Zelda.nds")
        val b = game("B/Zelda.zip", 2)
        val slots = SaveSlots(data)
        slots.slotOf(b, listOf(a, b))
        data.save("Zelda.srm").writeText("B chơi tiếp")
        val slotA = slots.slotOf(a, listOf(a, b))
        assertEquals(listOf("Zelda.srm"), data.save("", slotA).list()!!.toList())
        assertEquals("cũ", data.save("Zelda.srm", slotA).readText())
        assertEquals("nhanh", data.state("Zelda.state1", slotA).readText())
        assertEquals("B chơi tiếp", data.save("Zelda.srm").readText())
    }

    /** Đổi tên thư mục game hay ổ rời đổi chữ: mỗi game phải thấy đúng save của mình, mở theo thứ tự nào cũng vậy. */
    @Test fun movedTwinsKeepTheirOwnSaves() {
        for (hashedWhilePlaying in listOf(true, false)) for (originalFirst in listOf(true, false)) {
            val case = "băm=$hashedWhilePlaying, bản gốc trước=$originalFirst"
            val root = tmp.newFolder()
            fun at(dir: String, fill: Byte) = File(root, "$dir/Zelda.nds").let {
                it.parentFile.mkdirs(); it.writeBytes(ByteArray(64) { fill }); PcGame("Zelda", PcCatalog.systems.first(), it)
            }
            val data = PcData(File(root, "d"))
            val before = listOf(at("E/goc", 1), at("E/viet-hoa", 2))
            val saves = before.map { g ->
                SaveSlots(data).run { slotOf(g, before).also { if (hashedWhilePlaying) remember(g) } }.also { data.save("Zelda.srm", it).writeText(g.file.parentFile.name) }
            }
            assertEquals(case, 2, saves.toSet().size)
            assertTrue(File(root, "E").renameTo(File(root, "F")))
            val after = before.map { it.copy(file = File(root, "F/${it.file.parentFile.name}/Zelda.nds")) }
            for (g in if (originalFirst) after else after.reversed()) {
                assertEquals(case, g.file.parentFile.name, data.save("Zelda.srm", SaveSlots(data).slotOf(g, after)).readText())
            }
        }
    }

    @Test fun missingDriveDoesNotGiveItsSaveAway() {
        val data = PcData(File(tmp.root, "d"))
        val old = game("A/Zelda.nds", 5)
        val slots = SaveSlots(data)
        slots.slotOf(old, listOf(old))
        slots.remember(old)
        old.file.delete()
        val other = game("C/Zelda.nds", 5).apply { file.writeText("khác!") }
        assertTrue("ổ rời của game cũ đang rút: game khác không được chiếm save", slots.slotOf(other, listOf(other)).isNotEmpty())
        val moved = game("B/Zelda.nds", 5)
        assertEquals("dời thư mục thì vẫn là game cũ", "", slots.slotOf(moved, listOf(moved, other)))
    }

    /** Vá Việt hóa đè lên tệp cũ: vẫn là chỗ save cũ, và sổ phải nhận ra nội dung mới khi tệp bị dời sau đó. */
    @Test fun patchedInPlaceKeepsSaveAndIsRecognisedLater() {
        val data = PcData(File(tmp.root, "d"))
        val g = game("A/Zelda.nds", 5)
        val slots = SaveSlots(data)
        slots.slotOf(g, listOf(g)); slots.remember(g)
        g.file.writeText("đã vá Việt hóa")
        g.file.setLastModified(1_000_000)
        assertEquals("", slots.slotOf(g, listOf(g)))
        slots.remember(g)
        val moved = File(tmp.root, "B").apply { mkdirs() }.resolve("Zelda.nds").also { g.file.renameTo(it) }
        assertEquals("", slots.slotOf(g.copy(file = moved), listOf(g.copy(file = moved))))
    }

    /** Sổ save toàn số 0 (mất điện lúc ghi), bị cắt cụt hay bị xóa: vẫn mở được game và mỗi game vẫn về đúng save của mình. */
    @Test fun brokenSaveBookNeverLocksGamesOut() {
        for (how in listOf("toàn số 0", "cắt cụt", "xóa", "hỏng cả hai")) {
            val root = tmp.newFolder()
            fun at(dir: String, fill: Byte) = File(root, "$dir/Zelda.nds").let {
                it.parentFile.mkdirs(); it.writeBytes(ByteArray(64) { fill }); PcGame("Zelda", PcCatalog.systems.first(), it)
            }
            val data = PcData(File(root, "d"))
            val library = listOf(at("goc", 1), at("viet-hoa", 2))
            val slots = library.map { g -> SaveSlots(data).run { slotOf(g, library).also { remember(g) } } }
            File(data.saves, slots[1]).mkdirs() // đã chơi nên có chỗ chứa save riêng
            val book = File(data.dir, "chu-save.json")
            val old = File(data.dir, "chu-save.json.cu")
            when (how) {
                "toàn số 0" -> book.writeBytes(ByteArray(300))
                "cắt cụt" -> book.writeText(book.readText().take(40))
                "xóa" -> assertTrue(book.delete())
                else -> { book.writeBytes(ByteArray(300)); old.writeText("{") }
            }
            // Mở bản Việt hóa trước: nó có thư mục riêng nên phải về đúng thư mục đó, không được chiếm chỗ chung.
            val again = library.reversed().map { SaveSlots(data).slotOf(it, library) }.reversed()
            assertEquals(how, slots, again)
        }
    }

    @Test fun identicalCopyBringsTheSaveAlong() {
        val data = PcData(File(tmp.root, "d"))
        val a = game("A/Zelda.nds", 5)
        val slots = SaveSlots(data)
        slots.slotOf(a, listOf(a))
        data.save("Zelda.srm").writeText("đang chơi")
        val b = game("B/Zelda.nds", 5)
        val slot = slots.slotOf(b, listOf(a, b))
        assertTrue(slot.isNotEmpty())
        assertEquals("đang chơi", data.save("Zelda.srm", slot).readText())
    }

    @Test fun retroArchWritesIntoTheSlot() {
        val data = PcData(File(tmp.root, "d"))
        RetroArch(tmp.newFolder("ra"), data).writeConfigs("zelda-1a")
        val cfg = File(data.dir, "retroarch-monika.cfg").readText()
        assertTrue(cfg, "savefile_directory = \"${File(data.saves, "zelda-1a").path}\"" in cfg)
        assertTrue(cfg, "savestate_directory = \"${File(data.states, "zelda-1a").path}\"" in cfg)
    }
}
