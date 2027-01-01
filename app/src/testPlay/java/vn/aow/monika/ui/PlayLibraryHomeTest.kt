package vn.aow.monika.ui

import android.os.Looper
import android.view.View
import androidx.compose.runtime.snapshots.Snapshot
import org.robolectric.Shadows.shadowOf
import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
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
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.Game
import vn.aow.monika.ui.screens.ADD_GAME
import vn.aow.monika.ui.screens.EMPTY_TITLE
import vn.aow.monika.ui.screens.FEW_GAMES
import vn.aow.monika.ui.screens.FILTER_ALL
import vn.aow.monika.ui.screens.GHEP_ENTRY
import vn.aow.monika.ui.screens.INVITE_SUBTITLE
import vn.aow.monika.ui.screens.LibraryHome
import vn.aow.monika.ui.screens.LibraryPlayActions
import vn.aow.monika.ui.screens.LibraryPlayPage
import vn.aow.monika.ui.screens.LibraryPlayState
import vn.aow.monika.ui.screens.PlayInviteTile
import vn.aow.monika.ui.screens.PlayLibraryEmpty
import vn.aow.monika.ui.screens.UNPLAYED_TITLE
import vn.aow.monika.ui.screens.playHomeShelves
import vn.aow.monika.ui.screens.playSystemCards
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.WindowKindProvider
import java.io.File

