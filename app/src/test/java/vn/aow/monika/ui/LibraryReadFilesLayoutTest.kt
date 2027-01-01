package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import vn.aow.monika.ui.theme.dockContentClearance
import vn.aow.monika.ui.screens.LibraryTaskBar
import vn.aow.monika.library.GameTask
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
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
import vn.aow.monika.library.LibraryDocument
import vn.aow.monika.ui.screens.LibraryFileEntry
import vn.aow.monika.ui.screens.LibraryFileKind
import vn.aow.monika.ui.screens.LibraryFilesPage
import vn.aow.monika.ui.screens.LibraryReadPage
import vn.aow.monika.ui.theme.AdaptiveNavShell
import vn.aow.monika.ui.theme.DockItem
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.NavRailInset
import java.io.File

/** V211 PR 4: mục "Đọc" và "Tệp" ở ba kiểu màn. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w360dp-h780dp-xhdpi")
class LibraryReadFilesLayoutTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun manualClock() { rule.mainClock.autoAdvance = false }

    private val items = listOf(
        DockItem("Trang chủ", R.drawable.ic_fluent_home_24_regular, R.drawable.ic_fluent_home_24_filled),
        DockItem("Thư viện", R.drawable.ic_fluent_library_24_regular, R.drawable.ic_fluent_library_24_filled),
    )
    private val documents = listOf("Hướng dẫn Trà Sữa.pdf", "Cốt truyện Hoa Anh Đào.pdf", "Mẹo vượt ải.txt")
        .map { LibraryDocument(File("/synthetic/$it")) }
    private val entries = listOf("Học Viện Ma Thuật", "Vương Quốc Mây", "Đêm Cuối Phố Cổ").mapIndexed { i, name ->
        LibraryFileEntry("k$i", name, LibraryFileKind.GAME, (i + 1) * 500L * 1024 * 1024, 0L, File("/synthetic/$name"))
    }
    private var requests = 0

    private fun page(shot: String, files: Boolean) {
        rule.setContent {
            MonikaTheme {
                AdaptiveNavShell(items, 1, {}, showNav = true) {
                    NavRailInset {
                        if (files) LibraryFilesPage(entries, {}, {}, {}, onRequestAccess = { requests++ })
                        else LibraryReadPage(documents, {}, {})
                    }
                }
            }
        }
        val first = if (files) entries[0].name else documents[0].name
        rule.awaitComposeLayout { rule.onAllNodes(hasText(first)).fetchSemanticsNodes().isNotEmpty() }
        rule.shot(shot)
    }

    private fun bounds(text: String) = rule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    @Test fun readIsOneColumnInPortrait() {
        page("v211-doc-doc", files = false)
        assertEquals(bounds(documents[0].name).left, bounds(documents[1].name).left, 1f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun readIsTwoColumnsWhenRotated() {
        page("v211-doc-ngang", files = false)
        assertEquals(bounds(documents[0].name).top, bounds(documents[1].name).top, 1f)
        assertTrue(bounds(documents[1].name).left > bounds(documents[0].name).left)
    }

    @Test fun filesShowsStorageAboveTheListInPortrait() {
        page("v211-tep-doc", files = true)
        assertTrue(bounds("3 tệp · 2,9 GB").bottom <= bounds(entries[0].name).top)
        rule.onNodeWithText("Cấp quyền").performClick()
        assertEquals(1, requests)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun filesKeepsStorageBesideTheListWhenWide() {
        page("v211-tep-ngang-rong", files = true)
        assertTrue(bounds("3 tệp · 2,9 GB").right < bounds(entries[0].name).left)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun filesKeepsStorageBesideTheListWhenShort() {
        page("v211-tep-ngang-thap", files = true)
        assertTrue(bounds("3 tệp · 2,9 GB").right < bounds(entries[0].name).left)
    }

    /** Đang tải/giải nén: cuộn hết cỡ thì dòng cuối vẫn nằm trên thanh Tác vụ. */
    private fun lastRowClearsTaskBar(files: Boolean) {
        val many = (1..20).map { "Tệp mẫu $it" }
        var barTop = 0f
        rule.setContent {
            MonikaTheme {
                Box(Modifier.fillMaxSize()) {
                    if (files) LibraryFilesPage(
                        many.map { LibraryFileEntry(it, it, LibraryFileKind.GAME, 1_024, 0L, File(it)) },
                        {}, {}, {}, hasTasks = true,
                    )
                    else LibraryReadPage(many.map { LibraryDocument(File("/synthetic/$it.pdf")) }, {}, {}, hasTasks = true)
                    LibraryTaskBar(
                        listOf(GameTask("t", "Trà Sữa Đại Chiến", null, "Đang giải nén", 63)),
                        {},
                        Modifier.align(Alignment.BottomCenter).padding(bottom = dockContentClearance())
                            .onGloballyPositioned { barTop = it.boundsInRoot().top },
                    )
                }
            }
        }
        rule.awaitComposeLayout { barTop > 0f }
        rule.onNode(hasScrollToIndexAction()).performScrollToIndex(many.size)
        rule.mainClock.advanceTimeBy(1_000)
        val last = if (files) "Tệp mẫu 20" else "Tệp mẫu 20.pdf"
        rule.awaitComposeLayout { rule.onAllNodes(hasText(last)).fetchSemanticsNodes().isNotEmpty() }
        val bottom = if (files) bounds(last).bottom
            else rule.onAllNodes(hasText("Mở tài liệu")).fetchSemanticsNodes().maxOf { it.boundsInRoot.bottom }
        assertTrue("dòng cuối ($bottom) bị thanh Tác vụ ($barTop) che", bottom <= barTop)
    }

    @Test fun filesLastRowStaysAboveTheTaskBar() = lastRowClearsTaskBar(files = true)

    @Test fun readLastCardStaysAboveTheTaskBar() = lastRowClearsTaskBar(files = false)
}
