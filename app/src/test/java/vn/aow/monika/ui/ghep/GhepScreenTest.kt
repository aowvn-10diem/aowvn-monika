package vn.aow.monika.ui.ghep

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.ui.TestApp
import vn.aow.monika.ui.theme.MonikaTheme

/** G2: màn "Cần ROM" chỉ hiện tên + hash (KHÔNG link tải), các màn khác bấm đúng callback. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class GhepScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    @Before fun clock() { rule.mainClock.autoAdvance = false }

    private val info = PatchInfo(
        "id", "Game A", "snes", "1.2",
        wanted = listOf(WantedRom("Game A (USA).sfc", crc32 = "a1b2c3d4", sha1 = "ab".repeat(20), size = 1048576)),
    )

    private fun show(state: GhepState, onPick: () -> Unit = {}, onApply: () -> Unit = {}, onClose: () -> Unit = {}, onRetry: () -> Unit = {}) {
        rule.setContent { MonikaTheme { GhepScreen(state, onPick, {}, {}, onApply, onClose, onRetry = onRetry) } }
        rule.mainClock.advanceTimeBy(1_000)
    }

    @Test fun `NeedRom hien ten va hash, khong co link`() {
        show(GhepState.NeedRom(info))
        rule.onNodeWithText("Bạn cần tìm bản ROM: Game A (USA).sfc").assertIsDisplayed()
        rule.onNodeWithText(GhepText.HASH_LABEL).assertIsDisplayed()
        rule.onNodeWithText("CRC32 A1B2C3D4", substring = true).assertIsDisplayed()
        assertFalse(GhepText.needTitle(info.wanted.single()).contains("http", ignoreCase = true))
        assertFalse(GhepText.hashLine(info.wanted.single()).contains("http", ignoreCase = true))
    }

    @Test fun `goi tu tep hien ro co AowVN ky hay khong`() {
        show(GhepState.NeedRom(info.copy(signed = false)))
        rule.onNodeWithText(GhepText.UNSIGNED).assertIsDisplayed()
    }

    @Test fun `NeedRom ghi ro ban nuoc nao va co nut cho quet ca may`() {
        org.junit.Assume.assumeTrue(vn.aow.monika.BuildConfig.APK_DOWNLOAD_ALLOWED)
        var asked = 0
        val vung = info.copy(wanted = listOf(WantedRom("Game A (USA).sfc", crc32 = "a1b2c3d4", region = "Mỹ (USA)")))
        rule.setContent { MonikaTheme { GhepScreen(GhepState.NeedRom(vung), {}, {}, {}, {}, {}, onAllowStorage = { asked++ }) } }
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText(DownloadsText.LATER).performClick()
        rule.mainClock.advanceTimeBy(1000)
        assertEquals(0, asked)
        rule.onNodeWithText("Bạn cần tìm bản ROM: Mỹ (USA)").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(GhepText.PICK_FOLDER).assertDoesNotExist() // chưa quét cả máy thì chưa gợi ý thư mục
        rule.onNodeWithText(DownloadsText.ALLOW).performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(1000)
        assertEquals(1, asked)
    }

    @Test fun `mo man cai chua co quyen thi giai thich roi moi xin`() {
        org.junit.Assume.assumeTrue(vn.aow.monika.BuildConfig.APK_DOWNLOAD_ALLOWED)
        var asked = 0
        rule.setContent { MonikaTheme { GhepScreen(GhepState.Scanning(info, 10), {}, {}, {}, {}, {}, onAllowStorage = { asked++ }) } }
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText(DownloadsText.DIALOG_BODY).assertIsDisplayed()
        assertEquals("chưa bấm thì chưa mở trang cấp quyền", 0, asked)
        rule.onNodeWithText(DownloadsText.ALLOW_SHORT).performClick()
        rule.mainClock.advanceTimeBy(1000)
        assertEquals(1, asked)
        rule.onNodeWithText(DownloadsText.DIALOG_TITLE).assertDoesNotExist()
    }

    @Test fun `da co quyen hoac ban Play thi khong hoi`() {
        show(GhepState.NeedRom(info))
        rule.onNodeWithText(DownloadsText.DIALOG_TITLE.ifEmpty { "Cho Monika quét cả máy?" }).assertDoesNotExist()
    }

    @Test fun `dung game sai ban thi neu ten tep, ban can dung va khong co nut ghep`() {
        val vung = info.copy(wanted = listOf(WantedRom("Game A (USA).sfc", crc32 = "a1b2c3d4", region = "Mỹ (USA)")))
        val wrong = listOf(WrongRom("Game A (Europe).sfc", WrongRom.Reason.HASH, "0badc0de"), WrongRom("Game A.zip", WrongRom.Reason.ARCHIVE))
        show(GhepState.NeedRom(vung, wrong = wrong))
        rule.onNodeWithText(GhepText.WRONG_TITLE).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Game A (Europe).sfc").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(GhepText.WRONG_HASH).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(GhepText.WRONG_BODY).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("CRC32 của tệp này: 0BADC0DE").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(GhepText.SEND_CRC).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(GhepText.COPY_CRC).performScrollTo().performClick()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithText(GhepText.COPIED).assertIsDisplayed()
        val clipboard = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
            .getSystemService(android.content.ClipboardManager::class.java)
        assertEquals("0BADC0DE", clipboard.primaryClip!!.getItemAt(0).text.toString())
        rule.onNodeWithText(GhepText.APPLY).assertDoesNotExist()
    }

    @Test fun `dang quet thi dung duoc`() {
        var stopped = 0
        rule.setContent { MonikaTheme { GhepScreen(GhepState.Scanning(info, 10), {}, {}, {}, {}, {}, onStopScan = { stopped++ }) } }
        rule.mainClock.advanceTimeBy(1000)
        rule.onNodeWithText(GhepText.STOP_SCAN).performScrollTo().performClick()
        assertEquals(1, stopped)
    }

    @Test fun `ten nuoc doc duoc tu ten tep kieu No-Intro`() {
        assertEquals("Mỹ (USA), Châu Âu (Europe)", RomRegion.label("", "Game (USA, Europe) (Rev 1).nds"))
        assertEquals("Nhật (Japan)", RomRegion.label("Japan", ""))
        assertEquals("", RomRegion.label("", "Game (Rev 1).nds"))
    }

    @Test fun `NeedRom hien ly do tep vua chon khong dung duoc`() {
        show(GhepState.NeedRom(info, "Tệp nén hỏng."))
        rule.onNodeWithText("Tệp nén hỏng.").performScrollTo().assertIsDisplayed()
    }

    @Test fun `NeedRom co nut chon thang tep ROM`() {
        var picked = 0
        rule.setContent { MonikaTheme { GhepScreen(GhepState.NeedRom(info), {}, {}, {}, {}, {}, onPickFile = { picked++ }) } }
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithText(GhepText.PICK_FILE).performScrollTo().performClick()
        assertEquals(1, picked)
    }

    @Test fun `NeedRom bam chon thu muc goi callback`() {
        var picked = 0
        show(GhepState.NeedRom(info), onPick = { picked++ })
        rule.onNodeWithText(GhepText.FOLDER_HINT).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText(GhepText.PICK_FOLDER).performScrollTo().performClick()
        assertEquals(1, picked)
    }

    @Test fun `Ready bam Ghep goi callback`() {
        var applied = 0
        show(GhepState.Ready(info, FoundRom("content://r", "rom.sfc")), onApply = { applied++ })
        rule.onNodeWithText(GhepText.READY_TITLE).assertIsDisplayed()
        rule.onNodeWithText(GhepText.APPLY).performClick()
        assertEquals(1, applied)
    }

    @Test fun `dang quet thi khong co nut Dong`() {
        show(GhepState.Scanning(info, 40))
        rule.onNodeWithText(GhepText.SCANNING).assertIsDisplayed()
        rule.onNodeWithText(GhepText.CLOSE).assertDoesNotExist()
    }

    @Test fun `Invalid hien loi va nut Dong`() {
        var closed = 0
        show(GhepState.Invalid("Gói patch bị hỏng."), onClose = { closed++ })
        rule.onNodeWithText("Gói patch bị hỏng.").assertIsDisplayed()
        rule.onNodeWithText(GhepText.CLOSE).performClick()
        assertEquals(1, closed)
    }

    @Test fun `Invalid cua goi Pack co nut Thu lai`() {
        var retried = 0
        show(GhepState.Invalid("Không tải được bản vá.", retry = true), onRetry = { retried++ })
        rule.onNodeWithText(GhepText.RETRY).performClick()
        assertEquals(1, retried)
    }

    @Test fun `Idle khong ve gi`() {
        show(GhepState.Idle)
        rule.onNodeWithText(GhepText.TITLE).assertDoesNotExist()
    }

    private fun back() = rule.runOnUiThread { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }

    @Test fun `man Ghep nam tren cua so rieng, nut quay lai dong duoc`() {
        var closed = 0
        show(GhepState.NeedRom(info), onClose = { closed++ })
        rule.onNode(isDialog()).assertExists()
        back()
        rule.waitForIdle()
        assertEquals(1, closed)
    }

    @Test fun `dang quet thi nut quay lai khong dong`() {
        var closed = 0
        show(GhepState.Scanning(info, 40), onClose = { closed++ })
        back()
        rule.waitForIdle()
        assertEquals(0, closed)
        rule.onNodeWithText(GhepText.SCANNING).assertIsDisplayed()
    }
}
