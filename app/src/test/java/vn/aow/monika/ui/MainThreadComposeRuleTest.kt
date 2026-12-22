package vn.aow.monika.ui

import android.os.Looper
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

// Cùng cấu hình đồ họa với mọi test Compose khác: đứng riêng ở hộp cát LEGACY (chung với test không
// giao diện) thì lúc đóng test Compose không bao giờ "rảnh" khi chạy cả bộ.
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class MainThreadComposeRuleTest {
    @get:Rule val rule = mainThreadComposeRule()

    // Đồng hồ tay: test tự đẩy khung hình, không chờ Compose/Espresso báo rảnh.
    @Before fun clock() { rule.mainClock.autoAdvance = false }

    /** Sau mỗi lượt đọc IO, effect phải tiếp tục trên luồng chính như app thật. */
    @Test fun effectsResumeOnTheMainThreadAfterIo() {
        val onMain = CopyOnWriteArrayList<Boolean>()
        val finished = CountDownLatch(1)
        rule.setContent {
            LaunchedEffect(Unit) {
                repeat(ROUNDS) {
                    // Ngủ một chút để withContext chắc chắn phải treo rồi mới quay lại.
                    withContext(Dispatchers.IO) { Thread.sleep(20) }
                    onMain += Looper.myLooper() == Looper.getMainLooper()
                }
                finished.countDown()
            }
        }
        // Chặn trên chỉ để test không treo mãi; bình thường xong sau vài khung hình.
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30)
        while (!finished.await(5, TimeUnit.MILLISECONDS) && System.nanoTime() < deadline) {
            rule.mainClock.advanceTimeByFrame()
        }
        assertEquals(List(ROUNDS) { true }, onMain.toList())
    }

    private companion object { const val ROUNDS = 3 }
}
