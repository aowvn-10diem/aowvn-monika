package vn.aow.monika.ui

import android.view.KeyEvent
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.screens.LibraryScreen
import vn.aow.monika.ui.theme.AdaptiveNavShell
import vn.aow.monika.ui.theme.DockItem
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.NavRailInset
import java.io.File

/** V211 PR 6: tay cầm: D-pad đi tới mọi vùng, LB/RB đổi mục, Y mở "+ Thêm" và khung chọn không lọt ra ngoài. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class GamepadModeTest {
    @get:Rule val rule = mainThreadComposeRule()

    private val names = listOf("v211-pad-mot", "v211-pad-hai", "v211-pad-ba")
    private val items = listOf(
        DockItem("Trang chủ", R.drawable.ic_fluent_home_24_regular, R.drawable.ic_fluent_home_24_filled),
        DockItem("Thư viện", R.drawable.ic_fluent_library_24_regular, R.drawable.ic_fluent_library_24_filled),
    )

    @Before fun setup() {
        rule.mainClock.autoAdvance = false
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        AppGraph.prefs.libraryStorageExplained = true
        AppGraph.prefs.librarySection = "play"
        names.forEach { File(GameStorage.games(rule.activity), it).apply { mkdirs() }.resolve("game.gba").writeBytes(ByteArray(64)) }
        AppGraph.library.list()
    }

    @After fun cleanUp() {
        names.forEach { File(GameStorage.games(rule.activity), it).deleteRecursively() }
        AppGraph.library.list()
        AppGraph.prefs.librarySection = "play"
    }

    private fun open(shot: String) {
        rule.setContent {
            MonikaTheme {
                val input = LocalInputModeManager.current
                SideEffect { input.requestInputMode(InputMode.Keyboard) }
                AdaptiveNavShell(items, 1, {}, showNav = true, gamepad = true) {
                    NavRailInset { LibraryScreen(onSettings = {}) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Đổi mục")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.shot(shot)
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(100)
    }

    /** Chữ hoặc mô tả của ô đang được chọn. */
    private fun focusedLabel(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { node ->
        val description = node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
        val text = node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
        description ?: text ?: "?"
    }

    /** Đi ngẫu nhiên (hạt giống cố định) đủ lâu theo bốn hướng và ghi lại mọi ô khung chọn đã dừng. */
    private fun walk(): Set<String> {
        val random = java.util.Random(211)
        val directions = listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
        val seen = linkedSetOf(focusedLabel())
        repeat(400) {
            press(directions[random.nextInt(directions.size)])
            seen += focusedLabel()
        }
        // Đi ngẫu nhiên khó đi hết hàng trên cùng: quét thêm một lượt lên đỉnh rồi sang hai đầu.
        val sweep = List(6) { Key.DirectionUp } + List(8) { Key.DirectionRight } + List(8) { Key.DirectionLeft }
        sweep.forEach { press(it); seen += focusedLabel() }
        return seen
    }

    private fun walkReachesEverything(shot: String) {
        open(shot)
        if (rule.activity.resources.configuration.screenWidthDp < 600) {
            val title = rule.onAllNodes(hasText("Thư viện")).fetchSemanticsNodes().minOf { it.boundsInRoot.bottom }
            val tabs = rule.onAllNodes(hasText("+ Thêm")).fetchSemanticsNodes().first().boundsInRoot.top
            assertTrue("hàng mục phải nằm dưới tiêu đề", tabs >= title)
        }
        val seen = walk()
        val wanted = listOf("Tất cả", "Tìm game trong máy", "Lọc và sắp xếp", "Đọc", "+ Thêm", "Thư viện") + names.map { "Mở trang game $it" }
        val missing = wanted.filter { want -> seen.none { want in it } }
        assertTrue("D-pad không tới được $missing; đã tới: $seen", missing.isEmpty())
    }

    @Test fun dpadReachesEveryAreaPortrait() = walkReachesEverything("v211-tay-cam-doc")

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun dpadReachesEveryAreaShortLandscape() = walkReachesEverything("v211-tay-cam-ngang-thap")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun dpadReachesEveryAreaWide() = walkReachesEverything("v211-tay-cam-ngang-rong")

    @Test
    @Config(qualifiers = "w700dp-h900dp-xhdpi")
    fun dpadReachesEveryAreaTabletPortrait() = walkReachesEverything("v211-tay-cam-700")

    @Test
    @Config(qualifiers = "w900dp-h400dp-land-xhdpi")
    fun dpadReachesEveryAreaLongLandscape() = walkReachesEverything("v211-tay-cam-900")

    private fun padButton(code: Int) {
        rule.onRoot().performKeyInput { pressKey(Key(code.toLong().shl(32))) }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test fun startOnAFocusedGameOpensItsMenu() {
        open("v211-tay-cam-truoc-menu")
        var steps = 0
        while ("Mở trang game" !in focusedLabel() && steps < 12) { press(Key.DirectionDown); steps++ }
        val label = focusedLabel()
        assertTrue("không chọn được ô game: $label", "Mở trang game" in label)
        press(Key(KeyEvent.KEYCODE_BUTTON_START))
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Trang game")).fetchSemanticsNodes().isNotEmpty() }
        rule.shot("v211-tay-cam-menu-game")
    }

    @Test fun shouldersSwitchSectionAndYOpensAddSheetThatKeepsFocus() {
        open("v211-tay-cam-truoc-khi-bam")
        press(Key.DirectionDown)
        press(Key(KeyEvent.KEYCODE_BUTTON_R1))
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals("read", AppGraph.prefs.librarySection)
        press(Key(KeyEvent.KEYCODE_BUTTON_L1))
        rule.mainClock.advanceTimeBy(1_000)
        assertEquals("play", AppGraph.prefs.librarySection)

        press(Key(KeyEvent.KEYCODE_BUTTON_Y))
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Thêm vào Thư viện")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(2_000)
        rule.awaitComposeLayout { true }
        rule.shot("v211-tay-cam-them")
        val inSheet = listOf("Thêm file từ máy", "Quét cả máy", "Đang quét", "Cho phép đọc mọi tệp", "Đóng")
        val directions = listOf(Key.DirectionDown, Key.DirectionRight, Key.DirectionUp, Key.DirectionLeft)
        repeat(24) {
            press(directions[(it / 3) % 4])
            val label = focusedLabel()
            assertTrue("khung chọn lọt ra ngoài menu: '$label'", inSheet.any { it in label })
        }
    }

    private fun focusFirstGame(): String {
        var steps = 0
        while ("Mở trang game" !in focusedLabel() && steps < 12) { press(Key.DirectionDown); steps++ }
        press(Key.DirectionRight)
        return focusedLabel().also { assertTrue("không chọn được ô game: $it", "Mở trang game" in it) }
    }

    /** Luồng D (#795): đóng menu xong khung chọn phải về đúng ô đã mở nó, LB/RB vẫn nhận. */
    @Test fun closingASheetReturnsFocusToTheTileAndShouldersStillWork() {
        open("v211-tay-cam-truoc-dong-menu")
        val tile = focusFirstGame()
        press(Key(KeyEvent.KEYCODE_BUTTON_START))
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Trang game")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }

        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(2_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Trang game")).fetchSemanticsNodes().isEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
        assertEquals(tile, focusedLabel())

        padButton(KeyEvent.KEYCODE_BUTTON_R1)
        assertEquals("read", AppGraph.prefs.librarySection)
    }

    @Test fun closingTheAddSheetOpenedByYKeepsShouldersWorking() {
        open("v211-tay-cam-truoc-dong-them")
        val tile = focusFirstGame()
        padButton(KeyEvent.KEYCODE_BUTTON_Y)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Thêm vào Thư viện")).fetchSemanticsNodes().isNotEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(2_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Thêm vào Thư viện")).fetchSemanticsNodes().isEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
        assertEquals(tile, focusedLabel())
    }

    /** Luồng D (#795): xóa game đang chọn thì vẫn phải còn một ô được chọn, LB/RB vẫn nhận. */
    @Test fun deletingTheFocusedGameKeepsSomethingSelected() {
        open("v211-tay-cam-truoc-xoa")
        val tile = focusFirstGame()
        press(Key(KeyEvent.KEYCODE_BUTTON_START))
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Xóa game")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Xóa game").performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(2_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasText("Xóa game?")).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Xóa").performSemanticsAction(SemanticsActions.OnClick)
        val removed = tile.removePrefix("Mở trang game ")
        rule.mainClock.advanceTimeBy(2_000)
        rule.awaitComposeLayout { rule.onAllNodes(hasContentDescription(tile)).fetchSemanticsNodes().isEmpty() }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
        rule.shot("v211-tay-cam-sau-xoa")
        assertTrue("mất khung chọn sau khi xóa $removed", focusedLabel().isNotEmpty())

        padButton(KeyEvent.KEYCODE_BUTTON_R1)
        assertEquals("read", AppGraph.prefs.librarySection)
    }
}
