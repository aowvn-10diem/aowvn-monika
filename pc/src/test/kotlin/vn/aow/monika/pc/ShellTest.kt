@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.ui.InternalComposeUiApi::class)

package vn.aow.monika.pc

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.Rectangle
import java.io.File

class ShellTest {
    @get:Rule val tmp = TemporaryFolder()
    private class Actions : ShellActions {
        val log = mutableListOf<String>()
        var fullscreen = false
        override fun pickFolder() { log += "chọn" }
        override fun rescan() { log += "quét" }
        override fun toggleFullscreen() { fullscreen = !fullscreen }
        override fun leaveFullscreen() = fullscreen.also { fullscreen = false }
    }

    private val games = PcCatalog.systems.let { s ->
        val (nds, gba) = s.first { it.id == "nds" } to s.first { it.id == "gba" }
        listOf("Pokemon Fire Red" to gba, "Plants vs. Zombies" to nds, "Ace Attorney: Luật sư phượng hoàng tập 2" to nds, "Mario Kart" to nds, "Zelda" to gba)
            .map { (t, sys) -> PcGame(t, sys, File("$t.${sys.extensions.first()}")) }
    }

    private val view = LibraryView()
    private val plays by lazy { PlayLog(PcData(tmp.newFolder())) }

    private var savesOf: (PcGame) -> List<File> = { emptyList() }
    private var buttons: SaveButtons? = null

    @Composable
    private fun App(shell: Shell, state: LibraryState, dark: Boolean = false, onPlay: (PcGame) -> Unit = {}) = MonikaTheme(dark) {
        ShellFrame(shell) { page ->
            when (page) {
                Page.HOME, Page.LIBRARY -> LibraryScreen(state, view, plays, savesOf, { buttons }, {}, {}, onPlay, {})
                Page.KEYS -> KeysScreen()
                Page.SETTINGS -> SettingsScreen(state.folders, Appearance.SYSTEM, false, "0.1.0", {}, {}, {}, {}, {}, update = shell.newVersion?.let { PcAppInfo(2, it, changelog = "Thêm PS1, Dreamcast và tám máy đời cũ.") })
            }
        }
    }

    /** Gửi phím đúng thứ tự như cửa sổ thật: phím tắt, ô đang chọn, rồi tới khung. */
    private fun ImageComposeScene.press(shell: Shell, key: Key, ctrl: Boolean = false, alt: Boolean = false, shift: Boolean = false) {
        for (type in listOf(KeyEventType.KeyDown, KeyEventType.KeyUp)) {
            val e = KeyEvent(key, type, isCtrlPressed = ctrl, isAltPressed = alt, isShiftPressed = shift)
            if (!shell.onPreviewKey(e) && !sendKeyEvent(e)) shell.onKey(e)
        }
        settle()
    }

    private var time = 0L
    private fun ImageComposeScene.settle() = repeat(4) { time += 200_000_000; render(time) }

    private fun scene(width: Int = 1120, height: Int = 720, scale: Float = 1f, content: @Composable () -> Unit, block: ImageComposeScene.() -> Unit) {
        val scene = ImageComposeScene(width, height, Density(scale), content = content)
        try { scene.settle(); scene.block() } finally { scene.close() }
    }

    @Test fun arrowsReachAGameAndEnterPlaysIt() {
        val shell = Shell(Actions())
        val played = mutableListOf<String>()
        shell.page = Page.LIBRARY
        scene(content = { App(shell, LibraryState(listOf("D:\\Game"), games)) { played += it.title } }) {
            press(shell, Key.DirectionDown) // vào thẳng trang: nút Quét lại
            assertTrue(shell.showFocus)
            repeat(2) { press(shell, Key.DirectionDown) } // qua hàng lọc tới thẻ game
            press(shell, Key.Enter)
            assertTrue("Enter mở trang game", view.open != null && played.isEmpty())
            repeat(3) { settle() }
            press(shell, Key.Enter)
            assertEquals(1, played.size)
            press(shell, Key.Escape)
            assertNull("Esc đóng trang game trước", view.open)
            assertEquals(Page.LIBRARY, shell.page)
        }
    }

