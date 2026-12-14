package vn.aow.monika.patch

import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp
import java.io.File
import java.util.zip.CRC32

/** G1: quét thư mục `file://` (Thư viện của app), lọc theo kích thước, cache, rồi khớp manifest. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class RomIndexScanTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Test fun scansFolderFiltersAndMatches() = runBlocking {
        val root = tmp.newFolder("roms")
        val wanted = ByteArray(4096) { (it * 13).toByte() }
        File(root, "sub").mkdirs()
        File(root, "sub/game.sfc").writeBytes(wanted)
        File(root, "khac.bin").writeBytes(ByteArray(100))
        File(root, ".an.sfc").writeBytes(wanted)
        val crc = "%08x".format(CRC32().also { it.update(wanted) }.value)
        val manifest = PatchManifest(1, "aow-x", "X", "snes", PatchFormat.BPS, "patch.bps", "0".repeat(64), "1", "X.sfc",
            listOf(RomSource(crc, null, 4096)))

        val progress = mutableListOf<Int>()
        val roms = RomIndex.scan(app, listOf(Uri.fromFile(root)), { progress += it }, PatchMatcher.accepts(manifest))
        assertEquals(listOf("game.sfc"), roms.map { it.name })
        assertEquals(100, progress.last())
        val found = PatchMatcher.match(manifest, roms) as MatchResult.Found
        assertTrue(found.rom.uri.endsWith("/sub/game.sfc"))

        // Lần 2 lấy từ cache, kết quả như cũ.
        assertEquals(roms, RomIndex.scan(app, listOf(Uri.fromFile(root)), accept = PatchMatcher.accepts(manifest)))
    }
}
