package vn.aow.monika.ui

import android.Manifest
import android.os.Environment
import android.provider.Settings
import androidx.compose.material3.Text
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import vn.aow.monika.R
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.screens.onboarding.OnboardingActions
import vn.aow.monika.ui.screens.onboarding.OnboardingGate
import vn.aow.monika.ui.screens.onboarding.OnboardingPhase
import vn.aow.monika.ui.screens.onboarding.OnboardingRoute
import vn.aow.monika.ui.screens.onboarding.OnboardingScreen
import vn.aow.monika.ui.screens.onboarding.githubFindNote
import vn.aow.monika.ui.screens.onboarding.onboardingImportPhase
import vn.aow.monika.ui.screens.onboarding.onboardingStart
import vn.aow.monika.ui.screens.rememberNotificationAsk
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.SoftPillButton
import java.io.File

/**
 * V212 PR 5: màn chào lần đầu (bản GitHub).
 * Hiện một lần; "Tìm game trong máy" mở thẳng màn cấp quyền; quét xong mỗi game có nút Chơi;
 * ba cỡ màn không tràn; tay cầm đi hết nút; không xin quyền nào lúc mở app.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class OnboardingTest {
    @get:Rule val rule = mainThreadComposeRule()

    private val gba = SystemDef("gba", "Game Boy Advance", "libretro", core = "mgba", extensions = listOf("gba"))
    private val fakeGames = listOf(
        Game(File("/v212/a"), "Pokémon Lục Bảo Việt hóa", gba, File("/v212/a/a.gba")),
        Game(File("/v212/b"), "Fire Emblem", gba, File("/v212/b/b.gba")),
    )
    private val ownGame = "v212-da-co-game"

    @Before fun setup() {
        rule.mainClock.autoAdvance = false
        AppGraph.prefs.onboardingDone = false
        File(GameStorage.games(rule.activity), ownGame).deleteRecursively()
        AppGraph.library.list()
    }

    private fun actions(onPrimary: () -> Unit = {}, onSecondary: () -> Unit = {}) = OnboardingActions(
        primaryLabel = "Tìm game trong máy",
        primaryIcon = R.drawable.ic_fluent_search_24_regular,
        primaryNote = githubFindNote(34),
        onPrimary = onPrimary,
        startTip = "Bấm Tìm game trong máy, Monika tự tìm và xếp game cho bạn.",
        secondaryLabel = "Chọn tệp game",
        onSecondary = onSecondary,
    )

    private fun settle() {
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { true }
    }

    private fun waitText(text: String) {
        rule.mainClock.advanceTimeBy(500)
        rule.awaitComposeLayout { rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }
    }

    // ---------- Hiện một lần ----------

    @Test fun startRuleSkipsWhenDoneOrOpenedFromElsewhere() {
        assertEquals(false, onboardingStart(done = true, skip = false))
        assertEquals(false, onboardingStart(done = false, skip = true))
        assertNull("chưa chào và mở bình thường thì còn phải xem máy có game chưa", onboardingStart(done = false, skip = false))
    }

    @Test fun firstLaunchShowsOnboardingOnceThenContent() {
        rule.setContent {
            MonikaTheme {
                OnboardingGate(skip = false, onboarding = { done -> SoftPillButton("Xong màn chào", { done(false) }) }, hasGames = { false }) {
                    Text("Nội dung app")
                }
            }
        }
        waitText("Xong màn chào")
        rule.onNodeWithText("Nội dung app").assertDoesNotExist()
        rule.onNodeWithText("Xong màn chào").performClick()
        waitText("Nội dung app")
        rule.onNodeWithText("Xong màn chào").assertDoesNotExist()
        assertTrue("đã chào thì lần sau không hiện lại", AppGraph.prefs.onboardingDone)
    }

    @Test fun secondLaunchGoesStraightToContent() {
        AppGraph.prefs.onboardingDone = true
        rule.setContent {
            MonikaTheme {
                OnboardingGate(skip = false, onboarding = { Text("Màn chào") }, hasGames = { false }) { Text("Nội dung app") }
            }
        }
        waitText("Nội dung app")
        rule.onNodeWithText("Màn chào").assertDoesNotExist()
    }

    @Test fun monikaPackApkNeverShowsOnboardingAfterPatching() {
        vn.aow.monika.ghep.GhepRequests.pending.value = null
        val pack = vn.aow.monika.config.PatchEntry(id = "p", title = "Game P", system = "gba", romCrc32 = "0000abcd", version = "1.0")
        vn.aow.monika.ghep.PackLaunch.markDone(rule.activity, pack.id, pack.version)
        rule.setContent {
            MonikaTheme {
                OnboardingGate(
                    skip = vn.aow.monika.ghep.PackLaunch.skipsOnboarding(rule.activity) { listOf(pack) },
                    onboarding = { Text("Màn chào") }, hasGames = { false },
                ) { Text("Nội dung app") }
            }
        }
        waitText("Nội dung app")
        rule.onNodeWithText("Màn chào").assertDoesNotExist()
    }

    @Test fun existingPlayerWithGamesSkipsOnboarding() {
        File(GameStorage.games(rule.activity), ownGame).apply { mkdirs() }.resolve("game.gba").writeBytes(ByteArray(64))
        rule.setContent {
            MonikaTheme {
                OnboardingGate(skip = false, onboarding = { Text("Màn chào") }) { Text("Nội dung app") }
            }
        }
        waitText("Nội dung app")
        rule.onNodeWithText("Màn chào").assertDoesNotExist()
        assertTrue(AppGraph.prefs.onboardingDone)
        File(GameStorage.games(rule.activity), ownGame).deleteRecursively()
    }

    // ---------- Tìm game: xin quyền đúng lúc ----------

    @Test fun findGamesOpensAllFilesAccessDirectlyAndNothingIsAskedBefore() {
        rule.setContent { MonikaTheme { OnboardingRoute(onDone = {}) } }
        waitText("Tìm game trong máy")
        val shadow = shadowOf(rule.activity)
        assertNull("không xin quyền trước khi người chơi bấm", shadow.lastRequestedPermission)
        assertNull(shadow.nextStartedActivity)
        // Câu giải thích hiện trước khi bấm, không thêm hộp thoại chen giữa.
        rule.onNodeWithText(githubFindNote(34)).assertExists()
        rule.onNodeWithText("Tìm game trong máy").performClick()
        settle()
        val started = shadow.nextStartedActivity
        assertEquals(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, started?.action)
        assertEquals("package:${rule.activity.packageName}", started?.data.toString())
        rule.shot("v212-man-chao-sau-bam-tim")
    }

    @Test
    @Config(sdk = [29])
    fun oldAndroidAsksStorageOnlyOnTapThenScanShowsPlay() {
        val root = Environment.getExternalStorageDirectory()
        root.mkdirs()
        root.listFiles().orEmpty().forEach { it.deleteRecursively() }
        rule.activity.getSharedPreferences("device_scan", 0).edit().clear().commit()
        File(rule.activity.filesDir, "device-games.json").delete()
        File(root, "Download/v212-tro-choi.gba").apply { parentFile!!.mkdirs(); writeBytes(ByteArray(20_000) { 1 }) }

        rule.setContent { MonikaTheme { OnboardingRoute(onDone = {}) } }
        waitText("Tìm game trong máy")
        assertNull(shadowOf(rule.activity).lastRequestedPermission)
        rule.onNodeWithText("Tìm game trong máy").performClick()
        settle()
        val asked = shadowOf(rule.activity).lastRequestedPermission
        assertTrue("bấm tìm mới hỏi quyền bộ nhớ", asked?.requestedPermissions.orEmpty().contains(Manifest.permission.READ_EXTERNAL_STORAGE))
        assertTrue(asked?.requestedPermissions.orEmpty().contains(Manifest.permission.WRITE_EXTERNAL_STORAGE))

        // Người chơi chọn Cho phép → bấm lại: quét luôn, mỗi game một nút Chơi.
        shadowOf(rule.activity.application).grantPermissions(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        rule.onNodeWithText("Tìm game trong máy").performClick()
        waitText("Chơi")
        rule.onNodeWithText("Có 1 game sẵn sàng").assertExists()
        rule.onAllNodesWithText("Chơi")[0].assertIsDisplayed()
        rule.shot("v212-man-chao-quet-xong")
        root.listFiles().orEmpty().forEach { it.deleteRecursively() }
    }

    @Test
    @Config(sdk = [29])
    fun oldAndroidExplainsAndAsksWriteBeforeFirstPickedGame() {
        shadowOf(rule.activity.application).denyPermissions(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        rule.setContent { MonikaTheme { OnboardingRoute(onDone = {}) } }
        waitText("Chọn tệp game")
        assertNull("mở màn chào chưa hỏi gì", shadowOf(rule.activity).lastRequestedPermission)
        rule.onNodeWithText("Chọn tệp game").performClick()
        waitText("Cho phép lưu game")
        rule.onNodeWithText(vn.aow.monika.ui.screens.STORAGE_WRITE_NOTE).assertExists()
        rule.onNodeWithText("Tiếp tục").performClick()
        settle()
        val asked = shadowOf(rule.activity).lastRequestedPermission
        assertTrue("thêm game lần đầu mới hỏi quyền ghi", asked?.requestedPermissions.orEmpty().contains(Manifest.permission.WRITE_EXTERNAL_STORAGE))
    }

    @Test fun foundListPlayButtonPlaysThatGameAndLibraryFinishes() {
        val played = mutableListOf<String>()
        var finished = 0
        rule.setContent {
            MonikaTheme {
                OnboardingScreen(OnboardingPhase.Found(fakeGames), actions(), onPlay = { played += it.name }, onFinish = { finished++ }, gamepad = false)
            }
        }
        waitText("Có 2 game sẵn sàng")
        assertEquals(2, rule.onAllNodesWithText("Chơi").fetchSemanticsNodes().size)
        rule.onAllNodesWithText("Chơi")[1].performClick()
        settle()
        assertEquals(listOf("Fire Emblem"), played)
        rule.onNodeWithText("Vào Thư viện").performClick()
        settle()
        assertEquals(1, finished)
    }

    @Test fun importResultTurnsIntoPlayListOrPlainMessage() {
        assertTrue(onboardingImportPhase(fakeGames, waiting = false, failed = 0) is OnboardingPhase.Found)
        val parts = onboardingImportPhase(emptyList(), waiting = true, failed = 0) as OnboardingPhase.Problem
        assertTrue(parts.message.contains("nhiều phần"))
        val broken = onboardingImportPhase(emptyList(), waiting = false, failed = 1) as OnboardingPhase.Problem
        assertFalse("không lộ lỗi kỹ thuật", broken.message.contains("Exception"))
    }

    // ---------- Ba cỡ màn ----------

    private fun layoutFits(shot: String) {
        rule.setContent {
            MonikaTheme { OnboardingScreen(OnboardingPhase.Start, actions(), onPlay = {}, onFinish = {}, gamepad = false) }
        }
        waitText("Tìm game trong máy")
        settle()
        val root = rule.onRoot().fetchSemanticsNode().boundsInRoot
        rule.onNodeWithText("Tìm game trong máy").assertIsDisplayed()
        rule.onNodeWithText("Để sau").assertExists()
        val wide = rule.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes()
            .filter { it.boundsInRoot.right > root.right + 1f || it.boundsInRoot.left < root.left - 1f }
            .map { it.config.getOrNull(SemanticsProperties.Text)?.joinToString { t -> t.text } }
        assertTrue("chữ tràn ngang màn: $wide", wide.isEmpty())
        rule.shot(shot)
        // Đã có game: danh sách vẫn nằm gọn trong bề ngang.
    }

    @Test fun portraitFits() = layoutFits("v212-man-chao-doc")

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun wideLandscapeFits() = layoutFits("v212-man-chao-ngang-rong")

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeFits() = layoutFits("v212-man-chao-ngang-thap")

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeFoundListFits() {
        rule.setContent {
            MonikaTheme { OnboardingScreen(OnboardingPhase.Found(fakeGames), actions(), onPlay = {}, onFinish = {}, gamepad = false) }
        }
        waitText("Có 2 game sẵn sàng")
        settle()
        rule.onAllNodesWithText("Chơi")[0].assertIsDisplayed()
        rule.shot("v212-man-chao-ngang-thap-co-game")
    }

    // ---------- Tay cầm ----------

    private fun openWithPad(phase: OnboardingPhase, onPrimary: () -> Unit = {}) {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        rule.setContent {
            MonikaTheme {
                val input = LocalInputModeManager.current
                SideEffect { input.requestInputMode(InputMode.Keyboard) }
                OnboardingScreen(phase, actions(onPrimary = onPrimary), onPlay = {}, onFinish = {}, gamepad = true)
            }
        }
        settle()
    }

    private fun press(key: Key) {
        rule.onRoot().performKeyInput { pressKey(key) }
        rule.mainClock.advanceTimeBy(100)
    }

    private fun focusedLabel(): String = rule.onAllNodes(isFocused()).fetchSemanticsNodes().joinToString { node ->
        node.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text }
            ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString() ?: "?"
    }

    private fun walk(): Set<String> {
        val random = java.util.Random(212)
        val directions = listOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
        val seen = linkedSetOf(focusedLabel())
        repeat(200) { press(directions[random.nextInt(directions.size)]); seen += focusedLabel() }
        return seen
    }

    @Test fun padStartsOnMainButtonAndCenterKeyPressesIt() {
        var pressed = 0
        openWithPad(OnboardingPhase.Start) { pressed++ }
        assertTrue("khung chọn phải bắt đầu ở nút chính: ${focusedLabel()}", "Tìm game trong máy" in focusedLabel())
        // Nút A của tay cầm được Android đổi thành phím giữa D-pad khi app không tự xử lý.
        press(Key.DirectionCenter)
        settle()
        assertEquals(1, pressed)
        rule.shot("v212-man-chao-tay-cam")
    }

    @Test fun padReachesEveryButtonOnStart() {
        openWithPad(OnboardingPhase.Start)
        val seen = walk()
        val missing = listOf("Tìm game trong máy", "Chọn tệp game", "Để sau").filter { want -> seen.none { want in it } }
        assertTrue("D-pad không tới được $missing; đã tới: $seen", missing.isEmpty())
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun padReachesEveryButtonOnFoundListShortLandscape() {
        openWithPad(OnboardingPhase.Found(fakeGames))
        assertTrue("khung chọn bắt đầu ở Chơi của game đầu: ${focusedLabel()}", "Chơi" in focusedLabel())
        val seen = walk()
        val missing = listOf("Chơi", "Vào Thư viện", "Chọn tệp game").filter { want -> seen.none { want in it } }
        assertTrue("D-pad không tới được $missing; đã tới: $seen", missing.isEmpty())
    }

    // ---------- Quyền thông báo ----------

    @Test fun notificationAskRunsOnlyWhenPlayerTurnsItOn() {
        rule.setContent {
            MonikaTheme {
                val ask = rememberNotificationAsk()
                SoftPillButton("Bật bài viết", ask)
            }
        }
        waitText("Bật bài viết")
        assertNull(shadowOf(rule.activity).lastRequestedPermission)
        rule.onNodeWithText("Bật bài viết").performClick()
        settle()
        val asked = shadowOf(rule.activity).lastRequestedPermission
        assertTrue(asked?.requestedPermissions.orEmpty().contains(Manifest.permission.POST_NOTIFICATIONS))
    }
}

/** V212: mở app thật (MainActivity) không còn bật hộp xin quyền nào; trước đây xin thông báo + bộ nhớ ngay lúc mở. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
class LaunchAsksNoPermissionTest {
    @get:Rule val rule = androidx.compose.ui.test.junit4.createAndroidComposeRule<MainActivity>()

    @Before fun manualClock() { rule.mainClock.autoAdvance = false }

    @Test fun openingTheAppRequestsNoPermission() {
        rule.mainClock.advanceTimeBy(1_500)
        assertNull("mở app không được xin quyền", shadowOf(rule.activity).lastRequestedPermission)
    }
}