    @Test fun gamepadWalksAndPlaysWithoutKeyboard() {
        val shell = Shell(Actions()).apply { page = Page.LIBRARY }
        val played = mutableListOf<String>()
        scene(content = { App(shell, LibraryState(listOf("D:\\Game"), games)) { played += it.title } }) {
            repeat(3) { shell.onPad(Pad.DOWN); settle() }
            shell.onPad(Pad.A); repeat(3) { settle() }
            shell.onPad(Pad.A) // trang game mở ra là đứng sẵn ở nút Chơi
            assertEquals(1, played.size)
            shell.onPad(Pad.B); settle()
            assertEquals(Page.LIBRARY, shell.page)
            shell.onPad(Pad.RB); settle()
            assertEquals(Page.KEYS, shell.page)
            repeat(3) { shell.onPad(Pad.LB) }; settle()
            assertEquals(Page.SETTINGS, shell.page)
            shell.onPad(Pad.B)
            assertEquals(Page.HOME, shell.page)
            settle()
            shell.onPad(Pad.A) // ô vừa chọn đã rời màn hình: không được chạy việc cũ
            assertEquals(1, played.size)
        }
    }

    @Test fun filtersAndSortsWithoutAccents() {
        fun ask(q: String, system: String? = null, sort: LibrarySort = LibrarySort.NAME) = filterGames(games, q, system, sort) { if (it.title == "Zelda") 9 else 0 }.map { it.title }
        assertEquals(listOf("Ace Attorney: Luật sư phượng hoàng tập 2"), ask("PHUONG  luat"))
        assertEquals(listOf("Pokemon Fire Red", "Zelda"), ask("", "gba"))
        assertEquals("Zelda", ask("", sort = LibrarySort.RECENT).first())
        assertEquals(emptyList<String>(), ask("không có"))
        assertEquals("doi", plain("Đổi"))
    }

    @Test fun ctrlFTypesIntoSearch() {
        val shell = Shell(Actions()).apply { page = Page.LIBRARY }
        scene(content = { App(shell, LibraryState(listOf("D:\\Game"), games)) }) {
            press(shell, Key.F, ctrl = true)
            sendKeyEvent(KeyEvent(Key.Z, KeyEventType.KeyDown, codePoint = 'z'.code)); settle()
            assertTrue("con trỏ phải nằm trong ô tìm", shell.hasFocus)
            view.query = "zel"; settle()
            press(shell, Key.Escape)
            assertEquals("Esc xóa chữ đang tìm trước", "", view.query)
            assertEquals(Page.LIBRARY, shell.page)
        }
    }

    /** Ctrl+F ở trang khác, hay khi đang xem một game, vẫn phải đặt con trỏ vào ô tìm. */
    @Test fun ctrlFReachesSearchFromAnywhere() {
        for (viewing in listOf(false, true)) {
            val shell = Shell(Actions()).apply { page = if (viewing) Page.LIBRARY else Page.SETTINGS }
            view.query = "ze"
            view.open = games[0].file.path.takeIf { viewing }
            scene(content = { App(shell, LibraryState(listOf("D:\\Game"), games)) }) {
                press(shell, Key.F, ctrl = true); settle()
                assertEquals(Page.LIBRARY, shell.page)
                assertNull(view.open)
                sendKeyEvent(KeyEvent(Key.Delete, KeyEventType.KeyDown)); settle()
                assertEquals("phím phải vào ô tìm", "e", view.query)
                repeat(3) { if (view.open == null) { press(shell, Key.DirectionDown); press(shell, Key.Enter) } }
                assertTrue("từ ô tìm đi xuống phải tới được game", view.open != null)
            }
        }
    }

