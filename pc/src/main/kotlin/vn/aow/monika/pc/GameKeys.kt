package vn.aow.monika.pc

import androidx.compose.ui.input.key.Key
import java.io.File

/** Nút của máy chơi game, theo số thứ tự của libretro. [key] là tên trong tệp cấu hình của RetroArch, [usual] là phím mặc định ở đó. */
enum class GameButton(val key: String, internal val usual: String) {
    B("b", "z"), Y("y", "a"), SELECT("select", "rshift"), START("start", "enter"), UP("up", "up"), DOWN("down", "down"), LEFT("left", "left"), RIGHT("right", "right"),
    A("a", "x"), X("x", "s"), L("l", "q"), R("r", "w"), L2("l2", "nul"), R2("r2", "nul"), L3("l3", "nul"), R3("r3", "nul");

    val mask: Int get() = 1 shl ordinal
}

/** Phím bàn phím nào là nút nào. Người chơi từng đổi phím trong RetroArch thì ở đây cũng theo. */
class GameKeys(private val map: Map<Key, Int>) {
    fun maskOf(key: Key): Int = map[key] ?: 0

    companion object {
        /** Phím của game Java, xem bảng "Trong game Java" ở SettingsScreen.kt. */
        val PHONE: Map<Key, PhoneKey> = mapOf(
            Key.DirectionUp to PhoneKey.UP, Key.DirectionDown to PhoneKey.DOWN, Key.DirectionLeft to PhoneKey.LEFT, Key.DirectionRight to PhoneKey.RIGHT,
            Key.Enter to PhoneKey.FIRE, Key.NumPadEnter to PhoneKey.FIRE, Key.Q to PhoneKey.SOFT_LEFT, Key.W to PhoneKey.SOFT_RIGHT,
            Key.E to PhoneKey.STAR, Key.R to PhoneKey.POUND, Key.Backspace to PhoneKey.CLEAR,
            Key.Zero to PhoneKey.NUM0, Key.One to PhoneKey.NUM1, Key.Two to PhoneKey.NUM2, Key.Three to PhoneKey.NUM3, Key.Four to PhoneKey.NUM4,
            Key.Five to PhoneKey.NUM5, Key.Six to PhoneKey.NUM6, Key.Seven to PhoneKey.NUM7, Key.Eight to PhoneKey.NUM8, Key.Nine to PhoneKey.NUM9,
            // Cụm phím số xếp theo vị trí trên điện thoại: hàng trên cùng là 1, 2, 3.
            Key.NumPad0 to PhoneKey.NUM0, Key.NumPad7 to PhoneKey.NUM1, Key.NumPad8 to PhoneKey.NUM2, Key.NumPad9 to PhoneKey.NUM3, Key.NumPad4 to PhoneKey.NUM4,
            Key.NumPad5 to PhoneKey.NUM5, Key.NumPad6 to PhoneKey.NUM6, Key.NumPad1 to PhoneKey.NUM7, Key.NumPad2 to PhoneKey.NUM8, Key.NumPad3 to PhoneKey.NUM9,
        )

        val PHONE_PAD: Map<Pad, PhoneKey> = mapOf(
            Pad.UP to PhoneKey.UP, Pad.DOWN to PhoneKey.DOWN, Pad.LEFT to PhoneKey.LEFT, Pad.RIGHT to PhoneKey.RIGHT, Pad.A to PhoneKey.FIRE, Pad.B to PhoneKey.NUM0,
            Pad.X to PhoneKey.NUM7, Pad.Y to PhoneKey.NUM9, Pad.LB to PhoneKey.NUM1, Pad.RB to PhoneKey.NUM3, Pad.LT to PhoneKey.STAR, Pad.RT to PhoneKey.POUND,
            Pad.BACK to PhoneKey.SOFT_LEFT, Pad.START to PhoneKey.SOFT_RIGHT,
        )

        fun load(config: File): GameKeys = parse(if (config.isFile) runCatching { config.readText() }.getOrDefault("") else "")

        internal fun parse(config: String): GameKeys {
            val mine = LINE.findAll(config).associate { it.groupValues[1] to it.groupValues[2].lowercase() }
            val map = HashMap<Key, Int>()
            for (button in GameButton.entries) {
                val key = NAMES[mine[button.key] ?: button.usual] ?: continue
                map.merge(key, button.mask, Int::or)
            }
            return GameKeys(map)
        }

        private val LINE = Regex("""^\s*input_player1_([a-z0-9]+)\s*=\s*"?([^"\r\n]+?)"?\s*$""", RegexOption.MULTILINE)

        /** Tên phím của RetroArch. Phím lạ thì bỏ qua: nút đó chỉ bấm được bằng tay cầm. */
        private val NAMES: Map<String, Key> = buildMap {
            listOf(
                Key.A, Key.B, Key.C, Key.D, Key.E, Key.F, Key.G, Key.H, Key.I, Key.J, Key.K, Key.L, Key.M, Key.N, Key.O, Key.P, Key.Q, Key.R, Key.S, Key.T,
                Key.U, Key.V, Key.W, Key.X, Key.Y, Key.Z,
            ).forEachIndexed { i, k -> put(('a' + i).toString(), k) }
            listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine).forEachIndexed { i, k -> put("num$i", k) }
            listOf(Key.NumPad0, Key.NumPad1, Key.NumPad2, Key.NumPad3, Key.NumPad4, Key.NumPad5, Key.NumPad6, Key.NumPad7, Key.NumPad8, Key.NumPad9)
                .forEachIndexed { i, k -> put("keypad$i", k) }
            putAll(
                mapOf(
                    "up" to Key.DirectionUp, "down" to Key.DirectionDown, "left" to Key.DirectionLeft, "right" to Key.DirectionRight,
                    "enter" to Key.Enter, "kp_enter" to Key.NumPadEnter, "space" to Key.Spacebar, "tab" to Key.Tab, "backspace" to Key.Backspace,
                    "shift" to Key.ShiftLeft, "rshift" to Key.ShiftRight, "ctrl" to Key.CtrlLeft, "rctrl" to Key.CtrlRight, "alt" to Key.AltLeft, "ralt" to Key.AltRight,
                    "insert" to Key.Insert, "del" to Key.Delete, "home" to Key.MoveHome, "end" to Key.MoveEnd, "pageup" to Key.PageUp, "pagedown" to Key.PageDown,
                    "comma" to Key.Comma, "period" to Key.Period, "semicolon" to Key.Semicolon, "quote" to Key.Apostrophe, "slash" to Key.Slash, "backslash" to Key.Backslash,
                    "leftbracket" to Key.LeftBracket, "rightbracket" to Key.RightBracket, "minus" to Key.Minus, "equals" to Key.Equals, "tilde" to Key.Grave,
                    "add" to Key.NumPadAdd, "subtract" to Key.NumPadSubtract, "multiply" to Key.NumPadMultiply, "divide" to Key.NumPadDivide, "kp_period" to Key.NumPadDot,
                    "capslock" to Key.CapsLock,
                ),
            )
        }
    }
}
