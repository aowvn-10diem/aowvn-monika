package vn.aow.monika.pc

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class CoreStoreTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun zip(vararg files: Pair<String, String>) = tmp.newFile().also { f ->
        ZipOutputStream(f.outputStream()).use { z -> files.forEach { (n, t) -> z.putNextEntry(ZipEntry(n)); z.write(t.toByteArray()); z.closeEntry() } }
    }

    private fun core(zip: File, version: String = "cores-windows-1-aa") = PcCore("https://packs.example/x.zip", sha256(zip), version)

    private fun store(core: PcCore?, zip: File, downloads: MutableList<String> = mutableListOf()) =
        CoreStore(File(tmp.root, "cores").apply { mkdirs() }, File(tmp.root, "loi"), File(tmp.root, "he-thong"), listOfNotNull(core).associateBy { "pcsx_rearmed" }) { url, to, onBytes ->
            downloads += url
            zip.copyTo(to, overwrite = true)
            onBytes(to.length())
        }

    @Test fun downloadsOnceThenUsesTheSavedCore() {
        val zip = zip("pcsx_rearmed_libretro.dll" to "loi", "pcsx_rearmed_libretro.info" to "x", "GIAY-PHEP/COPYING" to "gpl", "he-thong/PPSSPP/a.zim" to "anh")
        val downloads = mutableListOf<String>()
        val store = store(core(zip), zip, downloads)
        assertTrue(store.canDownload("pcsx_rearmed"))
        var bytes = 0L
        val dll = store.fetch("pcsx_rearmed") { bytes = it }
        assertEquals("loi", dll.readText())
        assertEquals(zip.length(), bytes)
        assertEquals("anh", File(tmp.root, "he-thong/PPSSPP/a.zim").readText())
        assertFalse(store.canDownload("pcsx_rearmed"))
        assertEquals(dll, store.fetch("pcsx_rearmed"))
        assertEquals(1, downloads.size)
    }

    @Test fun newVersionReplacesTheOldOne() {
        val old = zip("a_libretro.dll" to "cũ")
        store(core(old, "v1"), old).fetch("pcsx_rearmed")
        val new = zip("a_libretro.dll" to "mới")
        val store = store(core(new, "v2"), new)
        assertNull(store.find("pcsx_rearmed"))
        assertEquals("mới", store.fetch("pcsx_rearmed").readText())
        assertEquals(listOf("v2"), File(tmp.root, "loi/pcsx_rearmed").list()!!.toList())
    }

    @Test fun wrongHashOrBadPackageLeavesNothingBehind() {
        val good = zip("a_libretro.dll" to "x")
        for ((entry, served) in listOf(
            core(good) to zip("a_libretro.dll" to "khác"),
            zip("doc.txt" to "x").let { core(it) to it },
            zip("../thoat.txt" to "x", "a_libretro.dll" to "x").let { core(it) to it },
        )) {
            val store = store(entry, served)
            assertThrows(IOException::class.java) { store.fetch("pcsx_rearmed") }
            assertNull(store.find("pcsx_rearmed"))
            assertTrue(File(tmp.root, "loi").walk().none { it.isFile })
        }
        assertFalse(File(tmp.root, "thoat.txt").exists())
    }

    @Test fun brokenConfigEntryIsIgnored() {
        val zip = zip("a_libretro.dll" to "x")
        val good = core(zip)
        for (bad in listOf(good.copy(sha256 = "ab"), good.copy(url = "ftp://x/y"), good.copy(version = "../ra-ngoai"), PcCore())) {
            assertFalse(store(bad, zip).canDownload("pcsx_rearmed"))
        }
    }

    @Test fun systemAppearsOnlyWhenItsCoreIsBundledOrDownloadable() {
        val sha = "a".repeat(64)
        fun ids(pcCores: String) = PcCatalog.playable(PcCatalog.parse("""{"systems":[{"id":"gba","name":"GBA","core":"mgba"},{"id":"ps1","name":"PS1","core":"pcsx_rearmed"},{"id":"flash","name":"Flash"}]$pcCores}""")).map { it.id }
        assertEquals(listOf("gba"), ids(""))
        assertEquals(listOf("gba", "ps1"), ids(""","pcCores":{"pcsx_rearmed":{"url":"https://a.vn/x.zip","sha256":"$sha","version":"v1"}}"""))
    }

    @Test fun downloadedCoreIsPassedToRetroArchWithItsOwnInfoFolder() {
        val home = tmp.newFolder("ra")
        val data = PcData(tmp.newFolder("d"))
        val core = File(data.dir, "loi/pcsx_rearmed/v1/pcsx_rearmed_libretro.dll")
        RetroArch(home, data).writeConfigs("", core)
        val text = File(data.dir, "retroarch-monika.cfg").readText()
        assertTrue(text.contains("libretro_info_path = \"${core.parent}\""))
        RetroArch(home, data).writeConfigs("", File(home, "cores/mgba_libretro.dll"))
        assertTrue(File(data.dir, "retroarch-monika.cfg").readText().contains("libretro_info_path = \"${File(home, "info").path}\""))
    }
}
