package vn.aow.monika.pc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Chuyển save game Java giữa hai trình chạy. Tệp mẫu viết đúng như RecordStore.java của FreeJ2ME-Plus và nj_lib_rms.c của nano_j2me. */
class JavaSavesTest {
    @get:Rule val tmp = TemporaryFolder()
    private val home by lazy { tmp.newFolder("Hiệp sĩ") }
    private val jar by lazy {
        File(tmp.root, "game.jar").apply {
            ZipOutputStream(outputStream()).use { it.putNextEntry(ZipEntry("META-INF/MANIFEST.MF")); it.write("MIDlet-Name: x\r\nMIDlet-1: Hiệp sĩ: 2, /i.png, \r\n A.B\r\n".toByteArray()) }
        }
    }
    private val saves by lazy { JavaSaves(home, jar) }

    private fun machine(name: String, records: Map<Int, ByteArray>, at: Long, base: String = "0a1b2c3d04$name") {
        val dir = File(home, "rms/Hiep si").apply { mkdirs() }
        File(dir, "$base.rms").writeText(
            "{\n  \"rmsVersion\": \"1.0.0\",\n  \"rmsDate\": \"2026-12-30 10:00:00\",\n  \"ownerVersion\": \"1.0\",\n  \"otherWrite\": 0,\n  \"lastModified\": 1798000000123,\n  \"modificationCount\": 9,\n" +
                "  \"authentication\": 0,\n  \"ownerVendor\": \"Ai, \"đó\"\",\n  \"password\": \"null\",\n  \"recordName\": \"$name\",\n  \"baseName\": \"$base\",\n  \"ownerName\": \"Hiep si\",\n  \"compatibleLastId\": 8,\n" +
                records.keys.joinToString("") { "  \"tag:$it\": 0,\n" } + "  \"ids\": ${records.keys.toList()}\n}",
        )
        records.forEach { (id, data) -> File(dir, "$base.$id").writeBytes(data) }
        dir.listFiles()!!.forEach { it.setLastModified(at) }
    }

    private fun hex(file: File) = file.readBytes().joinToString("") { "%02x".format(it) }

    @Test fun machineSavesBecomeNanoSaves() {
        machine("diem", linkedMapOf(1 to byteArrayOf(1, 2, 3), 5 to byteArrayOf()), 1_700_000_000_000)
        saves.bring(JavaEngine.NANO)
        // NJRS, bản 1, số tiếp theo 8, hai bản ghi, rồi giờ sửa.
        assertEquals("4e4a5253" + "0001" + "0000" + "0008" + "0002" + "00010003010203" + "00050000" + "4e4a4d5400000001" + "%016x".format(1798000000123), hex(File(home, "nano/diem.rms")))
        assertEquals("save gốc còn nguyên", 3, File(home, "rms/Hiep si").list()!!.size)
        assertFalse(File(home, "save-cu").exists())
    }

    @Test fun newerSaveWinsAndTheOldOneIsKept() {
        machine("diem", mapOf(1 to byteArrayOf(1)), 1_700_000_000_000)
        saves.bring(JavaEngine.NANO)
        val nano = File(home, "nano/diem.rms")
        val mine = JavaSaves.toNano(JavaSaves.Store("diem", 9, 5, listOf(3 to byteArrayOf(7))))
        nano.writeBytes(mine)
        nano.setLastModified(1_800_000_000_000)
        saves.bring(JavaEngine.NANO)
        assertArrayEquals("save của máy Java cũ hơn thì không được đè", mine, nano.readBytes())

        saves.bring(JavaEngine.MACHINE)
        val files = File(home, "rms/Hiep si").listFiles()!!
        assertEquals(listOf("diem"), files.map { it.name })
        // Kiểu cũ của FreeJ2ME: 1, số tiếp theo, số bản ghi, độ dài và ruột, giờ sửa, số thứ tự.
        assertEquals("0001" + "0009" + "0001" + "000107" + "0000000000000005" + "00000003", hex(files[0]))
        val kept = File(home, "save-cu").walk().filter { it.isFile }.map { it.name }.sorted().toList()
        assertEquals(listOf("0a1b2c3d04diem.1", "0a1b2c3d04diem.rms"), kept)

        nano.setLastModified(1)
        saves.bring(JavaEngine.NANO)
        assertEquals("đổi qua đổi lại khi máy Java chưa kịp mở kho", mine.toList(), nano.readBytes().toList())
    }

    @Test fun firstMachineSaveGoesToTheFolderNamedAfterTheGame() {
        File(home, "nano").mkdirs()
        File(home, "nano/a.rms").writeBytes(JavaSaves.toNano(JavaSaves.Store("a", 2, 5, listOf(1 to ByteArray(3)))))
        saves.bring(JavaEngine.MACHINE)
        assertTrue(File(home, "rms/Hiệp sĩ 2/a").isFile)
    }

