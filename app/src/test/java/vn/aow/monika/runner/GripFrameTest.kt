package vn.aow.monika.runner

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GripFrameTest {
    private fun grip(aspect: Float, w: Int = 844, h: Int = 390, cutout: Int = 0) = GripFrame.gripPx(w, h, 1f, cutout, aspect)

    @Test fun game4by3FitsBetweenGripsUnshrunk() {
        assertEquals(162, grip(4f / 3f))
        assertTrue(844 - 2 * grip(4f / 3f) >= 390 * 4 / 3)
    }

    @Test fun gbaShrinksLittle() = assertEquals(GripFrame.MIN_DP, grip(3f / 2f))

    @Test fun wideGamesKeepKeysOnTop() {
        assertEquals(0, grip(480f / 272f))
        assertEquals(0, grip(8f / 3f))
    }

    @Test fun shortPhoneHasNoRoom() = assertEquals(0, grip(4f / 3f, w = 640, h = 360))

    @Test fun cutoutWidensBothGrips() {
        assertEquals(205, grip(10f / 9f, cutout = 40))
        assertEquals(150 + 40, grip(3f / 2f, w = 915, h = 390, cutout = 40))
    }

    @Test fun portraitNeverHasGrips() = assertEquals(0, grip(4f / 3f, w = 390, h = 844))

    /** NDS luôn giữ kiểu đè; 3DS chỉ có tay cầm khi hai màn xếp chồng (bố cục mặc định của lõi). */
    @Test fun dualScreenSystems() {
        assertFalse(GripFrame.allows(PadLayout.NDS))
        assertTrue(GripFrame.allows(PadLayout.N3DS, GripFrame.isStacked(null)))
        assertTrue(GripFrame.allows(PadLayout.N3DS, GripFrame.isStacked("Default Top-Bottom Screen")))
        listOf("Single Screen Only", "Large Screen, Small Screen", "Side by Side").forEach {
            assertFalse(it, GripFrame.allows(PadLayout.N3DS, GripFrame.isStacked(it)))
        }
        assertTrue(GripFrame.allows(PadLayout.PS))
    }

    private fun land(layout: PadLayout, aspect: Float, visible: Boolean, stacked: Boolean = true) =
        GameFrame.landscape(851, 393, 1f, 0, layout, aspect, visible, null, stacked)

    @Test fun n3dsLandscapeGetsGripsWithoutShrinking() {
        val box = land(PadLayout.N3DS, 400f / 480f, true)
        assertTrue(box.grip >= GripFrame.MIN_DP)
        assertEquals(393, box.height)
        assertTrue(box.width >= 393 * 400 / 480)
    }

    /** Bố cục 3DS khác mặc định: không tay cầm, nhường dải đáy cho nút ẩn/hiện phím. */
    @Test fun otherN3dsLayoutsLeaveRoomForTheToggle() {
        val box = land(PadLayout.N3DS, 400f / 480f, true, stacked = false)
        assertEquals(0, box.grip)
        assertEquals(393 - GameFrame.CORNER_BOTTOM_DP, box.height)
    }

    @Test fun hiddenKeysGiveTheWholeScreenBack() {
        for (layout in PadLayout.entries) for (aspect in listOf(DsFrame.ASPECT * 4f, 480f / 272f, 4f / 3f)) for (stacked in listOf(true, false))
            assertEquals("$layout $aspect", GameFrame.Box(0, 0, 851, 393), land(layout, aspect, visible = false, stacked = stacked))
    }

    private fun n3ds(w: Int, h: Int, inset: Int = 0, visible: Boolean = true) =
        GameFrame.portrait(w, h, 1f, inset, PadLayout.N3DS, 400f / 480f, false, null, visible)

    @Test fun n3dsPortraitShrinksAtMostTenPercent() {
        for ((w, h) in listOf(393 to 851, 360 to 640, 360 to 800, 412 to 915, 600 to 800, 384 to 854)) for (inset in listOf(0, 30, 40)) {
            val full = n3ds(w, h, inset, visible = false).height
            val shown = n3ds(w, h, inset).height
            assertTrue("$w x $h: $shown / $full", shown <= full && shown >= full * .9f - 1)
        }
        // Máy cao đủ chỗ thì không thu.
        assertEquals(n3ds(412, 915, visible = false), n3ds(412, 915))
    }

    private fun nds(w: Int, h: Int, visible: Boolean = true, overlay: Boolean = true) =
        GameFrame.portrait(w, h, 1f, 30, PadLayout.NDS, DsFrame.ASPECT, overlay, null, visible)

    @Test fun ndsPortraitMakesRoomForTheKeys() {
        for ((w, h) in listOf(393 to 851, 360 to 640, 360 to 800, 412 to 915, 384 to 854)) {
            val full = nds(w, h, visible = false)
            val shown = nds(w, h)
            assertTrue("$w x $h: ${shown.height} / ${full.height}", shown.height <= full.height && shown.height >= full.height * .75f - 1)
            if (h >= 800) assertTrue("$w x $h: phím còn đè lên hình", shown.top + shown.height <= h - GameFrame.NDS_PAD_DP)
        }
        // Ẩn phím: hai màn rộng hết bề ngang như trước.
        assertEquals((412 / DsFrame.ASPECT).toInt(), nds(412, 915, visible = false).height)
    }

    @Test fun keysNeverLeaveTheGripArea() {
        val area = IntSize(160, 220)
        val pad = IntSize(150, 200)
        assertEquals(Offset(5f, -10f), GripFrame.keepInside(Offset(80f, -90f), pad, 1f, area))
        assertEquals(Offset(-3f, 4f), GripFrame.keepInside(Offset(-3f, 4f), pad, 1f, area))
        assertEquals(Offset.Zero, GripFrame.keepInside(Offset(80f, 90f), pad, 1.2f, area))
    }
}
