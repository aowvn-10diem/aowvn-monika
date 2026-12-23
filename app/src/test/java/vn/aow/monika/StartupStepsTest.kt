package vn.aow.monika

import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.diag.Diagnostics
import vn.aow.monika.ui.TestApp
import java.io.File

/** #739 #753: bước khởi động không thiết yếu lỗi → ghi op-fail "khoi-dong/<bước>", không ném ra ngoài (trừ lỗi máy ảo, hủy). */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class StartupStepsTest {
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()

    @Before fun setUp() {
        File(app.filesDir, "diag").deleteRecursively()
        Diagnostics.resetOpThrottle()
        Diagnostics.opSender = null
    }

    @After fun tearDown() = Diagnostics.resetOpThrottle()

    private fun startupFails() = Diagnostics.list(app).filter { it.kind == "op-fail" && it.component == "op:${StartupSteps.OP}" }

    @Test fun successfulStepReturnsTrueAndRecordsNothing() {
        var ran = false
        assertTrue(StartupSteps.run(app, StartupSteps.CHANNELS) { ran = true })
        assertTrue(ran)
        assertTrue(startupFails().isEmpty())
    }

    @Test fun failingStepIsRecordedNotThrown() {
        assertFalse(StartupSteps.run(app, StartupSteps.CHANNELS) { throw IllegalStateException("giả lỗi kênh") })
        val reports = startupFails()
        assertEquals(1, reports.size)
        assertEquals("${StartupSteps.OP}/${StartupSteps.CHANNELS}: IllegalStateException", reports.single().reason)
    }

    @Test fun missingClassOnThisDeviceIsRecordedNotThrown() {
        assertFalse(StartupSteps.run(app, StartupSteps.CACHE_CLEAN) { throw NoClassDefFoundError("androidx/work/Giả") })
        assertEquals(1, startupFails().size)
    }

    @Test fun virtualMachineErrorStillPropagates() {
        assertThrows(OutOfMemoryError::class.java) {
            StartupSteps.run(app, StartupSteps.STORAGE_CLEAN) { throw OutOfMemoryError("giả") }
        }
    }

    @Test fun cancellationPropagatesWithoutReport() {
        assertThrows(CancellationException::class.java) {
            StartupSteps.run(app, StartupSteps.LIBRARY_SCAN) { throw CancellationException("hủy") }
        }
        assertTrue(startupFails().isEmpty())
    }

    @Test fun suspendStepIsRecordedNotThrown() = runBlocking {
        assertFalse(StartupSteps.runSuspend(app, StartupSteps.CONFIG_REFRESH) { throw IllegalArgumentException("giả") })
        assertEquals(1, startupFails().size)
    }

    @Test fun gameProcessesAreRecognisedMainProcessIsNot() {
        assertTrue(StartupSteps.isGameProcess("com.aow.monika.play:game"))
        assertTrue(StartupSteps.isGameProcess("com.aow.monika:midlet"))
        assertFalse(StartupSteps.isGameProcess("com.aow.monika"))
        assertFalse(StartupSteps.isGameProcess(""))
    }

    /** #739: việc nặng lúc khởi động chờ tới khi có màn mở, và chỉ chạy một lần dù mở thêm màn. */
    @Test fun firstActivityRunsBlockOnceOnly() {
        var runs = 0
        StartupSteps.onFirstActivity(app) { runs++ }
        assertEquals("chưa có màn nào mở thì chưa chạy", 0, runs)
        org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).create()
        assertEquals(1, runs)
        org.robolectric.Robolectric.buildActivity(android.app.Activity::class.java).create()
        assertEquals("mở màn thứ hai không chạy lại", 1, runs)
    }
}
