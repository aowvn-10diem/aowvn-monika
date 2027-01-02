@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)

package vn.aow.monika.pc

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.config.HomeSection
import java.io.File
import java.io.IOException

class HomeTest {
    @get:Rule val tmp = TemporaryFolder()

    private val config = PcCatalog.config
    private val names = listOf("Pokemon Fire Red", "Luật sư phượng hoàng: Công lý cho tất cả", "Final Fantasy VII", "Castlevania", "Zelda: Dấu chân thời gian", "Kingdom Hearts")

    private fun entry(i: Int, label: String) = """{"id":{"${'$'}t":"tag:blogger.com,1999:blog-1.post-$i"},"published":{"${'$'}t":"2026-12-${10 + i % 15}T05:49:26.000+07:00"},
        "category":[{"term":"$label"}],"title":{"${'$'}t":"${names[i % names.size]}"},"link":[{"rel":"self","href":"https://x/feed"},{"rel":"alternate","href":"http://www.aow.vn/2026/12/$i.html"}],
        "media${'$'}thumbnail":{"url":"https://blogger.googleusercontent.com/img/$i/s72-c/a.jpg"}}"""

    private fun json(count: Int, label: String = "Game NDS Việt Hóa", from: Int = 0) =
        """{"feed":{"entry":[${(from until from + count).joinToString(",") { entry(it, label) }}]}}"""

    /** Danh sách chạy ngay trên luồng test nên không phải chờ. */
    private fun homeFeed(now: () -> Long = { 0 }, read: (String) -> String) =
        HomeFeed(Feed(config.feed.url, tmp.newFolder(), read), CoroutineScope(Dispatchers.Unconfined), now)

    private fun waitFor(what: String, done: () -> Boolean) {
        repeat(200) { if (done()) return; Thread.sleep(10) }
        throw AssertionError("chờ quá lâu: $what")
    }

    @Test fun parsesBloggerFeed() {
        val post = Feed.parse(json(1)).single()
        assertEquals(Post("0", "Pokemon Fire Red", "2026-12-10T05:49:26.000+07:00", "http://www.aow.vn/2026/12/0.html", listOf("Game NDS Việt Hóa"), "https://blogger.googleusercontent.com/img/0/s72-c/a.jpg"), post)
        assertEquals("bài trùng mã làm kệ văng", 2, Feed.parse("""{"feed":{"entry":[${entry(1, "a")},${entry(1, "b")},${entry(2, "a")}]}}""").size)
        assertEquals("feed không có bài", emptyList<Post>(), Feed.parse("""{"feed":{}}"""))
        assertTrue(runCatching { Feed.parse("<html>bảo trì</html>") }.exceptionOrNull() is IOException)
        assertEquals("NDS", shortLabel("Game NDS Việt Hóa"))
        assertEquals("10/12/2026", formatDate(post.published))
    }

    @Test fun asksFeedForTheRightLabel() {
        val asked = mutableListOf<String>()
        Feed(config.feed.url, tmp.newFolder()) { asked += it; json(1) }.fetch("k", "Game PS & PSP Việt Hóa", 10)
        assertEquals(
            "https://www.aow.vn/feeds/posts/summary/-/Game%20PS%20%26%20PSP%20Vi%E1%BB%87t%20H%C3%B3a?alt=json&orderby=published&start-index=1&max-results=10",
            asked.single(),
        )
        assertEquals("https://www.aow.vn/search/label/Game%20NDS%20Vi%E1%BB%87t%20H%C3%B3a", labelPage(config.feed.url, "Game NDS Việt Hóa"))
        assertEquals("https://www.aow.vn/", labelPage(config.feed.url, null))
    }

    @Test fun feedIsAskedOnceThenKeptWhenOffline() {
        var calls = 0
        var online = true
        var clock = 0L
        val feed = homeFeed({ clock }) { calls++; if (online) json(3) else throw IOException("mất mạng") }
        feed.load(null, 30, 1_000)
        waitFor("bài") { feed.list(null).posts != null }
        feed.load(null, 30, 1_000)
        assertEquals("trong hạn thì không gọi lại", 1, calls)
        online = false
        clock = 5_000
        feed.load(null, 30, 1_000)
        waitFor("lượt hai") { calls == 2 }
        Thread.sleep(50)
        assertEquals("mất mạng vẫn giữ bài cũ", HomeList(feed.list(null).posts), feed.list(null))
        feed.load("x", 10, 1_000)
        waitFor("báo hỏng") { feed.list("x").failed }
        online = true
        feed.retryFailed()
        feed.load("x", 10, 1_000)
        waitFor("tải lại") { feed.list("x").posts?.size == 3 }
    }

