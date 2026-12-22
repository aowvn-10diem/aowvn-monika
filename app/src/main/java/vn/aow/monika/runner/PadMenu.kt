package vn.aow.monika.runner

import android.view.InputDevice
import android.view.KeyEvent
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import vn.aow.monika.Prefs

const val PAD_MENU_HINT = "Giữ Select + Start để mở menu"

/** Nhắc cách mở menu, đúng một lần trên máy; đợi thông báo khác hiện xong để không bị đè mất. */
suspend fun showPadMenuHint(ui: InGameState, prefs: Prefs) {
    while (ui.toast != null) delay(500)
    if (prefs.padMenuHintShown) return
    prefs.padMenuHintShown = true
    ui.toast = PAD_MENU_HINT
    delay(4_000)
    if (ui.toast == PAD_MENU_HINT) ui.toast = null
}

/**
 * Tay cầm mở và điều khiển menu trong game. Thuần logic (hẹn giờ do nơi gọi cấp) nên test được trên JVM.
 * - Giữ Select + Start [HOLD_MS] hoặc bấm Mode/Home → mở menu. Bấm riêng Select, Start vẫn vào game.
 * - Menu đang mở ([active]): D-pad chuyển ô, A chọn, B đóng; không phím nào lọt vào game.
 */
class PadMenu(
    private val active: () -> Boolean,
    private val open: () -> Unit,
    private val post: (Runnable, Long) -> Unit,
    private val remove: (Runnable) -> Unit,
) {
    /** Phím đi đâu: vào game, vào giao diện nguyên bản, thành phím chọn, lùi một bước, hay bỏ. */
    enum class Route { GAME, UI, CLICK, BACK, SWALLOW }

    private val combo = HashSet<Int>()
    /** Phím nhấn xuống lúc menu đang mở: lúc nhả cũng không được vào game. */
    private val uiKeys = HashSet<Int>()
    private val timer = Runnable { if (!active()) open() }
    private var hat: Int? = null

    fun onKey(keyCode: Int, action: Int, repeat: Int = 0): Route {
        val down = action == KeyEvent.ACTION_DOWN
        if (keyCode == KeyEvent.KEYCODE_BUTTON_SELECT || keyCode == KeyEvent.KEYCODE_BUTTON_START) {
            if (!down) {
                combo -= keyCode
                remove(timer)
            } else if (combo.add(keyCode) && combo.size == 2 && !active()) {
                post(timer, HOLD_MS)
            }
        }
        if (!down && uiKeys.remove(keyCode)) return route(keyCode, down)
        if (active()) {
            if (!down || repeat > 0 && keyCode !in uiKeys) return Route.SWALLOW
            uiKeys += keyCode
            return route(keyCode, down)
        }
        // Menu đóng khi phím nhấn lúc menu mở vẫn giữ: lần lặp không được vào game vì lần nhả cũng không vào.
        if (down && keyCode in uiKeys) {
            if (repeat > 0) return Route.SWALLOW
            uiKeys -= keyCode // nhấn mới (lần nhả trước bị mất) thì vào game bình thường
        }
        if (keyCode == KeyEvent.KEYCODE_BUTTON_MODE) {
            if (down && repeat == 0) open()
            return Route.SWALLOW
        }
        return Route.GAME
    }

    private fun route(keyCode: Int, down: Boolean): Route = when (keyCode) {
        in KeyEvent.KEYCODE_DPAD_UP..KeyEvent.KEYCODE_DPAD_RIGHT -> Route.UI
        KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> Route.CLICK
        KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BUTTON_MODE -> if (down) Route.SWALLOW else Route.BACK
        else -> Route.SWALLOW
    }

    /** D-pad dạng hat: trả phím hướng khi vừa đổi sang một hướng mới. Gọi cả khi menu đóng để nhớ trạng thái. */
    fun hatKey(x: Float, y: Float): Int? {
        val now = when {
            y.roundToInt() < 0 -> KeyEvent.KEYCODE_DPAD_UP
            y.roundToInt() > 0 -> KeyEvent.KEYCODE_DPAD_DOWN
            x.roundToInt() < 0 -> KeyEvent.KEYCODE_DPAD_LEFT
            x.roundToInt() > 0 -> KeyEvent.KEYCODE_DPAD_RIGHT
            else -> null
        }
        val changed = now != hat
        hat = now
        return now.takeIf { changed }
    }

    /** Rời màn hoặc rút tay cầm: bỏ hẹn giờ và quên phím đang giữ. */
    fun reset() {
        remove(timer)
        combo.clear()
        uiKeys.clear()
        hat = null
    }

    companion object {
        const val HOLD_MS = 500L

        /** Nút A thành phím chọn mà ô giao diện hiểu. */
        fun clickOf(e: KeyEvent): KeyEvent = KeyEvent(
            e.downTime, e.eventTime, e.action, KeyEvent.KEYCODE_DPAD_CENTER, e.repeatCount,
            e.metaState, e.deviceId, e.scanCode, e.flags, InputDevice.SOURCE_DPAD,
        )

        /** Một lần nhấn rồi nhả phím hướng (cho D-pad dạng hat). */
        fun tap(keyCode: Int, send: (KeyEvent) -> Unit) {
            send(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            send(KeyEvent(KeyEvent.ACTION_UP, keyCode))
        }
    }
}
