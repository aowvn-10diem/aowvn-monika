package vn.aow.monika

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import vn.aow.monika.library.BoxArts
import vn.aow.monika.library.GameInfoResolver
import vn.aow.monika.library.NameIndex

/** Khớp tên game ↔ tên ảnh bìa libretro-thumbnails (danh sách thật NDS + GBA). */
class BoxArtMatchTest {
    private fun list(n: String) = javaClass.getResource("/boxarts-$n.txt")!!.readText().lines().filter { it.isNotBlank() }
    private val nds = list("nds")
    private val gba = list("gba")

    private fun check(expect: String, names: List<String>, arts: List<String>) {
        val hit = BoxArts.best(names, arts)
        assert(hit != null && hit.contains(expect, ignoreCase = true)) { "$names → $hit (mong: $expect)" }
    }

    @Test fun realNames() {
        check("HeartGold Version (USA)", listOf("0001", "POKEMON HeartGold Version"), nds)
        check("Mario Kart DS", listOf("Mario Kart DS"), nds)
        check("New Super Mario Bros", listOf("New Super Mario Bros"), nds)
        check("Chrono Trigger", listOf("chrono_trigger"), nds)
        check("Castlevania - Dawn of Sorrow", listOf("Castlevania Dawn of Sorrow"), nds)
        check("Emerald Version (USA, Europe)", listOf("Pokemon Emerald"), gba)
        check("Minish Cap", listOf("zelda minish cap"), gba)
        check("FireRed Version (USA)", listOf("Pokemon Fire Red"), gba)
    }

    @Test fun noGuessing() {
        assertNull(BoxArts.best(listOf("Game của tôi"), nds))
        assertNull(BoxArts.best(listOf("0001"), nds))
    }

    /** Danh sách tách sẵn (dùng lại cho cả thư viện) phải cho đúng kết quả như danh sách thường. */
    @Test fun preparedListGivesTheSameAnswer() {
        val ready = NameIndex(nds)
        assertEquals(nds, ready)
        for (i in nds.indices step 97) {
            val name = nds[i].substringBefore(" (")
            for (q in listOf(name, name.replace(" ", ""), name.drop(1), name.uppercase().replace(' ', '_')))
                assertEquals(q, BoxArts.best(listOf(q), nds), BoxArts.best(listOf(q), ready))
        }
    }

    @Test fun oneOrTwoTyposStillMatchButDigitsMustNot() {
        assertTrue(GameInfoResolver.score("Pokemon Plantium", "Pokemon Platinum") > 0.9)
        assertTrue(GameInfoResolver.score("Megaman Zero", "Mega Man Zero") > 0.9)
        assertEquals(0.0, GameInfoResolver.score("Fantasy12345", "Fantasy12346"), 0.0)
    }
}
