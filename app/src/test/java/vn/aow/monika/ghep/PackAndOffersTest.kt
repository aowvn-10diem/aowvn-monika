package vn.aow.monika.ghep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.config.PatchEntry

/** G3b + G4a: đọc monika-pack.json chặt chẽ và so khớp Thư viện theo hash. */
class PackAndOffersTest {
    private fun entry(id: String = "a", crc: String = "A1B2C3D4", system: String = "snes", size: Long = 0, ver: String = "1") =
        PatchEntry(id = id, title = "Game $id", system = system, romCrc32 = crc, romSize = size, version = ver)

    @Test fun `pack hop le doc duoc`() {
        val r = PackFile.parse("""{"formatVersion":1,"patches":[{"id":"a","title":"Game A","romCrc32":"a1b2c3d4","patchUrl":"https://github.com/aowvn-10diem/x/a.bps"}]}""")
        assertEquals(listOf("a"), r.map { it.id })
    }

    @Test fun `pack hong, qua lon, phien ban moi deu tra rong`() {
        assertTrue(PackFile.parse(null).isEmpty())
        assertTrue(PackFile.parse("khong phai json").isEmpty())
        assertTrue(PackFile.parse("""{"formatVersion":3,"patches":[{"id":"a","title":"A","romCrc32":"a1b2c3d4"}]}""").isEmpty())
        assertTrue(PackFile.parse(" ".repeat(PackFile.MAX_BYTES + 1)).isEmpty())
    }

    @Test fun `bo muc sai crc, sha1, chuoi qua dai, trung id, qua 16 muc`() {
        val items = listOf(
            """{"id":"ok","title":"OK","romCrc32":"a1b2c3d4"}""",
            """{"id":"crc-sai","title":"X","romCrc32":"xyz"}""",
            """{"id":"sha-sai","title":"X","romCrc32":"a1b2c3d4","romSha1":"12"}""",
            """{"id":"dai","title":"${"x".repeat(300)}","romCrc32":"a1b2c3d4"}""",
            """{"id":"ok","title":"Trung","romCrc32":"a1b2c3d4"}""",
        ) + (1..20).map { """{"id":"m$it","title":"M","romCrc32":"a1b2c3d4"}""" }
        val r = PackFile.parse("""{"patches":[${items.joinToString(",")}]}""")
        assertEquals(PackFile.MAX_ENTRIES, r.size)
        assertEquals("ok", r.first().id)
        assertTrue(r.none { it.id in setOf("crc-sai", "sha-sai", "dai") })
        assertEquals(1, r.count { it.id == "ok" })
    }

    @Test fun `game trong Thu vien trung hash thi co loi moi`() {
        val owned = listOf(OwnedRom("k1", "Game A", "snes", "a1b2c3d4", 1024))
        val offers = PatchOffers.forLibrary(listOf(entry()), owned, emptySet())
        assertEquals(1, offers.size)
        assertEquals("k1", offers.single().gameKey)
    }

    @Test fun `sai he may, sai hash, sai size thi khong co loi moi`() {
        val owned = OwnedRom("k1", "G", "snes", "a1b2c3d4", 1024)
        assertTrue(PatchOffers.forLibrary(listOf(entry(system = "gba")), listOf(owned), emptySet()).isEmpty())
        assertTrue(PatchOffers.forLibrary(listOf(entry(crc = "11111111")), listOf(owned), emptySet()).isEmpty())
        assertTrue(PatchOffers.forLibrary(listOf(entry(size = 2048)), listOf(owned), emptySet()).isEmpty())
    }

    @Test fun `da bao roi thi khong bao lai, doi phien ban thi bao lai`() {
        val owned = listOf(OwnedRom("k1", "G", "snes", "a1b2c3d4", 1024))
        assertTrue(PatchOffers.forLibrary(listOf(entry(ver = "1")), owned, setOf("a@1")).isEmpty())
        assertEquals(1, PatchOffers.forLibrary(listOf(entry(ver = "2")), owned, setOf("a@1")).size)
    }

    @Test fun `pack bao 1 lan moi phien ban, khong can co ROM`() {
        val e = entry()
        assertEquals(1, PatchOffers.forPack(listOf(e), emptySet()).size)
        assertTrue(PatchOffers.forPack(listOf(e), setOf("a@1")).isEmpty())
    }

    @Test fun `chi bam game khi he may co muc config va size hop le`() {
        val es = listOf(entry(system = "snes", size = 1024))
        assertTrue(PatchOffers.worthHashing(es, "snes", 1024))
        assertTrue(!PatchOffers.worthHashing(es, "snes", 999))
        assertTrue(!PatchOffers.worthHashing(es, "gba", 1024))
    }

    @Test fun `entry doi sang PatchInfo giu hash chu thuong va khong co link ROM`() {
        val info = entry().toInfo()
        assertEquals("a1b2c3d4", info.wanted.single().crc32)
        assertEquals("Game a", info.game)
    }

    @Test fun `crc32 theo luong khop gia tri chuan`() {
        // CRC32("123456789") = cbf43926
        assertEquals("cbf43926", RomHashing.crc32("123456789".byteInputStream()))
    }
}
