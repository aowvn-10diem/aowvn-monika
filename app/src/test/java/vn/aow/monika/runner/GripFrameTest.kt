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

    /** 3DS (Citra khai 0,8333) và NDS đổi được bố cục hai màn → luôn giữ kiểu đè. */
    @Test fun dualScreenSystemsKeepKeysOnTop() {
        assertFalse(GripFrame.allows(PadLayout.NDS))
        assertFalse(GripFrame.allows(PadLayout.N3DS))
        assertTrue(GripFrame.allows(PadLayout.PS))
    }

    @Test fun keysNeverLeaveTheGripArea() {
        val area = IntSize(160, 220)
        val pad = IntSize(150, 200)
        assertEquals(Offset(5f, -10f), GripFrame.keepInside(Offset(80f, -90f), pad, 1f, area))
        assertEquals(Offset(-3f, 4f), GripFrame.keepInside(Offset(-3f, 4f), pad, 1f, area))
        assertEquals(Offset.Zero, GripFrame.keepInside(Offset(80f, 90f), pad, 1.2f, area))
    }
}
