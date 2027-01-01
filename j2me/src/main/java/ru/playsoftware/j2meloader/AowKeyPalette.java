/*
 * Aow Monika: màu bàn phím ảo J2ME kiểu "Máy cầm tay Monika" (docs/dac-ta/BO-NUT-KIEU-B.md).
 * Mặt máy kem và chữ trùng `controlSurface`/`controlInk`, dải cam-hồng trùng `primaryGradient()` của app; màu mặt phím trùng ảnh
 * `res/drawable/monika_key*`. `AowKeyPaletteTest` ở module app giữ các bên khớp nhau và kiểm tương phản chữ/nền ≥ 4.5:1.
 * Chỉ là số, không phụ thuộc Android → kiểm bằng JUnit thường.
 */
package ru.playsoftware.j2meloader;

public final class AowKeyPalette {
	private AowKeyPalette() {
	}

	/** Nền quanh khung game. */
	public static final int SURROUND = 0xFF141315;
	/** Mặt máy màu kem (`controlSurface`), cũng là màu chữ trên phím than. */
	public static final int DECK = 0xFFF7F2EC;
	/** Mực (`controlInk`): chữ trên phím cam-hồng. */
	public static final int INK = 0xFF181719;
	public static final int KEY_FACE = 0xFF29272A;
	public static final int KEY_FACE_PRESSED = 0xFF3D3A40;
	public static final int SUNRISE_START = 0xFFFFB052;
	public static final int SUNRISE_MID = 0xFFFF7F78;
	public static final int SUNRISE_END = 0xFFE95CC8;
	/** Đầu tối nhất của dải phím OK đang nhấn. */
	public static final int SUNRISE_PRESSED_END = 0xFFF27ED6;
	/** Chiều cao ảnh phím (viewport) và tâm mặt phím trong ảnh lúc thường / lúc lún. */
	public static final float ART_HEIGHT = 78;
	public static final float ART_FACE_HEIGHT = 65;
	public static final float ART_CENTER = 35.5f;
	public static final float ART_CENTER_PRESSED = 39.5f;

	/**
	 * Độ đục của mặt phím khi vẽ (0–255). Luôn đục hoàn toàn: bàn phím Monika nằm ngoài khung game, và alpha < 255 làm màu mặt phím
	 * trộn với nền (gradient cam/tím hoặc nền sáng) nên tương phản chữ/mặt phím tụt dưới 4.5:1 (V85c, Luna Ultra). Độ mờ tuỳ chọn
	 * `vkAlpha` của người chơi không áp cho phím kiểu Monika.
	 */
	public static final int FACE_ALPHA = 0xFF;

	/**
	 * Phím kiểu Monika (mặt đục, bỏ qua `vkAlpha`) có đang áp dụng không. MỘT điều kiện cho cả bộ vẽ ({@code VirtualKeyboard.paintsAowKeys})
	 * và khóa thanh "Độ mờ" trong Cài đặt game, để màn hình không hứa "luôn đục" khi bộ vẽ thực ra vẫn theo `vkAlpha`.
	 * Hình chữ nhật dùng nét vẽ gốc (có alpha) nên không tính (V85c, Luna Ultra/Haiku-2).
	 * @param monikaStyle cờ {@code VirtualKeyboard.MONIKA_STYLE}; @param monikaKeyboard kiểu bàn phím là Monika; @param rectShape hình phím là chữ nhật.
	 */
	public static boolean opaqueKeys(boolean monikaStyle, boolean monikaKeyboard, boolean rectShape) {
		return monikaStyle && monikaKeyboard && !rectShape;
	}

	/**
	 * Có vẽ bàn phím ảo không. Bản gốc J2ME Loader ẩn hẳn bàn phím khi `vkAlpha` = 0 (độ mờ 0 = vô hình). Phím kiểu Monika luôn đục
	 * ([FACE_ALPHA]) và bỏ qua `vkAlpha`, nên phải luôn được vẽ: nếu không, `vkAlpha` = 0 làm bàn phím Monika biến mất (V85c, PM 11/10).
	 * @param editing đang ở chế độ sửa bố cục phím; @param aowKeys đang dùng phím kiểu Monika (không áp `vkAlpha`).
	 */
	public static boolean keysVisible(boolean editing, int vkAlpha, boolean aowKeys) {
		return editing || vkAlpha > 0 || aowKeys;
	}

	/** Màu mặt phím để chọn màu chữ và kiểm tương phản. Phím OK là dải cam-hồng → lấy đầu tối nhất. */
	public static int face(boolean primary, boolean pressed) {
		if (primary) return pressed ? SUNRISE_PRESSED_END : SUNRISE_END;
		return pressed ? KEY_FACE_PRESSED : KEY_FACE;
	}

	/** Nhãn: kem trên phím than, mực trên phím cam-hồng. */
	public static int label(boolean primary, boolean pressed) {
		return primary ? INK : DECK;
	}

	/** Chữ phụ (ABC dưới số): phím thường trộn 80 % nhãn + 20 % mặt phím, ra màu đục (không dùng alpha) và vẫn ≥ 4.5:1; phím OK dùng nhãn đầy đủ. */
	public static int subLabel(boolean primary, boolean pressed) {
		if (primary) return label(true, pressed); // phím OK không có chữ phụ; giữ nguyên nhãn đầy đủ cho đạt tương phản
		return blend(label(primary, pressed), face(primary, pressed), 0.8f);
	}

	/** Màu `fg` phủ lên `bg` với độ đục `alpha` (0–255) → màu đục, như khi vẽ lên canvas. */
	public static int composite(int fg, int bg, int alpha) {
		return blend(fg, bg, alpha / 255f);
	}

	/** `weight` phần của `a` + phần còn lại của `b` (RGB, bỏ alpha), làm tròn; kết quả đục hoàn toàn. */
	static int blend(int a, int b, float weight) {
		int r = Math.round(((a >> 16) & 0xFF) * weight + ((b >> 16) & 0xFF) * (1 - weight));
		int g = Math.round(((a >> 8) & 0xFF) * weight + ((b >> 8) & 0xFF) * (1 - weight));
		int bl = Math.round((a & 0xFF) * weight + (b & 0xFF) * (1 - weight));
		return 0xFF000000 | (r << 16) | (g << 8) | bl;
	}

	/** Tỉ lệ tương phản WCAG giữa hai màu đục. */
	public static double contrast(int a, int b) {
		double la = luminance(a), lb = luminance(b);
		return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
	}

	private static double luminance(int c) {
		return 0.2126 * channel((c >> 16) & 0xFF) + 0.7152 * channel((c >> 8) & 0xFF) + 0.0722 * channel(c & 0xFF);
	}

	private static double channel(int v) {
		double s = v / 255.0;
		return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
	}
}
