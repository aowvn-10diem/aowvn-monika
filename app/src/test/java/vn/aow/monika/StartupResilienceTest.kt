package vn.aow.monika

import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import vn.aow.monika.diag.Diagnostics
import java.io.File

/**
 * #739 #753: Application thật (cả hai flavor), một bước khởi động không thiết yếu ném lỗi
 * → onCreate vẫn chạy xong, AppGraph dùng được và Diagnostics có báo cáo op-fail của đúng bước đó.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = StartupResilienceTest.App::class, sdk = [34])
class StartupResilienceTest {
    /** App thật, bỏ khởi tạo J2ME (Robolectric không nạp được javax.*), giả lỗi ở bước tạo kênh thông báo. */
    class App : MonikaApp() {
        var created = false
        val attempted = mutableListOf<String>()

        override fun initJ2me() {}

        // MonikaApp thật gắn CrashReporter (ở attachBaseContext) làm handler mặc định của JVM; handler đó gọi
        // exitProcess(10) khi có lỗi chưa bắt, làm chết cả tiến trình test của Gradle. Trả lại handler cũ.
        private val jvmHandler: Thread.UncaughtExceptionHandler? = Thread.getDefaultUncaughtExceptionHandler()
        private fun restoreJvmHandler() = Thread.setDefaultUncaughtExceptionHandler(jvmHandler)

        override fun attachBaseContext(base: android.content.Context) {
            try {
                super.attachBaseContext(base)
            } finally {
                restoreJvmHandler()
            }
        }

        override fun onCreate() {
            // Cùng JVM có thể còn cửa sổ chống spam / báo cáo của test trước.
            Diagnostics.resetOpThrottle()
            File(filesDir, "diag").deleteRecursively()
            try {
                super.onCreate()
            } finally {
                restoreJvmHandler()
            }
            created = true
        }

        override fun runOptionalStep(name: String, block: () -> Unit): Boolean {
            synchronized(attempted) { attempted += name }
            return super.runOptionalStep(name) {
                if (name == StartupSteps.CHANNELS) throw IllegalStateException("giả lỗi tạo kênh thông báo")
                block()
            }
        }
    }

    @Test fun failingOptionalStepDoesNotStopStartup() {
        val app = ApplicationProvider.getApplicationContext<App>()
        assertTrue("onCreate phải chạy xong dù một bước lỗi", app.created)
        assertTrue(synchronized(app.attempted) { StartupSteps.CHANNELS in app.attempted })
        // Bước thiết yếu đã chạy: đồ thị thành phần dùng được.
        assertEquals(app, AppGraph.app)

        val reports = Diagnostics.list(app).filter { it.kind == "op-fail" && it.component == "op:${StartupSteps.OP}" }
        assertTrue(
            "phải có báo cáo op-fail cho bước ${StartupSteps.CHANNELS}: ${reports.map { it.reason }}",
            reports.any { it.reason == "${StartupSteps.OP}/${StartupSteps.CHANNELS}: IllegalStateException" },
        )
    }
}
