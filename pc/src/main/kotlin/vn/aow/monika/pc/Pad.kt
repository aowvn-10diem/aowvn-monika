package vn.aow.monika.pc

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Nút tay cầm dùng trong giao diện. Trong game thì RetroArch tự đọc tay cầm, trừ game Java ([JavaPad]). */
enum class Pad(internal val mask: Int) {
    UP(0x0001), DOWN(0x0002), LEFT(0x0004), RIGHT(0x0008), LB(0x0100), RB(0x0200), A(0x1000), B(0x2000),

    /** Chỉ dùng trong game Java. */
    X(0x4000), Y(0x8000), START(0x0010), BACK(0x0020), LT(0), RT(0);

    val isDirection get() = this <= RIGHT
}

/** @param buttons bit theo XInput. @param x, y cần trái, từ -32768 tới 32767, y dương là lên. @param lt, rt cò, từ 0 tới 255. */
data class PadState(val buttons: Int, val x: Int, val y: Int, val lt: Int = 0, val rt: Int = 0) {
    val held: Set<Pad> get() = buildSet {
        Pad.entries.filterTo(this) { buttons and it.mask != 0 }
        if (y > STICK) add(Pad.UP)
        if (y < -STICK) add(Pad.DOWN)
        if (x < -STICK) add(Pad.LEFT)
        if (x > STICK) add(Pad.RIGHT)
        if (lt > TRIGGER) add(Pad.LT)
        if (rt > TRIGGER) add(Pad.RT)
    }

    private companion object {
        const val STICK = 18_000
        const val TRIGGER = 60
    }
}

/** Đổi trạng thái giữ nút thành từng lần bấm; giữ hướng thì lặp lại như bàn phím. */
class PadPresses {
    private var before: Set<Pad>? = null
    private var repeatAt = Long.MAX_VALUE

    /** Quên trạng thái cũ. Nút còn đang giữ lúc quay lại app (vd. vừa thoát game) không bị tính là một lần bấm mới. */
    fun reset() { before = null }

    fun next(held: Set<Pad>, now: Long): List<Pad> {
        val old = before
        before = held
        if (old == null) { repeatAt = Long.MAX_VALUE; return emptyList() }
        val fresh = held - old
        val direction = held.filter { it.isDirection }
        if (fresh.any { it.isDirection }) repeatAt = now + FIRST_REPEAT
        if (direction.isEmpty()) repeatAt = Long.MAX_VALUE
        if (now < repeatAt) return fresh.toList()
        repeatAt = now + NEXT_REPEAT
        return (fresh + direction).toList()
    }

    private companion object {
        const val FIRST_REPEAT = 400L
        const val NEXT_REPEAT = 110L
    }
}

/**
 * Đọc tay cầm khi [active] (cửa sổ đang được chọn và không ở trong game). Cổng trống chỉ dò mỗi 3 giây
 * vì Windows dò cổng trống rất chậm.
 */
suspend fun watchPads(active: () -> Boolean, onConnected: (Boolean) -> Unit, onPress: (Pad) -> Unit) {
    val presses = PadPresses()
    var ports = emptyList<Int>()
    var lookAt = 0L
    while (true) {
        val now = System.nanoTime() / 1_000_000
        if (!active()) {
            presses.reset()
            delay(200)
            continue
        }
        val scan = now >= lookAt
        val states = withContext(Dispatchers.IO) { (if (scan) (0..3).toList() else ports).mapNotNull { p -> Windows.pad(p)?.let { p to it } } }
        if (scan) lookAt = now + 3_000
        if (states.map { it.first } != ports) {
            ports = states.map { it.first }
            presses.reset()
            onConnected(ports.isNotEmpty())
        }
        if (ports.isNotEmpty()) presses.next(states.flatMapTo(HashSet()) { it.second.held }, now).forEach(onPress)
        delay(if (ports.isEmpty()) 500 else 16)
    }
}
