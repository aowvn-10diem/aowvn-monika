package vn.aow.monika

import androidx.test.core.app.ApplicationProvider
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.play.PlayLicenses
import java.io.File

/**
 * Màn Giấy phép bản Play: liệt kê đủ app, mọi lõi trong tệp khóa và thành phần đi kèm, kèm giấy phép, nguồn ghim
 * và toàn văn giấy phép đọc được từ assets (không cần mạng). Thiếu toàn văn của một giấy phép là test đỏ.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [34])
class PlayLicensesTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    private fun lock(): JSONObject {
        val file = listOf(File("engines/play-cores.lock.json"), File("../engines/play-cores.lock.json")).first { it.isFile }
        return JSONObject(file.readText())
    }

    private val rows get() = PlayLicenses.parse(BuildConfig.PLAY_LICENSES)

    @Test fun everyBundledCoreIsListedWithLicenseAndPinnedSource() {
        val byName = rows.associateBy { it.name }
        val cores = lock().getJSONObject("cores")
        cores.keys().forEach { core ->
            val row = byName[core] ?: throw AssertionError("thiếu giấy phép lõi $core")
            assertEquals(cores.getJSONObject(core).getString("license"), row.license)
            assertTrue(row.source, row.source.startsWith("https://"))
            assertTrue(row.version, Regex("[0-9a-f]{40}").matches(row.version))
        }
        for (name in listOf("Aow Monika", "ruffle", "libretrodroid", "rcheevos", "oboe", "J2ME Loader", "Fluent UI System Icons")) {
            assertTrue("thiếu dòng giấy phép $name", name in byName)
        }
    }

    @Test fun everyRowHasReadableFullLicenseText() {
        for (row in rows) {
            assertTrue("${row.name}: không có tệp toàn văn", row.texts.isNotEmpty())
            val text = PlayLicenses.fullText(context, row)
            assertTrue("${row.name}: toàn văn quá ngắn (${text.length} ký tự)", text.length > 500)
        }
        val gpl = rows.first { it.name == "Aow Monika" }
        assertTrue(PlayLicenses.fullText(context, gpl).contains("GNU GENERAL PUBLIC LICENSE"))
    }

    @Test fun malformedRowsAreDroppedAndSpdxMapsToAssets() {
        val parsed = PlayLicenses.parse(
            "mgba|MPL-2.0|https://x|0123456789abcdef0123456789abcdef01234567|-;hỏng|a;;x|y|z|w|;r|MIT OR Apache-2.0|https://r|0.8.0|-",
        )
        assertEquals(listOf("mgba", "r"), parsed.map { it.name })
        assertEquals(listOf("licenses/spdx/MPL-2.0.txt"), parsed[0].texts)
        assertEquals(listOf("licenses/spdx/MIT.txt", "licenses/spdx/Apache-2.0.txt"), parsed[1].texts)
        assertEquals(listOf("licenses/spdx/GPL-2.0.txt"), PlayLicenses.spdxTexts("GPL-2.0-or-later"))
        assertEquals("0123456", PlayLicenses.shortVersion(parsed[0].version))
        assertEquals("0.8.0", PlayLicenses.shortVersion("0.8.0"))
    }
}