    @Test fun postsAreOnByDefaultOnlyInTheOfficialBuild() {
        val data = PcData(tmp.newFolder())
        assertFalse("bản tự dựng theo config", data.feedOn(config.feed.enabled, official = false))
        assertTrue("bản chính chủ bật sẵn", data.feedOn(config.feed.enabled, official = true))
        data.feedChoice = false
        assertFalse("người dùng đã tắt thì giữ tắt", data.feedOn(config.feed.enabled, official = true))
        data.feedChoice = true
        assertTrue(data.feedOn(config.feed.enabled, official = false))
    }

    @Test fun nothingIsFetchedWhileFeedIsOff() {
        var calls = 0
        shot(null, 1000, 700, feedOn = false, feed = homeFeed { calls++; json(3) })
        assertEquals(0, calls)
    }

    @Test fun mostPlayedShelfComesFirstAndDailyPickIsStable() {
        val gba = PcCatalog.systems.first { it.id == "gba" }
        val sections = listOf(HomeSection("hero"), HomeSection("shelf", label = "A", systems = listOf("nds")), HomeSection("daily"), HomeSection("shelf", label = "B", systems = listOf("gba")))
        val ordered = orderSections(sections, listOf(PcGame("x", gba, File("x.gba"))), PcCatalog.systems) { 3 }
        assertEquals(listOf("hero", "B", "daily", "A"), ordered.map { it.label.ifEmpty { it.type } })
        val posts = Feed.parse(json(6))
        val labels = setOf("Game NDS Việt Hóa")
        assertEquals(dailyPick(posts, labels, setOf("0"), 9, 0), dailyPick(posts, labels, setOf("0"), 9, 0))
        assertEquals("đổi gợi ý đi hết các bài chưa hiện", 5, (0 until 5).map { dailyPick(posts, labels, setOf("0"), 9, it)!!.id }.toSet().size)
        assertNull(dailyPick(posts, setOf("khác"), emptySet(), 9, 0))
    }

    @Test fun onlyWebLinksAreOpened() {
        assertEquals("https://www.aow.vn/a", Web.secure("http://www.aow.vn/a"))
        for (bad in listOf("file:///C:/Windows/System32/calc.exe", "javascript:alert(1)", "calc.exe", "https://", "ms-settings:")) assertNull(bad, Web.secure(bad))
    }

    @Test fun playLogSurvivesRestart() {
        val data = PcData(tmp.newFolder())
        val g = PcGame("x", PcCatalog.systems.first(), File(tmp.root, "x.nds"))
        PlayLog(data).apply { mark(g, 5); mark(g, 9) }
        assertEquals(PlayLog.Played(2, 9), PlayLog(data)[g])
        File(data.dir, "luot-choi.json").writeText("hỏng")
        assertEquals(PlayLog.Played(), PlayLog(data)[g])
    }

