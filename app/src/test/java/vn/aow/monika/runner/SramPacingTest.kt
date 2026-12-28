package vn.aow.monika.runner

import org.junit.Assert.assertEquals
import org.junit.Test

class SramPacingTest {
    private val slow = SramPacing.SLOW_NANOS + 1

    @Test fun chupNhanhThiGiuNhip() {
        assertEquals(5_000L, SramPacing.next(5_000L, SramPacing.SLOW_NANOS))
    }

    @Test fun chupChamThiGianGapDoiToiTran() {
        val waits = generateSequence(5_000L) { SramPacing.next(it, slow) }.take(6).toList()
        assertEquals(listOf(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L), waits)
    }

    @Test fun nhanhLaiThiRutDanVeNhipGoc() {
        val waits = generateSequence(60_000L) { SramPacing.next(it, 0L) }.take(6).toList()
        assertEquals(listOf(60_000L, 30_000L, 15_000L, 7_500L, 5_000L, 5_000L), waits)
    }
}
