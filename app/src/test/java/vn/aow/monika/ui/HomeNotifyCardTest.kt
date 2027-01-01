package vn.aow.monika.ui

import android.Manifest
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.Prefs
import vn.aow.monika.ui.screens.NewPostNotifyCard
import vn.aow.monika.ui.theme.MonikaTheme

/** Thẻ "Báo khi có bài mới" ở Trang chủ: mời bật thông báo vì app không còn xin quyền lúc mở. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class HomeNotifyCardTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val title = "Báo khi có bài mới"
    private lateinit var prefs: Prefs
    /** Đổi số = dựng lại thẻ như lần mở Trang chủ sau. */
    private val visit = mutableIntStateOf(0)

    @Before fun manualClock() { rule.mainClock.autoAdvance = false }

    private fun show(results: ActivityResultRegistryOwner? = null) {
        prefs = Prefs(rule.activity)
        rule.setContent {
            val owner = results ?: LocalActivityResultRegistryOwner.current!!
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MonikaTheme { key(visit.intValue) { NewPostNotifyCard(prefs) } }
            }
        }
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(500)
        rule.waitForIdle()
    }

    private fun reopen() {
        rule.runOnUiThread { visit.intValue++ }
        settle()
    }

    @Test fun tapAsksForTheNotificationPermission() {
        show()
        assertNull("chỉ hiện thẻ thì chưa được xin quyền", shadowOf(rule.activity).lastRequestedPermission)
        rule.onNodeWithText(title).assertHasClickAction().performClick()
        settle()
        val asked = shadowOf(rule.activity).lastRequestedPermission
        assertTrue(asked?.requestedPermissions.orEmpty().contains(Manifest.permission.POST_NOTIFICATIONS))
    }

    @Test fun closingHidesItForGood() {
        show()
        rule.onNodeWithContentDescription("Đóng").performClick()
        settle()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertTrue(prefs.notifyCardDismissed)
        reopen()
        rule.onNodeWithText(title).assertDoesNotExist()
    }

    /** Đứng thay hộp hỏi của Android: người chơi (hoặc máy đã chặn hộp hỏi) trả lời "không cho". */
    private val refusing = object : ActivityResultRegistryOwner {
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                dispatchResult(requestCode, false)
            }
        }
    }

    @Test fun refusingThePermissionHidesItForGood() {
        show(refusing)
        rule.onNodeWithText(title).performClick()
        settle()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertTrue(prefs.notifyCardDismissed)
    }

    @Test fun goneOnceAllowedInAndroidSettings() {
        show()
        rule.onNodeWithText(title).assertExists()
        shadowOf(rule.activity.application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        settle()
        rule.onNodeWithText(title).assertDoesNotExist()
        assertFalse("được cấp quyền thì không coi là đã đóng", prefs.notifyCardDismissed)
    }

    @Test
    @Config(sdk = [32])
    fun olderAndroidNeverShowsIt() {
        show()
        rule.onNodeWithText(title).assertDoesNotExist()
    }
}
