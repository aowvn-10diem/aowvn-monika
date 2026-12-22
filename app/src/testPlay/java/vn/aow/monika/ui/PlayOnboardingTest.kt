package vn.aow.monika.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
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
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.ui.screens.onboarding.OnboardingActions
import vn.aow.monika.ui.screens.onboarding.OnboardingPhase
import vn.aow.monika.ui.screens.onboarding.OnboardingRoute
import vn.aow.monika.ui.screens.onboarding.OnboardingScreen
import vn.aow.monika.ui.screens.onboarding.PLAY_ADD_NOTE
import vn.aow.monika.ui.theme.MonikaTheme
import java.io.File

/**
 * V212 PR 5 · bản Play: màn chào "Thêm game" mở trình chọn tệp của Android, không xin quyền đọc toàn bộ bộ nhớ;
 * thêm xong mỗi game có nút Chơi.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = android.app.Application::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class PlayOnboardingTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun setup() {
        AppGraph.init(ApplicationProvider.getApplicationContext())
        rule.mainClock.autoAdvance = false
    }

    private fun waitText(text: String) {
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertTrue("chưa thấy \"$text\"", rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun addGameOpensSystemFilePickerWithoutAnyPermission() {
        rule.setContent { MonikaTheme { OnboardingRoute(onDone = {}) } }
        waitText("Thêm game")
        rule.onNodeWithText(PLAY_ADD_NOTE).assertExists()
        // Bản Play không có nút tìm cả máy.
        rule.onNodeWithText("Tìm game trong máy").assertDoesNotExist()
        rule.onNodeWithText("Thêm game").performClick()
        rule.mainClock.advanceTimeBy(1_000)
        val shadow = shadowOf(rule.activity)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, shadow.nextStartedActivity?.action)
        assertNull("bản Play không xin quyền nào", shadow.lastRequestedPermission)
    }

    @Test fun addedGamesShowPlayButtons() {
        val gba = SystemDef("gba", "Game Boy Advance", "libretro", core = "mgba", extensions = listOf("gba"))
        val games = listOf(Game(File("/v212/play"), "Game của tôi", gba, File("/v212/play/a.gba")))
        val played = mutableListOf<String>()
        rule.setContent {
            MonikaTheme {
                OnboardingScreen(
                    OnboardingPhase.Found(games),
                    OnboardingActions("Thêm game", R.drawable.ic_fluent_folder_add_24_regular, PLAY_ADD_NOTE, {}, "Bấm Thêm game.", "Thêm game khác", {}),
                    onPlay = { played += it.name }, onFinish = {}, gamepad = false,
                )
            }
        }
        waitText("Có 1 game sẵn sàng")
        rule.onAllNodesWithText("Chơi")[0].assertIsDisplayed().performClick()
        rule.mainClock.advanceTimeBy(500)
        assertEquals(listOf("Game của tôi"), played)
        assertTrue(rule.onAllNodes(hasText("Vào Thư viện")).fetchSemanticsNodes().isNotEmpty())
    }
}
