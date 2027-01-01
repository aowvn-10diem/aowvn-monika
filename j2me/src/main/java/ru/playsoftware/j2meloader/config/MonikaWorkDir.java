package ru.playsoftware.j2meloader.config;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Environment;

import java.io.File;
import java.io.IOException;

/**
 * Aow Monika: chọn thư mục làm việc của game Java (bản đã chuyển đổi, save RMS, cấu hình).
 * Mặc định là thư mục chung ở gốc bộ nhớ như J2ME Loader, save còn khi gỡ app. Người chơi chưa cho quyền tệp (hoặc bản
 * Google Play, vốn không xin quyền đó) thì không tạo được thư mục này, nên dùng thư mục riêng của app để vẫn chơi được.
 */
public final class MonikaWorkDir {
	private static final String PRIVATE_DIR = "j2me";

	private MonikaWorkDir() {
	}

	public static File pick(Context context, String folder) {
		File shared = new File(Environment.getExternalStorageDirectory(), folder);
		File own = context.getExternalFilesDir(PRIVATE_DIR);
		if (own == null) return shared;
		// Đã chơi bằng thư mục riêng thì ở lại đó, kẻo cấp quyền xong save "biến mất"; thư mục chung có sẵn game thì vẫn ưu tiên.
		boolean stayPrivate = hasGames(own) && !hasGames(shared);
		return !stayPrivate && canWrite(context, shared) ? shared : own;
	}

	private static boolean hasGames(File dir) {
		String[] games = new File(dir, "converted").list();
		return games != null && games.length > 0;
	}

	/** Thử ghi thật khi thư mục đã có: Android 11+ báo canWrite() đúng cả khi app không tạo được tệp. */
	private static boolean canWrite(Context context, File dir) {
		if (!dir.isDirectory()) {
			return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
					? Environment.isExternalStorageManager()
					: context.checkCallingOrSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
		}
		try {
			File probe = File.createTempFile("thu", ".tmp", dir);
			//noinspection ResultOfMethodCallIgnored
			probe.delete();
			return true;
		} catch (IOException | SecurityException e) {
			return false;
		}
	}
}
