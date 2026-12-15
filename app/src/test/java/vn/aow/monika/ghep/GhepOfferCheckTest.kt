package vn.aow.monika.ghep

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.config.PatchEntry
import java.io.File

/** G3b/G4a: logic chọn lời mời, chạy JVM với tệp tạm (không ROM thật). */
class GhepOfferCheckTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun rom(name: String, size: Int): File = tmp.newFile(name).also { it.writeBytes(ByteArray(size) { 1 }) }
    private fun entry(id: String, crc: String, size: Long = 0) = PatchEntry(id = id, title = "G $id", system = "gba", romCrc32 = crc, romSize = size, version = "1")
    private fun cand(f: File) = GhepOfferCheck.Candidate("k-${f.name}", "Game ${f.name}", "gba", f)

    @Test fun `gioi han ngan sach bam, game qua lon de lai luot sau`() {
        val a = rom("a.gba", 100)
        val calls = ArrayList<String>()
        val r = GhepOfferCheck.compute(emptyList(), listOf(entry("e", "11111111", 100)), listOf(cand(a)), emptySet()) { calls += it.name; "11111111" }
        assertEquals(listOf("a.gba"), calls)
        assertEquals("k-a.gba", r.single().gameKey)
    }

    @Test fun `khong bam game sai kich thuoc`() {
        val a = rom("a.gba", 100)
        val r = GhepOfferCheck.compute(emptyList(), listOf(entry("e", "11111111", 999)), listOf(cand(a)), emptySet()) { error("không được băm") }
        assertTrue(r.isEmpty())
    }

    @Test fun `loi doc tep thi bo game do, game khac van duoc xet`() {
        val bad = rom("bad.gba", 10); val ok = rom("ok.gba", 10)
        val r = GhepOfferCheck.compute(emptyList(), listOf(entry("e", "22222222")), listOf(cand(bad), cand(ok)), emptySet()) { f ->
            if (f.name == "bad.gba") throw java.io.IOException("hỏng") else "22222222"
        }
        assertEquals(listOf("k-ok.gba"), r.map { it.gameKey })
    }

    @Test fun `pack bao du khi config rong va khong can ROM`() {
        val r = GhepOfferCheck.compute(listOf(entry("p", "33333333")), emptyList(), emptyList(), emptySet()) { error("không băm") }
        assertEquals(OfferSource.PACK, r.single().source)
    }

    @Test fun `da bao thi khong bao lai`() {
        val a = rom("a.gba", 10)
        val r = GhepOfferCheck.compute(listOf(entry("p", "33333333")), listOf(entry("e", "44444444")), listOf(cand(a)), setOf("p@1", "e@1")) { "44444444" }
        assertTrue(r.isEmpty())
    }
}
