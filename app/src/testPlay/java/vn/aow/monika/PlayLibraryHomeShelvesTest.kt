package vn.aow.monika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.config.SystemDef
import vn.aow.monika.library.Game
import vn.aow.monika.ui.screens.FEW_GAMES
import vn.aow.monika.ui.screens.UNPLAYED_TITLE
import vn.aow.monika.ui.screens.extensionLine
import vn.aow.monika.ui.screens.playHomeShelves
import vn.aow.monika.ui.screens.playSystemCards
import java.io.File

/** Bản Play, Thư viện là trang chủ: chọn kệ và thẻ hệ máy (không cần Android). */
class PlayLibraryHomeShelvesTest {
    private val nds = SystemDef("nds", "Nintendo DS", "libretro", extensions = listOf("nds"))
    private val gba = SystemDef("gba", "Game Boy Advance", "libretro", extensions = listOf("GBA", "gba"))
    private val rpg = SystemDef("rpgmv", "RPG Maker MV/MZ", "web")
    private fun game(name: String, system: SystemDef?) = Game(File("/k/$name"), name, system, File("/k/$name/a"))

    @Test fun fewGamesHaveNoShelves() {
        val games = (1..FEW_GAMES).map { game("g$it", if (it % 2 == 0) nds else gba) }
        assertEquals(emptyList<Any>(), playHomeShelves(games) { 0L })
    }

    @Test fun manyGamesShowSystemShelvesThenUnplayed() {
        val games = listOf(game("a", nds), game("b", gba), game("c", nds), game("d", nds), game("e", gba))
        val played = mapOf(games[0].key to 5L)
        val shelves = playHomeShelves(games) { played[it] ?: 0L }
        // Hệ nhiều game đứng trước; kệ "chưa chơi" luôn ở cuối và không có game đã chơi.
        assertEquals(listOf("Nintendo DS", "Game Boy Advance", UNPLAYED_TITLE), shelves.map { it.title })
        assertEquals(listOf("a", "c", "d"), shelves[0].games.map { it.name })
        assertEquals(listOf("b", "c", "d", "e"), shelves.last().games.map { it.name })
    }

    @Test fun oneSystemOrNothingPlayedAddsNoDuplicateShelf() {
        val games = (1..5).map { game("g$it", gba) }
        assertTrue("một hệ, chưa chơi game nào: kệ chỉ lặp lại lưới", playHomeShelves(games) { 0L }.isEmpty())
        val played = playHomeShelves(games) { if (it == games[1].key) 1L else 0L }
        assertEquals(listOf(UNPLAYED_TITLE), played.map { it.title })
        assertEquals(4, played[0].games.size)
    }

    @Test fun unplayedSkipsUnrecognisedLockedAndCleanedGames() {
        val games = listOf(
            game("a", nds), game("b", gba), game("lạ", null),
            game("khóa", nds).copy(locked = true), game("dọn", gba).copy(evicted = true),
        )
        val shelves = playHomeShelves(games) { if (it == games[0].key) 1L else 0L }
        assertEquals(listOf("b"), shelves.first { it.title == UNPLAYED_TITLE }.games.map { it.name })
    }

    @Test fun systemCardsComeFromCatalogExtensions() {
        val cards = playSystemCards(listOf(nds, gba, rpg))
        assertEquals(listOf("Nintendo DS", "Game Boy Advance", "RPG Maker MV/MZ"), cards.map { it.name })
        assertEquals(listOf("gba"), cards[1].extensions)
        assertEquals(".nds", extensionLine(cards[0].extensions, listOf("zip")))
        assertEquals("Thư mục game nén .zip .rar .7z", extensionLine(cards[2].extensions, listOf("zip", "rar", "7z")))
    }
}
