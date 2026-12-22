package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.runner.InGameOverlay
import vn.aow.monika.runner.InGameState
import vn.aow.monika.runner.PAD_MENU_HINT
import vn.aow.monika.runner.showPadMenuHint
import vn.aow.monika.runner.PadLayout
import vn.aow.monika.ui.theme.LocalGamepadMode
import vn.aow.monika.ui.theme.MonikaTheme

/** Menu trong game chọn được bằng phím hướng và phím chọn (tay cầm). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34])
class InGameMenuPadTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    // Tự điều khiển đồng hồ để test ổn định khi chạy cả bộ.
    @org.junit.Before fun manualClock() {
        rule.mainClock.autoAdvance = false
        androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
    }

    @Test fun menuHintIsShownOnlyOnce() = kotlinx.coroutines.test.runTest {
        val prefs = vn.aow.monika.Prefs(androidx.test.core.app.ApplicationProvider.getApplicationContext())
        prefs.padMenuHintShown = false
        val state = InGameState()
        state.toast = "Đã tự lưu game"
        val shown = launch { showPadMenuHint(state, prefs) }
        advanceTimeBy(1_000)
        assertEquals("Đã tự lưu game", state.toast) // đợi thông báo đang hiện
        state.toast = null
        advanceTimeBy(1_000)
        assertEquals(PAD_MENU_HINT, state.toast)
        shown.join()
        showPadMenuHint(state, prefs)
        assertNull(state.toast)
    }

    @OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun openMenuTakesFocusAndActsOnCenter() {
        val state = InGameState()
        var saved = 0
        rule.setContent {
            MonikaTheme {
                val input = LocalInputModeManager.current
                LaunchedEffect(Unit) { input.requestInputMode(InputMode.Keyboard) }
                CompositionLocalProvider(LocalGamepadMode provides true) {
                    InGameOverlay(
                        state = state, system = "GBA", title = "Game", layout = PadLayout.GBA, showPad = false,
                        send = { _, _ -> }, onBack = {}, onSave = { saved++ }, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.runOnIdle { state.menuOpen = true }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Chơi tiếp")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue("khung chọn phải nằm trong menu", rule.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
        var steps = 0
        while (saved == 0 && steps < 6) {
            val focused = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { it.config.toString() }
            if ("Lưu ô" in focused) rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
            else rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            rule.mainClock.advanceTimeBy(1_000)
            steps++
        }
        assertEquals(1, saved)
    }
}
