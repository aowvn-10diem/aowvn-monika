package vn.aow.monika

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.play.PlayLicenses
import java.io.File

/** Màn Giấy phép bản Play liệt kê đủ mọi lõi trong tệp khóa, kèm giấy phép và nguồn ghim (GPL/MPL). */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class PlayLicensesTest {
    private fun lock(): JSONObject {
        val file = listOf(File("engines/play-cores.lock.json"), File("../engines/play-cores.lock.json")).first { it.isFile }
        return JSONObject(file.readText())
    }

    @Test fun everyBundledCoreIsListedWithLicenseAndPinnedSource() {
        val rows = PlayLicenses.parse(BuildConfig.PLAY_LICENSES).associateBy { it.name }
        val cores = lock().getJSONObject("cores")
        cores.keys().forEach { core ->
            val row = rows[core] ?: throw AssertionError("thiếu giấy phép lõi $core")
            assertEquals(cores.getJSONObject(core).getString("license"), row.license)
            assertTrue(row.source, row.source.startsWith("https://"))
            assertTrue(row.version, Regex("[0-9a-f]{40}").matches(row.version))
        }
        assertTrue("Ruffle đóng sẵn phải có giấy phép", "ruffle" in rows)
        assertTrue("J2ME Loader (Apache-2.0) phải có giấy phép", "J2ME Loader" in rows)
    }

    @Test fun malformedRowsAreDroppedAndCommitsShortened() {
        val rows = PlayLicenses.parse("mgba|MPL-2.0|https://x|0123456789abcdef0123456789abcdef01234567;hỏng|a;;x|y|z|")
        assertEquals(listOf("mgba"), rows.map { it.name })
        assertEquals("0123456", PlayLicenses.shortVersion(rows[0].version))
        assertEquals("0.8.0", PlayLicenses.shortVersion("0.8.0"))
    }
}
