/*
 * Aow Monika: hãm game Java khi người chơi rời màn chơi.
 * pauseApp() chỉ là lời nhắn: rất nhiều game bỏ qua và vòng lặp vẽ vẫn chạy hết tốc lực dưới nền, làm nóng máy
 * và có thể bị Android tắt vì dùng quá nhiều tài nguyên. Ở nền, mỗi lần vẽ phải chờ tối đa BACKGROUND_FRAME_MS.
 * Luôn là chờ có hạn (không dừng hẳn) để game còn chạy tới chỗ lưu và thoát, không bao giờ khóa chết.
 * Lớp thuần Java, không phụ thuộc Android → AowBackgroundTest kiểm bằng JUnit.
 */
package ru.playsoftware.j2meloader;

public final class AowBackground {
	/** Thời gian chờ mỗi khung khi ở nền: khoảng 5 khung/giây. */
	static final long BACKGROUND_FRAME_MS = 200;

	private static final Object LOCK = new Object();
	private static boolean background;

	private AowBackground() {
	}

	/** Người chơi rời màn (true) hoặc quay lại, hay game đang thoát (false). Quay lại thì khung đang chờ chạy tiếp ngay. */
	public static void setBackground(boolean value) {
		synchronized (LOCK) {
			background = value;
			LOCK.notifyAll();
		}
	}

	/** Gọi ở mỗi lần game đòi vẽ, trên luồng của game; đang chơi thì trả về ngay. Không gọi trên luồng giao diện. */
	public static void throttleFrame() {
		synchronized (LOCK) {
			if (!background) return;
			long end = System.nanoTime() + BACKGROUND_FRAME_MS * 1_000_000L;
			while (background) {
				long left = (end - System.nanoTime()) / 1_000_000L;
				if (left <= 0) return;
				try {
					LOCK.wait(left);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt(); // game tự xử lý lệnh ngắt của nó
					return;
				}
			}
		}
	}
}
