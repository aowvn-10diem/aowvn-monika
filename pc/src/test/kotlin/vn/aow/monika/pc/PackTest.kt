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
}
