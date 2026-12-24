package vn.aow.monika.pc

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.ui.ghep.GhepException
import vn.aow.monika.ui.ghep.GhepText
import vn.aow.monika.ui.ghep.WrongRom
import java.io.File
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class PackTest {
    @get:Rule val tmp = TemporaryFolder()

    private val rom = ByteArray(2048) { (it % 251).toByte() }
    /** IPS đổi 2 byte đầu thành "VN". */
    private val ips = "PATCH".toByteArray() + byteArrayOf(0, 0, 0, 0, 2) + "VN".toByteArray() + "EOF".toByteArray()
    private fun sha(b: ByteArray) = MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { "%02x".format(it) }
    private fun crc(b: ByteArray) = "%08x".format(CRC32().apply { update(b) }.value)

    private fun packDir(patch: ByteArray = ips): File = tmp.newFolder().also { dir ->
        File(dir, "monika-pack.json").writeText(
            """{"formatVersion":1,"patches":[{"id":"thu","title":"Game: Thử","system":"gba","romCrc32":"${crc(rom)}",
               "romSize":${rom.size},"patchSha256":"${sha(ips)}","version":"1.0","romRegion":"USA"}]}""",
        )
        File(dir, "monika-patch").mkdirs()
        File(dir, "monika-patch/${sha(ips)}").writeBytes(patch)
    }

    @Test fun `thu muc khong co goi thi mo binh thuong`() {
        assertTrue(PcPack.loadAll(tmp.newFolder()).isEmpty())
    }

    @Test fun `goi bi sua tep va thi bao cung loi voi Android`() {
        val error = runCatching { PcPack.loadAll(packDir("PATCHsai".toByteArray())) }.exceptionOrNull()
        assertTrue(error is GhepException)
        assertEquals(GhepText.PACKED_MISMATCH, error?.message)
    }

    @Test fun `tim dung ban ke ca trong zip, ghep ra tep moi va khong dung ROM goc`() {
        val pack = PcPack.loadAll(packDir()).single()
        assertEquals("Mỹ (USA)", pack.wanted.single().region)
        val downloads = tmp.newFolder("tai-ve")
        val zip = File(downloads, "game.zip")
        ZipOutputStream(zip.outputStream()).use { it.putNextEntry(ZipEntry("Game (USA).gba")); it.write(rom) }
        File(downloads, "ghi-chu.txt").writeBytes(rom)

        val found = pack.find(listOf(downloads)).found.single()
        assertEquals("Game (USA).gba", found.inZip)
        val before = zip.readBytes()
        val out = pack.apply(found, tmp.newFolder("game"))

        assertEquals("Game_ Thử.gba", out.name)
        assertArrayEquals("VN".toByteArray() + rom.copyOfRange(2, rom.size), out.readBytes())
        assertArrayEquals(before, zip.readBytes())
        assertEquals(listOf(out.name), out.parentFile.list()!!.toList())
    }

    @Test fun `sai ban thi noi ly do, khong ghep`() {
        val pack = PcPack.loadAll(packDir()).single()
        val dir = tmp.newFolder()
        val otherHash = File(dir, "a.gba").apply { writeBytes(ByteArray(rom.size)) }
        val otherSize = File(dir, "b.gba").apply { writeBytes(ByteArray(10)) }
        assertEquals(WrongRom.Reason.HASH, pack.check(otherHash).wrong.single().reason)
        assertEquals(WrongRom.Reason.SIZE, pack.check(otherSize).wrong.single().reason)
        assertTrue(pack.find(listOf(dir)).found.isEmpty())
    }

    private val full = ByteArray(4096) { if (it < 2000) (it % 251).toByte() else 0xFF.toByte() }

    private fun fullPack(): PcPack {
        val dir = tmp.newFolder()
        val sha1 = MessageDigest.getInstance("SHA-1").digest(full).joinToString("") { "%02x".format(it) }
        File(dir, "monika-pack.json").writeText(
            """{"formatVersion":1,"patches":[{"id":"du","title":"Dragon Quest","system":"gba","romCrc32":"${crc(full)}",
               "romSha1":"$sha1","romSize":${full.size},"patchSha256":"${sha(ips)}","version":"1.0"}]}""",
        )
        File(dir, "monika-patch").mkdirs()
        File(dir, "monika-patch/${sha(ips)}").writeBytes(ips)
        return PcPack.loadAll(dir).single()
    }

    @Test fun `ROM bi cat duoi hoac dem thua FF van ghep ra dung ban, khong sua tep goc`() {
        val pack = fullPack()
        val expected = "VN".toByteArray() + full.copyOfRange(2, full.size)
        for ((name, bytes) in listOf("cat" to full.copyOf(2100), "dem" to full + ByteArray(100_000) { 0xFF.toByte() })) {
            val dir = tmp.newFolder(name)
            val src = File(dir, "Dragon Quest (USA).gba").apply { writeBytes(bytes) }
            val found = pack.find(listOf(dir)).found.single()
            assertArrayEquals(expected, pack.apply(found, tmp.newFolder("game-$name")).readBytes())
            assertArrayEquals(bytes, src.readBytes())
        }
        val zips = tmp.newFolder("nen")
        ZipOutputStream(File(zips, "a.zip").outputStream()).use {
            it.putNextEntry(ZipEntry("Dragon Quest.gba")); it.write(full.copyOf(2100))
        }
        val inZip = pack.find(listOf(zips)).found.single()
        assertArrayEquals(expected, pack.apply(inZip, tmp.newFolder("game-nen")).readBytes())
    }

    @Test fun `tep la lech co thi khong doc trong thu muc, chon thang thi van thu`() {
        val pack = fullPack()
        val dir = tmp.newFolder()
        val renamed = File(dir, "abc.gba").apply { writeBytes(full.copyOf(2100)) }
        assertTrue(pack.find(listOf(dir)).found.isEmpty())
        assertEquals(full.size.toLong(), pack.check(renamed).found.single().resizeTo)
        val extra = full + ByteArray(8) { 1 }
        val bad = File(dir, "Dragon Quest.gba").apply { writeBytes(extra) }
        assertEquals(WrongRom("Dragon Quest.gba", WrongRom.Reason.SIZE, crc(extra)), pack.check(bad).wrong.single())
        assertEquals(crc(extra), pack.find(listOf(dir)).wrong.single().crc32)
    }

    @Test fun `ghep xong thi khong hien lai, mat ban ghep thi hien lai`() {
        val pack = PcPack.loadAll(packDir()).single()
        val data = PcData(tmp.newFolder())
        assertFalse(pack.isDone(data))
        val out = tmp.newFile("da-ghep.gba")
        pack.markDone(data, out)
        assertTrue(pack.isDone(data))
        out.delete()
        assertFalse(pack.isDone(data))
    }

    @Test fun `goi nhieu game thi nap du moi muc`() {
        val dir = packDir()
        val json = File(dir, "monika-pack.json")
        val one = json.readText().substringAfter('[').substringBeforeLast(']')
        json.writeText("""{"formatVersion":1,"patches":[$one,${one.replace("\"id\":\"thu\"", "\"id\":\"hai\"")}]}""")
        assertEquals(listOf("thu", "hai"), PcPack.loadAll(dir).map { it.entry.id })
    }

    @Test fun `goi dang 2 - ban ROM thu hai dung tep va rieng, ket qua sai thi khong de lai gi`() {
        val target = rom.copyOf().also { it[0] = 'V'.code.toByte(); it[1] = 'N'.code.toByte() }
        val other = rom.copyOf().also { it[0] = 'V'.code.toByte(); it[1] = 0x7F }
        /** IPS chỉ sửa byte 1: áp lên bản chính thì byte 0 vẫn sai. */
        val second = "PATCH".toByteArray() + byteArrayOf(0, 0, 1, 0, 1) + "N".toByteArray() + "EOF".toByteArray()
        fun sha1(b: ByteArray) = MessageDigest.getInstance("SHA-1").digest(b).joinToString("") { "%02x".format(it) }
        fun dir(output: ByteArray) = tmp.newFolder().also { d ->
            File(d, "monika-pack.json").writeText(
                """{"formatVersion":2,"patches":[{"id":"thu","title":"Game","system":"gba","romCrc32":"${crc(rom)}",
                   "romSize":${rom.size},"patchSha256":"${sha(ips)}","version":"1.0","romRegion":"USA",
                   "outputSha1":"${sha1(output)}","outputSize":${output.size},
                   "otherRoms":[{"romCrc32":"${crc(other)}","romSize":${other.size},"romRegion":"Europe","patchSha256":"${sha(second)}"}]}]}""",
            )
            File(d, "monika-patch").mkdirs()
            File(d, "monika-patch/${sha(ips)}").writeBytes(ips)
            File(d, "monika-patch/${sha(second)}").writeBytes(second)
        }
        val files = tmp.newFolder("roms")
        val europe = File(files, "Game (Europe).gba").apply { writeBytes(other) }

        val pack = PcPack.loadAll(dir(target)).single()
        assertEquals(2, pack.wanted.size)
        val out = pack.apply(pack.check(europe).found.single(), tmp.newFolder("ra"))
        assertArrayEquals(target, out.readBytes())

        val wrongPack = PcPack.loadAll(dir(rom)).single()
        val games = tmp.newFolder("sai")
        val error = runCatching { wrongPack.apply(wrongPack.check(europe).found.single(), games) }.exceptionOrNull()
        assertEquals(GhepText.WRONG_OUTPUT, error?.message)
        assertTrue(games.list()!!.isEmpty())
    }
}
