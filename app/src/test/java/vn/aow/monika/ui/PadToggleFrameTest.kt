package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.IntOffset
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.Prefs
import vn.aow.monika.runner.*
import vn.aow.monika.ui.controls.ControllerOptions
import vn.aow.monika.ui.controls.HapticLevel
import vn.aow.monika.ui.theme.MonikaTheme

/**
 * Nút ẩn/hiện phím ảo không được đè lên hình game, ở mọi hệ máy, dọc và ngang, lúc phím đang hiện lẫn đang ẩn.
 * Khung game lấy từ [GameFrame], đúng phép tính màn chơi thật dùng; hình bên trong khung giữ tỉ lệ như lõi vẽ.
 * Ảnh từng hệ nằm ở `build/screenshots/bo-nut-*.png` để xem bằng mắt.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class PadToggleFrameTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun clockAndOptions() {
        rule.mainClock.autoAdvance = false
        Prefs(rule.activity).controllerOptions = ControllerOptions(haptic = HapticLevel.OFF)
    }

    /** Hệ máy: bố cục phím, tỉ lệ hình ở màn dọc và màn ngang (NDS xoay ngang là hai màn cạnh nhau). */
    private class Machine(val id: String, val layout: PadLayout, val tall: Float, val wide: Float = tall)

    private val machines = listOf(
        Machine("gba", PadLayout.GBA, 3f / 2f), Machine("gb", PadLayout.GB, 10f / 9f),
        Machine("snes", PadLayout.SNES, 4f / 3f), Machine("megadrive", PadLayout.GEN, 4f / 3f),
        Machine("n64", PadLayout.N64, 4f / 3f), Machine("dreamcast", PadLayout.DC, 4f / 3f),
        Machine("ps1", PadLayout.PS, 4f / 3f), Machine("psp", PadLayout.PSP, 480f / 272f),
        Machine("nds", PadLayout.NDS, DsFrame.ASPECT, DsFrame.ASPECT * 4f), Machine("3ds", PadLayout.N3DS, 400f / 480f),
        Machine("rpg2k", PadLayout.RPG, 4f / 3f),
    )

    /** Hình game thật (px) bên trong khung: lõi giữ tỉ lệ, phần thừa là viền đen. */
    private fun picture(box: GameFrame.Box, aspect: Float): Rect {
        val w = minOf(box.width.toFloat(), box.height * aspect)
        val h = w / aspect
        val x = box.left + (box.width - w) / 2f
        val y = box.top + (box.height - h) / 2f
        return Rect(x, y, x + w, y + h)
    }

    /** [cutoutDp] = tai thỏ/camera: ở cạnh trên khi màn dọc, ở cạnh trái khi màn ngang. */
    private fun check(shots: String? = null, cutoutDp: Int = 0) {
        val dm = rule.activity.resources.displayMetrics
        val (w, h) = dm.widthPixels to dm.heightPixels
        val landscape = w > h
        val cutout = (cutoutDp * dm.density).toInt()
        val machine = mutableStateOf(machines.first())
        val state = mutableStateOf(InGameState())
        fun frame(m: Machine, visible: Boolean) =
            if (landscape) GameFrame.landscape(w, h, dm.density, cutout, m.layout, m.wide, visible)
            else GameFrame.portrait(w, h, dm.density, cutout, m.layout, m.tall, overlayPad = m.layout == PadLayout.NDS)
        rule.setContent {
            val m = machine.value
            val s = state.value
            val box = frame(m, s.padVisible)
            s.gripWidth = box.grip
            s.gameBottom = if (landscape) 0 else box.top + box.height
            val pic = picture(box, if (landscape) m.wide else m.tall)
            MonikaTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    with(LocalDensity.current) {
                        Box(Modifier.offset { IntOffset(pic.left.toInt(), pic.top.toInt()) }.size(pic.width.toDp(), pic.height.toDp())
                            .background(Brush.linearGradient(listOf(Color(0xFF3F6FB5), Color(0xFF4FA08B)))))
                    }
                    androidx.compose.runtime.key(m.id) {
                        InGameOverlay(
                            state = s, system = m.id.uppercase(), title = "Game thử", layout = m.layout, showPad = true,
                            send = { _, _ -> }, onBack = {}, onSave = {}, onLoad = {}, onTurbo = {}, onOpacity = {}, onEditDone = {},
                        )
                    }
                }
            }
        }
        if (cutout > 0) rule.runOnUiThread {
            val content = rule.activity.findViewById<android.view.ViewGroup>(android.R.id.content).getChildAt(0)
            val inset = if (landscape) Insets.of(cutout, 0, 0, 0) else Insets.of(0, cutout, 0, 0)
            ViewCompat.dispatchApplyWindowInsets(content, WindowInsetsCompat.Builder().setInsets(WindowInsetsCompat.Type.displayCutout(), inset).build())
        }
        val errors = mutableListOf<String>()
        for (m in machines) for (visible in listOf(true, false)) {
            rule.runOnIdle {
                machine.value = m
                state.value = InGameState().apply { if (m.layout == PadLayout.NDS) opacity = .55f; setPadManualHidden(!visible) }
            }
            val title = hasText("Game thử", substring = true).and(hasText(m.id.uppercase(), substring = true).or(hasText("Game thử")))
            rule.awaitComposeLayout {
                rule.onAllNodes(hasContentDescription(if (visible) "Ẩn phím ảo" else "Hiện phím ảo")).fetchSemanticsNodes().isNotEmpty() &&
                    rule.onAllNodes(title).fetchSemanticsNodes().isNotEmpty() &&
                    rule.onAllNodes(hasContentDescription("Nút SELECT")).fetchSemanticsNodes().isNotEmpty() == visible
            }
            rule.mainClock.advanceTimeBy(500)
            rule.waitForIdle()
            val touch = rule.onNodeWithTag(PAD_TOGGLE_TAG).fetchSemanticsNode().boundsInRoot
            val toggle = rule.onNodeWithTag(PAD_TOGGLE_FACE_TAG, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val pic = picture(frame(m, visible), if (landscape) m.wide else m.tall)
            val name = "${m.id} ${if (visible) "hiện" else "ẩn"} phím"
            if (cutout > 0 && !landscape && m.layout != PadLayout.NDS && touch.top < cutout) errors += "$name: nút $touch nằm dưới tai thỏ"
            if (minOf(touch.width, touch.height) < 48 * dm.density - 1) errors += "$name: vùng chạm $touch nhỏ hơn 48dp"
            if (touch.left < 0 || touch.top < 0 || touch.right > w || touch.bottom > h) errors += "$name: nút $touch ra ngoài màn"
            if (toggle.overlaps(pic)) errors += "$name: nút $toggle đè hình $pic"
            rule.onAllNodes(hasContentDescription("Nút ", substring = true).or(hasContentDescription("Thoát")).or(hasContentDescription("Menu"))
                .or(hasContentDescription("Phím hướng", substring = true)).or(hasContentDescription("Cần analog")))
                .fetchSemanticsNodes().filter { it.boundsInRoot.overlaps(touch) }
                .forEach { errors += "$name: vùng chạm $touch đè phím ${it.config} ${it.boundsInRoot}" }
            if (shots != null && visible) {
                rule.shot("bo-nut-$shots-${m.id}-thanh-ten")
                rule.mainClock.advanceTimeBy(AutoHide.HIDE_MS + 1_000)
                rule.shot("bo-nut-$shots-${m.id}")
            } else if (shots != null) rule.shot("bo-nut-$shots-${m.id}-an-phim")
        }
        assertTrue(errors.joinToString("\n"), errors.isEmpty())
    }

    @Test fun portrait() = check("doc")
    @Test @Config(qualifiers = "w851dp-h393dp-land-xxhdpi") fun landscape() = check("ngang")
    @Test fun portraitCutout() = check(cutoutDp = 40)
    @Test @Config(qualifiers = "w851dp-h393dp-land-xxhdpi") fun landscapeCutout() = check(cutoutDp = 40)
    @Test @Config(qualifiers = "w360dp-h640dp-xhdpi") fun smallPortrait() = check()
    @Test @Config(qualifiers = "w780dp-h360dp-land-xhdpi") fun lowLandscape() = check()
    @Test @Config(qualifiers = "w800dp-h360dp-land-xhdpi") fun longLandscape() = check()
    @Test @Config(qualifiers = "w640dp-h360dp-land-xhdpi") fun landscape169() = check()
    @Test @Config(qualifiers = "w960dp-h411dp-land-xhdpi") fun landscape219() = check()
    @Test @Config(qualifiers = "w800dp-h600dp-land-xhdpi") fun landscape43() = check()
    @Test @Config(qualifiers = "w600dp-h800dp-xhdpi") fun portrait43() = check()
    @Test @Config(qualifiers = "w700dp-h700dp-xhdpi") fun square() = check()
}
