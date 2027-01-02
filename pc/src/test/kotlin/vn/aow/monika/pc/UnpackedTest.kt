package vn.aow.monika.pc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.thread

class UnpackedTest {
    @get:Rule val tmp = TemporaryFolder()
    private val root by lazy { File(tmp.root, "tam") }
    private val system = PcCatalog.systems.first { it.id == "gba" }

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>): PcGame {
        val file = File(tmp.root, "$name.zip")
        ZipOutputStream(file.outputStream()).use { z -> for ((n, data) in entries) { z.putNextEntry(ZipEntry(n)); z.write(data); z.closeEntry() } }
        return PcGame(name, system, file, entries.first().first)
    }

    private fun kept() = root.walk().filter { it.isFile }.map { it.name }.sorted().toList()

    @Test fun openingAgainDoesNotUnpackAgain() {
        val game = zip("Zelda", "trong/game.gba" to byteArrayOf(1, 2))
        val first = Unpacked(root).rom(game)
        assertEquals("Zelda.gba", first.name) // save mang tên này
        first.writeBytes(byteArrayOf(9)) // dấu để biết có bị giải nén lại không
        assertArrayEquals(byteArrayOf(9), Unpacked(root).rom(game).readBytes())
    }

    @Test fun aReplacedZipIsUnpackedAfresh() {
        Unpacked(root).rom(zip("Zelda", "game.gba" to byteArrayOf(1)))
        assertArrayEquals(byteArrayOf(5, 6), Unpacked(root).rom(zip("Zelda", "game.gba" to byteArrayOf(5, 6))).readBytes())
    }

    @Test fun theRomIsReadyOnceItsPageWasOpened() {
        val game = zip("Zelda", "game.gba" to byteArrayOf(1))
        val unpacked = Unpacked(root)
        unpacked.prepare(game)
        assertEquals(listOf("Zelda.gba"), kept())
        assertArrayEquals(byteArrayOf(1), unpacked.rom(game).readBytes())
    }

    /** Lướt qua nhiều game thì game trước phải dừng ngay, và không để lại bản dở dang cho lần chơi sau. */
    @Test fun leavingThePageStopsTheWork() {
        val big = zip("To", "to.gba" to ByteArray(200 shl 20))
        val small = zip("Nho", "nho.gba" to byteArrayOf(1))
        val unpacked = Unpacked(root)
        val work = thread { unpacked.prepare(big) }
        while (kept().isEmpty()) Thread.sleep(1)
        unpacked.prepare(small)
        work.join()
        assertEquals(listOf("Nho.gba"), kept())
        assertEquals(200L shl 20, unpacked.rom(big).length())
    }

    @Test fun onlyRecentGamesAreKept() {
        val unpacked = Unpacked(root, limit = 250)
        val games = (1..4).map { zip("Game $it", "g.gba" to ByteArray(100)) }
        for (game in games) { unpacked.rom(game); Thread.sleep(15) }
        assertEquals(listOf("Game 3.gba", "Game 4.gba"), kept())
        unpacked.rom(games[2]); Thread.sleep(15)
        unpacked.rom(games[0])
        assertEquals(listOf("Game 1.gba", "Game 3.gba"), kept())
    }

    @Test fun leftoversOfOlderVersionsAreRemoved() {
        root.mkdirs()
        File(root, "Zelda.gba").writeText("của bản 0.2.1")
        File(root, "cd").mkdirs()
        File(root, "0123456789abcdef0123.dang").mkdirs()
        val rom = Unpacked(root).rom(zip("Mario", "m.gba" to byteArrayOf(1)))
        assertEquals(listOf(rom.parentFile.name), root.list()!!.toList())
    }

    /** Trình giải nén nhanh nhận đúng lời dặn; nó hỏng thì vẫn mở được game bằng cách cũ. */
    @Test fun fastHelperIsUsedAndMayFail() {
        assumeTrue(File("/bin/sh").canExecute())
        val told = File(tmp.root, "loi-dan.txt")
        fun helper(after: String) = File(tmp.root, "giup.sh").apply { writeText("#!/bin/sh\ncat > '$told'\n$after\n"); setExecutable(true) }
        val game = zip("Đĩa", "trong/dia.cue" to byteArrayOf(1, 2), "trong/" to byteArrayOf(), "trong/dia.bin" to byteArrayOf(3))
        // Làm đúng việc của trình thật: tạo từng tệp được dặn, ở đây là chữ "x".
        val out = Unpacked(root, helper = helper("tail -n +2 '$told' | while IFS='\t' read a b c d; do printf x > \"\$d\"; done".replace("\\t", "\t")), big = 0).rom(game)
        assertEquals("x", out.readText())
        val lines = told.readLines()
        assertEquals(game.file.path, lines[0])
        assertEquals(listOf("0\t2\t${crc(1, 2)}", "2\t1\t${crc(3)}"), lines.drop(1).map { it.substringBeforeLast('\t') })
        root.deleteRecursively()
        assertArrayEquals(byteArrayOf(1, 2), Unpacked(root, helper = helper("exit 1"), big = 0).rom(game).readBytes())
        assertEquals(listOf("dia.bin", "Đĩa.cue"), kept())
    }

    private fun crc(vararg bytes: Byte) = CRC32().apply { update(bytes) }.value

    @Test fun aZipCannotWriteOutsideItsFolder() {
        val game = zip("Xau", "dia.cue" to byteArrayOf(1), "../../ngoai.bin" to byteArrayOf(2))
        assertThrows(IOException::class.java) { Unpacked(root).rom(game) }
        assertFalse(File(tmp.root, "ngoai.bin").exists())
        assertTrue(kept().isEmpty())
    }
}
