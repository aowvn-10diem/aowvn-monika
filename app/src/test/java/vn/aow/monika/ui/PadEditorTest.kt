package vn.aow.monika.ui

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.Prefs
import vn.aow.monika.runner.*
import vn.aow.monika.skin.*
import vn.aow.monika.ui.controls.ControllerOptions
import vn.aow.monika.ui.controls.HapticLevel
import vn.aow.monika.ui.theme.MonikaTheme
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Giao diện tay cầm tự làm: chỉnh, lưu, đóng gói, nhập lại và vẽ trên mọi hệ máy. Ảnh ở `build/screenshots/giao-dien-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class PadEditorTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val store get() = PadSkinStore.of(rule.activity)

    @Before fun setUp() {
        rule.mainClock.autoAdvance = false
        Prefs(rule.activity).controllerOptions = ControllerOptions(haptic = HapticLevel.OFF)
        File(rule.activity.filesDir, "pad-skins").deleteRecursively()
    }

    @After fun tearDown() { File(rule.activity.filesDir, "pad-skins").deleteRecursively() }

    private var state by mutableStateOf(InGameState())
    private var layout by mutableStateOf(PadLayout.GBA)
    private var closed = false
    private var turned by mutableStateOf(false)

    private fun stage() {
        rule.setContent { MonikaTheme { key(state) {
            // Xoay máy giả: khung vẽ và cấu hình cùng sang ngang, giữ nguyên activity như configChanges thật.
            val config = android.content.res.Configuration(androidx.compose.ui.platform.LocalConfiguration.current)
            if (turned) { config.orientation = android.content.res.Configuration.ORIENTATION_LANDSCAPE; config.screenWidthDp = 851; config.screenHeightDp = 393 }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalConfiguration provides config) {
                androidx.compose.foundation.layout.Box(if (turned) Modifier.requiredSize(851.dp, 393.dp) else Modifier.fillMaxSize()) { StudioStage(state, layout) { closed = true } }
            }
        } } }
    }

    private fun until(what: String, done: () -> Boolean) {
        val end = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < end) {
            rule.mainClock.advanceTimeBy(50)
            org.robolectric.shadows.ShadowLooper.idleMainLooper()
            if (rule.runOnIdle(done)) return
            Thread.sleep(5)
        }
        fail("Chờ mãi không thấy: $what")
    }

    /** Chụp sau khi khung hình mới đã bày và vẽ xong (không thì ảnh là của trạng thái trước). */
    private fun picture(name: String) { rule.awaitComposeLayout { true }; rule.mainClock.advanceTimeBy(100); rule.awaitComposeLayout { true }; rule.shot(name) }

    private fun view(landscape: Boolean = false) = state.padView(layout, landscape)

    private fun edit(l: PadLayout, landscape: Boolean = false) {
        layout = l
        state = InGameState().apply { editing = true }
        stage()
        until("chụp bố cục mặc định") { view(landscape)?.places?.containsKey("start") == true }
    }

    private fun center(id: String) = rule.runOnIdle {
        val dm = rule.activity.window.decorView
        val f = state.gameFrame
        if (id == PadIds.SCREEN && f != null) return@runOnIdle Offset(f.left + f.width / 2, f.top + f.height / 2)
        view(dm.width > dm.height)!!.places.getValue(id).let { Offset(it.x * dm.width, it.y * dm.height) }
    }

    @Test fun dragSaveAndPlay() {
        edit(PadLayout.GBA)
        picture("giao-dien-chinh-doc")
        val from = center("a")
        rule.onNodeWithTag(PAD_EDITOR_CANVAS_TAG).performTouchInput { down(from); moveBy(Offset(-40f, 0f)); moveBy(Offset(-90f, 131f)); up() }
        val to = center("a")
        assertEquals(from.x - 130, to.x, 14f)
        assertEquals(from.y + 131, to.y, 14f)
        rule.mainClock.advanceTimeBy(300)
        picture("giao-dien-chinh-chon-nut")
        rule.onNodeWithText("Xong").performClick()
        until("lưu xong") { closed }
        val id = store.activeId()!!
        assertEquals(PadSkin.DEFAULT_NAME, store.read(id)!!.name)
        // Vào chơi: nút A ở chỗ mới và vẫn gửi đúng mã phím.
        rule.runOnIdle { state = InGameState().apply { skin = store.loadActive("gba") } }
        rule.mainClock.advanceTimeBy(500)
        rule.runOnIdle { assertTrue(state.padView(PadLayout.GBA, false)!!.places.isNotEmpty()) }
        val box = rule.onNodeWithContentDescription("Nút A").fetchSemanticsNode().boundsInRoot
        assertEquals(to.x, box.center.x, 3f); assertEquals(to.y, box.center.y, 3f)
    }

    @Test fun openAndCloseWithoutChangesMakesNoPack() {
        edit(PadLayout.SNES)
        rule.onNodeWithText("Xong").performClick()
        until("đóng") { closed }
        assertNull(store.activeId())
        assertTrue(store.list().all { it.builtin })
    }

    /** Sửa ở màn dọc, xoay ngang rồi hoàn tác: màn ngang vẫn đủ nút để chọn. */
    @Test fun undoAfterRotationKeepsButtons() {
        edit(PadLayout.GBA)
        val a = center("a")
        rule.onNodeWithTag(PAD_EDITOR_CANVAS_TAG).performTouchInput { down(a); moveBy(Offset(-60f, 0f)); moveBy(Offset(-60f, 0f)); up() }
        rule.runOnIdle { turned = true }
        until("chụp màn ngang") { view(true)?.places?.containsKey("start") == true }
        rule.onNodeWithContentDescription("Hoàn tác").performClick()
        until("màn ngang còn đủ nút") { view(true)?.places?.containsKey("start") == true }
    }

    @Test fun pinchResizesAndUndoRestores() {
        edit(PadLayout.GBA)
        val before = rule.runOnIdle { view()!!.places.getValue("dpad") }
        val c = center("dpad")
        rule.onNodeWithTag(PAD_EDITOR_CANVAS_TAG).performTouchInput {
            down(0, c - Offset(40f, 0f)); down(1, c + Offset(40f, 0f))
            repeat(8) { updatePointerBy(0, Offset(-5f, 0f)); updatePointerBy(1, Offset(5f, 0f)); move() }
            up(0); up(1)
        }
        val after = rule.runOnIdle { view()!!.places.getValue("dpad") }
        assertTrue("$before → $after", after.w > before.w * 1.5f)
        assertEquals(before.w / before.h, after.w / after.h, .001f)
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithContentDescription("Hoàn tác").performClick()
        assertEquals(before, rule.runOnIdle { view()!!.places.getValue("dpad") })
    }

    @Test fun screenMovesFromChipAndTabsRender() {
        edit(PadLayout.GBA)
        listOf("Nền", "AI vẽ", "Gói").forEachIndexed { i, t ->
            rule.onNodeWithText(t).performClick(); rule.mainClock.advanceTimeBy(500)
            picture("giao-dien-muc-${listOf("nen", "ai", "goi")[i]}")
        }
        rule.onNodeWithText("Nút").performClick(); rule.mainClock.advanceTimeBy(300); rule.awaitComposeLayout { true }
        rule.onNodeWithText("Dời, đổi cỡ màn hình game").performClick(); rule.mainClock.advanceTimeBy(300); rule.awaitComposeLayout { true }
        val from = center(PadIds.SCREEN)
        rule.onNodeWithTag(PAD_EDITOR_CANVAS_TAG).performTouchInput { down(from); moveBy(Offset(0f, 40f)); moveBy(Offset(0f, 160f)); up() }
        rule.mainClock.advanceTimeBy(100); rule.awaitComposeLayout { true }
        assertEquals(from.y + 200, center(PadIds.SCREEN).y, 14f)
        rule.runOnIdle { assertEquals(center(PadIds.SCREEN).y, state.gameFrame!!.let { it.top + it.height / 2 }, 2f) }
        picture("giao-dien-doi-man-game")
    }

    /** Nút theo gói (vẽ tự do) gửi đúng mã phím như nút mặc định, trên mọi hệ máy. */
    @Test fun skinnedButtonsSendSameKeysAsDefault() {
        val sent = mutableListOf<Pair<Int, Int>>()
        rule.setContent { MonikaTheme { key(state, layout) { InGameOverlay(state = state, system = "Thử", title = "Thử", layout = layout, showPad = true,
            send = { a, k -> sent += a to k }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {}) } } }
        fun keys(): Map<String, List<Pair<Int, Int>>> {
            rule.mainClock.advanceTimeBy(300); rule.awaitComposeLayout { true }
            val names = rule.onAllNodes(hasContentDescription("Nút ", substring = true)).fetchSemanticsNodes()
                .map { it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].first() }.filter { it.startsWith("Nút ") }
            return names.associateWith { n ->
                sent.clear()
                rule.onNodeWithContentDescription(n).performTouchInput { down(center); advanceEventTime(60); up() }
                rule.mainClock.advanceTimeBy(150)
                sent.toList()
            }
        }
        PadLayout.entries.forEach { l ->
            rule.runOnIdle { layout = l; state = InGameState() }
            val plain = keys()
            assertTrue("$l: $plain", plain.size >= 4 && plain.getValue("Nút START").size == 2)
            val ids = padControls(l).map { it.id }
            // Bày thành lưới, cỡ khác mặc định: vị trí không được ảnh hưởng mã phím.
            val places = ids.withIndex().associate { (i, id) -> id to Place((i % 4 + .5f) / 4, .25f + i / 4 * .15f, .2f, .15f) }
            val pack = LoadedSkin(PadSkin(views = mapOf("${l.skinKey}/doc" to PadView(places))), emptyMap())
            rule.runOnIdle { state = InGameState().apply { skin = pack } }
            val free = keys()
            plain.forEach { (n, k) -> assertEquals("$l $n", k, free[n]) }
        }
    }

    /** Bố cục chụp lại phải trùng bố cục mặc định trên mọi hệ máy: mở trình chỉnh thì không nút nào nhảy chỗ hay mất. */
    private fun captureMatches(landscape: Boolean) {
        stage()
        val errors = mutableListOf<String>()
        PadLayout.entries.forEach { l ->
            rule.runOnIdle { layout = l; state = InGameState() }
            rule.mainClock.advanceTimeBy(500)
            fun bounds() = rule.onAllNodes(hasContentDescription("Nút ", substring = true).or(hasContentDescription("Phím hướng", substring = true)).or(hasContentDescription("Cần analog")))
                .fetchSemanticsNodes().associate { it.config[androidx.compose.ui.semantics.SemanticsProperties.ContentDescription].first() to it.boundsInRoot.center }
            val plain = bounds()
            rule.runOnIdle { state.editing = true }
            until("chụp $l") { view(landscape)?.places?.containsKey("start") == true }
            rule.mainClock.advanceTimeBy(300)
            val free = bounds()
            if (plain.keys != free.keys) errors += "$l: ${plain.keys} ≠ ${free.keys}"
            plain.forEach { (k, p) -> free[k]?.let { if ((it - p).getDistance() > 6f) errors += "$l $k: $p → $it" } }
            picture("giao-dien-chup-${l.name.lowercase()}-${if (landscape) "ngang" else "doc"}")
            rule.runOnIdle { state.editing = false }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test fun captureMatchesPortrait() = captureMatches(false)
    @Test @Config(qualifiers = "w851dp-h393dp-land-xhdpi") fun captureMatchesLandscape() = captureMatches(true)

    @Test @Config(qualifiers = "w851dp-h393dp-land-xhdpi") fun landscapePanel() { edit(PadLayout.PS, true); picture("giao-dien-chinh-ngang") }

    /** Gói có sẵn trong app: đọc được và phủ nền, màu cho mọi hệ. */
    @Test fun builtinPacks() {
        val packs = store.list().filter { it.builtin }
        assertEquals(4, packs.size)
        layout = PadLayout.SNES
        stage()
        packs.forEach { p ->
            assertTrue(p.skin.view("snes", false)!!.hasBackdrop)
            rule.runOnIdle { state = InGameState().apply { skin = store.load(p.id, "snes") } }
            rule.mainClock.advanceTimeBy(4_500)
            picture("giao-dien-goi-${p.id}")
        }
    }

    /** Vòng AI: ảnh mẫu tự nó phải cắt được đủ 9 nút; gói xuất ra nhập lại y hệt. */
    @Test fun templateSheetToPackAndBack() {
        val s = store
        val e = s.edit(null)
        val files = SkinTemplate.importSheet(e, SkinTemplate.buttonSheet())
        assertEquals(SheetCutter.CELLS.toSet(), files.keys)
        val skin = PadSkin(name = "Từ AI", images = files)
        s.commit(e, skin)
        val out = ByteArrayOutputStream()
        s.export(s.activeId()!!, out)
        val id = s.import(ByteArrayInputStream(out.toByteArray()))
        assertEquals(skin, s.read(id))
        assertEquals(9, s.load(id, null)!!.bitmaps.size)
        stage()
        listOf(PadLayout.GBA, PadLayout.PS, PadLayout.N64).forEach { l ->
            rule.runOnIdle { layout = l; state = InGameState().apply { this.skin = s.load(id, l.name.lowercase()) } }
            rule.mainClock.advanceTimeBy(4_500)
            picture("giao-dien-ai-${l.name.lowercase()}")
        }
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "giao-dien-mau-bo-nut.png").outputStream().use { SkinTemplate.buttonSheet().compress(Bitmap.CompressFormat.PNG, 100, it) }
        s.delete(id)
        assertNull(s.read(id))
    }

    @Test fun promptsFillEveryBlank() {
        val a = SkinTemplate.buttonPrompt(rule.activity, "rồng lửa")
        val b = SkinTemplate.backgroundPrompt(rule.activity, "", "PSP", true)
        assertTrue(a.contains("rồng lửa") && a.contains("#FF00FF"))
        assertTrue(b.contains("PSP") && b.contains("16:9") && b.contains(SkinTemplate.DEFAULT_STYLE))
        assertFalse((a + b).contains("{"))
    }

    private fun zip(vararg files: Pair<String, ByteArray>) = ByteArrayOutputStream().also { o ->
        ZipOutputStream(o).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }.toByteArray()

    @Test fun badPacksLeaveNothingBehind() {
        val root = File(rule.activity.filesDir, "pad-skins")
        listOf(
            "không phải zip".toByteArray(),
            zip("khac.txt" to ByteArray(3)),
            zip("skin.json" to """{"images":{"a":"thieu.png"}}""".toByteArray()),
            zip("skin.json" to """{"images":{"a":"a.png"}}""".toByteArray(), "a.png" to "không phải ảnh".toByteArray()),
            zip("skin.json" to ByteArray(300 * 1024)),
        ).forEach { bytes -> assertThrows(SkinException::class.java) { store.import(ByteArrayInputStream(bytes)) } }
        assertEquals(emptyList<String>(), root.list().orEmpty().toList())
        // Đường dẫn thoát ra ngoài bị bỏ qua, không ghi tệp nào.
        store.import(ByteArrayInputStream(zip("../../thoat.png" to ByteArray(9), "skin.json" to "{}".toByteArray())))
        assertFalse(File(root.parentFile!!.parentFile, "thoat.png").exists())
        assertFalse(File(root.parentFile, "thoat.png").exists())
    }

    /** Ảnh một màu nén còn vài KB nhưng giải mã ra 16 MB: nhập thì từ chối, đã lỡ có trên máy thì nạp vẫn dừng ở trần. */
    @Test fun pixelBombIsRefusedAndNeverFullyLoaded() {
        fun flat(side: Int) = ByteArrayOutputStream().also { Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        val big = flat(2048)
        val names = (0 until 100).map { "b$it.png" }
        val button = flat(512)
        val json = PadSkin(images = names.withIndex().associate { (i, n) -> "k$i" to n }).encode().toByteArray()
        val bomb = zip("skin.json" to json, *names.map { it to button }.toTypedArray())
        assertTrue(assertThrows(SkinException::class.java) { store.import(ByteArrayInputStream(bomb)) }.message!!.contains("ảnh lớn"))
        val id = "g0000000a"
        val dir = File(rule.activity.filesDir, "pad-skins/$id").apply { mkdirs() }
        File(dir, "skin.json").writeBytes(json); names.forEach { File(dir, it).writeBytes(button) }
        val total = store.load(id, "gba")!!.bitmaps.values.sumOf { it.width.toLong() * it.height }
        assertTrue("$total", total in 1..PadSkinStore.MAX_PIXELS)
        // Ảnh nút lớn được thu nhỏ; nền của hệ máy khác không nạp.
        val views = mapOf("gba/doc" to PadView(background = "n1.png"), "nds/doc" to PadView(background = "n2.png"))
        val ok = store.import(ByteArrayInputStream(zip("skin.json" to PadSkin(images = mapOf("a" to "a.png"), views = views).encode().toByteArray(),
            "a.png" to big, "n1.png" to big, "n2.png" to big)))
        val loaded = store.load(ok, "gba")!!.bitmaps
        assertEquals(setOf("a.png", "n1.png"), loaded.keys)
        assertEquals(512, loaded.getValue("a.png").width)
        assertEquals(2048, loaded.getValue("n1.png").width)
    }

    /** Tên tệp trong zip không phải UTF-8 hợp lệ: báo gói hỏng, không văng app. */
    @Test fun badlyEncodedNameIsReported() {
        val bytes = zip("skin.json" to "{}".toByteArray(), "zzzz.png" to ByteArray(4))
        val at = String(bytes, Charsets.ISO_8859_1).indexOf("zzzz.png")
        bytes[at] = 0xFF.toByte(); bytes[at + 1] = 0xFE.toByte()
        bytes[at - 30 + 7] = (bytes[at - 30 + 7].toInt() or 0x08).toByte() // cờ "tên là UTF-8"
        assertThrows(SkinException::class.java) { store.import(ByteArrayInputStream(bytes)) }
        // Zip thật trên máy có thể ném thẳng IllegalArgumentException từ luồng đọc.
        assertThrows(SkinException::class.java) { store.import(object : java.io.InputStream() { override fun read(): Int = throw IllegalArgumentException("MALFORMED") }) }
        assertTrue(File(rule.activity.filesDir, "pad-skins").list().orEmpty().isEmpty())
    }

    /** App bị tắt giữa lúc lưu: gói còn ở thư mục ".cu" thì tự về chỗ cũ; xóa gói thì bản ".cu" không sống lại. */
    @Test fun interruptedSaveIsRecovered() {
        val id = store.import(ByteArrayInputStream(zip("skin.json" to PadSkin(name = "Còn đây").encode().toByteArray())))
        store.setActive(id)
        val root = File(rule.activity.filesDir, "pad-skins")
        assertTrue(File(root, id).renameTo(File(root, "$id.cu")))
        assertEquals("Còn đây", store.list().single { !it.builtin }.skin.name)
        assertTrue(File(root, id).renameTo(File(root, "$id.cu")))
        assertEquals(id, store.activeId())
        File(root, id).copyRecursively(File(root, "$id.cu"))
        store.delete(id)
        assertTrue(store.list().all { it.builtin })
    }

    /** Màn chơi thật: khung game và nền theo gói; ngang mà ẩn phím thì trả khung gốc, không nền. */
    @Test fun gameFrameFollowsPack() {
        val pack = LoadedSkin(PadSkin(views = listOf("doc", "ngang").associate {
            "gba/$it" to PadView(mapOf(PadIds.SCREEN to Place(.5f, .5f, .5f, .25f)), backgroundColor = "#112233")
        }), emptyMap())
        val root = android.widget.FrameLayout(rule.activity)
        val s = InGameState()
        val frame = SkinFrame(root, s, PadLayout.GBA)
        val default = android.widget.FrameLayout.LayoutParams(-1, 500)
        root.layout(0, 0, 1000, 2000)
        assertSame(default, frame.apply(default))
        assertNull(root.background)
        s.skin = pack
        frame.apply(default).let { assertEquals(listOf(500, 250, 250, 875), listOf(it.width, it.height, it.leftMargin, it.topMargin)) }
        assertTrue(root.background is PadBackdrop)
        root.layout(0, 0, 2000, 1000)
        assertEquals(750, frame.apply(default).leftMargin)
        s.setPadManualHidden(true)
        assertSame(default, frame.apply(default))
        assertNull(root.background)
    }

    @Test fun backdropCoverKeepsMiddle() {
        val r = PadBackdrop.cover(1000, 1000, 500, 1000)
        assertEquals(android.graphics.Rect(250, 0, 750, 1000), r)
    }
}
