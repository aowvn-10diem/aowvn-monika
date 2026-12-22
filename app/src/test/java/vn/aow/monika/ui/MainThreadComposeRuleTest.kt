package vn.aow.monika.ui

import android.os.Looper
import androidx.compose.runtime.LaunchedEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = TestApp::class, sdk = [34])
class MainThreadComposeRuleTest {
    @get:Rule val rule = mainThreadComposeRule()

    /** Nhiều lượt đọc IO liên tiếp, lượt nào cũng phải quay về luồng chính như app thật. */
    @Test fun effectsResumeOnTheMainThreadAfterIo() {
        val onMain = mutableListOf<Boolean>()
        rule.setContent {
            LaunchedEffect(Unit) {
                repeat(50) {
                    withContext(Dispatchers.IO) { Thread.sleep(1) }
                    onMain += Looper.myLooper() == Looper.getMainLooper()
                }
            }
        }
        rule.waitUntil(5_000) { onMain.size == 50 }
        assertTrue("effect tiếp tục ngoài luồng chính", onMain.all { it })
    }
}
