package vn.aow.monika.pc

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.Color4f
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import vn.aow.monika.config.BoxArtConfig
import vn.aow.monika.library.BoxArtWeb
import vn.aow.monika.library.BoxArts
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path

class CoversTest {
    @get:Rule val tmp = TemporaryFolder()
    private val gba = PcCatalog.systems.first { it.id == "gba" }
    private val nds = PcCatalog.systems.first { it.id == "nds" }
    private val config = BoxArtConfig(imageSources = listOf("https://anh/{repo}/{name}.png"), nameSources = listOf("https://ten/{repo}.dat"))
    private val asked = mutableListOf<String>()
    private var online = true
    private var now = 1_000_000_000_000L

    private val web = object : BoxArtWeb {
        override fun text(url: String): String {
            asked += url
            if (!online) throw IOException("mất mạng")
            val names = if ("Advance" in url) listOf("Pokemon - Emerald Version (USA, Europe)", "Metroid Fusion (USA)") else listOf("Mario Kart DS (USA)")
            return "clrmamepro (\n)\n" + names.joinToString("") { "game (\n\tname \"$it\"\n)\n" }
        }
        override fun head(url: String): Pair<Int, String?> { asked += url; return 200 to "image/png" }
    }

    private val posts = listOf(
        Post("1", "Pokemon Emerald Việt Hóa", "2026-01-01", "https://aow/1", listOf("Game GBA Việt Hóa"), "https://aow/emerald.png"),
        Post("2", "Metroid Fusion Việt Hóa", "2026-01-01", "https://aow/2", listOf("Game NDS Việt Hóa"), "https://aow/sai-he.png"),
    )

    private val book by lazy { File(tmp.root, "anh-bia.json") }
    private fun covers(list: () -> List<Post>? = { posts }) =
        Covers(book, BoxArts(web, File(tmp.root, "ten"), { config }, { now }), PcCatalog.config.systems, list) { now }

    private fun game(name: String, system: PcSystem) = PcGame(name, system, File(tmp.root, "$name.${system.extensions.first()}"))
    private val emerald by lazy { game("Pokemon Emerald", gba) }
    private val fusion by lazy { game("Metroid_Fusion", gba) }
    private val unknown by lazy { game("Game của tôi", nds) }

    @Test fun postCoverFirstThenOriginalBoxArt() = runBlocking {
        val covers = covers()
        covers.resolve(listOf(emerald, fusion, unknown), feedOn = true)
        assertEquals("https://aow/emerald.png", covers[emerald])
        assertEquals("bài của hệ khác không được nhận", "https://anh/Nintendo%20-%20Game%20Boy%20Advance/Metroid%20Fusion%20(USA).png", covers[fusion])
        assertNull(covers[unknown])

        asked.clear()
        covers().resolve(listOf(emerald, fusion, unknown), feedOn = true)
        assertEquals("đã tìm rồi thì không hỏi lại", emptyList<String>(), asked)
        now += 4L * 24 * 3600 * 1000
        covers().resolve(listOf(emerald, fusion, unknown), feedOn = true)
        assertTrue(covers()[fusion] != null)
    }

    @Test fun feedOffNeverReadsPostsAndTurningItOnUpgradesTheCover() = runBlocking {
        var read = 0
        val covers = covers { read++; posts }
        covers.resolve(listOf(emerald), feedOn = false)
        assertEquals(0, read)
        assertTrue(covers[emerald]!!.startsWith("https://anh/"))
        covers.resolve(listOf(emerald), feedOn = true)
        assertEquals("https://aow/emerald.png", covers[emerald])
    }

    @Test fun offlineIsTriedAgainAndFailedPostListKeepsWhatWeHave() = runBlocking {
        online = false
        covers().resolve(listOf(fusion), feedOn = false)
        assertNull(covers()[fusion])
        online = true
        val covers = covers { throw IOException("HTTP 403") }
        covers.resolve(listOf(fusion), feedOn = true)
        assertTrue(covers[fusion] != null)
        asked.clear()
        covers.resolve(listOf(fusion), feedOn = true)
        assertEquals("không có danh sách bài thì không tìm lại", emptyList<String>(), asked)
    }

