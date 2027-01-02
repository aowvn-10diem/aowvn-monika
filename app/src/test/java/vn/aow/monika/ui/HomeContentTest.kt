package vn.aow.monika.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import coil.Coil
import coil.ImageLoader
import coil.decode.DataSource
import coil.intercept.Interceptor
import coil.request.ImageResult
import coil.request.SuccessResult
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.AppGraph
import vn.aow.monika.Prefs
import vn.aow.monika.R
import vn.aow.monika.config.DEFAULT_HOME_SECTIONS
import vn.aow.monika.config.SystemDef
import vn.aow.monika.feed.Post
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameMeta
import vn.aow.monika.ui.screens.CheckinLine
import vn.aow.monika.ui.screens.HomeActions
import vn.aow.monika.ui.screens.HomeContent
import vn.aow.monika.ui.screens.HomeList
import vn.aow.monika.ui.screens.HomeSlots
import vn.aow.monika.ui.screens.HomeUi
import vn.aow.monika.ui.screens.NewPostNotifyCard
import vn.aow.monika.ui.screens.SupportStrip
import vn.aow.monika.ui.screens.SystemChips
import vn.aow.monika.ui.theme.AdaptiveNavShell
import vn.aow.monika.ui.theme.DockItem
import vn.aow.monika.ui.theme.MonikaTheme
import vn.aow.monika.ui.theme.MonikaWordmark
import vn.aow.monika.ui.theme.NavRailInset
import vn.aow.monika.ui.theme.Screen
import vn.aow.monika.ui.theme.dockContentClearance

