package vn.aow.monika.ui

import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.performTextInput
import org.robolectric.Shadows.shadowOf
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertLeftPositionInRootIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.R
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.screens.LibraryScreen
import vn.aow.monika.ui.theme.AdaptiveNavShell
import vn.aow.monika.ui.theme.DockItem
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.NavRailInset
import vn.aow.monika.ui.theme.WindowKind
import vn.aow.monika.ui.theme.windowKind
import java.io.File

/** V211: khung co giãn dọc / ngang thấp / ngang rộng. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class AdaptiveNavTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun manualClock() { rule.mainClock.autoAdvance = false }

    private val items = listOf(
        DockItem("Trang chủ", R.drawable.ic_fluent_home_24_regular, R.drawable.ic_fluent_home_24_filled),
        DockItem("Game", R.drawable.ic_fluent_games_24_regular, R.drawable.ic_fluent_games_24_filled),
        DockItem("Tìm kiếm", R.drawable.ic_fluent_search_24_regular, R.drawable.ic_fluent_search_24_filled),
        DockItem("Thư viện", R.drawable.ic_fluent_library_24_regular, R.drawable.ic_fluent_library_24_filled),
        DockItem("Menu", R.drawable.ic_fluent_grid_24_regular, R.drawable.ic_fluent_grid_24_filled),
    )

    private fun library(shot: String, onSelect: (Int) -> Unit = {}) {
        rule.setContent {
            MonikaTheme {
                AdaptiveNavShell(items, 3, onSelect, showNav = true) { NavRailInset { LibraryScreen(onSettings = {}) } }
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.shot(shot)
    }

    @Test fun kinds() {
        assertEquals(WindowKind.PORTRAIT, windowKind(360.dp, 780.dp))
        assertEquals(WindowKind.SHORT_LANDSCAPE, windowKind(800.dp, 360.dp))
        assertEquals(WindowKind.SHORT_LANDSCAPE, windowKind(915.dp, 412.dp))
        assertEquals(WindowKind.WIDE, windowKind(960.dp, 540.dp))
        assertEquals(WindowKind.WIDE, windowKind(853.dp, 480.dp))
        assertEquals(WindowKind.PORTRAIT, windowKind(700.dp, 900.dp)) // tablet nhỏ / máy gập
        assertEquals(WindowKind.SHORT_LANDSCAPE, windowKind(900.dp, 400.dp)) // vừa thấp vừa rộng
        assertEquals(WindowKind.PORTRAIT, windowKind(640.dp, 480.dp))
        assertEquals(WindowKind.PORTRAIT, windowKind(560.dp, 500.dp)) // cửa sổ chia nhỏ
        assertEquals(WindowKind.PORTRAIT, windowKind(800.dp, 1280.dp)) // tablet dựng đứng
        assertEquals(WindowKind.WIDE, windowKind(900.dp, 1280.dp))
        assertEquals(WindowKind.PORTRAIT, windowKind(393.dp, 400.dp)) // chia đôi màn hình
    }

    @Test fun portraitKeepsFloatingDock() {
        library("v211-khung-doc")
        // Menu nổi nằm giữa, không sát mép trái.
        val left = rule.onNodeWithContentDescription("Trang chủ").fetchSemanticsNode().boundsInRoot.left
        assertTrue("menu nổi phải nằm giữa, left=$left", left > 0f)
        rule.onNodeWithText("Trang chủ").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeShowsRail() {
        var picked = -1
        library("v211-khung-ngang-thap") { picked = it }
        rule.onNodeWithText("Trang chủ").assertExists()
        items.forEach { rule.onNodeWithContentDescription(it.label).assertHeightIsAtLeast(44.dp) }
        rule.onNodeWithContentDescription("Trang chủ").assertLeftPositionInRootIsEqualTo(4.dp)
        rule.onNodeWithContentDescription("Game").performClick()
        assertEquals(1, picked)
        // Nội dung nằm bên phải thanh trái.
        val title = rule.onNodeWithText("Chơi").fetchSemanticsNode().boundsInRoot
        assertTrue(title.left >= 64 * rule.activity.resources.displayMetrics.density)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun wideShowsRail() {
        library("v211-khung-ngang-rong")
        rule.onNodeWithText("Trang chủ").assertExists()
        items.forEach { rule.onNodeWithContentDescription(it.label).assertHeightIsAtLeast(48.dp) }
    }

    @Test
    @Config(qualifiers = "w700dp-h900dp-xhdpi")
    fun smallTabletUprightKeepsDock() {
        library("v211-khung-tablet-doc")
        rule.onNodeWithText("Trang chủ").assertDoesNotExist()
        rule.onNodeWithContentDescription("Trang chủ").assertExists()
    }

    @Test
    @Config(qualifiers = "w900dp-h400dp-land-xhdpi")
    fun wideButShortUsesShortRail() {
        library("v211-khung-rong-thap")
        rule.onNodeWithText("Trang chủ").assertExists()
        items.forEach { rule.onNodeWithContentDescription(it.label).assertHeightIsAtLeast(44.dp) }
    }

    @Test
    @Config(qualifiers = "w960dp-h960dp-xhdpi")
    fun resizingKeepsContentState() {
        var landscape by mutableStateOf(false)
        rule.setContent {
            MonikaTheme {
                Box(Modifier.requiredSize(if (landscape) 800.dp else 360.dp, if (landscape) 360.dp else 780.dp)) {
                    AdaptiveNavShell(items, 3, {}, showNav = true) {
                        NavRailInset {
                            var taps by remember { mutableIntStateOf(0) }
                            Text("đã bấm $taps", Modifier.clickable { taps++ })
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText("đã bấm 0").performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.runOnUiThread { landscape = true }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { rule.onAllNodesWithText("Trang chủ").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Trang chủ").assertExists()
        rule.onNodeWithText("đã bấm 1").assertExists()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun popupInContentLocksRail() {
        var picks = 0
        rule.setContent {
            MonikaTheme {
                AdaptiveNavShell(items, 3, { picks++ }, showNav = true, covered = true, dimRail = true) { Text("nội dung") }
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        // Chạm đúng chỗ mục "Game" trên thanh trái: lớp mờ phải nuốt cú chạm.
        val target = rule.onNodeWithContentDescription("Game").fetchSemanticsNode().boundsInRoot.center
        rule.onRoot().performTouchInput { click(target) }
        rule.mainClock.advanceTimeBy(500)
        assertEquals(0, picks)
    }

    /** Activity vẫn có thể bị tạo lại (đổi sáng/tối, hệ thống thu hồi): chữ đang tìm phải còn. */
    @Test fun librarySearchSurvivesRecreation() {
        val dir = File(GameStorage.games(rule.activity), "V211 thử").apply { mkdirs() }
        File(dir, "thu.gba").writeBytes(ByteArray(1024))
        val restore = StateRestorationTester(rule)
        try {
            restore.setContent { MonikaTheme { LibraryScreen(onSettings = {}) } }
            rule.awaitLibrary { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasSetTextAction()).performTextInput("khongco")
            rule.mainClock.advanceTimeBy(500)
            restore.emulateSavedInstanceStateRestore()
            rule.awaitLibrary { rule.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            rule.onNode(hasSetTextAction()).assertTextContains("khongco")
        } finally {
            dir.deleteRecursively()
        }
    }

    /** Danh sách game quét ở luồng nền: chờ thật, vừa bơm đồng hồ Compose. */
    private fun AndroidComposeTestRule<*, ComponentActivity>.awaitLibrary(ready: () -> Boolean) {
        repeat(100) {
            mainClock.advanceTimeBy(200)
            shadowOf(Looper.getMainLooper()).idle()
            if (ready()) return
            Thread.sleep(50)
        }
        error("Thư viện không hiện ô tìm kiếm")
    }

    /** Xoay máy / cắm tay cầm không được dựng lại MainActivity (mất sheet, bộ lọc, vị trí cuộn). */
    @Test fun mainActivityHandlesRotationInBothFlavors() {
        for (flavor in listOf("github", "play")) {
            val manifest = File("src/$flavor/AndroidManifest.xml").readText()
            val start = manifest.indexOf("android:name=\".ui.MainActivity\"")
            val tag = manifest.substring(start, manifest.indexOf('>', start))
            val handled = Regex("android:configChanges=\"([^\"]+)\"").find(tag)?.groupValues?.get(1)?.split('|').orEmpty()
            listOf("orientation", "screenSize", "screenLayout", "smallestScreenSize", "keyboard", "navigation").forEach {
                assertTrue("$flavor thiếu $it", it in handled)
            }
        }
    }
}