    /** Lời báo lỗi của một game không được theo người chơi sang chỗ khác. */
    @Test fun errorGoesAwayWhenMovingOn() {
        var left = 0
        view.onLeave = { left++ }
        val shell = Shell(Actions()).apply { page = Page.LIBRARY }
        scene(content = { App(shell, LibraryState(listOf("D:\\Game"), games, error = "hỏng")) }) {
            assertEquals("còn đứng yên thì lời báo còn", 0, left)
            view.open = games[0].file.path; settle()
            assertEquals(1, left)
            shell.page = Page.SETTINGS; settle()
            assertEquals(2, left)
        }
    }

    /** Trang Phím bấm không có ô nào để chọn: mũi tên và tay cầm phải cuộn được tới cuối. */
    @Test fun arrowsScrollAPageWithoutButtons() {
        val shell = Shell(Actions()).apply { page = Page.KEYS }
        scene(900, 420, content = { App(shell, LibraryState()) }) {
            fun pixels() = render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes
            repeat(5) { shell.onPad(Pad.DOWN); settle() } // qua hết các mục ở thanh trái
            val before = pixels()
            repeat(3) { shell.onPad(Pad.DOWN); settle() }
            assertFalse("trang phải cuộn", before.contentEquals(pixels()))
        }
    }

    @Test fun shortcutsWork() {
        val actions = Actions()
        val shell = Shell(actions)
        scene(content = { App(shell, LibraryState()) }) {
            press(shell, Key.Four, ctrl = true)
            assertEquals(Page.SETTINGS, shell.page)
            press(shell, Key.Tab, ctrl = true)
            assertEquals(Page.HOME, shell.page)
            press(shell, Key.Tab, ctrl = true, shift = true)
            assertEquals(Page.SETTINGS, shell.page)
            press(shell, Key.F11)
            assertTrue(actions.fullscreen)
            press(shell, Key.Escape)
            assertFalse(actions.fullscreen)
            assertEquals("Esc lần đầu chỉ thoát toàn màn hình", Page.SETTINGS, shell.page)
            press(shell, Key.Escape)
            assertEquals(Page.HOME, shell.page)
            press(shell, Key.Enter, alt = true)
            assertTrue(actions.fullscreen)
            press(shell, Key.O, ctrl = true)
            press(shell, Key.F5)
            assertEquals(listOf("chọn", "quét"), actions.log)
        }
    }

    @Test fun heldPadButtonsBecomePresses() {
        val p = PadPresses()
        assertEquals("nút giữ từ trong game không tính", emptyList<Pad>(), p.next(setOf(Pad.A), 0))
        assertEquals(emptyList<Pad>(), p.next(setOf(Pad.A), 16))
        assertEquals(emptyList<Pad>(), p.next(emptySet(), 32))
        assertEquals(listOf(Pad.A), p.next(setOf(Pad.A), 48))
        assertEquals("A không lặp", emptyList<Pad>(), p.next(setOf(Pad.A), 2_000))
        assertEquals(listOf(Pad.DOWN), p.next(setOf(Pad.DOWN), 3_000))
        assertEquals(emptyList<Pad>(), p.next(setOf(Pad.DOWN), 3_300))
        assertEquals("giữ hướng thì lặp", listOf(Pad.DOWN), p.next(setOf(Pad.DOWN), 3_400))
        assertEquals(emptyList<Pad>(), p.next(setOf(Pad.DOWN), 3_450))
        assertEquals(listOf(Pad.DOWN), p.next(setOf(Pad.DOWN), 3_520))
        assertEquals(setOf(Pad.UP, Pad.LEFT, Pad.B), PadState(0x2000, -30_000, 30_000).held)
        assertEquals(emptySet<Pad>(), PadState(0, 9_000, -9_000).held)
    }

