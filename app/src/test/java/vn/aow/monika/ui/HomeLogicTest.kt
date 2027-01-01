package vn.aow.monika.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import vn.aow.monika.config.ConfigRepository
import vn.aow.monika.config.DEFAULT_HOME_SECTIONS
import vn.aow.monika.config.HomeConfig
import vn.aow.monika.config.SystemDef
import vn.aow.monika.feed.FeedSource
import vn.aow.monika.feed.Post
import vn.aow.monika.library.Game
import vn.aow.monika.ui.screens.GamesFilter
import vn.aow.monika.ui.screens.HomeFeed
import vn.aow.monika.ui.screens.ShelfStyle
import vn.aow.monika.ui.screens.dailyPick
import vn.aow.monika.ui.screens.orderSections
import vn.aow.monika.ui.screens.shelfStyle
import vn.aow.monika.ui.screens.unplayedGames
import java.io.File
import java.io.IOException

/** Phần tính toán và tải dữ liệu của Trang chủ. */
@OptIn(ExperimentalCoroutinesApi::class)
class HomeLogicTest {
    @Before fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After fun reset() = Dispatchers.resetMain()

    private fun post(id: String, label: String = "A") = Post(id, id, "2026-12-01T00:00:00+07:00", "https://example.invalid/$id", listOf(label), null, "")

    private class FakeSource(var saved: List<Post>? = null, var fresh: () -> List<Post>) : FeedSource {
        var calls = 0
        override fun cachedList(key: String) = saved
        override suspend fun fetchList(key: String, label: String?, max: Int?): List<Post> {
            calls++
            return fresh()
        }
        override suspend fun fetch(label: String?, startIndex: Int, max: Int?, query: String?): List<Post> = error("Trang chủ không dùng")
    }

    private var now = 0L
    private fun feed(source: FeedSource) = HomeFeed(source, { now }, Dispatchers.Unconfined)

    @Test fun dailyPickChangesEveryDayAndGoesThroughThePool() {
        for (size in listOf(2, 4, 8, 15)) {
            val pool = List(size) { post("p%02d".format(it)) }
            val days = (20_000L until 20_000L + size).map { dailyPick(pool, setOf("A"), emptySet(), it)!!.id }
            assertEquals("$size bài", pool.map { it.id }.toSet(), days.toSet())
        }
    }

    @Test fun homeDoesNotKeepPostBodies() {
        fun full(id: String) = post(id).copy(contentHtml = "<p>thân bài</p>")
        var offline = true
        val source = FakeSource(saved = listOf(full("cu"))) { if (offline) throw IOException("mất mạng") else listOf(full("moi")) }
        val feed = feed(source)
        feed.load("k", "A", 10, maxAgeMs = 0)
        assertEquals(listOf("cu" to ""), feed.list("k").posts!!.map { it.id to it.contentHtml })
        offline = false
        feed.load("k", "A", 10, maxAgeMs = 0)
        assertEquals(listOf("moi" to ""), feed.list("k").posts!!.map { it.id to it.contentHtml })
    }

    @Test fun seeAllDropsTheFilterKeptByTheGamesScreen() {
        val selected = mutableListOf<String?>()
        GamesFilter.applyTo { selected += it }
        GamesFilter.request("Game Java Việt Hóa")
        GamesFilter.applyTo { selected += it }
        GamesFilter.request(null)
        GamesFilter.applyTo { selected += it }
        GamesFilter.applyTo { selected += it }
        assertEquals(listOf("Game Java Việt Hóa", null), selected)
    }

    @Test fun eachShelfIsFetchedOnceUntilItsCopyGetsOld() {
        val source = FakeSource { listOf(post("moi")) }
        val feed = feed(source)
        feed.load("k", "A", 10, maxAgeMs = 1_000)
        feed.load("k", "A", 10, maxAgeMs = 1_000)
        assertEquals(1, source.calls)
        now = 1_000
        feed.load("k", "A", 10, maxAgeMs = 1_000)
        assertEquals(2, source.calls)
    }

    @Test fun savedCopyStaysWhenTheNetworkFails() {
        val feed = feed(FakeSource(saved = listOf(post("cu"))) { throw IOException("mất mạng") })
        feed.load("k", "A", 10, 1_000)
        assertEquals(listOf("cu"), feed.list("k").posts?.map { it.id })
        assertTrue(!feed.list("k").failed)
    }

