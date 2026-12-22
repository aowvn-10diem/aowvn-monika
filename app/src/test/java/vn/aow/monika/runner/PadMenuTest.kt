package vn.aow.monika.runner

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import vn.aow.monika.runner.PadMenu.Route

class PadMenuTest {
    private var open = false
    private var pending: Pair<Runnable, Long>? = null
    private val menu = PadMenu({ open }, { open = true }, { r, ms -> pending = r to ms }, { r -> if (pending?.first === r) pending = null })

    private fun down(code: Int, repeat: Int = 0) = menu.onKey(code, KeyEvent.ACTION_DOWN, repeat)
    private fun up(code: Int) = menu.onKey(code, KeyEvent.ACTION_UP)
    private fun fire() = pending?.let { pending = null; it.first.run() }

    private val select = KeyEvent.KEYCODE_BUTTON_SELECT
    private val start = KeyEvent.KEYCODE_BUTTON_START
    private val a = KeyEvent.KEYCODE_BUTTON_A
    private val b = KeyEvent.KEYCODE_BUTTON_B
    private val mode = KeyEvent.KEYCODE_BUTTON_MODE

    @Test fun selectOrStartAloneGoesToTheGame() {
        for (code in listOf(select, start)) {
            assertEquals(Route.GAME, down(code))
            assertNull(pending)
            assertEquals(Route.GAME, up(code))
        }
    }

    @Test fun holdingSelectAndStartOpensTheMenu() {
        assertEquals(Route.GAME, down(select))
        assertEquals(Route.GAME, down(start))
        assertEquals(PadMenu.HOLD_MS, pending!!.second)
        val scheduled = pending
        down(start, repeat = 1) // phím giữ tự lặp: không được hẹn lại
        assertEquals(scheduled, pending)
        assertEquals(false, open)
        fire()
        assertEquals(true, open)
        // Nhả sau khi menu mở: không vào game.
        assertEquals(Route.SWALLOW, up(select))
        assertEquals(Route.SWALLOW, up(start))
    }

    @Test fun releasingEarlyCancels() {
        down(select); down(start); up(select)
        assertNull(pending)
        assertEquals(false, open)
    }

    @Test fun modeOpensAndClosesWithoutReachingTheGame() {
        assertEquals(Route.SWALLOW, down(mode))
        assertEquals(true, open)
        assertEquals(Route.SWALLOW, up(mode)) // lần nhả của cú mở không được đóng ngay
        assertEquals(Route.SWALLOW, down(mode))
        assertEquals(Route.BACK, up(mode))
    }

    @Test fun openMenuTakesDpadAAndBAndSwallowsTheRest() {
        open = true
        assertEquals(Route.UI, down(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(Route.UI, up(KeyEvent.KEYCODE_DPAD_DOWN))
        assertEquals(Route.CLICK, down(a))
        assertEquals(Route.CLICK, up(a))
        assertEquals(Route.SWALLOW, down(b))
        assertEquals(Route.BACK, up(b))
        for (code in listOf(KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_BUTTON_L1, select, start)) {
            assertEquals(Route.SWALLOW, down(code))
            assertEquals(Route.SWALLOW, up(code))
        }
    }

    @Test fun releaseOfAKeyThatStraddlesTheMenuNeverLeaks() {
        down(a) // nhấn lúc chơi
        open = true
        assertEquals(Route.SWALLOW, down(a, repeat = 1))
        assertEquals(Route.SWALLOW, up(a)) // không thành cú chọn trong menu
        down(b)
        open = false // menu đóng trước khi nhả
        assertEquals(Route.BACK, up(b))
    }

    @Test fun keyStillHeldAfterTheMenuClosesNeverSticksInTheGame() {
        val dpad = KeyEvent.KEYCODE_DPAD_RIGHT
        open = true
        down(dpad)
        open = false // chạm nền đóng menu khi vẫn giữ phím
        assertEquals(Route.SWALLOW, down(dpad, repeat = 1))
        assertEquals(Route.UI, up(dpad)) // lần nhả cũng không vào game
        assertEquals(Route.GAME, down(dpad))
        assertEquals(Route.GAME, up(dpad))
    }

    @Test fun freshPressAfterALostReleaseGoesToTheGame() {
        open = true
        down(a)
        open = false
        assertEquals(Route.GAME, down(a))
        assertEquals(Route.GAME, up(a))
    }

    @Test fun hatGivesOneKeyPerDirectionChange() {
        assertEquals(KeyEvent.KEYCODE_DPAD_DOWN, menu.hatKey(0f, 1f))
        assertNull(menu.hatKey(0f, 1f))
        assertNull(menu.hatKey(0f, 0f))
        assertEquals(KeyEvent.KEYCODE_DPAD_LEFT, menu.hatKey(-1f, 0f))
    }
}
