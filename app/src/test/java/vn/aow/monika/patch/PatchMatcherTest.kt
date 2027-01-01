package vn.aow.monika.patch

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** G1: luật khớp hash (đặc tả mục 4). */
class PatchMatcherTest {
    private fun rom(uri: String, crc: String, sha: String = "1".repeat(40), size: Long = 1024, hCrc: String? = null, hSha: String? = null) =
        RomInfo(uri, uri.substringAfterLast('/'), size, crc, sha, hCrc, hSha)

    private fun manifest(vararg sources: RomSource) = PatchManifest(
        formatVersion = 1, id = "aow-x", game = "X", system = "snes", patchFormat = PatchFormat.BPS,
        patchFile = "patch.bps", patchSha256 = "0".repeat(64), version = "1", outputName = "X.sfc", sources = sources.toList(),
    )

    private val a = rom("file:///a.sfc", "aaaaaaaa")
    private val b = rom("file:///b.sfc", "bbbbbbbb")

    @Test fun foundSingle() {
        val src = RomSource("aaaaaaaa", null, 1024)
        val r = PatchMatcher.match(manifest(src), listOf(a, b))
        assertEquals(MatchResult.Found(a, src), r)
    }

    @Test fun notFoundListsWanted() {
        val src = RomSource("cccccccc", null, null)
        assertEquals(MatchResult.NotFound(listOf(src)), PatchMatcher.match(manifest(src), listOf(a, b)))
    }

    @Test fun sizeMustMatchWhenDeclared() {
        assertTrue(PatchMatcher.match(manifest(RomSource("aaaaaaaa", null, 2048)), listOf(a)) is MatchResult.NotFound)
    }

    @Test fun ambiguousWhenSameHashInManyFiles() {
        val a2 = a.copy(uri = "file:///khac/a.sfc")
        val r = PatchMatcher.match(manifest(RomSource("aaaaaaaa", null, null)), listOf(a, a2, a))
        assertEquals(MatchResult.Ambiguous(listOf(a, a2)), r)
    }

    @Test fun everyDeclaredHashMustMatch() {
        val good = RomSource("aaaaaaaa", "1".repeat(40), null)
        val badSha = RomSource("aaaaaaaa", "2".repeat(40), null)
        val shaOnly = RomSource(null, "1".repeat(40), null)
        assertTrue(PatchMatcher.matches(good, a))
        assertFalse(PatchMatcher.matches(badSha, a))
        assertTrue(PatchMatcher.matches(shaOnly, a))
        assertFalse(PatchMatcher.matches(RomSource(null, null, null), a))
        assertTrue(PatchMatcher.matches(RomSource("AAAAAAAA", null, null), a)) // chữ hoa vẫn khớp
    }

    @Test fun headerlessUsesStrippedHashAndSize() {
        val headered = rom("file:///h.smc", "11111111", size = 512 + 1024, hCrc = "22222222", hSha = "3".repeat(40))
        val src = RomSource("22222222", null, 1024, headerless = true)
        assertTrue(PatchMatcher.matches(src, headered))
        assertFalse(PatchMatcher.matches(src.copy(headerless = false), headered))
        assertFalse(PatchMatcher.matches(src.copy(size = 1000), headered))
        assertFalse(PatchMatcher.matches(src, a)) // tệp không có header thì không có biến thể headerless
    }

    @Test fun multiDiscNeedsEveryDisc() {
        val d1 = RomSource("aaaaaaaa", null, null, disc = 1)
        val d2 = RomSource("bbbbbbbb", null, null, disc = 2)
        val m = manifest(d1, d2)
        assertEquals(MatchResult.NotFound(listOf(d2)), PatchMatcher.match(m, listOf(a)))
        assertEquals(MatchResult.Found(a, d1), PatchMatcher.match(m, listOf(b, a)))
        val discs = PatchMatcher.matchDiscs(m, listOf(b, a))
        assertEquals(listOf(1, 2), discs.keys.toList())
        assertEquals(MatchResult.Found(b, d2), discs[2])
        val b2 = b.copy(uri = "file:///b2.bin")
        assertEquals(MatchResult.Ambiguous(listOf(b, b2)), PatchMatcher.match(m, listOf(a, b, b2)))
    }

    @Test fun acceptsFiltersBySize() {
        val f = PatchMatcher.accepts(manifest(RomSource("aaaaaaaa", null, 1024), RomSource("bbbbbbbb", null, 4096, headerless = true)))
        assertTrue(f("x", 1024))
        assertTrue(f("x", 4096 + 512))
        assertTrue(f("x", 4096 + 16))
        assertFalse(f("x", 4096))
        assertFalse(f("x", 999))
        val any = PatchMatcher.accepts(manifest(RomSource("aaaaaaaa", null, null)))
        assertTrue(any("x", 5))
        assertFalse(any("x", 0))
    }
}
