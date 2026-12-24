/*
 * Aow Monika: giao diện tay cầm người chơi tự làm, áp lên bàn phím ảo J2ME (docs/dac-ta/GIAO-DIEN-TAY-CAM.md).
 * `:j2me` không phụ thuộc `:app` nên `:app` nạp gói rồi đưa hình vào đây. Chỉ đổi cách vẽ, không đổi vị trí hay mã phím.
 */
package ru.playsoftware.j2meloader;

import android.graphics.drawable.Drawable;

import androidx.annotation.Nullable;

public final class AowPadSkin {
	private AowPadSkin() {
	}

	/** Hình một phím: ảnh/màu lúc thường, lúc nhấn, màu chữ. `outlined` = chữ nằm trên ảnh, cần viền tối để nền nào cũng đọc được. */
	public static final class Face {
		public final Drawable normal;
		public final Drawable pressed;
		public final int ink;
		public final boolean outlined;

		public Face(Drawable normal, Drawable pressed, int ink, boolean outlined) {
			this.normal = normal;
			this.pressed = pressed;
			this.ink = ink;
			this.outlined = outlined;
		}
	}

	public interface Skin {
		/** null = phím này giữ hình mặc định. */
		@Nullable
		Face face(int keyCode);

		/** Nền quanh game và dưới phím; null = mặt máy mặc định. */
		@Nullable
		Drawable backdrop(boolean landscape);
	}

	private static volatile Skin current;
	private static volatile Runnable listener;

	@Nullable
	public static Skin get() {
		return current;
	}

	public static void set(@Nullable Skin skin) {
		current = skin;
		Runnable l = listener;
		if (l != null) l.run();
	}

	/** Bàn phím đăng ký để vẽ lại khi gói nạp xong (có thể được gọi từ luồng nền). */
	public static void setListener(@Nullable Runnable l) {
		listener = l;
	}
}
