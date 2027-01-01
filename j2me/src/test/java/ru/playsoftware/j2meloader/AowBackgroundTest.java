/*
 * Aow Monika: test hãm game Java khi rời màn chơi (JUnit thường, không cần Android).
 */
package ru.playsoftware.j2meloader;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.After;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class AowBackgroundTest {
	@After
	public void reset() {
		AowBackground.setBackground(false);
	}

	/** Đang chơi: không được làm chậm khung hình nào. */
	@Test(timeout = 10_000)
	public void dangChoiThiKhongCho() {
		long start = System.nanoTime();
		for (int i = 0; i < 1000; i++) AowBackground.throttleFrame();
		assertTrue(ms(start) < AowBackground.BACKGROUND_FRAME_MS);
	}

	/** Game bỏ qua pauseApp và vẽ liên tục: ở nền chỉ còn vài khung mỗi giây thay vì hàng triệu vòng. */
	@Test(timeout = 20_000)
	public void vongVeLienTucBiHamKhiONen() throws Exception {
		AtomicInteger frames = new AtomicInteger();
		AtomicBoolean run = new AtomicBoolean(true);
		AowBackground.setBackground(true);
		Thread game = new Thread(() -> {
			while (run.get()) {
				AowBackground.throttleFrame();
				frames.incrementAndGet();
			}
		});
		game.start();
		Thread.sleep(1000);
		int seen = frames.get();
		run.set(false);
		game.join();
		assertTrue("vẫn phải chạy tiếp được, thấy " + seen, seen >= 1);
		assertTrue("phải bị hãm, thấy " + seen, seen <= 1000 / AowBackground.BACKGROUND_FRAME_MS + 1);
	}

	/** Quay lại game thì khung đang chờ chạy ngay; khung sau không chờ nữa. */
	@Test(timeout = 10_000)
	public void quayLaiThiChayNgay() throws Exception {
		AowBackground.setBackground(true);
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch done = new CountDownLatch(1);
		new Thread(() -> {
			started.countDown();
			for (int i = 0; i < 100; i++) AowBackground.throttleFrame(); // ở nền sẽ mất 20 giây
			done.countDown();
		}).start();
		assertTrue(started.await(2, TimeUnit.SECONDS));
		AowBackground.setBackground(false);
		assertTrue(done.await(2, TimeUnit.SECONDS));
	}

	/** Game ngắt luồng của nó để thoát: không nuốt lệnh ngắt. */
	@Test(timeout = 10_000)
	public void giuLenhNgatCuaGame() throws Exception {
		AowBackground.setBackground(true);
		AtomicBoolean kept = new AtomicBoolean();
		Thread game = new Thread(() -> {
			AowBackground.throttleFrame();
			kept.set(Thread.currentThread().isInterrupted());
		});
		game.start();
		game.interrupt();
		game.join();
		assertTrue(kept.get());
		assertFalse(Thread.currentThread().isInterrupted());
	}

	private static long ms(long start) {
		return (System.nanoTime() - start) / 1_000_000L;
	}
}
