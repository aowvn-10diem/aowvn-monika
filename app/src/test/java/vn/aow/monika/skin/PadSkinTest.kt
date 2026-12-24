package vn.aow.monika.skin

import org.junit.Assert.*
import org.junit.Test

class PadSkinTest {
    @Test fun placeSurvivesOtherScreenShapes() {
        val p = PxRect(100f, 1500f, 200f, 200f).place(1080, 2400)
        assertEquals(PxRect(100f, 1500f, 200f, 200f).left, p.px(1080, 2400).left, .01f)
        val other = p.px(1080, 1920)
        // Màn thấp hơn: nút vẫn vuông, cùng cỡ, chỉ dịch theo tỉ lệ chiều cao.
        assertEquals(200f, other.width, .01f); assertEquals(200f, other.height, .01f)
        assertEquals(1600f / 2400 * 1920, other.top + 100, .01f)
    }

    @Test fun scalingKeepsShapeAndLimits() {
        val p = Place(.5f, .5f, .2f, .1f)
        assertEquals(2f, p.scaled(1.7f, .05f).let { it.w / it.h }, .001f)
        assertEquals(.05f, p.scaled(0f, .05f).h, .001f)
        assertEquals(Place.MAX, p.scaled(1000f, .05f).w, .001f)
        assertEquals(p, p.scaled(Float.NaN, .05f))
    }

    @Test fun roundTrip() {
        val skin = PadSkin(name = "Rồng lửa", images = mapOf("a" to "a-0.png", "a:down" to "a-1.png"), colors = mapOf("*" to "#112233"),
            plain = setOf("a"), views = mapOf("gba/doc" to PadView(mapOf("a" to Place(.8f, .7f, .2f, .2f)), background = "nen-2.jpg")))
        assertEquals(skin, PadSkin.decode(skin.encode()))
        assertEquals(setOf("a-0.png", "a-1.png", "nen-2.jpg"), skin.files)
    }

    @Test fun badDataIsDropped() {
        val s = PadSkin.decode("""{"name":"  ","images":{"a":"../x.png","B B":"a.png","b":"b.png"},"colors":{"*":"red","a":"#GG0000"},
            "views":{"gba/doc":{"places":{"a":{"x":9,"y":-3,"w":0,"h":99}},"background":"/etc/passwd"},"x/y/z":{}},"la":1}""")
        assertEquals(PadSkin.DEFAULT_NAME, s.name)
        assertEquals(mapOf("b" to "b.png"), s.images)
        assertTrue(s.colors.isEmpty())
        assertEquals(setOf("gba/doc"), s.views.keys)
        assertEquals(Place(1f, 0f, Place.MIN, Place.MAX), s.views.getValue("gba/doc").places["a"])
        assertNull(s.views.getValue("gba/doc").background)
    }

    @Test fun newerFormatIsRefused() {
        assertTrue(assertThrows(SkinException::class.java) { PadSkin.decode("""{"format":99}""") }.message!!.contains("mới hơn"))
        assertThrows(SkinException::class.java) { PadSkin.decode("không phải json") }
    }

    @Test fun commonBackdropFillsSystemsWithoutOne() {
        val bg = PadView(backgroundColor = "#101010")
        val own = PadView(mapOf("a" to Place(.5f, .5f, .2f, .2f)), board = true)
        val skin = PadSkin(views = mapOf("*/doc" to bg, "gba/doc" to own))
        assertEquals("#101010", skin.view("nds", false)!!.backgroundColor)
        assertEquals(own.places, skin.view("gba", false)!!.places)
        assertFalse(skin.view("gba", false)!!.board)
        assertNull(skin.view("gba", true))
    }

    // ---- Cắt bộ nút AI ----

    private val magenta = 0xFFFF00FF.toInt()

    /** Vẽ 9 hình tròn lệch tâm nhẹ trên nền [key]. */
    private fun sheet(size: Int, key: Int, shift: Int = 0, skip: Int = -1): IntArray {
        val px = IntArray(size * size) { key }
        for (i in 0 until 9) {
            if (i == skip) continue
            val cx = size / 6 + i % 3 * size / 3 + shift
            val cy = size / 6 + i / 3 * size / 3 - shift
            val r = size / 10
            for (y in cy - r..cy + r) for (x in cx - r..cx + r)
                if ((x - cx) * (x - cx) + (y - cy) * (y - cy) <= r * r) px[y * size + x] = 0xFF000000.toInt() or (0x202020 + i * 0x101010)
        }
        return px
    }

    @Test fun cutsNinePiecesEvenWhenDrifted() {
        val pieces = SheetCutter.cut(300, 300, sheet(300, magenta, shift = 12))
        assertEquals(SheetCutter.CELLS.toSet(), pieces.keys)
        val p = pieces.getValue(PadIds.FACE_TOP)
        assertEquals(61, p.width); assertEquals(61, p.height)
        assertEquals(0, p.pixels[0] ushr 24)
        assertEquals(0xFF000000.toInt() or (0x202020 + 3 * 0x101010), p.pixels[30 * 61 + 30])
    }

    @Test fun backdropColorMayDriftFromMagenta() {
        assertEquals(9, SheetCutter.cut(300, 300, sheet(300, 0xFFE815DC.toInt())).size)
    }

    @Test fun emptyCellIsReportedMissing() {
        assertEquals(SheetCutter.CELLS.toSet() - SheetCutter.CELLS[4], SheetCutter.cut(300, 300, sheet(300, magenta, skip = 4)).keys)
    }

    @Test fun backdropColorInsideAButtonStays() {
        val px = sheet(300, magenta)
        for (y in 145..155) for (x in 145..155) px[y * 300 + x] = magenta
        val p = SheetCutter.cut(300, 300, px).getValue(PadIds.FACE_LEFT)
        assertEquals(255, p.pixels[(p.height / 2) * p.width + p.width / 2] ushr 24)
    }

    @Test fun photoWithoutBackdropGivesNothing() {
        assertTrue(SheetCutter.cut(300, 300, IntArray(90_000) { 0xFF000000.toInt() or (it * 7919 and 0xFFFFFF) }).size < 5)
    }
}
