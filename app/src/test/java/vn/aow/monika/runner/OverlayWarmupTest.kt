package vn.aow.monika.runner

import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.mutableStateOf
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi", application = vn.aow.monika.ui.TestApp::class)
class OverlayWarmupTest {
    private val app = ApplicationProvider.getApplicationContext<Context>()
    private val marks = app.getSharedPreferences("monika_warmup", Context.MODE_PRIVATE)

    /** Lớp phím phải dựng được ở cửa sổ không thuộc ComponentActivity: thiếu một vai nào thì Compose ném lỗi và sập tiến trình chờ. */
    @Test fun overlayComposesWithoutAComponentActivity() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val owner = OverlayWarmup.Owner().apply { resume() }
        val shown = mutableStateOf(false)
        val view = OverlayWarmup.overlay(activity, owner) { shown.value }
        activity.setContentView(FrameLayout(activity).also { root -> owner.attach(activity.window.decorView); root.addView(view) })
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        assertTrue(view.hasComposition)
        shown.value = true
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        view.measure(View.MeasureSpec.makeMeasureSpec(822, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(1782, View.MeasureSpec.EXACTLY))
        assertEquals(822, view.measuredWidth)
        owner.destroy()
    }

    /** Vẽ thử làm sập tiến trình hai lần liền thì máy đó không vẽ thử nữa. */
    @Test fun givesUpAfterTwoFailures() {
        marks.edit().putInt("pending", 2).commit()
        var done = 0
        OverlayWarmup(app) { done++ }.start()
        assertEquals(1, done)
        assertEquals(2, marks.getInt("pending", 0))
    }

    @Test fun closingTwiceReportsOnce() {
        var done = 0
        OverlayWarmup(app) { done++ }.run { finish("cut"); finish("cut") }
        assertEquals(1, done)
    }

    /** Bấm Chơi khi đang vẽ dở không phải là hỏng: trước đây hai lần như vậy là máy thôi vẽ thử mãi mãi. */
    @Test fun openingAGameMidwayIsNotAFailure() {
        marks.edit().putInt("pending", 1).commit()
        OverlayWarmup(app) {}.finish("cut")
        assertEquals(0, marks.getInt("pending", 0))
    }

    @Test fun smallPhonesKeepTheirMemory() {
        val gib = 1024L * 1024 * 1024
        assertTrue(GamePreload.hasRoom(4 * gib, lowMemory = false, lowRamDevice = false))
        assertTrue(GamePreload.hasRoom((2.8 * gib).toLong(), lowMemory = false, lowRamDevice = false)) // máy "3 GB"
        assertFalse(GamePreload.hasRoom(2 * gib, lowMemory = false, lowRamDevice = false))
        assertFalse(GamePreload.hasRoom(8 * gib, lowMemory = true, lowRamDevice = false))
        assertFalse(GamePreload.hasRoom(8 * gib, lowMemory = false, lowRamDevice = true))
    }
}
