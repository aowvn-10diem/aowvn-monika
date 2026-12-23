package vn.aow.monika.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import vn.aow.monika.AppGraph
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameMeta
import vn.aow.monika.library.GameStorage
import vn.aow.monika.ui.ghep.FoundRom
import vn.aow.monika.ui.ghep.GhepScreen
import vn.aow.monika.ui.ghep.GhepState
import vn.aow.monika.ui.ghep.PatchInfo
import vn.aow.monika.ui.screens.FILTER_ALL
import vn.aow.monika.ui.screens.GameDetailScreen
import vn.aow.monika.ui.screens.LibraryHome
import vn.aow.monika.ui.screens.LibraryPlayActions
import vn.aow.monika.ui.screens.LibraryPlayPage
import vn.aow.monika.ui.screens.LibraryPlayState
import vn.aow.monika.ui.screens.LibrarySection
import vn.aow.monika.ui.screens.LibraryTopBar
import vn.aow.monika.ui.screens.SettingsScreen
import vn.aow.monika.ui.screens.playHomeShelves
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.WindowKindProvider
import vn.aow.monika.ui.theme.Screen as Page
import java.io.File
import java.io.RandomAccessFile

/**
 * Ảnh chụp màn hình đăng Google Play: bản Play, điện thoại dọc 1080 điểm ảnh ngang (Play đòi cạnh dài không quá
 * 2 lần cạnh ngắn). Tên game tự đặt, bìa vẽ tại chỗ bằng mã, hệ máy không thuộc hãng máy chơi game nào: không dùng
 * tên, ảnh hay nhân vật của game có thật. Ảnh ra app/build/screenshots/cua-hang-*.png; bản đăng nằm ở docs/play/anh/.
 */
