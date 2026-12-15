package vn.aow.monika.patch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RomHashCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val info = RomInfo("content://x/a.sfc", "a.sfc", 1536, "aaaaaaaa", "b".repeat(40), "cccccccc", "d".repeat(40))

    @Test fun keyedByUriSizeAndMtime() {
        val f = File(tmp.root, "c.tsv")
        RomHashCache(f).apply { put(info, 99); save() }
        val c = RomHashCache(f)
        assertEquals(info, c.get(info.uri, 1536, 99))
        assertNull(c.get(info.uri, 1536, 100)) // đổi mtime → băm lại
        assertNull(c.get(info.uri, 1537, 99))  // đổi size → băm lại
        assertNull(c.get("content://x/b.sfc", 1536, 99))
    }

    @Test fun corruptOrForeignFileIsIgnored() {
        val f = File(tmp.root, "c.tsv").apply { writeText("rác\n1\t2\n") }
        assertNull(RomHashCache(f).get(info.uri, 1536, 99))
        f.writeText("monika-rom-hash-v1\ncontent://x\t1\t2\tn\tKHONGHEX\t${"b".repeat(40)}\t\t\n")
        assertNull(RomHashCache(f).get("content://x", 1, 2))
    }

    @Test fun evictsOldestBeyondLimit() {
        val c = RomHashCache(File(tmp.root, "c.tsv"), maxEntries = 2)
        repeat(3) { c.put(info.copy(uri = "u$it"), 1) }
        assertNull(c.get("u0", info.size, 1))
        assertEquals("u2", c.get("u2", info.size, 1)?.uri)
    }
}