    @Test fun shelfWithoutCopyFailsAndCanBeRetried() {
        val source = FakeSource { throw IOException("mất mạng") }
        val feed = feed(source)
        feed.load("k", "A", 10, 1_000)
        assertTrue(feed.list("k").failed)
        source.fresh = { listOf(post("moi")) }
        feed.retry("k")
        feed.load("k", "A", 10, 1_000)
        assertEquals(listOf("moi"), feed.list("k").posts?.map { it.id })
    }

    @Test fun hiddenShelvesAreTriedAgainAfterTheNetworkReturns() {
        val source = FakeSource { throw IOException("mất mạng") }
        val feed = feed(source)
        feed.load("k", "A", 10, 1_000)
        source.fresh = { listOf(post("moi")) }
        feed.retryFailed()
        feed.load("k", "A", 10, 1_000)
        assertEquals(listOf("moi"), feed.list("k").posts?.map { it.id })
    }

    @Test fun shippedConfigDeclaresTheSameHomeAsTheDefaults() {
        val shipped = ConfigRepository.parse(File("../config/monika-config.json").readText())
        assertEquals(HomeConfig(), shipped.home)
    }

    private fun system(id: String) = SystemDef(id, id, "libretro")
    private fun game(name: String, system: String? = "gba", locked: Boolean = false) =
        Game(File("/synthetic/$name"), name, system?.let(::system), null, locked = locked)

    private fun shelfTitles(plays: Map<String, Int>, games: List<Game>) =
        orderSections(DEFAULT_HOME_SECTIONS, games, emptyList()) { plays[it] ?: 0 }.filter { it.type == "shelf" }.map { it.title }

    @Test fun mostPlayedSystemTakesTheFirstShelfAndOtherSectionsStayPut() {
        val games = listOf(game("a", "gba"), game("b", "java"))
        val plays = mapOf(games[0].key to 2, games[1].key to 5)
        assertEquals(listOf("Java", "Game Boy Advance", "Nintendo DS"), shelfTitles(plays, games).take(3))
        val ordered = orderSections(DEFAULT_HOME_SECTIONS, games, emptyList()) { plays[it] ?: 0 }
        assertEquals(DEFAULT_HOME_SECTIONS.map { it.type }, ordered.map { it.type })
    }

    @Test fun shelvesKeepConfigOrderWithoutHistory() {
        assertEquals(DEFAULT_HOME_SECTIONS.filter { it.type == "shelf" }.map { it.title }, shelfTitles(emptyMap(), emptyList()))
    }

    @Test fun unplayedSkipsPlayedLockedAndUnknownGames() {
        val games = listOf(game("moi"), game("da-choi"), game("khoa", locked = true), game("la", system = null), game("moi-2"))
        val played = games[1].key
        val result = unplayedGames(games, { if (it == played) 1 else 0 }, { 0L }, max = 1)
        assertEquals(listOf("moi"), result.map { it.name })
    }

    @Test fun dailyPickIsStablePerDayAndNextAlwaysChanges() {
        val pool = (1..6).map { post("p$it") } + post("tin", label = "Tin tức")
        val first = dailyPick(pool, setOf("A"), exclude = setOf("p1"), day = 20_000)
        assertEquals(first, dailyPick(pool.reversed(), setOf("A"), exclude = setOf("p1"), day = 20_000))
        assertNotEquals("p1", first?.id)
        val seen = (0..4).map { dailyPick(pool, setOf("A"), setOf("p1"), 20_000, shift = it)!!.id }
        assertEquals(setOf("p2", "p3", "p4", "p5", "p6"), seen.toSet())
        assertNull(dailyPick(pool, setOf("B"), emptySet(), 20_000))
    }

    @Test fun shelfStylesAlternateUnlessConfigSaysOtherwise() {
        assertEquals(
            listOf(ShelfStyle.WIDE, ShelfStyle.WIDE, ShelfStyle.COVER, ShelfStyle.WIDE),
            (0..3).map { shelfStyle("", it) },
        )
        assertEquals(ShelfStyle.GRID, shelfStyle("grid", 1))
        assertEquals(ShelfStyle.COVER, shelfStyle("cover", 1))
    }
}