/**
 * Bản Play, Thư viện là trang chủ (PM 22/12): trống → có 1–3 game → nhiều game, ở ba cỡ màn
 * (điện thoại dọc, điện thoại ngang, máy tính bảng/TV ngang). Mỗi cỡ màn một test, đổi trạng thái
 * trong cùng một màn để ít test vẽ thật (JVM test chỉ có 2 GB).
 * Kiểm: nút chính, thẻ hệ máy, lối Ghép, từng ô game và ô mời đều hiện và chọn được bằng D-pad/tay cầm.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class, ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class PlayLibraryHomeTest {
    // Bộ test Play tách riêng (không thấy TestApp, mainThreadComposeRule của src/test): tự dựng như PlayShellTest.
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())

    private val systems get() = AppGraph.config.current.systems
    private fun game(name: String, system: String) =
        Game(File("/v-home/$name"), name, systems.first { it.id == system }, File("/v-home/$name/game"))

    private val few by lazy { listOf(game("Pokémon Lục Bảo", "gba"), game("Mario Kart DS", "nds")) }
    private val many by lazy { (0 until 12).map { i -> game("Game %02d".format(i), listOf("nds", "gba", "psp")[i % 3]) } }
    private val played by lazy { mapOf(many[0].key to 2_000L, many[4].key to 1_000L) }

    private var games by mutableStateOf<List<Game>>(emptyList())
    private var hero by mutableStateOf<Game?>(null)
    private var adds = 0
    private var gheps = 0

    @Before fun setup() {
        rule.mainClock.autoAdvance = false
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.prefs.onboardingDone = true
    }

    private fun open() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        rule.setContent {
            MonikaTheme {
                val input = LocalInputModeManager.current
                SideEffect { input.requestInputMode(InputMode.Keyboard) }
                WindowKindProvider(gamepad = true) {
                    val list = games
                    val home = LibraryHome(
                        shelves = playHomeShelves(list) { played[it] ?: 0L },
                        invite = if (list.size in 1..FEW_GAMES) ({ PlayInviteTile { adds++ } }) else null,
                        empty = { PlayLibraryEmpty(playSystemCards(systems), ArchiveExtractor.EXTENSIONS, { adds++ }, { gheps++ }) },
                    )
                    LibraryPlayPage(
                        LibraryPlayState(
                            loaded = true, games = list, shown = list, lastPlayed = hero, query = "", filter = FILTER_ALL,
                            systemFilter = null, lockedCount = 0, hasTasks = false, home = home,
                        ),
                        LibraryPlayActions({}, {}, {}, {}, {}, {}, {}, {}, { adds++ }),
                        lockedHint = "", lockedAction = "", emptyMessage = "",
                    )
                }
            }
        }
        settle()
    }

    private fun show(list: List<Game>, last: Game?) {
        games = list
        hero = last
        settle()
        rule.onAllNodes(grid).onFirst().performScrollToIndex(0)
        settle()
    }

    private fun settle() {
        rule.mainClock.advanceTimeBy(500)
        awaitLayout()
    }

    private val grid = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    private val inShelf = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))

    /** Ô game trong lưới (không lấy bản sao trên kệ ngang). */
    private fun tile(name: String) = hasContentDescription("Mở trang game $name") and !inShelf

    /**
     * Đưa ô có khóa [key] của lưới vào màn bằng hành động "cuộn tới ô", không chạy hiệu ứng. Không dùng
     * `performScrollToNode`: với lưới này nó treo tới hết bộ nhớ khi nút cần tìm nằm trong một ô cao hơn màn
     * (màn trống ở máy tính bảng ngang).
     */
    private fun scrollGridToKey(key: Any) {
        rule.onAllNodes(grid).onFirst().performScrollToKey(key)
        settle()
    }

    /**
     * Ô có khóa [key] (nếu có) vào màn, rồi đòi có ít nhất một nút khớp [matcher] chọn được bằng D-pad; chọn nút đó
     * (khung chọn kéo nút vào màn như khi bấm tay cầm) và đòi nó nằm trong màn.
     */
    private fun assertReady(matcher: SemanticsMatcher, what: String, key: Any? = null) {
        if (key != null) scrollGridToKey(key)
        val nodes = rule.onAllNodes(matcher and isFocusable()).fetchSemanticsNodes()
        assertTrue("$what không chọn được bằng D-pad", nodes.isNotEmpty())
        rule.onAllNodes(matcher and isFocusable()).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        assertTrue("$what không nằm trong màn", rule.onAllNodes(matcher and isFocusable()).fetchSemanticsNodes().any { n ->
            val b = n.boundsInRoot
            b.width > 0f && b.height > 0f && b.top < root.bottom && b.bottom > root.top && b.left < root.right && b.right > root.left
        })
    }

    /** Kệ [title] hiện trong màn và ngay dưới tiêu đề có ô game chọn được bằng D-pad. */
    private fun assertShelf(title: String, key: String) {
        scrollGridToKey("shelf-$key")
        val head = rule.onAllNodes(hasText(title)).fetchSemanticsNodes().first().boundsInRoot
        val near = 120 * rule.activity.resources.displayMetrics.density
        val tiles = rule.onAllNodes(hasContentDescription("Mở trang game", substring = true) and isFocusable()).fetchSemanticsNodes()
            .filter { it.boundsInRoot.top >= head.bottom - 1f && it.boundsInRoot.top <= head.bottom + near }
        assertTrue("kệ \"$title\" không có ô game chọn được ngay dưới tiêu đề", tiles.isNotEmpty())
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(250)
        awaitLayout()
    }

    /** Nhãn nút đang được chọn: cả chữ hiện ra lẫn mô tả (ô game có thể vừa có chữ vừa có "Mở trang game …"). */
    private fun focusedLabel(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { node ->
        (node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text } +
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()).joinToString().ifEmpty { "?" }
    }

    /** Về đầu trang rồi đặt khung chọn ở [start] (nằm ở đầu trang: nút Thêm game hoặc "Chơi tiếp"). */
    private fun focusAtTop(start: SemanticsMatcher) {
        rule.onAllNodes(grid).onFirst().performScrollToIndex(0)
        settle()
        rule.onAllNodes(start and isFocusable()).onFirst().performSemanticsAction(SemanticsActions.RequestFocus)
        settle()
    }

    /** Từ [start], mỗi hàng quét trái sáu bước rồi phải sáu bước, rồi xuống một hàng; trả mọi ô đã chọn qua. */
    private fun sweep(start: SemanticsMatcher, rows: Int): Set<String> {
        focusAtTop(start)
        val seen = linkedSetOf(focusedLabel())
        val row = List(6) { Key.DirectionLeft } + List(6) { Key.DirectionRight } + Key.DirectionDown
        repeat(rows) { row.forEach { press(it); seen += focusedLabel() } }
        return seen
    }

    private fun missing(seen: Set<String>, wanted: List<String>) = wanted.filter { w -> seen.none { w in it } }

    private fun checkEmpty(shot: String) {
        show(emptyList(), null)
        shot(shot)
        rule.onAllNodes(hasText(EMPTY_TITLE)).fetchSemanticsNodes().let { assertTrue("thiếu tiêu đề màn trống", it.isNotEmpty()) }
        val names = systems.map { it.name }
        assertTrue("catalog Play phải có hệ máy", names.isNotEmpty())
        assertReady(hasText(ADD_GAME), "nút Thêm game")
        names.forEach { assertReady(hasText(it), "thẻ hệ $it") }
        assertReady(hasText(GHEP_ENTRY), "lối Ghép bản Việt hóa")
        // Tay cầm: Phải từ Thêm game là tới Ghép (hai nút nối thẳng với nhau).
        focusAtTop(hasText(ADD_GAME))
        press(Key.DirectionRight)
        val bounds = { m: SemanticsMatcher -> rule.onAllNodes(m and isFocusable()).fetchSemanticsNodes().map { it.boundsInRoot } }
        assertTrue(
            "Phải từ Thêm game không tới Ghép, đang ở \"${focusedLabel()}\"; Thêm game ${bounds(hasText(ADD_GAME))}, Ghép ${bounds(hasText(GHEP_ENTRY))}",
            GHEP_ENTRY in focusedLabel(),
        )
        // Bắt đầu ở nút Thêm game của màn trống (trong lưới), không phải nút cùng tên trên thanh đầu trang.
        val seen = sweep(hasText(ADD_GAME) and hasAnyAncestor(grid), rows = names.size / 2 + 4)
        // Ghép đã kiểm riêng ở trên (Phải từ Thêm game); lượt quét này đi xuống qua các thẻ hệ máy.
        val lost = missing(seen, listOf(ADD_GAME) + names)
        assertTrue("D-pad không tới được $lost; đã tới: $seen", lost.isEmpty())
        // Bấm thẳng: Thêm game mở trình chọn tệp, Ghép mở lối ghép.
        val before = adds
        rule.onAllNodes(hasText(ADD_GAME) and isFocusable()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        rule.onAllNodes(hasText(GHEP_ENTRY) and isFocusable()).onFirst().performSemanticsAction(SemanticsActions.OnClick)
        settle()
        assertEquals(before + 1, adds)
        assertEquals(1, gheps)
    }

    private fun checkFew(shot: String) {
        show(few, few[0])
        shot(shot)
        few.forEach { assertReady(tile(it.name), "ô game ${it.name}", it.key) }
        assertReady(hasText(INVITE_SUBTITLE), "ô mời thêm game", "invite")
        rule.onAllNodes(hasText(UNPLAYED_TITLE)).fetchSemanticsNodes().let { assertTrue("ít game thì không có kệ", it.isEmpty()) }
        // Hai ô game cạnh nhau: từ ô thứ hai sang trái là tới ô thứ nhất.
        assertReady(tile(few[1].name), "ô game ${few[1].name}", few[1].key)
        press(Key.DirectionLeft)
        val tileBounds = few.map { g -> rule.onAllNodes(tile(g.name) and isFocusable()).fetchSemanticsNodes().map { it.boundsInRoot } }
        assertTrue(
            "Trái từ ${few[1].name} không tới ${few[0].name}, đang ở \"${focusedLabel()}\"; vị trí hai ô $tileBounds",
            few[0].name in focusedLabel(),
        )
        val seen = sweep(hasText("Chơi tiếp"), rows = 7)
        // Ô thứ nhất đã kiểm riêng ở trên (Trái từ ô thứ hai); lượt quét đi từ "Chơi tiếp" xuống ô thứ hai và ô mời.
        val lost = missing(seen, few.drop(1).map { "Mở trang game ${it.name}" } + INVITE_SUBTITLE)
        assertTrue("D-pad không tới được $lost; đã tới: $seen", lost.isEmpty())
    }

    private fun checkMany(shot: String) {
        show(many, many[0])
        shot(shot)
        assertShelf(UNPLAYED_TITLE, "chua-choi")
        many.forEach { assertReady(tile(it.name), "ô game ${it.name}", it.key) }
        // Đi từ "Chơi tiếp" xuống tận đáy lưới: không chỗ nào giữ chân khung chọn.
        // Màn rộng: bìa là cột trái, sang phải một bước để vào lưới rồi mới đi xuống.
        focusAtTop(hasText("Chơi tiếp"))
        val seen = linkedSetOf(focusedLabel())
        press(Key.DirectionRight)
        repeat(30) { press(Key.DirectionDown); seen += focusedLabel() }
        val end = focusedLabel()
        assertTrue("D-pad dừng ở \"$end\" thay vì ô game cuối; đã tới: $seen", "Mở trang game" in end || end == "Chơi")
        val range = rule.onAllNodes(grid).onFirst().fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        val slack = 120 * rule.activity.resources.displayMetrics.density
        assertTrue("D-pad không xuống tới đáy lưới: ${range.value()} / ${range.maxValue()}; đã tới: $seen", range.maxValue() - range.value() <= slack)
    }

    private fun allStates(prefix: String) {
        open()
        checkEmpty("$prefix-trong")
        checkFew("$prefix-it-game")
        checkMany("$prefix-nhieu-game")
    }

    @Test fun phonePortrait() = allStates("play-thu-vien-doc")

    @Test
    @Config(qualifiers = "w851dp-h393dp-land-xhdpi")
    fun phoneLandscape() = allStates("play-thu-vien-ngang")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun tabletOrTv() = allStates("play-thu-vien-may-tinh-bang")

    /** Chụp màn vào app/build/screenshots/<tên>.png (vẽ thẳng decorView, như Shots.kt của src/test). */
    private fun shot(name: String) {
        rule.waitForIdle()
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bmp)) }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /**
     * Đồng hồ Compose đứng yên thì Android không tự đo, xếp: chạy hàng đợi, sang khung kế, rồi đo và xếp một lượt.
     * Không vẽ ra bitmap như ComposeLayout.kt của src/test: test này bấm D-pad vài trăm lần, mỗi lần một bitmap
     * cỡ cả màn làm JVM test (2 GB) hết bộ nhớ. Đo và xếp là đủ cho vị trí nút và khung chọn.
     */
    private fun awaitLayout() {
        val decor = rule.activity.window.decorView
        rule.runOnUiThread { shadowOf(Looper.getMainLooper()).idle(); Snapshot.sendApplyNotifications() }
        rule.mainClock.advanceTimeByFrame()
        rule.runOnUiThread {
            shadowOf(Looper.getMainLooper()).idle()
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(decor.width.coerceAtLeast(1), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(decor.height.coerceAtLeast(1), View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1))
            Snapshot.sendApplyNotifications()
        }
    }
}
