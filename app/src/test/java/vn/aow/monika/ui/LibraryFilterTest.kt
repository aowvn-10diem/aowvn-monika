package vn.aow.monika.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import androidx.compose.ui.test.SemanticsMatcher
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.AppGraph
import vn.aow.monika.R
import vn.aow.monika.ui.theme.AdaptiveNavShell
import vn.aow.monika.ui.theme.DockItem
import vn.aow.monika.ui.theme.NavRailInset
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertFalse
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.screens.LibraryScreen
import vn.aow.monika.ui.screens.LibrarySort
import vn.aow.monika.ui.screens.LibraryStatus
import vn.aow.monika.ui.screens.arrangeGames
import vn.aow.monika.ui.screens.letterOf
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.WindowKindProvider
import java.io.File

/** V211 PR 7: lọc và sắp xếp ở mục Chơi. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class LibraryFilterTest {
    @get:Rule val rule = mainThreadComposeRule()

    private val names = listOf(
        "Anh Đào", "Bình Minh", "Cánh Đồng", "Dã Quỳ", "Đèn Lồng (Việt hóa)", "Én Nhỏ", "Gió Mùa", "Hoa Sữa",
        "Kỳ Truyện (Việt hóa)", "Lá Thu", "Mưa Ngâu", "Núi Xanh", "Phố Cổ", "Rừng Thông", "Sông Quê", "Trăng Non",
    )

    @Before fun setup() {
        rule.mainClock.autoAdvance = false
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        AppGraph.prefs.libraryStorageExplained = true
        AppGraph.prefs.librarySection = "play"
        AppGraph.prefs.librarySort = "added"
        names.forEach { File(GameStorage.games(rule.activity), it).apply { mkdirs() }.resolve("game.gba").writeBytes(ByteArray(64)) }
        AppGraph.library.list()
    }

    @After fun cleanUp() {
        names.forEach { File(GameStorage.games(rule.activity), it).deleteRecursively() }
        AppGraph.library.list()
        AppGraph.prefs.librarySort = "added"
    }

    private val hasVerticalScroll = SemanticsMatcher.keyIsDefined(androidx.compose.ui.semantics.SemanticsProperties.VerticalScrollAxisRange)

    private val dock = listOf(
        DockItem("Trang chủ", R.drawable.ic_fluent_home_24_regular, R.drawable.ic_fluent_home_24_filled),
        DockItem("Thư viện", R.drawable.ic_fluent_library_24_regular, R.drawable.ic_fluent_library_24_filled),
    )

    private fun game(name: String) = Game(File("/synthetic/$name"), name, SystemDef("v211", "GBA", "test"), null)

    private fun settle(condition: () -> Boolean) {
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout(condition)
    }

    private fun shows(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun tap(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        rule.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
    }

    private fun openSheet() {
        tap(hasContentDescription("Lọc và sắp xếp"))
        settle { shows("Xóa lọc") }
    }

    private fun closeSheet() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.mainClock.advanceTimeBy(2_000)
        rule.awaitComposeLayout { !shows("Xóa lọc") }
    }

    private fun content() = @androidx.compose.runtime.Composable {
        MonikaTheme { WindowKindProvider(gamepad = false) { LibraryScreen(onSettings = {}) } }
    }

    private fun open() {
        rule.setContent(content())
        settle { shows("Tìm game trong máy") }
    }

    @Test fun letterIgnoresVietnameseMarksAndGroupsDigits() {
        assertEquals("D", letterOf("Đảo Hải Tặc"))
        assertEquals("A", letterOf("ánh trăng"))
        assertEquals("#", letterOf("1942"))
        assertEquals("#", letterOf("  "))
    }

    @Test fun arrangeFiltersByEveryStatusAndSorts() {
        val games = listOf("Trăng", "Đèn (Việt hóa)", "Anh", "1942", "Ánh (Việt hóa)", "Dã").map(::game)
        fun names(list: List<Game>) = list.map { it.name }
        val played = { g: Game -> if (g.name == "Anh") 20L else if (g.name == "Đèn (Việt hóa)") 30L else 0L }

        assertEquals(names(games), names(arrangeGames(games, emptySet(), LibrarySort.ADDED, played)))
        assertEquals(
            listOf("1942", "Anh", "Ánh (Việt hóa)", "Dã", "Đèn (Việt hóa)", "Trăng"),
            names(arrangeGames(games, emptySet(), LibrarySort.NAME, played)),
        )
        assertEquals(
            listOf("Đèn (Việt hóa)", "Anh"),
            names(arrangeGames(games, emptySet(), LibrarySort.RECENT, played)).take(2),
        )
        assertEquals(
            listOf("Ánh (Việt hóa)"),
            names(arrangeGames(games, setOf(LibraryStatus.TRANSLATED, LibraryStatus.UNPLAYED), LibrarySort.ADDED, played)),
        )
        val sizes = mapOf(games[0].key to 5L, games[2].key to 9L)
        assertEquals(listOf("Anh", "Trăng"), names(arrangeGames(games, emptySet(), LibrarySort.SIZE, played, sizes)).take(2))
    }

    @Test fun statusFilterFromTheSheetShowsOnlyMatchingGamesAndCanBeRemoved() {
        open()
        openSheet()
        tap(hasText("Việt hóa"))
        settle { shows("Xem 2 game") }
        rule.shot("v211-loc-sheet")
        closeSheet()
        settle { shows("Việt hóa  ✕") }
        rule.shot("v211-loc-dang-bat")
        tap(hasText("Việt hóa  ✕"))
        settle { !shows("Việt hóa  ✕") }
        openSheet()
        settle { shows("Xem ${names.size} game") }
    }

    @Test fun sortByNameShowsTheLetterBarAndJumpsToTheLetter() {
        open()
        openSheet()
        tap(hasText("Tên A–Z"))
        closeSheet()
        settle { shows("Xếp: Tên A–Z  ✕") }
        assertEquals("name", AppGraph.prefs.librarySort)
        rule.shot("v211-loc-a-z")
        tap(hasText("H"))
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
        // Hàng chứa game đầu tiên của chữ H phải lên đầu lưới, không chỉ "nhìn thấy đâu đó".
        val grid = rule.onAllNodes(hasScrollToIndexAction() and hasVerticalScroll).onFirst().fetchSemanticsNode().boundsInRoot
        val tile = rule.onAllNodes(hasContentDescription("Mở trang game Hoa Sữa")).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("Hoa Sữa chưa lên đầu lưới: $tile trong $grid", tile.top >= grid.top - 1f && tile.top < grid.top + 40f)
        rule.shot("v211-loc-nhay-chu")
    }

    /** Màn thấp không đủ chỗ cho mọi chữ: thanh chỉ hiện cách quãng, không chữ nào bị ép mất. */
    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun letterBarInShortLandscapeStaysReadable() {
        AppGraph.prefs.librarySort = "name"
        open()
        rule.shot("v211-loc-a-z-ngang-thap")
        rule.onAllNodes(hasText("A") and hasClickAction()).onFirst().assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun filterSheetOpensFromTheSideInShortLandscape() {
        open()
        openSheet()
        rule.shot("v211-loc-sheet-ngang-thap")
        rule.onAllNodes(hasText("Trạng thái")).onFirst().assertIsDisplayed()
    }

    /** Luồng D (#799): màn ngang rộng hẹp có bìa, thanh A–Z lấy 44dp thì ô game không được hẹp quá. */
    @Test
    @Config(qualifiers = "w853dp-h480dp-land-xhdpi")
    fun letterBarOnNarrowWideScreenKeepsPlayLabelWhole() {
        AppGraph.prefs.librarySort = "name"
        AppGraph.prefs.markPlayed(AppGraph.library.list().first { it.name == "Anh Đào" }.key)
        rule.setContent {
            MonikaTheme {
                AdaptiveNavShell(dock, 1, {}, showNav = true, gamepad = false) {
                    NavRailInset { LibraryScreen(onSettings = {}) }
                }
            }
        }
        settle { shows("TIẾP TỤC CHƠI") && shows("H") }
        rule.shot("v211-loc-a-z-ngang-hep")
        val labels = rule.onAllNodes(hasText("Chơi"), useUnmergedTree = true).fetchSemanticsNodes()
        assertTrue("phải thấy nút của ô game", labels.size > 1)
        labels.forEach { node ->
            val layouts = mutableListOf<TextLayoutResult>()
            node.config[SemanticsActions.GetTextLayoutResult].action!!.invoke(layouts)
            assertFalse("chữ \"Chơi\" bị cắt", layouts.single().isLineEllipsized(0))
        }
    }

    @Test fun activeFilterSurvivesRecreation() {
        val tester = StateRestorationTester(rule)
        tester.setContent(content())
        settle { shows("Tìm game trong máy") }
        openSheet()
        tap(hasText("Việt hóa"))
        closeSheet()
        settle { shows("Việt hóa  ✕") }
        tester.emulateSavedInstanceStateRestore()
        settle { shows("Việt hóa  ✕") }
    }
}