@OptIn(ExperimentalCoroutinesApi::class, ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, sdk = [34], qualifiers = "w411dp-h731dp-xxhdpi")
class PlayStoreShotsTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>(StandardTestDispatcher())

    private enum class Screen { LIBRARY, DETAIL, GHEP, SETTINGS }

    private val systems get() = AppGraph.config.current.systems

    /** Game có thư mục thật (tệp thưa, không tốn đĩa) để app đo được dung lượng; đường dẫn hiện như trên máy. */
    private fun game(index: Int, name: String, system: String, file: String, megabytes: Double): Game {
        val dir = File(ApplicationProvider.getApplicationContext<Application>().cacheDir, "anh-play/$name").apply { mkdirs() }
        RandomAccessFile(File(dir, file), "rw").use { it.setLength((megabytes * 1024 * 1024).toLong()) }
        return Game(
            dir, name, systems.first { it.id == system }, File("/data/user/0/com.aow.monika.play/files/${GameStorage.FOLDER}/Game/$name/$file"),
            meta = GameMeta(title = name, cover = "$ART$index"),
        )
    }

    private val sample by lazy {
        listOf(
            game(1, "Khu vườn đêm", "java", "khu-vuon-dem.jar", 1.2),
            game(0, "Hành trình nhỏ", "flash", "hanh-trinh-nho.swf", 18.4),
            game(2, "Đua thuyền lá", "flash", "dua-thuyen-la.swf", 9.7),
            game(3, "Rừng điểm ảnh", "java", "rung-diem-anh.jar", 0.8),
            game(4, "Thư gửi mùa thu", "tyrano", "index.html", 146.0),
            game(5, "Lâu đài cát", "flash", "lau-dai-cat.swf", 12.3),
            game(6, "Tàu ngầm giấy", "java", "tau-ngam-giay.jar", 0.9),
            game(7, "Tiệm trà cuối phố", "tyrano", "index.html", 212.0),
        )
    }

    private var screen by mutableStateOf(Screen.LIBRARY)

    @Before fun setup() {
        rule.mainClock.autoAdvance = false
        val context = ApplicationProvider.getApplicationContext<Application>()
        AppGraph.init(context)
        AppGraph.prefs.onboardingDone = true
        val art = object : Interceptor {
            override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                val index = chain.request.data.toString().removePrefix(ART).toInt()
                return SuccessResult(BitmapDrawable(context.resources, drawCover(index)), chain.request, DataSource.MEMORY)
            }
        }
        Coil.setImageLoader(ImageLoader.Builder(context).components { add(art) }.build())
    }

    @After fun resetImages() = Coil.reset()

    @Test fun storeScreenshots() {
        show()
        shot("cua-hang-1-thu-vien")
        go(Screen.DETAIL)
        shot("cua-hang-2-trang-game")
        go(Screen.GHEP)
        shot("cua-hang-3-ghep-viet-hoa", dialog = true)
        go(Screen.SETTINGS)
        rule.onNodeWithText("Tay cầm ảo").performClick()
        settle()
        shot("cua-hang-4-tay-cam-ao")
    }

    @Config(qualifiers = "+night")
    @Test fun storeScreenshotsDark() {
        show()
        shot("cua-hang-5-thu-vien-toi")
    }

    private fun show() {
        // Game đầu danh sách vừa chơi: khung "Tiếp tục chơi" có bìa và thời gian chơi.
        AppGraph.prefs.addPlayTime(sample[0].key, 95 * 60_000L)
        rule.setContent {
            MonikaTheme {
                WindowKindProvider(gamepad = false) {
                    when (screen) {
                        Screen.LIBRARY -> Page { Column {
                            LibraryTopBar(
                                subtitle = "${sample.size} game trong máy", section = LibrarySection.PLAY,
                                onSection = {}, onMenu = {}, onAdd = {},
                            )
                            LibraryPlayPage(
                                LibraryPlayState(
                                    loaded = true, games = sample, shown = sample, lastPlayed = sample.first(), query = "",
                                    filter = FILTER_ALL, systemFilter = null, lockedCount = 0, hasTasks = false,
                                    home = LibraryHome(
                                        shelves = playHomeShelves(sample) { if (it == sample[0].key) 1L else 0L },
                                        invite = null,
                                        empty = {},
                                    ),
                                ),
                                LibraryPlayActions({}, {}, {}, {}, {}, {}, {}, {}, {}),
                                lockedHint = "", lockedAction = "", emptyMessage = "",
                            )
                        } }
                        Screen.DETAIL -> GameDetailScreen(sample.first(), onPlay = {}, onBack = {})
                        Screen.GHEP -> GhepScreen(
                            GhepState.Ready(
                                PatchInfo("mau", "Rừng điểm ảnh", "java", version = "1.2", signed = true),
                                FoundRom("content://mau", "rung-diem-anh.jar", 838_861),
                            ),
                            onPickFolder = {}, onRescan = {}, onChoose = {}, onApply = {}, onClose = {},
                        )
                        Screen.SETTINGS -> SettingsScreen(onBack = {})
                    }
                }
            }
        }
        settle()
    }

    private fun go(to: Screen) {
        screen = to
        settle()
    }

    private fun settle() {
        repeat(4) {
            Thread.sleep(150) // dung lượng game đo trên luồng IO thật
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

    /** Chụp cửa sổ màn hình (hoặc hộp toàn trang) vào app/build/screenshots/<tên>.png; đòi đúng cỡ Play nhận (cạnh dài ≤ 2 lần cạnh ngắn, ≥ 1080). */
    private fun shot(name: String, dialog: Boolean = false) {
        val view = (if (dialog) ShadowDialog.getLatestDialog().window!! else rule.activity.window).decorView
        val bmp = Bitmap.createBitmap(view.width.coerceAtLeast(1), view.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { view.draw(Canvas(bmp)) }
        val short = minOf(bmp.width, bmp.height)
        val long = maxOf(bmp.width, bmp.height)
        assertTrue("$name: ${bmp.width}×${bmp.height} không hợp cỡ ảnh Play", short >= 1000 && long <= 2 * short)
        val dir = File("build/screenshots").apply { mkdirs() }
        // Đúng 9:16 như Play khuyên, PNG không trong suốt.
        val out = Bitmap.createScaledBitmap(bmp, 1080, 1920, true).apply { setHasAlpha(false) }
        File(dir, "$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
    }

    /** Bìa mẫu 800×1000: nền trời hai màu và một cảnh hình khối riêng cho từng game. */
    private fun drawCover(index: Int): Bitmap {
        val w = 800f
        val h = 1000f
        val bmp = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun ink(hex: String) = p.apply { color = Color.parseColor(hex) }
        fun sky(top: String, bottom: String) {
            p.shader = LinearGradient(0f, 0f, 0f, h, Color.parseColor(top), Color.parseColor(bottom), Shader.TileMode.CLAMP)
            canvas.drawRect(0f, 0f, w, h, p)
            p.shader = null
        }
        fun disc(x: Float, y: Float, r: Float, hex: String) = canvas.drawCircle(x, y, r, ink(hex))
        fun box(l: Float, t: Float, r: Float, b: Float, hex: String, round: Float = 0f) = canvas.drawRoundRect(l, t, r, b, round, round, ink(hex))
        fun poly(hex: String, vararg xy: Float) = canvas.drawPath(
            Path().apply {
                moveTo(xy[0], xy[1])
                for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
                close()
            },
            ink(hex),
        )
        fun hill(y: Float, lift: Float, hex: String) = canvas.drawPath(
            Path().apply { moveTo(0f, y); cubicTo(w * 0.3f, y - lift, w * 0.65f, y + lift, w, y - lift * 0.4f); lineTo(w, h); lineTo(0f, h); close() },
            ink(hex),
        )
        when (index) {
            0 -> { // núi và mặt trời
                sky("#FF8A5C", "#FFD9A0"); disc(560f, 380f, 110f, "#FFF3D6")
                poly("#C65B7C", -80f, 760f, 220f, 380f, 520f, 760f); poly("#A8436B", 300f, 760f, 600f, 440f, 900f, 760f)
                hill(700f, 90f, "#6B2D5C"); hill(830f, 60f, "#43204A")
            }
            1 -> { // vườn dưới trăng
                sky("#1B1F4B", "#4A4E9E"); disc(560f, 420f, 85f, "#FFF6D0"); disc(524f, 398f, 76f, "#2E326C")
                for (i in 0..11) disc(50f + i * 263f % 430f, 70f + i * 149f % 300f, 4f + i % 3 * 2f, "#FFFFFF")
                hill(720f, 60f, "#1F6B5C")
                for (i in 0..4) {
                    val x = 100f + i * 150f; val y = 600f + (i % 2) * 70f
                    box(x - 6f, y, x + 6f, 860f, "#2E9C7B")
                    for (d in 0..4) { val a = d * 1.2566f; disc(x + 34f * kotlin.math.cos(a), y + 34f * kotlin.math.sin(a), 27f, if (i % 2 == 0) "#FF9EC7" else "#B9A3FF") }
                    disc(x, y, 20f, "#FFE27A")
                }
                hill(860f, 40f, "#134B45")
            }
            2 -> { // thuyền lá trên sóng
                sky("#8FE3E8", "#D9F7EE"); disc(180f, 220f, 70f, "#FFE68A"); hill(600f, 50f, "#3FB8C9")
                poly("#4F9A3C", 200f, 610f, 600f, 610f, 500f, 730f, 290f, 730f); box(394f, 330f, 406f, 620f, "#7A4B2A")
                poly("#8BCB4F", 410f, 340f, 590f, 570f, 410f, 580f); poly("#B4E06E", 390f, 380f, 390f, 580f, 250f, 570f)
                hill(710f, 45f, "#2394B0"); hill(840f, 55f, "#176B8C")
            }
            3 -> { // rừng ô vuông
                sky("#BDE8A6", "#F3F9C9"); box(560f, 160f, 680f, 280f, "#FFD35C")
                for (i in 0..3) {
                    val x = 40f + i * 200f; val y = 380f + (i % 2) * 90f
                    box(x + 50f, y + 200f, x + 90f, 860f, "#7B5233")
                    box(x, y + 100f, x + 140f, y + 240f, "#2F8F4E"); box(x + 20f, y, x + 120f, y + 140f, "#46AE5F"); box(x + 40f, y + 40f, x + 80f, y + 80f, "#7BD17E")
                }
                for (i in 0..19) box(i * 40f, 820f + (i % 3) * 20f, i * 40f + 40f, h, if (i % 2 == 0) "#3C7A3A" else "#4B8E44")
            }
            4 -> { // phong thư và lá rơi
                sky("#F6B352", "#F9E0B0")
                for (i in 0..8) { val x = 60f + i * 211f % 700f; val y = 90f + i * 131f % 820f; poly(if (i % 2 == 0) "#D9572B" else "#B63A2B", x, y - 45f, x + 32f, y, x, y + 45f, x - 32f, y) }
                box(170f, 380f, 630f, 690f, "#FFFDF4", 24f); poly("#F0DDBB", 170f, 400f, 400f, 570f, 630f, 400f, 610f, 380f, 190f, 380f); disc(400f, 560f, 42f, "#C8432F")
            }
            5 -> { // lâu đài cát
                sky("#5CC6F2", "#D6F3FF"); disc(640f, 190f, 80f, "#FFF2A8"); box(0f, 640f, w, 760f, "#2F9BD1")
                box(200f, 480f, 600f, 800f, "#E9B96A")
                for (x in listOf(160f, 340f, 540f)) {
                    val t = if (x == 340f) 340f else 420f
                    box(x, t, x + 110f, 800f, "#F3CB82"); poly("#E2734F", x - 15f, t, x + 55f, t - 110f, x + 125f, t)
                }
                canvas.drawArc(345f, 660f, 455f, 900f, 180f, 180f, true, ink("#A8743A")); hill(800f, 25f, "#F7DDA0")
            }
            6 -> { // tàu ngầm giấy
                sky("#1DA7B8", "#0B3C5D")
                for (i in 0..8) disc(560f + i * 47f % 180f, 480f - i * 48f, 10f + i % 3 * 7f, "#8FE4EA")
                poly("#FFD166", 140f, 560f, 260f, 450f, 560f, 450f, 670f, 560f, 560f, 670f, 260f, 670f); poly("#F4A93B", 140f, 560f, 670f, 560f, 560f, 670f, 260f, 670f)
                poly("#FFD166", 340f, 450f, 370f, 360f, 480f, 360f, 480f, 450f); poly("#EF7B45", 140f, 560f, 60f, 480f, 60f, 640f)
                for (i in 0..2) { disc(330f + i * 100f, 555f, 34f, "#FFFFFF"); disc(330f + i * 100f, 555f, 24f, "#2A7F9E") }
                hill(880f, 50f, "#062A45")
            }
            else -> { // tiệm trà buổi tối
                sky("#4B2C6F", "#E77E8D"); box(120f, 420f, 680f, 880f, "#5A2E45"); poly("#2E1A3A", 60f, 430f, 180f, 280f, 620f, 280f, 740f, 430f)
                box(170f, 520f, 380f, 720f, "#FFD98A", 12f); box(450f, 520f, 630f, 880f, "#8C4A3F", 12f); box(268f, 520f, 282f, 720f, "#5A2E45")
                for (x in listOf(210f, 400f, 590f)) { box(x - 3f, 430f, x + 3f, 470f, "#2E1A3A"); disc(x, 485f, 30f, "#FF9F5A") }
                box(0f, 870f, w, h, "#2A1733")
            }
        }
        return bmp
    }

    private companion object {
        /** Địa chỉ giả cho bìa mẫu: test chặn lại và vẽ tại chỗ, không gọi mạng. */
        const val ART = "bia-mau://"
    }
}
