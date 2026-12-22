package vn.aow.monika.ui

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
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
import vn.aow.monika.library.GameLibrary
import vn.aow.monika.library.GameStorage
import vn.aow.monika.security.OfficialCert
import vn.aow.monika.ui.screens.OFFICIAL_BUILD_WARNING
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.WindowKindProvider
import java.io.File

/** Khung màn bản Play: rời Thư viện rồi quay lại, và chỗ chừa thanh trạng thái. */
@OptIn(ExperimentalTestApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class PlayShellTest {
    // Thư viện đọc dữ liệu trên luồng IO: cho effect chạy tiếp trên luồng chính như app thật.
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())

    private val names = (0 until 30).map { "Game %02d".format(it) }
    private var page by mutableStateOf("library")
    private var gameKey by mutableStateOf<String?>(null)

    /**
     * `AppGraph.library` sống suốt JVM test và giữ context của lần khởi tạo đầu, còn Robolectric đổi thư mục
     * app ở mỗi test. Đặt game đúng chỗ thư viện đang đọc.
     */
    private fun libraryContext(): Context = GameLibrary::class.java.getDeclaredField("context")
        .apply { isAccessible = true }.get(AppGraph.library) as Context

    @Before fun setUp() {
        rule.mainClock.autoAdvance = false
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.prefs.librarySection = "play"
        AppGraph.prefs.librarySort = "added"
        // Giờ sửa cách nhau để thứ tự "mới thêm" cố định: Game 29 đứng đầu.
        names.forEachIndexed { index, name ->
            val dir = File(GameStorage.games(libraryContext()), name).apply { mkdirs() }
            dir.resolve("game.gba").writeBytes(ByteArray(64))
            dir.setLastModified(1_700_000_000_000 + index * 60_000L)
        }
        AppGraph.library.list()
    }

    @After fun cleanUp() {
        names.forEach { File(GameStorage.games(libraryContext()), it).deleteRecursively() }
        AppGraph.library.list()
    }

    private fun show(trust: OfficialCert.BuildTrust = OfficialCert.BuildTrust.OFFICIAL) {
        rule.setContent {
            MonikaTheme {
                WindowKindProvider(gamepad = false) {
                    PlayShell(
                        page, gameKey,
                        onSettings = { page = "settings" },
                        onLibrary = { page = "library" },
                        onCloseGame = { page = "library"; gameKey = null },
                        trust = trust,
                    )
                }
            }
        }
        // Lưới dựng ở lượt bố cục sau thanh trên: chờ chip lọc của lưới rồi mới thao tác.
        settle { count(hasText("Tất cả")) > 0 }
    }

    /**
     * Đồng hồ Compose chạy tay. Robolectric không tự vẽ nên mỗi nhịp tự đo, đặt chỗ và vẽ cây view
     * (lưới của Thư viện dựng ở lượt bố cục), giống `awaitComposeLayout` của bộ test bản GitHub.
     */
    private fun settle(condition: () -> Boolean = { true }) {
        val decor = rule.activity.window.decorView
        val bitmap = Bitmap.createBitmap(decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.mainClock.advanceTimeByFrame()
            rule.runOnUiThread {
                shadowOf(Looper.getMainLooper()).idle()
                decor.measure(
                    View.MeasureSpec.makeMeasureSpec(bitmap.width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(bitmap.height, View.MeasureSpec.EXACTLY),
                )
                decor.layout(0, 0, bitmap.width, bitmap.height)
                decor.draw(Canvas(bitmap))
                Snapshot.sendApplyNotifications()
            }
            condition()
        }
        bitmap.recycle()
    }

    private fun count(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().size

    private fun tap(matcher: SemanticsMatcher) {
        rule.onAllNodes(matcher and hasClickAction()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private val grid = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)

    private fun scroll() = rule.onAllNodes(grid).onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange].value()

    private fun visibleGames() = names.filter { count(hasText(it)) > 0 }

    @Test fun backFromGamePageKeepsSearchFilterAndScroll() {
        show()
        rule.onNode(hasSetTextAction()).performTextInput("Game")
        settle()
        tap(hasContentDescription("Lọc và sắp xếp"))
        settle { count(hasText("Xóa lọc")) > 0 }
        tap(hasText("Chưa chơi"))
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        settle { count(hasText("Xóa lọc")) == 0 }
        rule.onAllNodes(grid).onFirst().performScrollToIndex(20)
        settle()
        val before = visibleGames()
        val offset = scroll()
        assertTrue("chưa cuộn được xuống: $before", "Game 29" !in before)

        gameKey = AppGraph.library.cached!!.first().key
        page = "game"
        settle { count(hasText("Game", substring = true)) > 0 && count(hasSetTextAction()) == 0 }
        page = "library"
        gameKey = null
        settle { visibleGames().isNotEmpty() && count(hasText("Thư viện")) > 0 }

        assertEquals("mất chỗ cuộn", before, visibleGames())
        assertEquals("mất chỗ cuộn", offset, scroll(), 0.5f)
        rule.onAllNodes(grid).onFirst().performScrollToIndex(0)
        settle()
        rule.onNode(hasSetTextAction() and hasText("Game")).assertExists()
        rule.onNodeWithText("Chưa chơi  ✕").assertExists()
    }

    /** Robolectric không có thanh trạng thái thật: phát inset giả cho cây view. */
    private fun statusBar(dp: Int): Float {
        val px = (dp * rule.activity.resources.displayMetrics.density).toInt()
        rule.runOnUiThread {
            val content = rule.activity.findViewById<android.view.ViewGroup>(android.R.id.content)
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px, 0, 0))
                .build()
            ViewCompat.dispatchApplyWindowInsets(content.getChildAt(0) as View, insets)
        }
        settle()
        return px.toFloat()
    }

    /** Chữ "Thư viện" có ở thanh trên và đầu lưới: lấy cái cao nhất. */
    private fun top(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().minOf { it.boundsInRoot.top }

    @Test fun portraitReservesTheStatusBarOnlyOnce() {
        show()
        statusBar(32)
        val density = rule.activity.resources.displayMetrics.density
        val gap = (top("Thư viện") - top("Aow Monika")) / density
        // Hai thanh tiêu đề cao 64dp xếp sát nhau; chừa thêm lần nữa thì khoảng này thành gần 90dp.
        assertTrue("hai tiêu đề cách nhau ${gap}dp", gap <= 64f)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeShowsGamesUnderASingleTitleBar() {
        show()
        val status = statusBar(24)
        rule.onNodeWithText("Aow Monika").assertDoesNotExist()
        assertTrue("thanh trên lọt vào thanh trạng thái", top("Thư viện") >= status)
        val height = rule.activity.window.decorView.height
        assertTrue("không thấy ô game nào", names.any { count(hasText(it)) > 0 && top(it) < height })
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeWarningStaysBelowTheStatusBar() {
        show(OfficialCert.BuildTrust.FOREIGN)
        val status = statusBar(24)
        rule.onNodeWithText(OFFICIAL_BUILD_WARNING).assertIsDisplayed()
        assertTrue("cảnh báo bị thanh trạng thái che", top(OFFICIAL_BUILD_WARNING) >= status)
        assertTrue("thanh trên đè lên cảnh báo", top("Thư viện") > top(OFFICIAL_BUILD_WARNING))
    }
}
