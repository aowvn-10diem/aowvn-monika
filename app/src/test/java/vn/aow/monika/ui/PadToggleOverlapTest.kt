package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.runner.InGameOverlay
import vn.aow.monika.runner.InGameState
import vn.aow.monika.runner.PAD_TOGGLE_TAG
import vn.aow.monika.runner.PadLayout
import vn.aow.monika.ui.theme.MonikaTheme

/** Màn ngang thấp, phím đè lên game: nút ẩn/hiện phím không được đè lên nút nào. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w780dp-h360dp-land-xhdpi")
class PadToggleOverlapTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @org.junit.Before fun manualClock() { rule.mainClock.autoAdvance = false }

    private fun check(layout: PadLayout) {
        rule.setContent {
            MonikaTheme {
                InGameOverlay(
                    state = InGameState(), system = layout.name, title = "Game", layout = layout, showPad = true,
                    send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasContentDescription("Nút SELECT")).fetchSemanticsNodes().isNotEmpty() }
        val toggle = rule.onNodeWithTag(PAD_TOGGLE_TAG).fetchSemanticsNode().boundsInRoot
        // Nút phím khai contentDescription "Nút X"; khung của nó là cả vùng chạm.
        val keys = rule.onAllNodes(hasContentDescription("Nút ", substring = true)).fetchSemanticsNodes()
            .map { it.config.toString() to it.boundsInRoot }
        assertTrue("không tìm thấy phím ảo", keys.isNotEmpty())
        val hit = keys.filter { it.second.overlaps(toggle) }.map { it.first }
        assertTrue("$layout: nút ẩn phím đè lên $hit", hit.isEmpty())
    }

    @Test fun psp() = check(PadLayout.PSP)
    @Test fun nds() = check(PadLayout.NDS)
    @Test fun n3ds() = check(PadLayout.N3DS)
    @Test fun ps() = check(PadLayout.PS)
    @Test @Config(qualifiers = "w640dp-h360dp-land-xhdpi") fun n3dsNarrow() = check(PadLayout.N3DS)
    @Test @Config(qualifiers = "w640dp-h360dp-land-xhdpi") fun psNarrow() = check(PadLayout.PS)
}
