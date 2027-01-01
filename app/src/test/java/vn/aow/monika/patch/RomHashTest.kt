package vn.aow.monika.patch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32

/** G1: băm ROM theo luồng, kể cả biến thể bỏ header. Dữ liệu giả tạo trong test. */
class RomHashTest {
    private fun crc(b: ByteArray, from: Int = 0) = "%08x".format(CRC32().also { it.update(b, from, b.size - from) }.value)
    private fun sha1(b: ByteArray, from: Int = 0) =
        MessageDigest.getInstance("SHA-1").also { it.update(b, from, b.size - from) }.digest().joinToString("") { "%02x".format(it) }
    private fun rom(size: Int) = ByteArray(size) { (it * 31 + 7).toByte() }

    /** Luồng trả từng mẩu 1 byte: kiểm việc đọc đủ 4 byte đầu và việc cắt header giữa các khối. */
    private fun trickle(b: ByteArray): InputStream = object : FilterInputStream(ByteArrayInputStream(b)) {
        override fun read(buf: ByteArray, off: Int, len: Int) = super.read(buf, off, minOf(len, 1))
    }

    @Test fun plainFileHasNoHeaderlessVariant() {
        val b = rom(200_000)
        val info = RomHash.hash(ByteArrayInputStream(b), b.size.toLong(), "game.gba", "file:///x/game.gba")
        assertEquals(b.size.toLong(), info.size)
        assertEquals(crc(b), info.crc32)
        assertEquals(sha1(b), info.sha1)
        assertEquals("game.gba", info.name)
        assertEquals("file:///x/game.gba", info.uri)
        assertNull(info.headerlessCrc32)
        assertNull(info.headerlessSha1)
    }

    @Test fun inesHeaderIsStrippedByMagic() {
        val b = rom(16 + 32 * 1024).also { it[0] = 'N'.code.toByte(); it[1] = 'E'.code.toByte(); it[2] = 'S'.code.toByte(); it[3] = 0x1A }
        val info = RomHash.hash(trickle(b), -1, "bat-ky-ten.bin")
        assertEquals(crc(b), info.crc32)
        assertEquals(crc(b, 16), info.headerlessCrc32)
        assertEquals(sha1(b, 16), info.headerlessSha1)
    }

    @Test fun snesHeaderOnlyWhenExtensionAndSizeMatch() {
        val headered = rom(512 + 128 * 1024)
        val info = RomHash.hash(ByteArrayInputStream(headered), headered.size.toLong(), "Game.SMC")
        assertEquals(crc(headered, 512), info.headerlessCrc32)
        assertEquals(sha1(headered, 512), info.headerlessSha1)
        // Băm qua luồng nhỏ giọt cũng ra đúng.
        assertEquals(crc(headered, 512), RomHash.hash(trickle(headered), -1, "g.sfc").headerlessCrc32)

        val clean = rom(128 * 1024)
        assertNull(RomHash.hash(ByteArrayInputStream(clean), clean.size.toLong(), "g.sfc").headerlessCrc32)
        assertNull(RomHash.hash(ByteArrayInputStream(headered), headered.size.toLong(), "g.gba").headerlessCrc32)
    }

    @Test fun largeStreamUsesActualByteCount() {
        val b = rom(RomHash.BUFFER * 3 + 17)
        val info = RomHash.hash(ByteArrayInputStream(b), 5, "disc.iso")
        assertEquals(b.size.toLong(), info.size)
        assertEquals(crc(b), info.crc32)
    }

    @Test fun crcHexIsPadded() {
        assertEquals("0000000f", RomHash.crcHex(15))
    }
}