    @Test fun windowAlwaysFitsAndStaysReachable() {
        val big = Rectangle(0, 0, 1920, 1040)
        val second = Rectangle(1920, 0, 1280, 984)
        assertEquals("lần đầu: giữa màn hình", WindowPlace(400, 140, 1120, 760, false), WindowPlace.fit(null, listOf(big)))
        assertEquals("1024x768: không tràn", WindowPlace(0, 0, 1024, 728, false), WindowPlace.fit(null, listOf(Rectangle(0, 0, 1024, 728))))
        assertEquals("1366x768 ở 200%", WindowPlace(0, 0, 683, 344, false), WindowPlace.fit(null, listOf(Rectangle(0, 0, 683, 344))))
        val saved = WindowPlace(2000, 100, 900, 600, true)
        assertEquals("màn phụ còn cắm", saved, WindowPlace.fit(saved, listOf(big, second)))
        assertEquals("rút màn phụ thì về màn chính", WindowPlace(510, 220, 900, 600, true), WindowPlace.fit(saved, listOf(big)))
        assertEquals("Windows dán cạnh trái lệch vài điểm vẫn giữ", -7, WindowPlace.fit(WindowPlace(-7, 0, 974, 1040, false), listOf(big)).x)
        assertEquals("màn đã nhỏ lại", WindowPlace(0, 0, 1024, 728, false), WindowPlace.fit(WindowPlace(300, 200, 1600, 900, false), listOf(Rectangle(0, 0, 1024, 728))))
        assertEquals(saved, WindowPlace.parse(saved.toString()))
        assertNull(WindowPlace.parse("1,2,ba,4,true"))
        assertNull(WindowPlace.parse(""))
    }

    /** Token của PC phải bằng token cùng tên ở Android, để hai bản không lệch màu. */
    @Test fun colorsMatchAndroidTheme() {
        val text = File(System.getProperty("themeAndroid")).readText()
        fun block(start: String) = text.substringAfter(start).substringBefore("\n)")
        fun values(s: String) = Regex("""(\w+)(?:: Color)? = (?:Color\(0x(\w{8})\)|Color\.White)""").findAll(s)
            .associate { it.groupValues[1] to Color(it.groupValues[2].ifEmpty { "FFFFFFFF" }.toLong(16)) }
        val defaults = values(block("data class MonikaColors("))
        val light = defaults + values(block("private val LightColors = MonikaColors("))
        val dark = light + values(block("private val DarkColors = LightColors.copy("))
        for ((mine, theirs) in listOf(LightColors to light, DarkColors to dark)) {
            val pc = mapOf(
                "bg" to mine.bg, "surface" to mine.surface, "surfaceSoft" to mine.surfaceSoft, "chip" to mine.chip, "chipText" to mine.chipText,
                "text" to mine.text, "textSecondary" to mine.textSecondary, "track" to mine.track,
                "accentCoral" to mine.accentCoral, "danger" to mine.danger, "controlInk" to mine.controlInk,
            )
            assertEquals(theirs.filterKeys { it in pc }, pc)
        }
        assertEquals(0x0C0B0A, Windows.colorRef(Color(0xFF0A0B0C)))
    }

    /** Ba độ đậm nằm chung một màn phải thật sự khác nhau: chữ đậm hơn thì phủ nhiều điểm ảnh hơn. */
    @Test fun fontWeightsDifferOnTheSameScreen() {
        val styles = listOf(MonikaType.body, MonikaType.button, MonikaType.pageTitle)
        scene(600, 240, 1f, {
            Column(Modifier.background(Color.White)) {
                styles.forEach { Text("Thư viện Monika", Modifier.height(80.dp), fontSize = 40.sp, fontFamily = it.fontFamily, color = Color.Black) }
            }
        }) {
            time += 200_000_000
            val image = render(time)
            val map = Bitmap().apply { allocN32Pixels(600, 240); image.readPixels(this) }
            val (normal, semi, bold) = styles.indices.map { row ->
                (0 until 600).sumOf { x -> (row * 80 until row * 80 + 80).count { y -> map.getAlphaf(x, y) > 0 && (map.getColor(x, y) and 0xFF) < 128 } }
            }
            assertTrue("400: $normal, 600: $semi, 700: $bold", normal * 1.1 < semi && semi * 1.03 < bold)
        }
    }

