package vn.aow.monika.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Mở app: Trang chủ, Thư viện, màn chào cùng hỏi danh sách game thì chỉ quét một lượt. */
class SharedRunTest {
    @Test(timeout = 20_000) fun cungHoiMotLucThiChiLamMotLan() {
        val runs = AtomicInteger()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val shared = SharedRun { started.countDown(); release.await(); runs.incrementAndGet() }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val first = pool.submit<Int> { shared.get() }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            val others = List(3) { pool.submit<Int> { shared.get() } }
            Thread.sleep(300) // cho ba luồng kia vào chờ
            release.countDown()
            assertEquals(listOf(1, 1, 1, 1), (others + first).map { it.get(5, TimeUnit.SECONDS) })
        } finally { pool.shutdownNow() }
    }

    @Test fun xongRoiThiLanSauLamLai() {
        val runs = AtomicInteger()
        val shared = SharedRun { runs.incrementAndGet() }
        assertEquals(1, shared.get())
        assertEquals(2, shared.get())
    }

    @Test fun loiDuocNemNguyenVaKhongKetLai() {
        val runs = AtomicInteger()
        val shared = SharedRun { if (runs.incrementAndGet() == 1) throw IOException("hỏng") else 7 }
        assertEquals("hỏng", assertThrows(IOException::class.java) { shared.get() }.message)
        assertEquals(7, shared.get())
    }
}
