package vn.aow.monika.pc

/**
 * Số đo của một ván: khoảng cách giữa hai hình liền nhau trên màn, và hình nằm chờ bao lâu từ lúc lõi vẽ xong tới lúc Monika vẽ ra.
 * Ghi một dòng vào cuối nhật ký lần chơi, nên máy người chơi bị giật thì đọc nhật ký là biết chậm ở khâu nào. Mỗi số chỉ tốn một ô đếm.
 */
class PlayStats {
    /** Đếm theo nấc 0,25 ms tới 250 ms. */
    private class Spread {
        private val bins = IntArray(1000)
        private var count = 0
        private var longest = 0.0

        fun add(ms: Double) { bins[(ms * 4).toInt().coerceIn(0, bins.lastIndex)]++; count++; if (ms > longest) longest = ms }

        fun at(part: Double): Double {
            var left = (count * part).toInt()
            for (i in bins.indices) { left -= bins[i]; if (left < 0) return i / 4.0 }
            return bins.size / 4.0
        }

        override fun toString() = if (count == 0) "không đo" else "giữa ${at(0.5)} ms, 95% dưới ${at(0.95)} ms, 99% dưới ${at(0.99)} ms, lâu nhất ${"%.1f".format(java.util.Locale.ROOT, longest)} ms"
    }

    private val gaps = Spread()
    private val waits = Spread()
    private var came = 0
    private var drawn = 0
    private var last = 0L

    @Synchronized fun arrived() { came++ }

    /** [stamp] là [stampOf] lúc lõi vẽ xong; 0 là không biết. */
    @Synchronized fun drawn(stamp: Int, now: Long = System.nanoTime()) {
        drawn++
        if (last != 0L) gaps.add((now - last) / 1e6)
        last = now
        if (stamp != 0) waits.add((stampOf(now) - stamp and 0xFFFF) * UNIT / 1e6)
    }

    /** Game dừng: khoảng nghỉ không tính là giật. */
    @Synchronized fun rest() { last = 0 }

    @Synchronized override fun toString() = if (drawn < 2) "nhận $came hình, chưa đủ để đo" else "nhận $came hình, vẽ $drawn; cách nhau: $gaps; chờ vẽ: $waits"

    companion object {
        private const val UNIT = 16_000L

        /** Giờ của máy gói trong 16 bit, mỗi nấc 16 micro giây; khung.c ghi cùng cách vào đầu mỗi hình. */
        fun stampOf(nano: Long) = (nano / UNIT and 0xFFFF).toInt()
    }
}