    /** nano_j2me hỏng ngay lúc mở, sau khi đã kịp ghi linh tinh: máy Java phải thấy đúng save cũ của nó. */
    @Test fun failedStartOfNanoDoesNotTouchMachineSaves() {
        machine("diem", mapOf(1 to byteArrayOf(1)), 1_700_000_000_000)
        val before = File(home, "rms").walk().filter { it.isFile }.associate { it.name to hex(it) }
        saves.bring(JavaEngine.NANO)
        File(home, "nano/diem.rms").writeText("dở dang")
        saves.forgetNano()
        saves.bring(JavaEngine.MACHINE)
        assertEquals(before, File(home, "rms").walk().filter { it.isFile }.associate { it.name to hex(it) })
        assertEquals("dở dang", File(home, "save-cu").walk().single { it.name == "diem.rms" }.readText())

        File(home, "rms").deleteRecursively()
        File(home, "nano/rac.rms").apply { parentFile.mkdirs(); writeText("dở dang") }
        JavaSaves(home, jar).apply { forgetNano(); bring(JavaEngine.MACHINE) }
        assertFalse(File(home, "rms").exists())
    }

    /** Đang chơi bằng nano_j2me lâu rồi, một hôm nó hỏng lúc mở: máy Java nhận save mới nhất, không quay về save ngày xưa. */
    @Test fun failedStartKeepsProgressMadeWithNano() {
        machine("diem", mapOf(1 to byteArrayOf(1)), 1_700_000_000_000)
        saves.bring(JavaEngine.NANO)
        val played = File(home, "nano/diem.rms").apply { writeBytes(JavaSaves.toNano(JavaSaves.Store("diem", 2, 1_700_000_900_000, listOf(1 to byteArrayOf(9))))); setLastModified(1_700_000_900_000) }
        JavaSaves(home, jar).apply { bring(JavaEngine.NANO); forgetNano(); bring(JavaEngine.MACHINE) }
        assertTrue(played.isFile)
        JavaSaves(home, jar).bring(JavaEngine.NANO)
        assertEquals("9", DataInputStream(File(home, "rms").walk().single { it.isFile }.inputStream()).use { it.skipBytes(8); it.read().toString() })
    }

    /** Save của trình nào cũng vậy: đang bị chương trình khác giữ thì không đổi gì cả và nói rõ, không coi như chưa có save. */
    @Test fun heldSaveStopsEverything() {
        machine("diem", mapOf(1 to byteArrayOf(1)), 1_700_000_000_000)
        saves.bring(JavaEngine.NANO)
        val nano = File(home, "nano/diem.rms")
        val away = nano.copyTo(File(home, "cat"))
        nano.delete(); nano.mkdir() // có đó mà không mở được, như tệp bị khóa
        for (engine in JavaEngine.entries) assertThrows(SaveHeldException::class.java) { saves.bring(engine) }
        nano.delete(); away.copyTo(nano)
        saves.bring(JavaEngine.MACHINE)
        assertEquals("1", DataInputStream(File(home, "rms").walk().single { it.isFile }.inputStream()).use { it.skipBytes(8); it.read().toString() })
    }

    @Test fun bigRecordSurvives() {
        machine("to", mapOf(1 to ByteArray(70_000) { it.toByte() }, 2 to byteArrayOf(4)), 1_700_000_000_000)
        saves.bring(JavaEngine.NANO)
        val nano = File(home, "nano/to.rms").readBytes()
        assertEquals(12 + 4 + 5 + 12 + 8 + 70_000 + 16, nano.size)
        File(home, "nano/to.rms").setLastModified(1_800_000_000_000)
        assertThrows("kiểu của máy Java không chứa nổi", IllegalStateException::class.java) { saves.bring(JavaEngine.MACHINE) }
        assertEquals("chưa thay gì", 3, File(home, "rms/Hiep si").list()!!.size)
    }

    @Test fun unreadableSaveStopsTheMove() {
        machine("kh?", mapOf(1 to byteArrayOf(1)), 1_700_000_000_000, "0a1b2c3d03a2g_")
        assertThrows(IllegalStateException::class.java) { saves.bring(JavaEngine.NANO) }
        assertFalse(File(home, "nano").exists())
    }

    @Test fun engineIsRememberedPerGame() {
        val core = tmp.newFile("loi.dll")
        assertEquals(JavaEngine.NANO, JavaEngine.of(home, core))
        JavaEngine.choose(home, JavaEngine.MACHINE)
        assertEquals(JavaEngine.MACHINE, JavaEngine.of(home, core))
        JavaEngine.choose(home, JavaEngine.NANO)
        assertEquals(JavaEngine.NANO, JavaEngine.of(home, core))
        assertEquals("gói thiếu lõi", JavaEngine.MACHINE, JavaEngine.of(home, File(tmp.root, "khong-co.dll")))
    }

    @Test fun knowsWhenAGameDidNotStart() {
        assertTrue(JavaEngine.failed("[nano] cannot instantiate Game: java/lang/NoClassDefFoundError"))
        assertTrue(JavaEngine.failed("run ended: uncaught exception (exit code 1)"))
        assertFalse(JavaEngine.failed("run ended: the MIDlet exited\nrunning Game (heap 32 MB, device generic)"))
    }
}
