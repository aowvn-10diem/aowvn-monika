package vn.aow.monika.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
import vn.aow.monika.library.ArchiveExtractor
import vn.aow.monika.library.Game
import vn.aow.monika.ui.screens.FEW_GAMES
import vn.aow.monika.ui.screens.FILTER_ALL
import vn.aow.monika.ui.screens.GameDetailScreen
import vn.aow.monika.ui.screens.LibraryHome
import vn.aow.monika.ui.screens.LibraryPlayActions
import vn.aow.monika.ui.screens.LibraryPlayPage
import vn.aow.monika.ui.screens.LibraryPlayState
import vn.aow.monika.ui.screens.PlayInviteTile
import vn.aow.monika.ui.screens.PlayLibraryEmpty
import vn.aow.monika.ui.screens.SettingsScreen
import vn.aow.monika.ui.screens.playHomeShelves
import vn.aow.monika.ui.screens.playSystemCards
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.WindowKindProvider
import java.io.File

/**
 * Ảnh chụp màn hình cho hồ sơ Google Play (PM 23/12, việc 4): bản Play, điện thoại dọc 1080×1920 (tỉ lệ 16:9, Play
 * đòi cạnh dài không quá 2 lần cạnh ngắn). Tên game là tên tự đặt, không có ảnh bìa: không dùng tên, ảnh hay nhân
 * vật của game nào. Ảnh ra app/build/screenshots/cua-hang-*.png, CI đưa vào artifact `anh-chup-giao-dien`.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h731dp-xxhdpi")
class PlayStoreShotsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())

    private enum class Screen { LIBRARY, DETAIL, SETTINGS }

    private val systems get() = AppGraph.config.current.systems
    private fun game(name: String, system: String) =
        Game(File("/v-home/$name"), name, systems.first { it.id == system }, File("/v-home/$name/game"))

    private val sample by lazy {
        listOf(
            game("Hành trình nhỏ", "gba"), game("Khu vườn đêm", "nds"), game("Đua xe lá", "psp"),
            game("Rừng điểm ảnh", "gbc"), game("Thỏ nhảy", "nes"), game("Lâu đài cát", "gba"),
            game("Tàu ngầm giấy", "ps1"), game("Mèo đưa thư", "nds"),
        )
    }

    private var games by mutableStateOf<List<Game>>(emptyList())
    private var screen by mutableStateOf(Screen.LIBRARY)

    @Before fun setup() {
        rule.mainClock.autoAdvance = false
        AppGraph.init(ApplicationProvider.getApplicationContext())
        AppGraph.prefs.onboardingDone = true
    }

    @Test fun storeScreenshots() {
        rule.setContent {
            MonikaTheme {
                WindowKindProvider(gamepad = false) {
                    when (screen) {
                        Screen.LIBRARY -> {
                            val list = games
                            LibraryPlayPage(
                                LibraryPlayState(
                                    loaded = true, games = list, shown = list, lastPlayed = list.firstOrNull(), query = "",
                                    filter = FILTER_ALL, systemFilter = null, lockedCount = 0, hasTasks = false,
                                    home = LibraryHome(
                                        shelves = playHomeShelves(list) { 0L },
                                        invite = if (list.size in 1..FEW_GAMES) ({ PlayInviteTile {} }) else null,
                                        empty = { PlayLibraryEmpty(playSystemCards(systems), ArchiveExtractor.EXTENSIONS, {}, {}) },
                                    ),
                                ),
                                LibraryPlayActions({}, {}, {}, {}, {}, {}, {}, {}, {}),
                                lockedHint = "", lockedAction = "", emptyMessage = "",
                            )
                        }
                        Screen.DETAIL -> GameDetailScreen(sample.first(), onPlay = {}, onBack = {})
                        Screen.SETTINGS -> SettingsScreen(onBack = {})
                    }
                }
            }
        }
        settle()
        shot("cua-hang-1-thu-vien-trong")
        games = sample
        settle()
        shot("cua-hang-2-thu-vien")
        screen = Screen.DETAIL
        settle()
        shot("cua-hang-3-trang-game")
        screen = Screen.SETTINGS
        settle()
        shot("cua-hang-4-cai-dat")
    }

    private fun settle() {
        repeat(4) {
            rule.mainClock.advanceTimeBy(500)
            rule.runOnUiThread { shadowOf(Looper.getMainLooper()).idle(); Snapshot.sendApplyNotifications() }
        }
        val decor = rule.activity.window.decorView
        rule.runOnUiThread {
            decor.measure(
                View.MeasureSpec.makeMeasureSpec(decor.width.coerceAtLeast(1), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(decor.height.coerceAtLeast(1), View.MeasureSpec.EXACTLY),
            )
            decor.layout(0, 0, decor.width.coerceAtLeast(1), decor.height.coerceAtLeast(1))
        }
    }

    /** Chụp decorView vào app/build/screenshots/<tên>.png; đòi đúng cỡ Play nhận (cạnh dài ≤ 2 lần cạnh ngắn, ≥ 1080). */
    private fun shot(name: String) {
        val view = rule.activity.window.decorView
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bmp)) }
        val short = minOf(bmp.width, bmp.height)
        val long = maxOf(bmp.width, bmp.height)
        assertTrue("$name: ${bmp.width}×${bmp.height} không hợp cỡ ảnh Play", short >= 1000 && long <= 2 * short)
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }
}
