package vn.aow.monika

import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import coil.ImageLoader
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import vn.aow.monika.config.BoxArtConfig
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.MonikaConfig
import vn.aow.monika.config.SystemDef
import vn.aow.monika.feed.FeedRepository
import vn.aow.monika.library.BoxArtInterceptor
import vn.aow.monika.library.BoxArts
import vn.aow.monika.library.Game
import vn.aow.monika.library.GameInfoResolver
import vn.aow.monika.ui.TestApp
import java.io.ByteArrayOutputStream
import java.io.File

/** Nguồn ảnh bìa theo config: đổi link cũ đã chết, danh sách tên từ tệp tĩnh, nguồn hỏng thì không gọi dồn. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = TestApp::class, sdk = [34])
class BoxArtSourceTest {
    @get:Rule val tmp = TemporaryFolder()
    private val app get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    private val repo = "Nintendo - Nintendo DS"
    private val legacy = "https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%20DS/Named_Boxarts/Tom%20%26%20Jerry%20%28USA%29.png"

    private val server = MockWebServer()
    private val asked = mutableListOf<String>()
    private var answer: (String) -> MockResponse = { MockResponse().setResponseCode(404) }

    @Before fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val line = "${request.method} ${request.path}"
                synchronized(asked) { asked += line }
                return answer(line)
            }
        }
        server.start()
    }

    @After fun stop() {
        server.shutdown()
        Dispatchers.resetMain()
    }

    private fun at(path: String) = server.url("/").toString() + path
    private val config get() = BoxArtConfig(
        imageSources = listOf(at("moi/{repo_}/{name}.png"), at("cu/{repo}/{name}.png")),
        nameSources = listOf(at("redump/{repo}.dat"), at("nointro/{repo}.dat")),
    )
    private var now = System.currentTimeMillis()
    private fun boxArts() = BoxArts(OkHttpClient(), tmp.root.resolve("boxarts"), { config }, { now })

    private val dat = "clrmamepro (\n\tname \"Nintendo - Nintendo DS\"\n)\n\n" +
        "game (\n\tname \"Tom & Jerry (USA)\"\n\trom ( name \"Tom & Jerry (USA).nds\" )\n)\n" +
        "game (\n\tname \"Mario Kart DS (Europe)\"\n)\n"

    @Test fun savedLinksFollowTheConfiguredSources() {
        val sources = BoxArtConfig().imageSources
        val urls = BoxArts.alternatives(sources, legacy)!!
        assertEquals(
            listOf(
                "https://raw.githubusercontent.com/libretro-thumbnails/Nintendo_-_Nintendo_DS/master/Named_Boxarts/Tom%20_%20Jerry%20(USA).png",
                "https://thumbnails.libretro.com/Nintendo%20-%20Nintendo%20DS/Named_Boxarts/Tom%20_%20Jerry%20(USA).png",
            ),
            urls,
        )
        // Link đã đổi sang nguồn mới vẫn được nhận ra; đổi thứ tự trong config thì thứ tự thử đổi theo.
        assertEquals(urls, BoxArts.alternatives(sources, urls[0]))
        assertEquals(urls.reversed(), BoxArts.alternatives(sources.reversed(), urls[0]))
        assertNull(BoxArts.alternatives(sources, "https://blogger.googleusercontent.com/img/b/X/s600/a.png"))
        assertNull(BoxArts.alternatives(sources, "file:///data/icon.png"))
    }

    @Test fun namesComeFromTheFirstWorkingFileAndAreCached() {
        answer = { if (it.contains("/nointro/")) MockResponse().setBody(dat) else MockResponse().setResponseCode(404) }
        val names = listOf("Tom _ Jerry (USA)", "Mario Kart DS (Europe)")
        assertEquals(names, boxArts().names(repo))
        assertEquals(names, boxArts().names(repo))
        assertEquals(listOf("GET /redump/Nintendo%20-%20Nintendo%20DS.dat", "GET /nointro/Nintendo%20-%20Nintendo%20DS.dat"), asked)
    }

    @Test fun brokenNameSourcesAreNotAskedAgainForAnHour() {
        val art = boxArts()
        assertNull(art.names(repo))
        assertNull(art.names(repo))
        assertEquals(2, asked.size)
        now += 3600_000
        assertNull(art.names(repo))
        assertEquals(4, asked.size)
    }

    @Test fun matchSkipsNamesThatHaveNoImage() {
        val names = listOf("Mario Kart DS (USA)", "Mario Kart DS (Europe)")
        answer = { if (it.startsWith("HEAD /cu/") && it.contains("Europe")) MockResponse() else MockResponse().setResponseCode(404) }
        assertEquals("Mario Kart DS (Europe)", boxArts().find(repo, listOf("Mario Kart DS"), names))
        answer = { MockResponse().setResponseCode(404) }
        assertNull(boxArts().find(repo, listOf("Mario Kart DS"), names))
        // Máy chủ lỗi tạm: chưa biết có ảnh không thì vẫn nhận tên khớp nhất.
        answer = { MockResponse().setResponseCode(503) }
        assertEquals("Mario Kart DS (USA)", boxArts().find(repo, listOf("Mario Kart DS"), names))
    }

    @Test fun textReplyIsNotAnImage() {
        answer = { if (it.contains("USA")) MockResponse().setHeader("Content-Type", "text/plain") else MockResponse().setHeader("Content-Type", "image/png") }
        assertEquals("Mario Kart DS (Europe)", boxArts().find(repo, listOf("Mario Kart DS"), listOf("Mario Kart DS (USA)", "Mario Kart DS (Europe)")))
    }

    @Test fun unmatchedGameIsNotAskedAgainWhileThePostsAreOff() = runBlocking {
        answer = { if (it.startsWith("GET /nointro/")) MockResponse().setBody(dat) else MockResponse().setResponseCode(404) }
        val rom = File(tmp.root, "Mario Kart DS.nds").apply { writeBytes(ByteArray(16)) }
        val game = Game(tmp.root, "Mario Kart DS", SystemDef(id = "nds", name = "Nintendo DS", runner = "libretro"), rom, external = true)
        File(app.filesDir, "post-index.json").delete()
        File(app.filesDir, "game-info.json").delete()
        val http = OkHttpClient()
        var feedOn = false
        val feed = FeedRepository(http, ConfigRepository(app, http), enabled = { feedOn })
        val resolver = GameInfoResolver(app, feed, { MonikaConfig() }, boxArts())
        resolver.resolveAll(listOf(game))
        asked.clear()
        resolver.resolveAll(listOf(game))
        assertEquals(emptyList<String>(), asked)

        // Bật bài viết lại: tra ngay, không chờ ba ngày.
        feedOn = true
        File(app.filesDir, "post-index.json").writeText("[]")
        resolver.resolveAll(listOf(game))
        assertTrue(asked.isNotEmpty())
    }

    @Test fun coverIsFoundOnceTheNameSourceComesBack() = runBlocking {
        val rom = File(tmp.root, "Mario Kart DS.nds").apply { writeBytes(ByteArray(16)) }
        val game = Game(tmp.root, "Mario Kart DS", SystemDef(id = "nds", name = "Nintendo DS", runner = "libretro"), rom, external = true)
        File(app.filesDir, "post-index.json").delete()
        File(app.filesDir, "game-info.json").delete()
        val http = OkHttpClient()
        val resolver = GameInfoResolver(app, FeedRepository(http, ConfigRepository(app, http), enabled = { false }), { MonikaConfig() }, boxArts())
        resolver.resolveAll(listOf(game))
        assertNull(resolver.apply(game).meta?.cover)

        answer = { if (it.startsWith("GET /nointro/")) MockResponse().setBody(dat) else if (it.startsWith("HEAD /")) MockResponse() else MockResponse().setResponseCode(404) }
        now += 3600_000
        resolver.resolveAll(listOf(game))
        assertEquals(at("moi/Nintendo_-_Nintendo_DS/Mario%20Kart%20DS%20(Europe).png"), resolver.apply(game).meta?.cover)
    }

    @Test fun deadSavedLinkLoadsFromTheNextSourceAndFailuresAreRemembered() = runBlocking {
        val png = ByteArrayOutputStream().also { Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
        var secondWorks = true
        answer = { if (secondWorks && it.startsWith("GET /cu/")) MockResponse().setBody(Buffer().write(png)) else MockResponse().setResponseCode(404) }
        val loader = ImageLoader.Builder(app)
            .components { add(BoxArtInterceptor({ config.imageSources }, { now })) }
            .memoryCache(null).diskCache(null).build()
        suspend fun load() = loader.execute(ImageRequest.Builder(app).data(legacy).build())

        assertTrue(load() is SuccessResult)
        assertEquals(listOf("moi", "cu"), asked.map { it.split('/')[1] })
        asked.clear()
        assertTrue(load() is SuccessResult)
        assertEquals(listOf("cu"), asked.map { it.split('/')[1] })

        secondWorks = false
        assertTrue(load() is ErrorResult)
        asked.clear()
        assertTrue(load() is ErrorResult)
        assertEquals(emptyList<String>(), asked)
    }

    @Test fun oldCoverStaysWhileEverySourceIsDown() = runBlocking {
        val rom = File(tmp.root, "Mario Kart DS.nds").apply { writeBytes(ByteArray(16)) }
        val game = Game(tmp.root, "Mario Kart DS", SystemDef(id = "nds", name = "Nintendo DS", runner = "libretro"), rom, external = true)
        File(app.filesDir, "post-index.json").writeText("[]")
        File(app.filesDir, "game-info.json").writeText("""{${"\""}${game.key}":{"title":"Mario Kart DS","cover":"$legacy","checkedAt":1,"v":3}}""")
        val http = OkHttpClient()
        val resolver = GameInfoResolver(app, FeedRepository(http, ConfigRepository(app, http)), { MonikaConfig() }, boxArts())
        resolver.resolveAll(listOf(game))
        assertTrue("phải hỏi lại nguồn mới sau khi đổi phiên bản", asked.isNotEmpty())
        assertEquals(legacy, resolver.apply(game).meta?.cover)
    }
}