    /** Vẽ từng màn ra ảnh (build/anh-chup) để người duyệt xem, ở nhiều cỡ cửa sổ và tỉ lệ màn hình. */
    @Test fun screensRenderAtEverySizeAndScale() {
        val out = File(System.getProperty("anhChup")).apply { mkdirs() }
        fun shot(name: String, shell: Shell, state: LibraryState, dark: Boolean, w: Int, h: Int, scale: Float, before: ImageComposeScene.() -> Unit = {}) =
            scene(w, h, scale, { App(shell, state, dark) }) {
                before()
                time += 200_000_000
                val png = render(time).encodeToData(EncodedImageFormat.PNG)!!.bytes
                assertFalse("ảnh $name quá nhỏ, có thể trống", png.size < 5_000)
                File(out, "$name.png").writeBytes(png)
            }
        fun shell(page: Page = Page.LIBRARY) = Shell(Actions()).also { it.page = page }
        val list = LibraryState(listOf("D:\\Game"), games)
        for (dark in listOf(false, true)) {
            val tone = if (dark) "toi" else "sang"
            shot("trong-$tone", shell(), LibraryState(), dark, 1120, 720, 1f)
            shot("thu-vien-$tone", shell(), list, dark, 1120, 720, 1f)
            shot("loi-$tone", shell(), list.copy(error = "Game dừng đột ngột (mã 1)."), dark, 1120, 720, 1f)
            shot("phim-$tone", shell(Page.KEYS), list, dark, 1120, 720, 1f)
            shot("cai-dat-$tone", shell(Page.SETTINGS), list, dark, 1120, 720, 1f)
        }
        shot("hep-1024x768", shell(), list, true, 1010, 730, 1f)
        shot("hep-nhat", shell(), list, false, WindowPlace.MIN_WIDTH, WindowPlace.MIN_HEIGHT, 1f)
        shot("ti-le-150", shell(), list, true, 1680, 1080, 1.5f)
        shot("ti-le-200", shell(), list, true, 1920, 1080, 2f)
        shot("ti-le-200-man-1366", shell(), LibraryState(), false, 1366, 688, 2f)
        shot("toan-man-hinh", shell(), list, true, 1920, 1080, 1f)
        shot("ban-moi-toi", shell(Page.SETTINGS).apply { newVersion = "0.2.0" }, list, true, 1120, 720, 1f)
        shot("ban-moi-hep", shell(Page.SETTINGS).apply { newVersion = "0.2.0" }, list, false, WindowPlace.MIN_WIDTH, WindowPlace.MIN_HEIGHT, 1f)
        val pad = shell().apply { padConnected = true }
        view.open = games[2].file.path
        shot("trang-game-toi", shell(), list, true, 1120, 720, 1f)
        shot("trang-game-hep", shell(), list, false, WindowPlace.MIN_WIDTH, WindowPlace.MIN_HEIGHT, 1f)
        val save = File(System.getProperty("java.io.tmpdir"), "Fixture.srm").apply { writeBytes(ByteArray(131072)); deleteOnExit() }
        savesOf = { listOf(save) }
        buttons = SaveButtons({ null }) { SaveNote("Đã nhập save. Save cũ đã được cất lại; muốn quay về thì nhập tệp trong thư mục sao lưu.", folder = save.parentFile, folderLabel = "Mở thư mục sao lưu") }
        // Chỉ dùng bàn phím: Chơi, Mở thư mục save, Xuất save, Nhập save.
        for (dark in listOf(true, false)) shell().let { s ->
            shot("chuyen-save-${if (dark) "toi" else "hep"}", s, list, dark, if (dark) 1120 else WindowPlace.MIN_WIDTH, if (dark) 720 else WindowPlace.MIN_HEIGHT, 1f) {
                repeat(3) { press(s, Key.Tab) }
                press(s, Key.Enter)
            }
        }
        savesOf = { emptyList() }; buttons = null
        view.open = null
        shot("tay-cam", pad, list, true, 1120, 720, 1f) { listOf(Pad.DOWN, Pad.RIGHT, Pad.RIGHT, Pad.DOWN).forEach { pad.onPad(it); settle() } }
    }
}