    private fun picture(seed: Int): ByteArray = Surface.makeRasterN32Premul(400, 300).run {
        val hue = java.awt.Color.getHSBColor(seed % 17 / 17f, 0.55f, 0.8f)
        canvas.clear(hue.rgb)
        canvas.drawOval(Rect.makeXYWH(90f, 40f, 220f, 220f), Paint().apply { color4f = Color4f(1f, 1f, 1f, 0.35f) })
        makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    /** Trong RAM chỉ có bản vừa cho ô; ô to ra thì lấy lại từ đĩa, không tải lại. */
    @Test fun imagesAreKeptOnlyAsBigAsTheirPlace() = runBlocking {
        var calls = 0
        val images = Images(tmp.newFolder()) { calls++; picture(it.hashCode() and 0xFFFF) }
        fun size(image: androidx.compose.ui.graphics.ImageBitmap?) = image!!.width to image.height
        assertEquals("phủ kín ô 128 x 128 với ảnh 4:3", 171 to 128, size(images.load("https://x/a", IntSize(100, 120))))
        assertEquals("nhích vài điểm thì dùng lại", 171 to 128, size(images.ready("https://x/a", IntSize(128, 128))))
        assertNull("ô to hơn thì chưa đủ nét", images.ready("https://x/a", IntSize(300, 200)))
        assertEquals(400 to 300, size(images.load("https://x/a", IntSize(900, 900))))
        assertEquals("ảnh gốc thì ô nào cũng đủ", 400 to 300, size(images.ready("https://x/a", IntSize(2_000, 2_000))))
        assertEquals(1, calls)
        for (i in 0 until 400) images.load("https://x/$i", IntSize(320, 240))
        assertNull("đệm có giới hạn, ảnh lâu không xem bị bỏ trước", images.ready("https://x/0"))
        assertNotNull(images.ready("https://x/399"))
        images.clear()
        assertNull(images.ready("https://x/399"))
    }

    @Test fun imagesAreCachedOnDiskAndBadOnesAreSkipped() = runBlocking {
        val dir = tmp.newFolder()
        var calls = 0
        assertNotNull(Images(dir) { calls++; picture(1) }.load("https://x/a"))
        assertNotNull(Images(dir) { calls++; throw IOException() }.load("https://x/a"))
        assertEquals(1, calls)
        assertNull(Images(dir) { "không phải ảnh".toByteArray() }.load("https://x/b"))
        assertEquals("ảnh hỏng không được lưu", 1, dir.list()!!.size)
        dir.listFiles()!!.single().writeText("ghi dở lúc tắt máy")
        assertNotNull("tệp hỏng thì tải lại", Images(dir) { calls++; picture(1) }.load("https://x/a"))
        assertEquals(2, calls)
        assertNotNull(Images(dir) { throw IOException() }.load("https://x/a"))
        assertEquals("không sót tệp tạm", 1, dir.list()!!.size)
        Images(dir).trim(max = 10)
        assertEquals(0, dir.list()!!.size)
    }

    private var lastFocused = false

    /** Vẽ Trang chủ thật với bài và ảnh giả; [name] null thì chỉ chạy, không ghi ảnh. */
    private fun shot(name: String?, w: Int, h: Int, scale: Float = 1f, dark: Boolean = false, feedOn: Boolean = true, feed: HomeFeed, played: Boolean = false, scroll: Int = 0, folders: List<String> = listOf("D:\\Game")) {
        val (nds, gba) = PcCatalog.systems.first { it.id == "nds" } to PcCatalog.systems.first { it.id == "gba" }
        val games = listOf("Mario Kart" to nds, "Pokemon Emerald" to gba, "Metroid Fusion" to gba).map { (t, s) -> PcGame(t, s, File(tmp.root, "$t.${s.extensions.first()}")) }
        val plays = PlayLog(PcData(tmp.newFolder())).apply { if (played) mark(games[0], 10) }
        val images = Images(tmp.newFolder()) { picture(it.hashCode() and 0xFFFF) }
        val shell = Shell(object : ShellActions {
            override fun pickFolder() = Unit
            override fun rescan() = Unit
            override fun toggleFullscreen() = Unit
            override fun leaveFullscreen() = false
        })
        val content: @Composable () -> Unit = {
            MonikaTheme(dark) {
                CompositionLocalProvider(LocalImages provides images) {
                    ShellFrame(shell) { HomePage(config, LibraryState(folders, if (folders.isEmpty()) emptyList() else games), plays, feed, feedOn, {}, {}, {}, {}) }
                }
            }
        }
        val scene = ImageComposeScene(w, h, Density(scale), content = content)
        try {
            var time = 0L
            fun settle(n: Int) = repeat(n) { time += 100_000_000; scene.render(time); Thread.sleep(15) }
            settle(25)
            repeat(scroll) { shell.onPad(Pad.DOWN); settle(4) }
            settle(10)
            lastFocused = shell.focused != null
            val png = scene.render(time + 1).encodeToData(EncodedImageFormat.PNG)!!.bytes
            assertFalse("ảnh $name quá nhỏ", png.size < 5_000)
            if (name != null) File(System.getProperty("anhChup")).apply { mkdirs() }.resolve("$name.png").writeBytes(png)
        } finally { scene.close() }
    }

    @Test fun homeRendersEveryState() {
        fun feed() = homeFeed { url -> if ("/-/" in url) json(10, "Game GBA Việt Hóa", from = 40 + url.hashCode().mod(20)) else json(30) }
        shot("trang-chu-toi", 1120, 760, dark = true, feed = feed(), played = true)
        shot("trang-chu-sang", 1120, 760, feed = feed())
        shot("trang-chu-cao", 1120, 3400, dark = true, feed = feed(), played = true)
        shot("trang-chu-hep", 560, 720, feed = feed())
        shot("trang-chu-toan-man", 1920, 1080, dark = true, feed = feed())
        shot("trang-chu-200", 1920, 1080, scale = 2f, feed = feed())
        shot("trang-chu-tat-bai", 1120, 760, feedOn = false, feed = feed(), played = true)
        shot("trang-chu-mat-mang", 1120, 760, dark = true, feed = homeFeed { throw IOException("mất mạng") }, played = true)
        shot("trang-chu-moi-dung", 1120, 760, feed = feed(), folders = emptyList())
        shot("trang-chu-tay-cam", 1120, 760, dark = true, feed = feed(), scroll = 7)
        assertTrue("đi bằng tay cầm phải luôn có ô đang chọn", lastFocused)
    }
}
