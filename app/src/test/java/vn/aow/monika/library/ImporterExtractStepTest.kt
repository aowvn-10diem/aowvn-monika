package vn.aow.monika.library

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.AppGraph
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.ui.TestApp
import java.io.File
import java.io.IOException

/**
 * #709: báo cáo `op:giai-nen` chỉ nêu định dạng file (`giai-nen:zip`), không nêu bộ giải nào đang chạy
 * nên không biết hỏng ở zip4j / 7-Zip native / bộ giải 7z thuần Java.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class ImporterExtractStepTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun setUp() {
        AppGraph.init(app)
        File(app.filesDir, "diag").deleteRecursively()
        Diagnostics.resetOpThrottle()
        Diagnostics.opSender = { _, _ -> }
    }

    @After fun tearDown() {
        Diagnostics.opSender = null
        Diagnostics.resetOpThrottle()
    }

    @Test fun baoCaoGiaiNenCoTenBoGiai() {
        val thrown = Importer.extractOp(app, "game.zip") { step ->
            step("zip4j")
            throw IOException("zip hỏng")
        }

        assertNotNull("lỗi phải trả lại cho nơi gọi", thrown)
        val reports = Diagnostics.list(app).filter { it.kind == "op-fail" && it.component == "op:giai-nen" }
        assertEquals("đúng một báo cáo cho một lần giải nén hỏng", 1, reports.size)
        assertTrue(
            "báo cáo phải nêu bộ giải đang chạy, không chỉ định dạng file: " + reports.first().detail,
            reports.first().detail.contains("bước: giai-nen:zip/zip4j"),
        )
    }
}