    /** Tệp danh sách tên có đó mà đọc thì lỗi (bị chương trình khác khóa, ổ hỏng): chỉ game của hệ đó thiếu ảnh. */
    @Test fun unreadableNameListDoesNotStopTheOtherGames() = runBlocking {
        val list = File(tmp.newFolder("ten"), "Nintendo_Nintendo_DS.txt")
        val lock = if (System.getProperty("os.name").startsWith("Windows")) {
            list.writeText("Mario Kart DS (USA)")
            RandomAccessFile(list, "rw").also { it.channel.lock() }
        } else null
        if (lock == null) Files.createSymbolicLink(list.toPath(), Path.of("/proc/self/mem"))
        assertTrue("tệp phải đọc lỗi thật", list.isFile && runCatching { list.readLines() }.isFailure)

        val kart = game("Mario Kart DS", nds)
        val covers = covers()
        covers.resolve(listOf(kart, fusion), feedOn = false)
        lock?.close()
        assertNull(covers[kart])
        assertTrue(covers[fusion] != null)
    }

    @Test fun postIndexReadsEveryPageAndIsKeptForADay() {
        val urls = mutableListOf<String>()
        fun page(n: Int, from: Int) = """{"feed":{"entry":[""" + (from until from + n).joinToString(",") {
            """{"id":{"${'$'}t":"x.post-$it"},"title":{"${'$'}t":"Bài $it"},"link":[{"rel":"alternate","href":"https://aow/$it"}]}"""
        } + "]}}"
        val dir = tmp.newFolder()
        val feed = Feed("https://x/feeds/posts/default", dir) { urls += it; if ("start-index=1&" in it) page(150, 0) else page(20, 150) }
        assertEquals(170, feed.index()!!.size)
        assertEquals(170, feed.index()!!.size)
        assertEquals(2, urls.size)
        assertEquals(170, Feed("https://x/feeds/posts/default", dir) { throw IOException() }.index()!!.size)
        assertNull(Feed("https://x/feeds/posts/default", tmp.newFolder()) { throw IOException() }.index())
    }

    /** Ảnh giả có tỉ lệ như bìa DS và GBA, để xem thẻ và trang game lúc có bìa. */
    @Test fun coversShowInLibraryAndGamePage() {
        val covers = covers()
        runBlocking { covers.resolve(listOf(emerald, fusion, unknown), feedOn = true) }
        val images = Images(tmp.newFolder()) { url ->
            Surface.makeRasterN32Premul(512, if ("Advance" in url) 512 else 460).run {
                canvas.clear(java.awt.Color.getHSBColor(url.hashCode().mod(17) / 17f, 0.6f, 0.75f).rgb)
                canvas.drawRect(Rect.makeXYWH(40f, 40f, 432f, 90f), Paint().apply { color4f = Color4f(1f, 1f, 1f, 0.5f) })
                makeImageSnapshot().encodeToData(EncodedImageFormat.PNG)!!.bytes
            }
        }
        val view = LibraryView()
        val shell = Shell(object : ShellActions {
            override fun pickFolder() = Unit
            override fun rescan() = Unit
            override fun toggleFullscreen() = Unit
            override fun leaveFullscreen() = false
        }).apply { page = Page.LIBRARY }
        val scene = ImageComposeScene(1120, 720, Density(1f)) {
            MonikaTheme(true) {
                CompositionLocalProvider(LocalImages provides images, LocalCovers provides covers) {
                    ShellFrame(shell) { LibraryScreen(LibraryState(listOf("D:\\Game"), listOf(emerald, fusion, unknown)), view, PlayLog(PcData(tmp.newFolder())), { emptyList() }, { null }, {}, {}, {}, {}) }
                }
            }
        }
        try {
            var time = 0L
            fun shot(name: String) {
                repeat(20) { time += 100_000_000; scene.render(time); Thread.sleep(15) }
                File(System.getProperty("anhChup")).apply { mkdirs() }.resolve("$name.png").writeBytes(scene.render(time + 1).encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
            shot("thu-vien-co-bia")
            view.open = emerald.file.path
            shot("trang-game-co-bia")
        } finally { scene.close() }
        assertTrue(images.ready(covers[emerald]!!) != null && images.ready(covers[fusion]!!) != null)
    }
}
