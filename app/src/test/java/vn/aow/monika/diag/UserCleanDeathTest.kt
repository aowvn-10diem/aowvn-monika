package vn.aow.monika.diag

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import vn.aow.monika.ui.TestApp
import java.io.File

/**
 * #955 #777 #981 (nhóm #549): người chơi vuốt tắt hoặc bấm dọn máy, và Android thu hồi app đang ở nền, từng bị ghi
 * thành "Game bị hệ thống tắt". Nhiều hãng máy không dùng `REASON_USER_REQUESTED` mà ghi `REASON_OTHER` kèm mô tả riêng.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class UserCleanDeathTest {
    private val context get() = ApplicationProvider.getApplicationContext<Context>()
    private val diag get() = File(context.filesDir, "diag")
    private val pid = 5151
    private val cached = ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
    private val foreground = ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND

    @Before fun clean() {
        Diagnostics.end(context)
        diag.deleteRecursively()
        Diagnostics.pending.value = null
    }

    private fun session(stage: String) {
        val now = System.currentTimeMillis()
        val s = Diagnostics.Session(pid, now - 60_000, "libretro", "mgba", "kiểm thử", system = "GBA",
            stage = stage, stageAt = now - 1_000, lastAlive = now - 10)
        File(diag, "active-session.json").apply { parentFile!!.mkdirs() }
            .writeText(Json.encodeToString(Diagnostics.Session.serializer(), s))
    }

    private fun exit(reason: Int, description: String?, importance: Int) {
        val type = Class.forName("android.app.ApplicationExitInfo")
        val info = type.getDeclaredConstructor().newInstance()
        fun set(name: String, value: Int) = type.getMethod(name, Int::class.javaPrimitiveType).invoke(info, value)
        set("setPid", pid); set("setReason", reason); set("setImportance", importance)
        type.getMethod("setProcessName", String::class.java).invoke(info, "${context.packageName}:game")
        type.getMethod("setTimestamp", Long::class.javaPrimitiveType).invoke(info, System.currentTimeMillis() - 5)
        if (description != null) type.getMethod("setDescription", String::class.java).invoke(info, description)
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(info)
    }

    @Test fun swipingTheAppAwayIsNotACrashWhateverTheStage() {
        session("first-frame")
        exit(ApplicationExitInfo.REASON_OTHER, "SwipeUpClean", foreground)
        assertNull(Diagnostics.collect(context))
        assertEquals(0, Diagnostics.list(context).size)
    }

    @Test fun oneKeyCleanIsNotACrash() {
        session("paused")
        exit(ApplicationExitInfo.REASON_OTHER, "OneKeyClean", cached)
        assertNull(Diagnostics.collect(context))
    }

    @Test fun vendorManualSwipeCleanIsNotACrash() {
        session("paused")
        exit(ApplicationExitInfo.REASON_OTHER, "[Swipe-up clean] manual_swipUpClean", foreground)
        assertNull(Diagnostics.collect(context))
    }

    @Test fun systemReclaimingACachedBackgroundGameIsNotACrash() {
        session("paused")
        exit(ApplicationExitInfo.REASON_OTHER, "o-kill:392", cached)
        assertNull(Diagnostics.collect(context))
    }

    /** Đang chơi mà bị tắt vì thiếu bộ nhớ thì vẫn là việc phải biết. */
    @Test fun systemKillWhilePlayingIsStillReported() {
        session("playing")
        exit(ApplicationExitInfo.REASON_OTHER, "critical_mem_pressure", cached)
        assertEquals("killed", Diagnostics.collect(context)?.kind)
    }

    /** Bị tín hiệu giết khi đang ở nền không phải dọn máy: giữ báo cáo. */
    @Test fun signalInBackgroundIsStillReported() {
        session("paused")
        exit(ApplicationExitInfo.REASON_SIGNALED, null, cached)
        val r = Diagnostics.collect(context)
        assertEquals("killed", r?.kind)
        assertTrue("bị tắt khi đã chuyển sang app khác phải nói rõ: ${r?.title}", r!!.title.contains("ở nền"))
    }

    /** #981: máy không ghi lý do, game đang ở nền → gần như chắc là dọn máy, không lập báo cáo. */
    @Test fun missingReasonWhileInBackgroundIsNotReported() {
        session("paused")
        assertNull(Diagnostics.collect(context))
    }

    @Test fun missingReasonWhilePlayingIsStillReported() {
        session("playing")
        assertEquals("noexit", Diagnostics.collect(context)?.kind)
    }
}
