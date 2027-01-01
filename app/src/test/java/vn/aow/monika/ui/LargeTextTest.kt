package vn.aow.monika.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.R
import vn.aow.monika.donate.DonationAction
import vn.aow.monika.ui.screens.LibrarySection
import vn.aow.monika.ui.screens.LibraryTopBar
import vn.aow.monika.ui.screens.onboarding.OnboardingActions
import vn.aow.monika.ui.screens.onboarding.OnboardingPhase
import vn.aow.monika.ui.screens.onboarding.OnboardingScreen
import vn.aow.monika.ui.theme.MonikaTheme

/** Chữ hệ thống 200% (V212, luồng người mới): thấy ngay nút chính, đầu trang Thư viện không bị cắt chữ. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class LargeTextTest {
    @get:Rule val rule = mainThreadComposeRule()

    @Before fun clock() { rule.mainClock.autoAdvance = false }

    private fun show(content: @Composable () -> Unit) {
        rule.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 2f)) { MonikaTheme { content() } }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
    }

    private fun assertWhole(text: String) {
        val node = rule.onNodeWithText(text, useUnmergedTree = true).fetchSemanticsNode()
        val layouts = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)!!.action!!.invoke(layouts)
        // Không dùng hasVisualOverflow: với Text một chuỗi, Compose dựng lại kết quả theo bề ngang tối đa nên cờ này luôn bật.
        val layout = layouts.single()
        val last = layout.lineCount - 1
        assertFalse("chữ \"$text\" bị cắt thành dấu ba chấm", layout.isLineEllipsized(last))
        // Một dòng, không có dấu ba chấm: phần chữ thừa xuống dòng rồi mất luôn ("Ủng hộ" chỉ còn "Ủng").
        assertEquals("chữ hiện thiếu", text.length, layout.getLineEnd(last, visibleEnd = true))
    }

    @Test fun newcomerSeesTheMainButtonWithoutScrolling() {
        val actions = OnboardingActions(
            primaryLabel = "Tìm game trong máy", primaryIcon = R.drawable.ic_fluent_search_24_regular,
            primaryNote = "Câu nói trước khi Android hỏi quyền.", onPrimary = {},
            startTip = "Bấm Tìm game trong máy, Monika tự tìm và xếp game cho bạn.",
            secondaryLabel = "Chọn tệp game", onSecondary = {},
        )
        show { OnboardingScreen(OnboardingPhase.Start, actions, onPlay = {}, onFinish = {}, gamepad = false) }
        val button = rule.onNodeWithText("Tìm game trong máy").fetchSemanticsNode()
        val bottom = button.positionInRoot.y + button.size.height
        val screen = rule.onRoot().fetchSemanticsNode().size.height
        assertTrue("nút chính nằm dưới mép màn: $bottom > $screen", bottom <= screen)
        rule.onNodeWithText("Bắt đầu thế nào?").assertExists()
        rule.shot("chu-200-man-chao")
    }

    @Test fun libraryHeaderKeepsWholeWords() {
        show {
            LibraryTopBar(
                subtitle = "12 game trong máy", section = LibrarySection.PLAY, onSection = {}, onMenu = {}, onAdd = {},
                left = { DonationAction({}) },
            )
        }
        (LibrarySection.entries.map { it.label } + listOf("Thư viện", "12 game trong máy", "+ Thêm", "Ủng hộ")).forEach(::assertWhole)
        rule.shot("chu-200-thu-vien")
    }
}
