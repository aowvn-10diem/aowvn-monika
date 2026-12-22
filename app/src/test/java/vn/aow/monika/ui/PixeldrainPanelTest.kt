package vn.aow.monika.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.download.PixeldrainApi
import vn.aow.monika.download.PixeldrainHost
import vn.aow.monika.download.PixeldrainPanel
import vn.aow.monika.download.PixeldrainState
import vn.aow.monika.ui.theme.MonikaTheme

/** [A109] Bảng Pixeldrain: ghi nguồn bên thứ ba, chọn tệp trong danh sách, lỗi có nút mở trình duyệt ngoài. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class PixeldrainPanelTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val events = mutableListOf<String>()
    private val status = mutableMapOf<String, String>()

    private fun show(state: PixeldrainState) = rule.setContent {
        MonikaTheme {
            Box(Modifier.fillMaxSize()) {
                PixeldrainPanel(state, true, { status[it] }, { events += "chọn ${it.id}" }, { events += "lại" }, { events += "ngoài" }, { events += "đóng" })
            }
        }
    }

    @Test fun loiCoNutMoTrinhDuyetNgoai() {
        show(PixeldrainState.Failed("Tệp này đã bị xóa hoặc link sai."))
        rule.onNodeWithText(PixeldrainHost.WARNING).assertIsDisplayed()
        rule.onNodeWithText("Tệp này đã bị xóa hoặc link sai.").assertIsDisplayed()
        rule.onNodeWithText("Mở trình duyệt ngoài").performClick()
        assertEquals(listOf("ngoài"), events)
    }

    @Test fun tepDangTaiHoacDaLuuThiKhongBamLai() {
        status["a1"] = "Đã lưu"
        show(PixeldrainState.Picking("Bộ 2 phần", listOf(PixeldrainApi.FileInfo("a1", "phan-1.rar", 10), PixeldrainApi.FileInfo("b2", "phan-2.rar", 20))))
        rule.onNodeWithText("Đã lưu", substring = true).assertIsDisplayed()
        rule.onNodeWithText("phan-1.rar").performClick()
        rule.onNodeWithText("phan-2.rar").performClick()
        assertEquals(listOf("chọn b2"), events)
    }

    @Test fun danhSachChonDuocTep() {
        show(PixeldrainState.Picking("Bộ 2 phần", listOf(PixeldrainApi.FileInfo("a1", "phan-1.rar", 10), PixeldrainApi.FileInfo("b2", "phan-2.rar", 20))))
        rule.onNodeWithText("phan-2.rar").performClick()
        assertEquals(listOf("chọn b2"), events)
    }
}
