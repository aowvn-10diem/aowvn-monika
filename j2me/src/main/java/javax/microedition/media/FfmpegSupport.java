/*
 * Aow Monika (V212): dò xem bản đang chạy có mobile-ffmpeg không.
 *
 * mobile-ffmpeg chưa có bản .so căn trang 16 KB mà Google Play bắt buộc, nên bản Play không đóng gói
 * (compileOnly ở :j2me, chỉ app bản GitHub thêm vào). Lớp này không gọi API Android để chạy được test JUnit thường.
 *
 * Licensed under the Apache License, Version 2.0 (cùng giấy phép với J2ME Loader).
 */
package javax.microedition.media;

final class FfmpegSupport {
	/** Lớp khởi tạo của mobile-ffmpeg: khối static của nó nạp các .so, nên thiếu lớp hoặc thiếu .so đều lộ ra ở đây. */
	static final String ENTRY_CLASS = "com.arthenica.mobileffmpeg.Config";

	private static boolean checked;
	private static Throwable failure;

	private FfmpegSupport() {
	}

	/**
	 * Lỗi khi nạp FFmpeg, hoặc {@code null} nếu dùng được. Chỉ dò một lần cho cả tiến trình.
	 */
	static synchronized Throwable failure() {
		if (!checked) {
			failure = probe(ENTRY_CLASS, FfmpegSupport.class.getClassLoader());
			checked = true;
		}
		return failure;
	}

	/**
	 * Nạp và khởi tạo {@code className}. Trả về lỗi gặp phải (thiếu lớp, thiếu .so, khối static hỏng),
	 * hoặc {@code null} nếu nạp được. Không nuốt lỗi: người gọi ghi lỗi trả về vào log.
	 */
	static Throwable probe(String className, ClassLoader loader) {
		try {
			Class.forName(className, true, loader);
			return null;
		} catch (ClassNotFoundException | LinkageError e) {
			return e;
		}
	}
}
