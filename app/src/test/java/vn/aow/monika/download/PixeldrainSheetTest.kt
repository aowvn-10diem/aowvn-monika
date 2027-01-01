package vn.aow.monika.download

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.AppGraph
import vn.aow.monika.ui.TestApp

/** [A109] Bảng tải Pixeldrain: trạng thái từng tệp trong danh sách, và không bỏ tệp ở thư mục tạm khi màn mất. */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class PixeldrainSheetTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    @Before fun init() = AppGraph.init(app)

    /** Link không có tệp: bảng báo lỗi, không gọi mạng. */
    private fun sheet() = Robolectric.buildActivity(
        PixeldrainActivity::class.java,
        Intent(app, PixeldrainActivity::class.java).putExtra(PixeldrainActivity.EXTRA_URL, "https://pixeldrain.com/"),
    ).create().start().resume().visible()

    private fun job(id: String) = DlJob(900, PixeldrainHost.fileUrl(id), null, null, null, null)

    @Test fun huyThiBamLaiDuoc_luuXongGhiDaLuu() {
        val activity = sheet().get()
        val job = job("a1")
        assertNull(activity.fileStatus("a1"))
        activity.track(job.url, job)
        assertEquals("Đang tải", activity.fileStatus("a1"))
        AppGraph.browserDownloads.cancel(job)
        shadowOf(Looper.getMainLooper()).idle()
        assertNull("hủy rồi thì tải lại được", activity.fileStatus("a1"))
        job.state = DlState.SAVED
        assertEquals("Đã lưu", activity.fileStatus("a1"))
        job.state = DlState.FAILED
        assertNull(activity.fileStatus("a1"))
    }

    @Test fun manBiDungLaiKhiChuaChonNoiLuu_vanLuu() {
        val controller = sheet()
        val job = job("b2")
        controller.get().track(job.url, job)
        assertFalse(job.confirmed)
        controller.recreate()
        assertTrue("không được để tệp nằm lại ở .tmp", job.confirmed)
    }

    @Test fun doiCheDoToiHayCamTayCamKhongDungLaiMan() {
        val info = app.packageManager.getActivityInfo(ComponentName(app, PixeldrainActivity::class.java), 0)
        val need = ActivityInfo.CONFIG_UI_MODE or ActivityInfo.CONFIG_KEYBOARD or ActivityInfo.CONFIG_NAVIGATION
        assertEquals(need, info.configChanges and need)
    }
}
