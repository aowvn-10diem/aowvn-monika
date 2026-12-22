package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameTask
import vn.aow.monika.ui.screens.LibraryAddSheet
import vn.aow.monika.ui.screens.LibraryPlayActions
import vn.aow.monika.ui.screens.LibraryPlayPage
import vn.aow.monika.ui.screens.LibraryPlayState
import vn.aow.monika.ui.screens.LibraryTaskBar
import vn.aow.monika.ui.theme.AdaptiveNavShell
import vn.aow.monika.ui.theme.DockItem
import vn.aow.monika.ui.theme.LocalWindowKind
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.NavRailInset
import vn.aow.monika.ui.theme.WindowKind
import vn.aow.monika.ui.theme.dockContentClearance
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse
import androidx.compose.ui.test.hasText
import java.io.File

/** V211 PR 3: mục "Chơi" ở ba kiểu màn. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class LibraryPlayPageTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun manualClock() { rule.mainClock.autoAdvance = false }

    private val names = listOf("Thanh Kiếm Ánh Trăng", "Học Viện Ma Thuật", "Vương Quốc Mây", "Tiểu Long Nữ Hiệp", "Đêm Cuối Phố Cổ", "Chiến Binh Pixel")
    private val games = names.map { Game(File("/synthetic/$it"), it, SystemDef("v211", "GBA", "test"), null) }

    private val items = listOf(
        DockItem("Trang chủ", R.drawable.ic_fluent_home_24_regular, R.drawable.ic_fluent_home_24_filled),
        DockItem("Thư viện", R.drawable.ic_fluent_library_24_regular, R.drawable.ic_fluent_library_24_filled),
    )

    private var played: Game? = null

    private fun page(shot: String, tasks: List<GameTask> = emptyList()) {
        val state = LibraryPlayState(
            loaded = true, games = games, shown = games, lastPlayed = games[0], query = "", filter = "Tất cả",
            systemFilter = null, lockedCount = 0, hasTasks = tasks.isNotEmpty(),
        )
        val actions = LibraryPlayActions({}, {}, {}, { played = it }, {}, {}, {}, {}, {})
        rule.setContent {
            MonikaTheme {
                AdaptiveNavShell(items, 1, {}, showNav = true) {
                    NavRailInset {
                        Box(Modifier.fillMaxSize()) {
                            LibraryPlayPage(state, actions, "gợi ý", "Cấp quyền", "trống")
                            LibraryTaskBar(tasks, {}, Modifier.align(Alignment.BottomCenter).padding(bottom = dockContentClearance()))
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.shot(shot)
    }

    private fun left(text: String) = rule.onAllNodesWithText(text).fetchSemanticsNodes().first().boundsInRoot.left

    @Test fun portraitShowsBigCoverAndPlaysIt() {
        page("v211-choi-doc", listOf(GameTask("t", "Trà Sữa Đại Chiến", null, "Đang giải nén", 63)))
        rule.onNodeWithText("TIẾP TỤC CHƠI").assertExists()
        rule.onNodeWithText("Đang giải nén · 63%").assertExists()
        rule.onNodeWithText("Chơi tiếp").performClick()
        assertEquals(games[0], played)
    }

    @Test fun portraitCoverGrowsSoLongNamesKeepTheWholePlayButton() {
        val long = Game(
            File("/synthetic/dai"), "Huyền Thoại Thanh Kiếm Ánh Trăng Và Lời Nguyền Vương Quốc Mây Phần Hai",
            SystemDef("v211", "Hệ thử", "test", experimental = true), null,
        )
        val state = LibraryPlayState(
            loaded = true, games = listOf(long), shown = listOf(long), lastPlayed = long, query = "", filter = "Tất cả",
            systemFilter = null, lockedCount = 0, hasTasks = false,
        )
        rule.setContent {
            MonikaTheme { LibraryPlayPage(state, LibraryPlayActions({}, {}, {}, {}, {}, {}, {}, {}, {}), "gợi ý", "Cấp quyền", "trống") }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.shot("v211-bia-ten-dai")
        val button = rule.onNodeWithText("Chơi tiếp").fetchSemanticsNode().boundsInRoot
        val wanted = 44 * rule.activity.resources.displayMetrics.density
        assertTrue("nút Chơi tiếp bị bìa cắt: cao ${button.height}px, cần ${wanted}px", button.height >= wanted - 0.5f)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun wideKeepsCoverInLeftColumn() {
        page("v211-choi-ngang-rong")
        assertTrue("lưới phải nằm bên phải cột bìa", left("Tất cả") > left("TIẾP TỤC CHƠI"))
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeUsesStrip() {
        page("v211-choi-ngang-thap")
        rule.onNodeWithText("Chơi tiếp").assertExists()
        val strip = rule.onNodeWithText("Chơi tiếp").fetchSemanticsNode().boundsInRoot
        val density = rule.activity.resources.displayMetrics.density
        assertTrue("dải bìa phải thấp, đáy=${strip.bottom}", strip.bottom <= 80 * density)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun addSheetSlidesFromRightInLandscape() {
        rule.setContent {
            MonikaTheme {
                CompositionLocalProvider(LocalWindowKind provides WindowKind.WIDE) {
                    Box(Modifier.fillMaxSize()) { LibraryAddSheet(true, {}, false, false, {}, {}, {}) }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
        rule.shot("v211-them-ngang")
        val half = 480 * rule.activity.resources.displayMetrics.density
        assertTrue(left("Thêm vào Thư viện") > half)
        rule.onNodeWithText("Cho phép đọc mọi tệp").assertExists()
    }

    /** Màn ngang hẹp nhất của kiểu "rộng" (ví dụ 1280×720 ở 240dpi): chữ trên nút ô game không bị cắt. */
    @Test
    @Config(qualifiers = "w853dp-h480dp-land-xhdpi")
    fun narrowWideScreenKeepsPlayLabelWhole() {
        page("v211-choi-ngang-hep")
        val labels = rule.onAllNodes(hasText("Chơi"), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("phải thấy nút của ô game", labels.isNotEmpty())
        labels.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertFalse("chữ \"Chơi\" bị cắt", layouts.single().isLineEllipsized(0))
        }
    }
}