/** Trang chủ nhiều kệ: tải theo cuộn, kệ hỏng thì ẩn, và ảnh dựng ở ba kiểu màn. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34], qualifiers = "w393dp-h851dp-xhdpi")
class HomeContentTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    @Before fun manualClock() { rule.mainClock.autoAdvance = false }

    /** Ảnh "art://<số>" được vẽ tại chỗ: mỗi thẻ một tranh riêng, không gọi mạng, không dùng bìa game thật. */
    @Before fun drawnImages() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val art = object : Interceptor {
            override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
                val seed = chain.request.data.toString().removePrefix("art://").toInt()
                return SuccessResult(BitmapDrawable(context.resources, drawArt(seed)), chain.request, DataSource.MEMORY)
            }
        }
        Coil.setImageLoader(ImageLoader.Builder(context).components { add(art) }.build())
    }

    @After fun resetImages() = Coil.reset()

    private val titles = listOf(
        "Thanh Kiếm Ánh Trăng", "Học Viện Ma Thuật", "Vương Quốc Mây", "Tiểu Long Nữ Hiệp",
        "Đêm Cuối Phố Cổ", "Chiến Binh Pixel", "Đảo Kho Báu", "Lữ Khách Thời Gian",
        "Rừng Đom Đóm", "Thành Phố Sương", "Hải Trình Phương Nam", "Tiệm Bánh Của Gió",
        "Sa Mạc Lặng", "Trạm Sao Số Bảy",
    )

    private var art = 0

    private fun posts(label: String, prefix: String, count: Int = 10): List<Post> {
        val offset = art
        return List(count) { i ->
            val n = art++
            Post(
                "$prefix$i", titles[(offset * 3 / 10 + i) % titles.size], "2026-12-%02dT08:00:00+07:00".format(20 - i),
                "https://example.invalid/$n", listOf(label), "art://$n", "",
            )
        }
    }

    private val items = listOf(
        DockItem("Trang chủ", R.drawable.ic_fluent_home_24_regular, R.drawable.ic_fluent_home_24_filled),
        DockItem("Game", R.drawable.ic_fluent_games_24_regular, R.drawable.ic_fluent_games_24_filled),
        DockItem("Tìm kiếm", R.drawable.ic_fluent_search_24_regular, R.drawable.ic_fluent_search_24_filled),
        DockItem("Thư viện", R.drawable.ic_fluent_library_24_regular, R.drawable.ic_fluent_library_24_filled),
        DockItem("Menu", R.drawable.ic_fluent_grid_24_regular, R.drawable.ic_fluent_grid_24_filled),
    )

    private val gba = SystemDef("gba", "Game Boy Advance", "libretro")
    private fun game(name: String) = Game(File("/synthetic/$name"), name, gba, null, meta = GameMeta(cover = "art://${art++}"))

    private val state = LazyListState()

    /** Nhãn kệ mà màn đã yêu cầu tải. */
    private val asked = mutableListOf<String>()

    private fun show(broken: Map<String, HomeList> = emptyMap(), feedOn: Boolean = true) {
        val shelves = DEFAULT_HOME_SECTIONS.filter { it.type == "shelf" }.associate { it.label to HomeList(posts(it.label, it.label)) }
        val ui = HomeUi(
            sections = DEFAULT_HOME_SECTIONS, feedOn = feedOn, heroCount = 5, shelfSize = 10, maxShelves = 6,
            home = HomeList(posts("Game NDS Việt Hóa", "h", 15)),
            shelf = { label -> broken[label] ?: shelves.getValue(label) },
            continueGame = game("Huyền Thoại Rừng Xanh"),
            unplayed = listOf(game("Cờ Lau Tập Trận"), game("Chuyện Làng Gốm"), game("Phi Đội Cánh Cam"), game("Mèo Con Đi Lạc")),
            daily = posts("Game PS & PSP Việt Hóa", "d")[4],
            channels = AppGraph.config.current.community.shown().filter { it.id != "forum" },
        )
        val prefs = Prefs(rule.activity) // Không gọi rule.activity trong lúc dựng màn.
        val actions = HomeActions({}, {}, {}, {}, {}, {}, {}, {}) { asked += it }
        val slots = HomeSlots(
            header = {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, top = 10.dp, bottom = 12.dp)) {
                    MonikaWordmark(Modifier.height(44.dp))
                }
            },
            support = { SupportStrip() },
            checkin = { CheckinLine(3, 5) {} },
            chips = { SystemChips {} },
            notify = { NewPostNotifyCard(prefs) },
        )
        rule.setContent {
            MonikaTheme {
                AdaptiveNavShell(items, 0, {}, showNav = true) {
                    NavRailInset { Screen { HomeContent(ui, actions, slots, dockContentClearance(), state = state) } }
                }
            }
        }
        rule.mainClock.advanceTimeBy(2_000)
    }

    private fun shotAt(name: String, index: Int) {
        rule.runOnUiThread { state.requestScrollToItem(index) }
        rule.mainClock.advanceTimeBy(1_000)
        rule.awaitComposeLayout { state.firstVisibleItemIndex > 0 || index == 0 }
        rule.shot(name)
    }

    @Test fun portraitShots() {
        show()
        rule.awaitComposeLayout { true }
        rule.shot("trang-chu-doc-1")
        shotAt("trang-chu-doc-2", 5)
        shotAt("trang-chu-doc-3", 8)
        shotAt("trang-chu-doc-4", 11)
        shotAt("trang-chu-doc-5", 14)
    }

    @Test
    @Config(qualifiers = "w800dp-h360dp-land-xhdpi")
    fun shortLandscapeShots() {
        show()
        rule.awaitComposeLayout { true }
        rule.shot("trang-chu-ngang-1")
        shotAt("trang-chu-ngang-2", 7)
        shotAt("trang-chu-ngang-3", 10)
        shotAt("trang-chu-ngang-4", 13)
    }

    @Test
    @Config(qualifiers = "w960dp-h540dp-land-xhdpi")
    fun wideShots() {
        show()
        rule.awaitComposeLayout { true }
        rule.shot("trang-chu-rong-1")
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-xhdpi")
    fun wideHeroComesBackToTheFirstPost() {
        show()
        rule.awaitComposeLayout { true }
        var left = false
        var back = false
        repeat(60) {
            rule.mainClock.advanceTimeBy(1_000)
            rule.waitForIdle()
            val first = runCatching { rule.onNodeWithText("Mới nhất").assertIsDisplayed() }.isSuccess
            if (!first) left = true else if (left) back = true
        }
        assertTrue("thẻ lớn không tự chuyển", left)
        assertTrue("thẻ lớn không quay về bài đầu", back)
    }

    private fun scrollThrough() = (0..20).forEach { index ->
        rule.runOnUiThread { state.requestScrollToItem(index) }
        rule.mainClock.advanceTimeBy(500)
        rule.awaitComposeLayout { true }
    }

    private val shelfLabels = DEFAULT_HOME_SECTIONS.filter { it.type == "shelf" }.map { it.label }

    @Test fun shelvesLoadOnlyWhenScrolledNearAndStopAtTheLimit() {
        show()
        rule.awaitComposeLayout { true }
        assertEquals(emptyList<String>(), asked)
        scrollThrough()
        assertEquals(shelfLabels.take(6), asked.distinct())
        rule.onNodeWithText("Xem tất cả hệ máy").assertExists()
    }

    @Test fun notificationInviteIsOnlyOfferedWhileThePostsAreOn() {
        show(feedOn = false)
        rule.awaitComposeLayout { true }
        rule.onNodeWithText("Báo khi có bài mới").assertDoesNotExist()
    }

    @Test fun postsOffPutsTheGamesInTheMachineFirst() {
        show(feedOn = false)
        rule.awaitComposeLayout { true }
        rule.onNodeWithText("Tiếp tục chơi").assertIsDisplayed()
        // Chip hệ máy mở danh sách bài viết: bài đang tắt thì không mời bấm.
        rule.onNodeWithText("Duyệt theo hệ máy").assertDoesNotExist()
    }

    @Test fun failedAndEmptyShelvesLeaveNoFrame() {
        show(mapOf(shelfLabels[0] to HomeList(failed = true), shelfLabels[1] to HomeList(emptyList())))
        rule.awaitComposeLayout { true }
        scrollThrough()
        assertEquals(shelfLabels.subList(2, 6), asked.distinct())
        rule.runOnUiThread { state.requestScrollToItem(7) }
        rule.mainClock.advanceTimeBy(500)
        rule.awaitComposeLayout { true }
        rule.onNodeWithText("Nintendo DS").assertDoesNotExist()
        rule.onNodeWithText("Nintendo 3DS").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w393dp-h851dp-night-xhdpi")
    fun darkShots() {
        show()
        rule.awaitComposeLayout { true }
        rule.shot("trang-chu-toi-1")
        shotAt("trang-chu-toi-2", 5)
        shotAt("trang-chu-toi-3", 8)
        shotAt("trang-chu-toi-4", 11)
        shotAt("trang-chu-toi-5", 14)
    }

    /** Tranh minh họa tự vẽ: trời chuyển màu, mặt trời hoặc trăng, và một trong tám kiểu cảnh. */
    private fun drawArt(seed: Int): Bitmap {
        val size = 800f
        val bitmap = Bitmap.createBitmap(size.toInt(), size.toInt(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val random = java.util.Random(seed * 7919L + 17)
        val hue = (seed * 137.508f) % 360f
        fun color(shift: Float, saturation: Float, value: Float) =
            android.graphics.Color.HSVToColor(floatArrayOf((hue + shift) % 360f, saturation, value))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(0f, 0f, 0f, size, color(0f, 0.65f, 0.55f), color(50f, 0.45f, 0.98f), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, size, size, paint)
        paint.shader = null
        fun fill(c: Int) { paint.color = c }
        fun triangle(x: Float, top: Float, half: Float, bottom: Float) {
            canvas.drawPath(Path().apply { moveTo(x, top); lineTo(x + half, bottom); lineTo(x - half, bottom); close() }, paint)
        }
        val sunX = 180f + random.nextInt(440)
        val sunY = 180f + random.nextInt(120)
        fill(color(40f, 0.15f, 1f))
        canvas.drawCircle(sunX, sunY, 60f + random.nextInt(50), paint)
        val near = color(200f, 0.7f, 0.3f)
        val far = color(190f, 0.55f, 0.55f)
        when (seed % 8) {
            0 -> { // núi
                fill(far); repeat(3) { triangle(100f + it * 300f, 300f + random.nextInt(120), 260f, size) }
                fill(near); repeat(3) { triangle(it * 340f + random.nextInt(80), 450f + random.nextInt(100), 280f, size) }
            }
            1 -> repeat(9) { i -> // phố
                val h = 180f + random.nextInt(320)
                fill(if (i % 2 == 0) near else far)
                canvas.drawRect(i * 92f, size - h, i * 92f + 80f, size, paint)
                fill(color(40f, 0.5f, 1f))
                repeat(5) { w -> canvas.drawRect(i * 92f + 16f, size - h + 24f + w * 52f, i * 92f + 40f, size - h + 48f + w * 52f, paint) }
            }
            2 -> { // biển và đảo
                repeat(4) { row ->
                    fill(color(180f + row * 12f, 0.7f, 0.75f - row * 0.12f))
                    canvas.drawRect(0f, 480f + row * 80f, size, size, paint)
                    repeat(9) { canvas.drawCircle(it * 100f + row * 40f, 480f + row * 80f, 34f, paint) }
                }
                fill(near); canvas.drawOval(220f, 500f, 580f, 600f, paint); canvas.drawRect(390f, 340f, 414f, 540f, paint)
                repeat(5) { canvas.drawOval(310f + it * 24f, 300f + (it % 2) * 40f, 430f + it * 24f, 350f + (it % 2) * 40f, paint) }
            }
            3 -> repeat(3) { layer -> // rừng thông
                fill(color(150f, 0.6f, 0.6f - layer * 0.18f))
                repeat(8) { triangle(it * 115f + random.nextInt(60), 300f + layer * 110f + random.nextInt(70), 90f, size) }
            }
            4 -> { // sa mạc
                fill(color(30f, 0.45f, 0.9f)); triangle(560f, 320f, 230f, 640f); fill(color(30f, 0.55f, 0.7f)); triangle(330f, 400f, 180f, 640f)
                fill(color(35f, 0.55f, 0.85f)); canvas.drawOval(-200f, 580f, 620f, 1000f, paint)
                fill(color(25f, 0.65f, 0.65f)); canvas.drawOval(260f, 620f, 1100f, 1040f, paint)
            }
            5 -> { // vũ trụ
                fill(android.graphics.Color.WHITE); repeat(80) { canvas.drawCircle(random.nextInt(800).toFloat(), random.nextInt(800).toFloat(), 2f + random.nextInt(4), paint) }
                fill(color(150f, 0.6f, 0.9f)); canvas.drawCircle(420f, 500f, 190f, paint)
                fill(color(180f, 0.7f, 0.6f)); canvas.drawOval(140f, 470f, 700f, 540f, paint)
                fill(color(150f, 0.6f, 0.9f)); canvas.drawArc(230f, 310f, 610f, 690f, 180f, 180f, true, paint)
            }
            6 -> { // lâu đài
                fill(far); canvas.drawOval(-100f, 560f, 900f, 1100f, paint)
                fill(near); canvas.drawRect(230f, 420f, 570f, 640f, paint)
                listOf(230f, 400f, 570f).forEachIndexed { i, x ->
                    val top = if (i == 1) 260f else 340f
                    canvas.drawRect(x - 50f, top, x + 50f, 640f, paint); triangle(x, top - 110f, 70f, top)
                }
                fill(color(40f, 0.6f, 1f)); canvas.drawRoundRect(365f, 520f, 435f, 640f, 35f, 35f, paint)
            }
            else -> repeat(3) { i -> // đảo bay
                val x = 160f + i * 240f
                val y = 380f + (if (i == 1) 0f else 140f) + random.nextInt(60)
                fill(color(20f, 0.55f, 0.45f)); canvas.drawPath(Path().apply { moveTo(x - 120f, y); lineTo(x + 120f, y); lineTo(x, y + 170f); close() }, paint)
                fill(color(130f, 0.55f, 0.7f)); canvas.drawOval(x - 130f, y - 36f, x + 130f, y + 30f, paint)
                fill(near); triangle(x + 30f, y - 130f, 45f, y - 10f)
            }
        }
        return bitmap
    }
}
