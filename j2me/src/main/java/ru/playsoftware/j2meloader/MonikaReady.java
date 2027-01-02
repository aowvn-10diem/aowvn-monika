/*
 * Aow Monika: nhớ game Java đã chuẩn bị xong nằm ở đâu. Lần sau bấm Chơi vào thẳng màn chơi, khỏi dựng màn chuẩn bị,
 * đọc lại manifest và tra danh sách game đã cài (các việc đó chỉ cần khi file game mới hoặc đã đổi).
 */
package ru.playsoftware.j2meloader;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

import androidx.annotation.Nullable;

import java.io.File;

import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.Font;
import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;
import javax.microedition.lcdui.keyboard.VirtualKeyboard;
import javax.microedition.m3g.Graphics3D;
import javax.microedition.rms.RecordStore;
import javax.microedition.shell.MicroActivity;

import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.ProfilesManager;
import ru.playsoftware.j2meloader.util.Constants;

public final class MonikaReady {
	/** Đường dẫn file game, gửi kèm Intent mở màn chuẩn bị. */
	public static final String EXTRA_SOURCE = "monika_source";
	private static final String PREFS = "monika_j2me_ready";
	private static final String LAST_PLAYED = "last_played";

	private MonikaReady() {
	}

	/** Gọi khi màn chuẩn bị sắp chạy [installed] (thư mục game đã chuyển đổi) cho file [source]. */
	public static void remember(Context context, @Nullable String source, String title, String installed) {
		if (source == null) return;
		prefs(context).edit().putString(source, stamp(new File(source)) + "\n" + installed + "\n" + title).putLong(LAST_PLAYED, System.currentTimeMillis()).apply();
	}

	/** Làm sẵn ở luồng nền trong tiến trình sắp chạy game Java: nạp các lớp nặng và đọc thử một cấu hình game. */
	public static void warm(Context context) {
		for (Class<?> heavy : new Class<?>[]{MicroActivity.class, VirtualKeyboard.class, Canvas.class, Graphics.class, Image.class,
				Font.class, RecordStore.class, Graphics3D.class}) {
			try {
				Class.forName(heavy.getName(), false, heavy.getClassLoader()); // không khởi tạo: có lớp cần luồng giao diện
			} catch (ClassNotFoundException | LinkageError e) {
				android.util.Log.w("MonikaReady", "warm " + heavy.getSimpleName(), e);
			}
		}
		for (Object saved : prefs(context).getAll().values()) {
			String[] parts = saved instanceof String ? ((String) saved).split("\n", 3) : new String[0];
			if (parts.length != 3) continue;
			File installed = new File(parts[1]);
			ProfilesManager.loadConfig(new File(installed.getParentFile().getParent() + Config.MIDLET_CONFIGS_DIR + installed.getName()));
			return;
		}
	}

	/** Lần gần nhất mở một game Java (giờ máy, ms); 0 khi chưa mở game nào. */
	public static long lastPlayed(Context context) {
		return prefs(context).getLong(LAST_PLAYED, 0);
	}

	/** Intent vào thẳng màn chơi; null khi file game mới, đã đổi, hoặc bản chuyển đổi không còn đủ. */
	@Nullable
	public static Intent intentFor(Context context, File source) {
		String saved = prefs(context).getString(source.getPath(), null);
		String[] parts = saved == null ? new String[0] : saved.split("\n", 3);
		if (parts.length != 3 || !source.isFile() || !parts[0].equals(stamp(source))) return null;
		File installed = new File(parts[1]);
		File converted = installed.getParentFile();
		if (converted == null || converted.getParentFile() == null) return null;
		boolean playable = new File(installed, Config.MIDLET_MANIFEST_FILE).isFile()
				&& (new File(installed, Config.MIDLET_DEX_ARCH).isFile() || new File(installed, Config.MIDLET_DEX_FILE).isFile())
				&& new File(converted.getParentFile(), Config.MIDLET_CONFIGS_DIR + installed.getName() + Config.MIDLET_CONFIG_FILE).isFile();
		if (!playable) return null;
		prefs(context).edit().putLong(LAST_PLAYED, System.currentTimeMillis()).apply();
		return new Intent(Intent.ACTION_DEFAULT, Uri.parse(parts[1]), context, MicroActivity.class)
				.putExtra(Constants.KEY_MIDLET_NAME, parts[2]);
	}

	private static String stamp(File file) {
		return file.lastModified() + ":" + file.length();
	}

	private static SharedPreferences prefs(Context context) {
		return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
	}
}
