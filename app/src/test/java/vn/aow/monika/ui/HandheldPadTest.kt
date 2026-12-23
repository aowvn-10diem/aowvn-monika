package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.Prefs
import vn.aow.monika.runner.*
import vn.aow.monika.ui.controls.ControllerOptions
import vn.aow.monika.ui.controls.HapticLevel
import vn.aow.monika.ui.controls.PAD_BURST_TAG
import vn.aow.monika.ui.controls.PAD_OUTLINE_TAG
import vn.aow.monika.ui.theme.MonikaTheme

/** Mặt máy của bộ nút "Máy cầm tay Monika": chỉ vẽ khi cụm phím nằm trọn dưới khung game. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class HandheldPadTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun clockAndOptions() {
        rule.mainClock.autoAdvance = false
        Prefs(rule.activity).controllerOptions = ControllerOptions(haptic = HapticLevel.OFF)
    }

    /** [gameDp] = mép dưới khung game (dp) mà activity báo; khung xám giả lập hình game. */
    private fun show(layout: PadLayout, gameDp: Int): InGameState {
        val state = InGameState()
        rule.setContent {
            val px = with(LocalDensity.current) { gameDp.dp.roundToPx() }
            state.gameBottom = px
            MonikaTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF141315))) {
                    if (gameDp > 0) Box(Modifier.padding(top = 76.dp).fillMaxWidth().height((gameDp - 76).dp).background(Color(0xFF5B7FD6)))
                    InGameOverlay(
                        state = state, system = layout.name, title = "Game thử", layout = layout, showPad = true,
                        send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        return state
    }

    private fun deck(layout: PadLayout, gameDp: Int) {
        show(layout, gameDp)
        rule.onNodeWithTag(PAD_DECK_TAG).assertExists()
        rule.shot("may-cam-tay-${layout.name.lowercase()}-doc")
    }

    @Test fun gb() = deck(PadLayout.GB, 336)
    @Test fun gba() = deck(PadLayout.GBA, 338)
    @Test fun snes() = deck(PadLayout.SNES, 370)
    @Test fun gen() = deck(PadLayout.GEN, 370)
    @Test fun n64() = deck(PadLayout.N64, 370)
    @Test fun dc() = deck(PadLayout.DC, 370)
    @Test fun ps() = deck(PadLayout.PS, 370)
    @Test fun psp() = deck(PadLayout.PSP, 300)
    @Test fun n3ds() = deck(PadLayout.N3DS, 370)

    /** NDS đặt phím đè lên game: không vẽ mặt máy, game vẫn thấy sau phím. */
    @Test fun ndsOverlayHasNoDeck() {
        show(PadLayout.NDS, 790)
        rule.onNodeWithTag(PAD_PANEL_TAG).assertExists()
        rule.onNodeWithTag(PAD_DECK_TAG).assertDoesNotExist()
        rule.shot("may-cam-tay-nds-doc")
    }

    /** Phím nằm ngoài mặt máy (nền đen, hình game) có viền sáng để thấy được; trên mặt máy thì không cần. */
    @Test fun keysOffTheDeckHaveABrightOutline() {
        show(PadLayout.N3DS, 540)
        // D-pad/cần không tính: 4 nút mặt, 4 nút vai, Select, Start, tua nhanh.
        assertEquals(11, rule.onAllNodesWithTag(PAD_OUTLINE_TAG, useUnmergedTree = true).fetchSemanticsNodes().size)
        // Đo thật trên ảnh: mép trái nút Y (nền đen) phải sáng hơn hẳn nền, dù phím đang mờ 65%.
        val y = rule.onNodeWithContentDescription("Nút Y").fetchSemanticsNode().boundsInRoot
        val view = rule.activity.window.decorView
        val bmp = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(android.graphics.Canvas(bmp)) }
        val row = (y.left.toInt()..y.center.x.toInt()).maxOf { x -> android.graphics.Color.red(bmp.getPixel(x, y.center.y.toInt())) }
        assertTrue("viền nút Y phải sáng, đo được $row", row > 130)
    }

    @Test fun keysOnTheDeckHaveNoOutline() {
        show(PadLayout.PS, 370)
        rule.onAllNodesWithTag(PAD_OUTLINE_TAG, useUnmergedTree = true).assertCountEquals(0)
    }

    /** Không biết khung game (RPG Maker): cũng không vẽ mặt máy. */
    @Test fun unknownGameFrameHasNoDeck() {
        show(PadLayout.RPG, 0)
        rule.onNodeWithTag(PAD_DECK_TAG).assertDoesNotExist()
        rule.shot("may-cam-tay-rpg-doc")
    }

    @Test @Config(qualifiers = "w360dp-h640dp-xxhdpi")
    fun narrowPhoneKeepsAllShoulders() {
        show(PadLayout.PS, 310)
        listOf("L2", "L", "R", "R2", "SELECT", "START", "Tua nhanh")
            .forEach { rule.onNodeWithContentDescription("Nút $it").assertIsDisplayed() }
        rule.shot("may-cam-tay-ps-hep")
    }

    /** Bấm nhanh (nhả trước khi vòng sáng tỏa xong) thì vòng vẫn phải chạy hết rồi biến mất. */
    @Test fun quickTapLeavesNoRing() {
        show(PadLayout.PS, 370)
        val key = rule.onNodeWithContentDescription("Nút ○")
        key.performTouchInput { down(center) }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(96)
        rule.onNodeWithTag(PAD_BURST_TAG, useUnmergedTree = true).assertExists()
        key.performTouchInput { up() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag(PAD_BURST_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    /** Vùng chạm nút tua nhanh không được đè lên START, kẻo bấm mép START thành tua. */
    private fun assertFastDoesNotOverlapStart(layout: PadLayout, size: Float) {
        Prefs(rule.activity).controllerOptions = ControllerOptions(haptic = HapticLevel.OFF, size = size)
        show(layout, 300)
        val select = rule.onNodeWithContentDescription("Nút SELECT").fetchSemanticsNode().boundsInRoot
        val start = rule.onNodeWithContentDescription("Nút START").fetchSemanticsNode().boundsInRoot
        val fast = rule.onNodeWithContentDescription("Nút Tua nhanh").fetchSemanticsNode().boundsInRoot
        assertFalse("START $start chồng Tua nhanh $fast", start.overlaps(fast))
        assertFalse("SELECT $select chồng START $start", select.overlaps(start))
        assertTrue("SELECT $select ra ngoài màn", select.left >= 0f)
    }

    @Test @Config(qualifiers = "w320dp-h640dp-xxhdpi")
    fun fastClearOfStartOn320() = assertFastDoesNotOverlapStart(PadLayout.PS, 1f)

    @Test fun fastClearOfStartOnBigGbaKeys() = assertFastDoesNotOverlapStart(PadLayout.GBA, 1.4f)

    @Test @Config(qualifiers = "w360dp-h740dp-xxhdpi")
    fun fastClearOfStartOnBigGbKeys360() = assertFastDoesNotOverlapStart(PadLayout.GB, 1.4f)

    @Test fun pressedArt() {
        show(PadLayout.PS, 370)
        rule.onNodeWithContentDescription("Nút ○").performTouchInput { down(1, center) }
        rule.onNodeWithContentDescription("Nút L2").performTouchInput { down(2, center) }
        rule.onNodeWithContentDescription("Phím hướng, hỗ trợ đi chéo").performTouchInput { down(3, Offset(width * .85f, height * .15f)) }
        rule.mainClock.advanceTimeBy(48)
        rule.shot("may-cam-tay-ps-dang-nhan")
    }

    /** Ngang 844×390: khung game giả đặt giữa hai tay cầm; mọi phím nằm trong tay cầm, không đè khung game, không chồng nhau. */
    private fun grips(layout: PadLayout, vararg keys: String) {
        val state = InGameState()
        rule.setContent {
            val density = LocalDensity.current
            state.gripWidth = with(density) { 162.dp.roundToPx() }
            MonikaTheme {
                Box(Modifier.fillMaxSize().background(Color(0xFF141315))) {
                    Box(Modifier.padding(horizontal = 162.dp).fillMaxSize().background(Color(0xFF5B7FD6)))
                    InGameOverlay(
                        state = state, system = layout.name, title = "Game thử", layout = layout, showPad = true,
                        send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                    )
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.shot("may-cam-tay-${layout.name.lowercase()}-ngang")
        val left = rule.onNodeWithTag(GRIP_LEFT_TAG).fetchSemanticsNode().boundsInRoot
        val right = rule.onNodeWithTag(GRIP_RIGHT_TAG).fetchSemanticsNode().boundsInRoot
        val boxes = keys.map { it to rule.onNodeWithContentDescription("Nút $it").assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
        boxes.forEach { (name, b) ->
            val inside = (b.left >= left.left && b.right <= left.right + 1f) || (b.left >= right.left - 1f && b.right <= right.right)
            assertTrue("Nút $name $b nằm ngoài tay cầm $left / $right", inside)
            assertTrue("Nút $name $b cao quá màn $left", b.top >= left.top && b.bottom <= left.bottom)
        }
        for (i in boxes.indices) for (j in i + 1 until boxes.size)
            assertFalse("Vùng chạm ${boxes[i]} chồng ${boxes[j]}", boxes[i].second.overlaps(boxes[j].second))
    }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun gripsPs() = grips(PadLayout.PS, "L2", "L", "R", "R2", "△", "□", "○", "×", "SELECT", "START", "Tua nhanh")

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun gripsGba() {
        grips(PadLayout.GBA, "L", "R", "A", "B", "SELECT", "START", "Tua nhanh")
        // Nút A không sát mép máy: ngón cái bấm mà tay không phải co lại.
        val a = rule.onNodeWithContentDescription("Nút A").fetchSemanticsNode().boundsInRoot
        val edge = (rule.activity.resources.displayMetrics.widthPixels - a.right) / rule.activity.resources.displayMetrics.density
        assertTrue("A cách mép $edge dp", edge >= 12f)
    }

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun grips3ds() = grips(PadLayout.N3DS, "ZL", "L", "R", "ZR", "X", "Y", "A", "B", "SELECT", "START", "Tua nhanh")

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun gripsN64() = grips(PadLayout.N64, "Z", "L", "R", "A", "B", "C ▲", "C ▼", "C ◀", "C ▶", "SELECT", "START", "Tua nhanh")

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun gripsGen() = grips(PadLayout.GEN, "X", "Y", "Z", "A", "B", "C", "SELECT", "START", "Tua nhanh")

    @Test @Config(qualifiers = "w800dp-h360dp-land-xxhdpi")
    fun gripsSnesShort() = grips(PadLayout.SNES, "L", "R", "X", "Y", "A", "B", "SELECT", "START", "Tua nhanh")

    /** Phím đã dời ở màn dọc và cỡ "Lớn" không được làm phím bị tay cầm cắt khi xoay ngang. */
    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun movedAndLargeKeysStayWholeInsideGrips() {
        Prefs(rule.activity).controllerOptions = ControllerOptions(haptic = HapticLevel.OFF, size = 1.2f)
        val state = InGameState()
        rule.setContent {
            val density = LocalDensity.current
            state.gripWidth = with(density) { 162.dp.roundToPx() }
            state.scale = 1.2f
            state.dpadOffset = with(density) { Offset(80.dp.toPx(), 60.dp.toPx()) }
            state.faceOffset = with(density) { Offset(-80.dp.toPx(), -200.dp.toPx()) }
            MonikaTheme {
                InGameOverlay(
                    state = state, system = "PS", title = "Game thử", layout = PadLayout.PS, showPad = true,
                    send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.shot("may-cam-tay-ps-ngang-doi-phim")
        val left = rule.onNodeWithTag(GRIP_LEFT_TAG).fetchSemanticsNode().boundsInRoot
        val right = rule.onNodeWithTag(GRIP_RIGHT_TAG).fetchSemanticsNode().boundsInRoot
        // boundsInRoot là phần còn thấy: nút bị cắt thì khung méo (không còn vuông).
        fun whole(description: String, grip: androidx.compose.ui.geometry.Rect) {
            val b = rule.onNodeWithContentDescription(description).fetchSemanticsNode().boundsInRoot
            assertTrue("$description $b bị cắt", kotlin.math.abs(b.width - b.height) <= 2f && b.width > 0f)
            assertTrue("$description $b ra ngoài $grip", b.left >= grip.left - 1f && b.right <= grip.right + 1f &&
                b.top >= grip.top - 1f && b.bottom <= grip.bottom + 1f)
        }
        whole("Phím hướng, hỗ trợ đi chéo", left)
        listOf("△", "□", "○", "×").forEach { whole("Nút $it", right) }
    }

    /** Ẩn phím (tự ẩn hoặc cắm tay cầm) thì không còn tay cầm trên màn. */
    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun hiddenPadHasNoGrips() {
        val state = InGameState()
        rule.setContent {
            state.gripWidth = 400
            MonikaTheme {
                InGameOverlay(
                    state = state, system = "GBA", title = "Game thử", layout = PadLayout.GBA, showPad = true,
                    send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                )
            }
        }
        rule.runOnIdle { state.togglePad() }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithTag(GRIP_LEFT_TAG).assertDoesNotExist()
    }
}
