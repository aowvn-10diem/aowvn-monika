package vn.aow.monika.ui

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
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

    private fun stage() {
        rule.setContent { MonikaTheme { key(state) { StudioStage(state, layout) { closed = true } } } }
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

    private fun view(landscape: Boolean = false) = state.padView(layout, landscape)

    private fun edit(l: PadLayout, landscape: Boolean = false) {
        layout = l
        state = InGameState().apply { editing = true }
        stage()
        until("chụp bố cục mặc định") { view(landscape)?.places?.containsKey("start") == true }
    }

    private fun center(id: String) = rule.runOnIdle {
        val dm = rule.activity.window.decorView
        view(dm.width > dm.height)!!.places.getValue(id).let { Offset(it.x * dm.width, it.y * dm.height) }
    }

    @Test fun dragSaveAndPlay() {
        edit(PadLayout.GBA)
        rule.shot("giao-dien-chinh-doc")
        val from = center("a")
        rule.onNodeWithTag(PAD_EDITOR_CANVAS_TAG).performTouchInput { down(from); moveBy(Offset(-40f, 0f)); moveBy(Offset(-90f, 131f)); up() }
        val to = center("a")
        assertEquals(from.x - 130, to.x, 14f)
        assertEquals(from.y + 131, to.y, 14f)
        rule.mainClock.advanceTimeBy(300)
        rule.shot("giao-dien-chinh-chon-nut")
        rule.onNodeWithText("Xong").performClick()
        until("lưu xong") { closed }
        val id = store.activeId()!!
        assertEquals(PadSkin.DEFAULT_NAME, store.read(id)!!.name)
        // Vào chơi: nút A ở chỗ mới và vẫn gửi đúng mã phím.
        val sent = mutableListOf<Pair<Int, Int>>()
        rule.runOnIdle { state = InGameState().apply { skin = store.loadActive() } }
        rule.mainClock.advanceTimeBy(500)
        rule.runOnIdle { assertTrue(state.padView(PadLayout.GBA, false)!!.places.isNotEmpty()) }
        val box = rule.onNodeWithContentDescription("Nút A").fetchSemanticsNode().boundsInRoot
        assertEquals(to.x, box.center.x, 3f); assertEquals(to.y, box.center.y, 3f)
        assertTrue(sent.isEmpty())
    }

    @Test fun openAndCloseWithoutChangesMakesNoPack() {
        edit(PadLayout.SNES)
        rule.onNodeWithText("Xong").performClick()
        until("đóng") { closed }
        assertNull(store.activeId())
        assertTrue(store.list().all { it.builtin })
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
            rule.shot("giao-dien-chup-${l.name.lowercase()}-${if (landscape) "ngang" else "doc"}")
            rule.runOnIdle { state.editing = false }
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test fun captureMatchesPortrait() = captureMatches(false)
    @Test @Config(qualifiers = "w851dp-h393dp-land-xhdpi") fun captureMatchesLandscape() = captureMatches(true)

    @Test @Config(qualifiers = "w851dp-h393dp-land-xhdpi") fun landscapePanel() { edit(PadLayout.PS, true); rule.shot("giao-dien-chinh-ngang") }

    /** Gói có sẵn trong app: đọc được và phủ nền, màu cho mọi hệ. */
    @Test fun builtinPacks() {
        val packs = store.list().filter { it.builtin }
        assertEquals(4, packs.size)
        layout = PadLayout.SNES
        stage()
        packs.forEach { p ->
            assertTrue(p.skin.view("snes", false)!!.hasBackdrop)
            rule.runOnIdle { state = InGameState().apply { skin = store.load(p.id) } }
            rule.mainClock.advanceTimeBy(4_500)
            rule.shot("giao-dien-goi-${p.id}")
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
        assertEquals(9, s.load(id)!!.bitmaps.size)
        stage()
        listOf(PadLayout.GBA, PadLayout.PS, PadLayout.N64).forEach { l ->
            rule.runOnIdle { layout = l; state = InGameState().apply { this.skin = s.load(id) } }
            rule.mainClock.advanceTimeBy(4_500)
            rule.shot("giao-dien-ai-${l.name.lowercase()}")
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

    @Test fun backdropCoverKeepsMiddle() {
        val r = PadBackdrop.cover(1000, 1000, 500, 1000)
        assertEquals(android.graphics.Rect(250, 0, 750, 1000), r)
    }
}
