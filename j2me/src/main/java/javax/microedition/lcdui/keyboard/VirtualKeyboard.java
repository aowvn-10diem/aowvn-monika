/*
 * Copyright 2012 Kulikov Dmitriy
 * Copyright 2017-2021 Nikita Shakarun
 * Copyright 2019-2023 Yury Kharchenko
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package javax.microedition.lcdui.keyboard;

import static javax.microedition.lcdui.keyboard.KeyMapper.SE_KEY_SPECIAL_GAMING_A;
import static javax.microedition.lcdui.keyboard.KeyMapper.SE_KEY_SPECIAL_GAMING_B;

import android.graphics.PointF;
import android.graphics.RectF;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.View;

import androidx.annotation.NonNull;

import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.util.Arrays;

import javax.microedition.lcdui.Canvas;
import javax.microedition.lcdui.graphics.CanvasWrapper;
import javax.microedition.lcdui.overlay.Overlay;
import javax.microedition.shell.MicroActivity;
import javax.microedition.util.ContextHolder;
import ru.playsoftware.j2meloader.AowKeyPalette;
import ru.playsoftware.j2meloader.J2meRuntime;
import ru.playsoftware.j2meloader.R;
import ru.playsoftware.j2meloader.AowLandscapePad;
import ru.playsoftware.j2meloader.AowMonikaKeypad;
import ru.playsoftware.j2meloader.AowPadSkin;

import ru.playsoftware.j2meloader.config.Config;
import ru.playsoftware.j2meloader.config.ProfileModel;
import ru.playsoftware.j2meloader.config.ProfilesManager;

public class VirtualKeyboard implements Overlay, Runnable {
	private static final String TAG = VirtualKeyboard.class.getSimpleName();

	private static final String ARROW_LEFT = "←";
	private static final String ARROW_UP = "↑";
	private static final String ARROW_RIGHT = "→";
	private static final String ARROW_DOWN = "↓";
	private static final String ARROW_UP_LEFT = "↖";
	private static final String ARROW_UP_RIGHT = "↗";
	private static final String ARROW_DOWN_LEFT = "↙";
	private static final String ARROW_DOWN_RIGHT = "↘";

	private static final int LAYOUT_SIGNATURE = 0x564B4C00;
	private static final int LAYOUT_VERSION = 3;
	public static final int LAYOUT_EOF = -1;
	public static final int LAYOUT_KEYS = 0;
	public static final int LAYOUT_SCALES = 1;
	@SuppressWarnings("unused")
	public static final int LAYOUT_COLORS = 2;
	public static final int LAYOUT_TYPE = 3;

	private static final int SHAPE_OVAL = 0;
	public static final int SHAPE_RECT = 1;
	public static final int SHAPE_ROUND_RECT = 2;

	public static final int TYPE_CUSTOM = 0;
	private static final int TYPE_PHONE = 1;
	private static final int TYPE_PHONE_ARROWS = 2;
	private static final int TYPE_NUM_ARR = 3;
	private static final int TYPE_ARR_NUM = 4;
	private static final int TYPE_NUMBERS = 5;
	private static final int TYPE_ARROWS = 6;
	/** Aow Monika: bàn phím kiểu điện thoại chia 2 nửa — trái bàn số 3×4, phải L ↑ R / ← OK → / ↓ (mặc định). */
	public static final int TYPE_MONIKA = 7;
	private static final float MONIKA_KEY_SCALE_Y = 0.78f;

	private static final float PHONE_KEY_ROWS = 5;
	private static final float PHONE_KEY_SCALE_X = 2.0f;
	private static final float PHONE_KEY_SCALE_Y = 0.75f;
	private static final long[] REPEAT_INTERVALS = {200, 400, 128, 128, 128, 128, 128};

	private static final int SCREEN = -1;
	private static final int KEY_NUM1 = 0;
	private static final int KEY_NUM2 = 1;
	private static final int KEY_NUM3 = 2;
	private static final int KEY_NUM4 = 3;
	private static final int KEY_NUM5 = 4;
	private static final int KEY_NUM6 = 5;
	private static final int KEY_NUM7 = 6;
	private static final int KEY_NUM8 = 7;
	private static final int KEY_NUM9 = 8;
	private static final int KEY_NUM0 = 9;
	private static final int KEY_STAR = 10;
	private static final int KEY_POUND = 11;
	private static final int KEY_SOFT_LEFT = 12;
	private static final int KEY_SOFT_RIGHT = 13;
	private static final int KEY_D = 14;
	private static final int KEY_C = 15;
	private static final int KEY_UP_LEFT = 16;
	private static final int KEY_UP = 17;
	private static final int KEY_UP_RIGHT = 18;
	private static final int KEY_LEFT = 19;
	private static final int KEY_RIGHT = 20;
	private static final int KEY_DOWN_LEFT = 21;
	private static final int KEY_DOWN = 22;
	private static final int KEY_DOWN_RIGHT = 23;
	private static final int KEY_FIRE = 24;
	private static final int KEY_A = 25;
	private static final int KEY_B = 26;
	private static final int KEY_MENU = 27;
	private static final int KEYBOARD_SIZE = 28;

	private static final float SCALE_SNAP_RADIUS = 0.05f;

	private static final int FEEDBACK_DURATION = 50;

	/** Aow Monika: vẽ phím theo hệ thiết kế Monika (khối, kính mờ, nhấn = gradient cam hồng). */
	public static boolean MONIKA_STYLE = true;
	private static final int MONIKA_ACCENT = 0xFF7F78;
	private static final int[] MONIKA_GRADIENT = {0xFFFFB052, 0xFFFF7F78, 0xFFE95CC8};
	private static final float[] MONIKA_GRADIENT_STOPS = {0f, 0.5f, 1f};

	private final float[] keyScales = {
			1, 1,
			1, 1,
			1, 1,
			1, 1,
			1, 1,
			1, 1,
	};
	private final int[][] keyScaleGroups = {{
			KEY_UP_LEFT,
			KEY_UP,
			KEY_UP_RIGHT,
			KEY_LEFT,
			KEY_RIGHT,
			KEY_DOWN_LEFT,
			KEY_DOWN,
			KEY_DOWN_RIGHT
	}, {
			KEY_SOFT_LEFT,
			KEY_SOFT_RIGHT
	}, {
			KEY_A,
			KEY_B,
			KEY_C,
			KEY_D,
	}, {
			KEY_NUM1,
			KEY_NUM2,
			KEY_NUM3,
			KEY_NUM4,
			KEY_NUM5,
			KEY_NUM6,
			KEY_NUM7,
			KEY_NUM8,
			KEY_NUM9,
			KEY_NUM0,
			KEY_STAR,
			KEY_POUND
	}, {
			KEY_FIRE
	}, {
			KEY_MENU
	}};
	private final VirtualKey[] keypad = new VirtualKey[KEYBOARD_SIZE];
	// the average user usually has no more than 10 fingers...
	private final AowMonikaKeypad.Presses presses = new AowMonikaKeypad.Presses();
	// V185: hộp chạm làm sẵn sau mỗi lần bố trí, để tìm phím trúng không phụ thuộc thứ tự mảng.
	private final AowMonikaKeypad.Box[] hitBoxes = new AowMonikaKeypad.Box[KEYBOARD_SIZE];
	private final boolean[] hitVisible = new boolean[KEYBOARD_SIZE];
	private final int[] snapStack = new int[KEYBOARD_SIZE];

	private final Handler handler;
	private final File saveFile;
	private final ProfileModel settings;
	private final RectF virtualScreen = new RectF();

	private Canvas target;
	private View overlayView;
	private boolean obscuresVirtualScreen;
	private boolean visible = true;
	/** Aow Monika (V162): người chơi/tay cầm ẩn hẳn bàn phím — không vẽ, không nhận chạm. */
	private boolean userHidden;
	private int layoutEditMode = LAYOUT_EOF;
	private int editedIndex;
	private float offsetX;
	private float offsetY;
	private float prevScaleX;
	private float prevScaleY;
	private RectF screen;
	private float keySize =
			Math.min(ContextHolder.getDisplayWidth(), ContextHolder.getDisplayHeight()) / 6.0f;
	private float snapRadius;
	private int layoutVariant;

	/** Người chơi có bật hiệu ứng khi nhấn không (app chính quyết định; đọc lúc mở game). */
	private final boolean pressEffects = readPressEffects();
	private final android.graphics.drawable.Drawable[] keyArt = new android.graphics.drawable.Drawable[4];

	private static boolean readPressEffects() {
		J2meRuntime.MenuPresenter presenter = J2meRuntime.menuPresenter;
		return presenter == null || presenter.pressEffects(ContextHolder.getAppContext());
	}

	private android.graphics.drawable.Drawable keyArt(boolean primary, boolean pressed) {
		int index = (primary ? 2 : 0) + (pressed ? 1 : 0);
		if (keyArt[index] == null) {
			keyArt[index] = ContextHolder.getAppContext().getDrawable(MONIKA_KEY_ART[index]);
		}
		return keyArt[index];
	}

	public VirtualKeyboard(ProfileModel settings) {
		this.settings = settings;
		this.saveFile = new File(settings.dir + Config.MIDLET_KEY_LAYOUT_FILE);

		for (int i = KEY_NUM1; i < 9; i++) {
			keypad[i] = new VirtualKey(AowMonikaKeypad.digitKeyCode(i + 1), Integer.toString(1 + i));
		}

		keypad[KEY_NUM0] = new VirtualKey(Canvas.KEY_NUM0, "0");
		keypad[KEY_STAR] = new VirtualKey(Canvas.KEY_STAR, "*");
		keypad[KEY_POUND] = new VirtualKey(Canvas.KEY_POUND, "#");

		keypad[KEY_SOFT_LEFT] = new VirtualKey(Canvas.KEY_SOFT_LEFT, "L");
		keypad[KEY_SOFT_RIGHT] = new VirtualKey(Canvas.KEY_SOFT_RIGHT, "R");

		keypad[KEY_A] = new VirtualKey(SE_KEY_SPECIAL_GAMING_A, "A");
		keypad[KEY_B] = new VirtualKey(SE_KEY_SPECIAL_GAMING_B, "B");
		keypad[KEY_C] = new VirtualKey(Canvas.KEY_END, "C");
		keypad[KEY_D] = new VirtualKey(Canvas.KEY_SEND, "D");

		keypad[KEY_UP_LEFT] = new DualKey(Canvas.KEY_UP, Canvas.KEY_LEFT, ARROW_UP_LEFT);
		keypad[KEY_UP] = new VirtualKey(Canvas.KEY_UP, ARROW_UP);
		keypad[KEY_UP_RIGHT] = new DualKey(Canvas.KEY_UP, Canvas.KEY_RIGHT, ARROW_UP_RIGHT);

		keypad[KEY_LEFT] = new VirtualKey(Canvas.KEY_LEFT, ARROW_LEFT);
		keypad[KEY_RIGHT] = new VirtualKey(Canvas.KEY_RIGHT, ARROW_RIGHT);

		keypad[KEY_DOWN_LEFT] = new DualKey(Canvas.KEY_DOWN, Canvas.KEY_LEFT, ARROW_DOWN_LEFT);
		keypad[KEY_DOWN] = new VirtualKey(Canvas.KEY_DOWN, ARROW_DOWN);
		keypad[KEY_DOWN_RIGHT] = new DualKey(Canvas.KEY_DOWN, Canvas.KEY_RIGHT, ARROW_DOWN_RIGHT);

		keypad[KEY_FIRE] = new VirtualKey(Canvas.KEY_FIRE, "F");
		keypad[KEY_MENU] = new MenuKey();

		layoutVariant = readLayoutType();

		if (layoutVariant == -1) {
			layoutVariant = settings.vkType;
			if (layoutVariant == TYPE_CUSTOM) {
				layoutVariant = TYPE_NUM_ARR;
			}
		}
		resetLayout(layoutVariant);
		if (layoutVariant == TYPE_CUSTOM) {
			try {
				readLayout();
			} catch (IOException e) {
				e.printStackTrace();
				resetLayout(TYPE_NUM_ARR);
				layoutVariant = TYPE_NUM_ARR;
				saveLayout();
			}
		}
		HandlerThread thread = new HandlerThread("MidletVirtualKeyboard");
		thread.start();
		handler = new Handler(thread.getLooper());
	}

	public void onLayoutChanged(int variant) {
		if (variant == TYPE_CUSTOM && isPhone()) {
			float min = screen.width();
			float max = screen.height();
			if (min > max) {
				float tmp = max;
				max = min;
				min = tmp;
			}

			float oldSize = min / 6.0f;
			float newSize = Math.min(oldSize, max / 12.0f);
			float s = oldSize / newSize;
			for (int i = 0; i < keyScales.length; i++) {
				keyScales[i] *= s;
			}
		}
		layoutVariant = variant;
		saveLayout();
		if (target != null && target.isShown()) {
			target.updateSize();
		}
	}

	private void resetLayout(int variant) {
		switch (variant) {
			case TYPE_MONIKA -> {
				// Aow Monika: 6 cột đều nhau (mỗi phím rộng 1/6 màn), 4 hàng dưới khung game.
				for (int j = 0, len = keyScales.length; j < len;) {
					keyScales[j++] = 1.0f;
					keyScales[j++] = MONIKA_KEY_SCALE_Y;
				}
				// Nửa trái: bàn số điện thoại.
				setSnap(KEY_STAR, SCREEN, RectSnap.INT_SOUTHWEST, true);
				setSnap(KEY_NUM0, KEY_STAR, RectSnap.EXT_EAST, true);
				setSnap(KEY_POUND, KEY_NUM0, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM7, KEY_STAR, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM8, KEY_NUM0, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM9, KEY_POUND, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM4, KEY_NUM7, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM5, KEY_NUM8, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM6, KEY_NUM9, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM1, KEY_NUM4, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM2, KEY_NUM5, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM3, KEY_NUM6, RectSnap.EXT_NORTH, true);
				if (monikaLandscape) {
					// Máy ngang: cụm mũi tên dạt hẳn sang mép phải, game ở giữa 2 cụm phím.
					setSnap(KEY_MENU, SCREEN, RectSnap.INT_SOUTHEAST, true);
					setSnap(KEY_RIGHT, KEY_MENU, RectSnap.EXT_NORTH, true);
					setSnap(KEY_FIRE, KEY_RIGHT, RectSnap.EXT_WEST, true);
					setSnap(KEY_LEFT, KEY_FIRE, RectSnap.EXT_WEST, true);
					setSnap(KEY_SOFT_RIGHT, KEY_RIGHT, RectSnap.EXT_NORTH, true);
					setSnap(KEY_UP, KEY_SOFT_RIGHT, RectSnap.EXT_WEST, true);
					setSnap(KEY_SOFT_LEFT, KEY_UP, RectSnap.EXT_WEST, true);
				} else {
					// Nửa phải: L ↑ R / ← OK → / (trống) ↓ Menu.
					setSnap(KEY_SOFT_LEFT, KEY_NUM3, RectSnap.EXT_EAST, true);
					setSnap(KEY_UP, KEY_SOFT_LEFT, RectSnap.EXT_EAST, true);
					setSnap(KEY_SOFT_RIGHT, KEY_UP, RectSnap.EXT_EAST, true);
					setSnap(KEY_LEFT, KEY_NUM6, RectSnap.EXT_EAST, true);
					setSnap(KEY_FIRE, KEY_LEFT, RectSnap.EXT_EAST, true);
					setSnap(KEY_RIGHT, KEY_FIRE, RectSnap.EXT_EAST, true);
					setSnap(KEY_MENU, KEY_RIGHT, RectSnap.EXT_SOUTH, true);
				}
				setSnap(KEY_DOWN, KEY_FIRE, RectSnap.EXT_SOUTH, true);
				// Phím phụ ẩn (bật lại được trong menu "Ẩn/hiện phím").
				setSnap(KEY_UP_LEFT, KEY_SOFT_LEFT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_UP_RIGHT, KEY_SOFT_RIGHT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_LEFT, KEY_DOWN, RectSnap.EXT_WEST, false);
				setSnap(KEY_DOWN_RIGHT, KEY_MENU, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_A, SCREEN, RectSnap.INT_NORTHWEST, false);
				setSnap(KEY_B, SCREEN, RectSnap.INT_NORTHEAST, false);
				setSnap(KEY_C, KEY_A, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_D, KEY_B, RectSnap.EXT_SOUTH, false);
			}
			case TYPE_PHONE -> {
				for (int j = 0, len = keyScales.length; j < len; ) {
					keyScales[j++] = PHONE_KEY_SCALE_X;
					keyScales[j++] = PHONE_KEY_SCALE_Y;
				}

				setSnap(KEY_NUM0, SCREEN, RectSnap.INT_SOUTH, true);
				setSnap(KEY_STAR, KEY_NUM0, RectSnap.EXT_WEST, true);
				setSnap(KEY_POUND, KEY_NUM0, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM7, KEY_STAR, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM8, KEY_NUM7, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM9, KEY_NUM8, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM4, KEY_NUM7, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM5, KEY_NUM4, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM6, KEY_NUM5, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM1, KEY_NUM4, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM2, KEY_NUM1, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM3, KEY_NUM2, RectSnap.EXT_EAST, true);
				setSnap(KEY_SOFT_LEFT, KEY_NUM1, RectSnap.EXT_NORTH, true);
				setSnap(KEY_FIRE, KEY_NUM2, RectSnap.EXT_NORTH, true);
				setSnap(KEY_SOFT_RIGHT, KEY_NUM3, RectSnap.EXT_NORTH, true);

				setSnap(KEY_A, SCREEN, RectSnap.INT_NORTHWEST, false);
				setSnap(KEY_B, SCREEN, RectSnap.INT_NORTHEAST, false);
				setSnap(KEY_C, KEY_A, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_D, KEY_B, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_UP_LEFT, KEY_C, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_UP, KEY_C, RectSnap.EXT_SOUTHEAST, false);
				setSnap(KEY_UP_RIGHT, KEY_D, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_LEFT, KEY_UP_LEFT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_MENU, KEY_UP, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_RIGHT, KEY_UP_RIGHT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_LEFT, KEY_LEFT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN, KEY_MENU, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_RIGHT, KEY_RIGHT, RectSnap.EXT_SOUTH, false);
			}
			case TYPE_PHONE_ARROWS -> {
				for (int j = 0, len = keyScales.length; j < len; ) {
					keyScales[j++] = PHONE_KEY_SCALE_X;
					keyScales[j++] = PHONE_KEY_SCALE_Y;
				}

				setSnap(KEY_NUM0, SCREEN, RectSnap.INT_SOUTH, true);
				setSnap(KEY_STAR, KEY_NUM0, RectSnap.EXT_WEST, true);
				setSnap(KEY_POUND, KEY_NUM0, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM7, KEY_STAR, RectSnap.EXT_NORTH, true);
				setSnap(KEY_DOWN, KEY_NUM7, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM9, KEY_DOWN, RectSnap.EXT_EAST, true);
				setSnap(KEY_LEFT, KEY_NUM7, RectSnap.EXT_NORTH, true);
				setSnap(KEY_FIRE, KEY_LEFT, RectSnap.EXT_EAST, true);
				setSnap(KEY_RIGHT, KEY_FIRE, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM1, KEY_LEFT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP, KEY_NUM1, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM3, KEY_UP, RectSnap.EXT_EAST, true);
				setSnap(KEY_SOFT_LEFT, KEY_NUM1, RectSnap.EXT_NORTH, true);
				setSnap(KEY_MENU, KEY_UP, RectSnap.EXT_NORTH, true);
				setSnap(KEY_SOFT_RIGHT, KEY_NUM3, RectSnap.EXT_NORTH, true);

				setSnap(KEY_A, SCREEN, RectSnap.INT_NORTHWEST, false);
				setSnap(KEY_B, SCREEN, RectSnap.INT_NORTHEAST, false);
				setSnap(KEY_C, KEY_A, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_D, KEY_B, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_UP_LEFT, KEY_C, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM2, KEY_C, RectSnap.EXT_SOUTHEAST, false);
				setSnap(KEY_UP_RIGHT, KEY_D, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM4, KEY_UP_LEFT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM5, KEY_NUM2, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM6, KEY_UP_RIGHT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_LEFT, KEY_NUM4, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_RIGHT, KEY_NUM6, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM8, KEY_NUM5, RectSnap.EXT_SOUTH, false);
			}
			// case TYPE_NUM_ARR,
			default -> {
				Arrays.fill(keyScales, 1.0f);

				setSnap(KEY_DOWN_RIGHT, SCREEN, RectSnap.INT_SOUTHEAST, true);
				setSnap(KEY_DOWN, KEY_DOWN_RIGHT, RectSnap.EXT_WEST, true);
				setSnap(KEY_DOWN_LEFT, KEY_DOWN, RectSnap.EXT_WEST, true);
				setSnap(KEY_LEFT, KEY_DOWN_LEFT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_RIGHT, KEY_DOWN_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP_RIGHT, KEY_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP, KEY_UP_RIGHT, RectSnap.EXT_WEST, true);
				setSnap(KEY_UP_LEFT, KEY_UP, RectSnap.EXT_WEST, true);
				setSnap(KEY_FIRE, KEY_DOWN_RIGHT, RectSnap.EXT_NORTHWEST, true);
				setSnap(KEY_SOFT_LEFT, KEY_UP_LEFT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_SOFT_RIGHT, KEY_UP_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_STAR, SCREEN, RectSnap.INT_SOUTHWEST, true);
				setSnap(KEY_NUM0, KEY_STAR, RectSnap.EXT_EAST, true);
				setSnap(KEY_POUND, KEY_NUM0, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM7, KEY_STAR, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM8, KEY_NUM7, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM9, KEY_NUM8, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM4, KEY_NUM7, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM5, KEY_NUM4, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM6, KEY_NUM5, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM1, KEY_NUM4, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM2, KEY_NUM1, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM3, KEY_NUM2, RectSnap.EXT_EAST, true);

				setSnap(KEY_D, KEY_NUM1, RectSnap.EXT_NORTH, false);
				setSnap(KEY_C, KEY_NUM3, RectSnap.EXT_NORTH, false);
				setSnap(KEY_A, SCREEN, RectSnap.INT_NORTHWEST, false);
				setSnap(KEY_B, SCREEN, RectSnap.INT_NORTHEAST, false);
				setSnap(KEY_MENU, KEY_UP, RectSnap.EXT_NORTH, false);
			}
			case TYPE_ARR_NUM -> {
				Arrays.fill(keyScales, 1);

				setSnap(KEY_DOWN_LEFT, SCREEN, RectSnap.INT_SOUTHWEST, true);
				setSnap(KEY_DOWN, KEY_DOWN_LEFT, RectSnap.EXT_EAST, true);
				setSnap(KEY_DOWN_RIGHT, KEY_DOWN, RectSnap.EXT_EAST, true);
				setSnap(KEY_LEFT, KEY_DOWN_LEFT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_RIGHT, KEY_DOWN_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP_RIGHT, KEY_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP, KEY_UP_RIGHT, RectSnap.EXT_WEST, true);
				setSnap(KEY_UP_LEFT, KEY_UP, RectSnap.EXT_WEST, true);
				setSnap(KEY_FIRE, KEY_DOWN_RIGHT, RectSnap.EXT_NORTHWEST, true);
				setSnap(KEY_SOFT_LEFT, KEY_UP_LEFT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_SOFT_RIGHT, KEY_UP_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_POUND, SCREEN, RectSnap.INT_SOUTHEAST, true);
				setSnap(KEY_NUM0, KEY_POUND, RectSnap.EXT_WEST, true);
				setSnap(KEY_STAR, KEY_NUM0, RectSnap.EXT_WEST, true);
				setSnap(KEY_NUM7, KEY_STAR, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM8, KEY_NUM7, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM9, KEY_NUM8, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM4, KEY_NUM7, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM5, KEY_NUM4, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM6, KEY_NUM5, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM1, KEY_NUM4, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM2, KEY_NUM1, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM3, KEY_NUM2, RectSnap.EXT_EAST, true);

				setSnap(KEY_D, KEY_NUM1, RectSnap.EXT_NORTH, false);
				setSnap(KEY_C, KEY_NUM3, RectSnap.EXT_NORTH, false);
				setSnap(KEY_A, SCREEN, RectSnap.INT_NORTHWEST, false);
				setSnap(KEY_B, SCREEN, RectSnap.INT_NORTHEAST, false);
				setSnap(KEY_MENU, KEY_UP, RectSnap.EXT_NORTH, false);
			}
			case TYPE_NUMBERS -> {
				Arrays.fill(keyScales, 1);

				setSnap(KEY_NUM0, SCREEN, RectSnap.INT_SOUTH, true);
				setSnap(KEY_STAR, KEY_NUM0, RectSnap.EXT_WEST, true);
				setSnap(KEY_POUND, KEY_NUM0, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM7, KEY_STAR, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM8, KEY_NUM7, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM9, KEY_NUM8, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM4, KEY_NUM7, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM5, KEY_NUM4, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM6, KEY_NUM5, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM1, KEY_NUM4, RectSnap.EXT_NORTH, true);
				setSnap(KEY_NUM2, KEY_NUM1, RectSnap.EXT_EAST, true);
				setSnap(KEY_NUM3, KEY_NUM2, RectSnap.EXT_EAST, true);
				setSnap(KEY_SOFT_LEFT, KEY_NUM1, RectSnap.EXT_WEST, true);
				setSnap(KEY_SOFT_RIGHT, KEY_NUM3, RectSnap.EXT_EAST, true);

				setSnap(KEY_UP, SCREEN, RectSnap.INT_NORTH, false);
				setSnap(KEY_UP_LEFT, KEY_UP, RectSnap.EXT_WEST, false);
				setSnap(KEY_UP_RIGHT, KEY_UP, RectSnap.EXT_EAST, false);
				setSnap(KEY_FIRE, KEY_UP, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_LEFT, KEY_UP_LEFT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_RIGHT, KEY_UP_RIGHT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_LEFT, KEY_LEFT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN_RIGHT, KEY_RIGHT, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_DOWN, KEY_DOWN_LEFT, RectSnap.EXT_EAST, false);
				setSnap(KEY_A, KEY_NUM4, RectSnap.EXT_WEST, false);
				setSnap(KEY_B, KEY_NUM6, RectSnap.EXT_EAST, false);
				setSnap(KEY_C, KEY_NUM7, RectSnap.EXT_WEST, false);
				setSnap(KEY_D, KEY_NUM9, RectSnap.EXT_EAST, false);
				setSnap(KEY_MENU, SCREEN, RectSnap.INT_NORTHEAST, false);
			}
			case TYPE_ARROWS -> {
				Arrays.fill(keyScales, 1);

				setSnap(KEY_DOWN, SCREEN, RectSnap.INT_SOUTH, true);
				setSnap(KEY_DOWN_RIGHT, KEY_DOWN, RectSnap.EXT_EAST, true);
				setSnap(KEY_DOWN_LEFT, KEY_DOWN, RectSnap.EXT_WEST, true);
				setSnap(KEY_LEFT, KEY_DOWN_LEFT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_RIGHT, KEY_DOWN_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP_RIGHT, KEY_RIGHT, RectSnap.EXT_NORTH, true);
				setSnap(KEY_UP, KEY_UP_RIGHT, RectSnap.EXT_WEST, true);
				setSnap(KEY_UP_LEFT, KEY_UP, RectSnap.EXT_WEST, true);
				setSnap(KEY_FIRE, KEY_DOWN_RIGHT, RectSnap.EXT_NORTHWEST, true);
				setSnap(KEY_SOFT_LEFT, KEY_UP_LEFT, RectSnap.EXT_WEST, true);
				setSnap(KEY_SOFT_RIGHT, KEY_UP_RIGHT, RectSnap.EXT_EAST, true);

				setSnap(KEY_NUM1, KEY_NUM2, RectSnap.EXT_WEST, false);
				setSnap(KEY_NUM2, SCREEN, RectSnap.INT_NORTH, false);
				setSnap(KEY_NUM3, KEY_NUM2, RectSnap.EXT_EAST, false);
				setSnap(KEY_NUM4, KEY_NUM1, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM5, KEY_NUM2, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM6, KEY_NUM3, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM7, KEY_NUM4, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM8, KEY_NUM5, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM9, KEY_NUM6, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_STAR, KEY_NUM7, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_NUM0, KEY_NUM8, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_POUND, KEY_NUM9, RectSnap.EXT_SOUTH, false);
				setSnap(KEY_A, KEY_LEFT, RectSnap.EXT_WEST, false);
				setSnap(KEY_B, KEY_RIGHT, RectSnap.EXT_EAST, false);
				setSnap(KEY_C, KEY_DOWN_LEFT, RectSnap.EXT_WEST, false);
				setSnap(KEY_D, KEY_DOWN_RIGHT, RectSnap.EXT_EAST, false);
				setSnap(KEY_MENU, SCREEN, RectSnap.INT_NORTHEAST, false);
			}
		}
	}

	public int getLayout() {
		return layoutVariant;
	}

	// ---- Aow Monika: "vỏ máy" — nền gradient, khung game bo tròn, khay phím kính mờ ----
	private static final float MONIKA_EDGE = 10;      // cách mép màn hình
	private static final float MONIKA_PANEL_PAD = 8;  // khay phím rộng hơn cụm phím
	private static final float MONIKA_HANDLE = 14;    // khoảng vạch kéo trên khay
	private static final float MONIKA_GAP = 12;       // khoảng giữa game và khay
	private static final int MONIKA_BURST_MS = 220;
	private static final int[] MONIKA_SUNRISE = {AowKeyPalette.SUNRISE_START, AowKeyPalette.SUNRISE_MID, AowKeyPalette.SUNRISE_END};
	private static final int[] MONIKA_KEY_ART = {R.drawable.monika_key, R.drawable.monika_key_down,
			R.drawable.monika_key_ok, R.drawable.monika_key_ok_down};
	private boolean monikaLandscape;
	private boolean monikaLaidOut;
	private final RectF snapArea = new RectF();
	private final RectF panelA = new RectF();
	private final RectF panelB = new RectF();
	private final android.graphics.Path skinPath = new android.graphics.Path();
	private final android.graphics.Path gameHole = new android.graphics.Path();
	private final RectF deck = new RectF();

	static float dp(float v) {
		return v * ContextHolder.getAppContext().getResources().getDisplayMetrics().density;
	}

	public boolean isMonika() {
		return layoutVariant == TYPE_MONIKA;
	}

	/** Phím kiểu Monika (mặt đục, AowKeyPalette) đang được dùng: cùng điều kiện với `VirtualKey.paint` → `paintMonikaPhone`. */
	private boolean paintsAowKeys() {
		return AowKeyPalette.opaqueKeys(MONIKA_STYLE, layoutVariant == TYPE_MONIKA, settings.vkButtonShape == SHAPE_RECT);
	}

	private Runnable layoutListener;

	/** Aow Monika (V90): báo mỗi khi bàn phím bố trí lại (xoay máy, đổi cỡ) để nút menu nổi đổi chỗ theo. */
	public void setOnLayoutListener(Runnable listener) {
		layoutListener = listener;
	}

	/**
	 * Aow Monika (V162): ẩn/hiện hẳn bàn phím ảo từ nút nhỏ hoặc khi cắm/rút tay cầm.
	 * Ẩn = không vẽ (kể cả nền bàn phím), không nhận chạm, nhường ô nút menu; đang sửa bố cục thì vẫn hiện.
	 */
	public void setUserHidden(boolean hidden) {
		userHidden = hidden;
		if (overlayView != null) overlayView.postInvalidate();
	}

	public boolean isUserHidden() {
		return userHidden;
	}

	/**
	 * Aow Monika (V90): ô trống của bàn phím Monika dành cho nút menu nổi, theo toạ độ của lớp phủ (pixel).
	 * Dọc: hàng dưới cùng phía phải (dưới phím Menu). Ngang: dưới phím ← của cụm phím bên phải.
	 * null = không phải bàn phím Monika, chưa bố trí, hoặc ô bị phím ẩn đã bật chiếm.
	 */
	public RectF getMonikaMenuSlot() {
		if (userHidden || layoutVariant != TYPE_MONIKA || !monikaLaidOut || screen == null) return null;
		// V185: nút menu luôn ở ô TRÁI phím mũi tên xuống (yêu cầu của chủ máy), cho cả máy dọc lẫn máy
		// ngang; nếu ô đó ra ngoài màn hình hoặc đè lên phím khác (cụm phím số) thì trả null để Canvas đặt
		// nút về góc trên phải như cũ.
		VirtualKey down = keypad[KEY_DOWN];
		if (down == null || !down.visible || down.rect.isEmpty()) return null;
		AowMonikaKeypad.Box slot = AowMonikaKeypad.leftOfDown(
				boxOf(down.rect),
				new AowMonikaKeypad.Box(screen.left, screen.top, screen.right, screen.bottom),
				visibleBoxes());
		if (slot == null) return null;
		return new RectF(slot.left, slot.top, slot.right, slot.bottom);
	}

	/**
	 * Ô trống trên mặt máy cho nút ẩn/hiện phím ảo, theo toạ độ của lớp phủ (pixel). Vẫn trả ô khi các phím đang
	 * bị giấu, để nút không nhảy chỗ. null = không phải bàn phím Monika, máy ngang, hoặc ô bị phím khác chiếm.
	 */
	public RectF getMonikaPadSlot() {
		if (layoutVariant != TYPE_MONIKA || !monikaLaidOut || monikaLandscape || screen == null) return null;
		AowMonikaKeypad.Box slot = AowMonikaKeypad.belowMenu(
				boxOf(keypad[KEY_MENU].rect),
				new AowMonikaKeypad.Box(screen.left, screen.top, screen.right, screen.bottom),
				visibleBoxes());
		return slot == null ? null : new RectF(slot.left, slot.top, slot.right, slot.bottom);
	}

	private static AowMonikaKeypad.Box boxOf(RectF rect) {
		return new AowMonikaKeypad.Box(rect.left, rect.top, rect.right, rect.bottom);
	}

	/** Hộp của các phím đang hiện — để kiểm ô đặt nút menu không đè lên phím nào. */
	private AowMonikaKeypad.Box[] visibleBoxes() {
		int count = 0;
		for (VirtualKey key : keypad) {
			if (key.visible && !key.rect.isEmpty()) count++;
		}
		AowMonikaKeypad.Box[] boxes = new AowMonikaKeypad.Box[count];
		int i = 0;
		for (VirtualKey key : keypad) {
			if (key.visible && !key.rect.isEmpty()) boxes[i++] = boxOf(key.rect);
		}
		return boxes;
	}

	/** Máy ngang + bàn phím Monika: bề rộng mỗi cụm phím 2 bên (game nằm giữa). 0 = không áp dụng. */
	public float getMonikaSideWidth(float w, float h) {
		if (layoutVariant != TYPE_MONIKA) return 0;
		// V161: cùng một phép tính với cỡ phím thật (AowLandscapePad) để khung game không bị cụm phím đè.
		return AowLandscapePad.sideWidth(w, h, dp(1));
	}

	private boolean isLeftGroup(int keyCode) {
		return keyCode == Canvas.KEY_STAR || keyCode == Canvas.KEY_POUND || (keyCode >= Canvas.KEY_NUM0 && keyCode <= Canvas.KEY_NUM9);
	}

	/**
	 * Mặt máy kiểu cầm tay: nền tối quanh khung game, mặt kem dưới cụm phím (máy dọc) hoặc hai tay cầm hai bên (máy ngang).
	 * Mặt kem luôn khoét khung game ra, nên dời phím lên game cũng không che hình.
	 */
	private void paintMonikaSkin(CanvasWrapper g) {
		float r = dp(22);
		gameHole.reset();
		gameHole.addRoundRect(virtualScreen, r, r, android.graphics.Path.Direction.CW);
		skinPath.reset();
		skinPath.addRect(screen.left - 1, screen.top - 1, screen.right + 1, screen.bottom + 1, android.graphics.Path.Direction.CW);
		skinPath.op(gameHole, android.graphics.Path.Op.DIFFERENCE);
		// Nền người chơi tự làm thay cho cả nền tối lẫn mặt máy kem.
		AowPadSkin.Skin skin = AowPadSkin.get();
		android.graphics.drawable.Drawable backdrop = skin == null ? null : skin.backdrop(monikaLandscape);
		if (backdrop != null) {
			g.drawClipped(backdrop, screen, skinPath);
			return;
		}
		g.setFillColor(AowKeyPalette.SURROUND);
		g.fillPath(skinPath);
		// Viền mảnh quanh khung game.
		g.setDrawColor(0x33FFFFFF);
		g.setStrokeWidth(dp(1));
		g.drawRoundRect(virtualScreen, r, r);
		g.setStrokeWidth(0);

		panelA.setEmpty();
		panelB.setEmpty();
		for (VirtualKey key : keypad) {
			if (!key.visible) continue;
			if (monikaLandscape && isLeftGroup(key.keyCode)) panelB.union(key.rect);
			else panelA.union(key.rect);
		}
		float corner = dp(28);
		float pad = dp(MONIKA_PANEL_PAD);
		if (monikaLandscape) {
			// Góc phía mép màn đẩy ra ngoài (bo tròn chỉ còn ở phía giáp game).
			if (!panelB.isEmpty()) paintDeck(g, screen.left - corner, screen.top, panelB.right + pad, screen.bottom, corner);
			if (!panelA.isEmpty()) paintDeck(g, panelA.left - pad, screen.top, screen.right + corner, screen.bottom, corner);
		} else if (!panelA.isEmpty()) {
			float top = panelA.top - pad - dp(MONIKA_HANDLE);
			paintDeck(g, screen.left, top, screen.right, screen.bottom + corner, corner);
			// Vạch cam-hồng ngay trên mặt máy và vạch tay nắm.
			if (top - dp(4) >= virtualScreen.bottom) {
				g.setFillShader(new android.graphics.LinearGradient(screen.left, 0, screen.right, 0, MONIKA_SUNRISE, null,
						android.graphics.Shader.TileMode.CLAMP));
				g.setFillColor(0xFF000000);
				deck.set(screen.left, top - dp(4), screen.right, top - dp(2));
				g.fillRect(deck);
				g.setFillShader(null);
			}
			deck.set(screen.centerX() - dp(18), top + dp(7), screen.centerX() + dp(18), top + dp(11));
			g.setFillColor(0x26181719);
			g.fillRoundRect(deck, dp(2), dp(2));
		}
	}

	private void paintDeck(CanvasWrapper g, float left, float top, float right, float bottom, float corner) {
		deck.set(left, top, right, bottom);
		skinPath.reset();
		skinPath.addRoundRect(deck, corner, corner, android.graphics.Path.Direction.CW);
		skinPath.op(gameHole, android.graphics.Path.Op.DIFFERENCE);
		g.setFillColor(AowKeyPalette.DECK);
		g.fillPath(skinPath);
	}

	public float getPhoneKeyboardHeight(float w, float h) {
		if (layoutVariant == TYPE_MONIKA) {
			// Chiều cao bàn phím Monika (máy ngang = 0) nằm ở AowLandscapePad để Canvas và test dùng chung.
			return AowLandscapePad.monikaKeyboardHeight(w, h, dp(1));
		}
		return PHONE_KEY_ROWS * getKeySize(w, h) * PHONE_KEY_SCALE_Y;
	}

	public void setLayout(int variant) {
		resetLayout(variant);
		if (variant == TYPE_CUSTOM) {
			try {
				readLayout();
			} catch (IOException ioe) {
				ioe.printStackTrace();
				resetLayout(layoutVariant);
				return;
			}
		}
		layoutVariant = variant;
		onLayoutChanged(variant);
		for (int group = 0; group < keyScaleGroups.length; group++) {
			resizeKeyGroup(group);
		}
		snapKeys();
		overlayView.postInvalidate();
		if (target != null && target.isShown()) {
			target.updateSize();
		}
	}

	private void saveLayout() {
		try (RandomAccessFile raf = new RandomAccessFile(saveFile, "rw")) {
			int variant = layoutVariant;
			if (variant != TYPE_CUSTOM && raf.length() > 16) {
				try {
					if (raf.readInt() != LAYOUT_SIGNATURE) {
						throw new IOException("file signature not found");
					}
					int version = raf.readInt();
					if (version < 1 || version > LAYOUT_VERSION) {
						throw new IOException("incompatible file version");
					}
					loop:while (true) {
						int block = raf.readInt();
						int length = raf.readInt();
						switch (block) {
							case LAYOUT_EOF:
								raf.seek(raf.getFilePointer() - 8);
								raf.writeInt(LAYOUT_TYPE);
								raf.writeInt(1);
								raf.write(variant);
								raf.writeInt(LAYOUT_EOF);
								raf.writeInt(0);
								return;
							case LAYOUT_TYPE:
								raf.write(variant);
								return;
							case LAYOUT_KEYS:
								if (version >= 2) {
									int count = raf.readInt();
									length = count * 21;
								}
							default:
								if (raf.skipBytes(length) != length) {
									break loop;
								}
								break;
						}
					}
				} catch (IOException e) {
					e.printStackTrace();
				}
			}
			raf.seek(0);
			raf.writeInt(LAYOUT_SIGNATURE);
			raf.writeInt(LAYOUT_VERSION);
			raf.writeInt(LAYOUT_TYPE);
			raf.writeInt(1);
			raf.write(variant);
			if (variant != TYPE_CUSTOM) {
				raf.writeInt(LAYOUT_EOF);
				raf.writeInt(0);
				raf.setLength(raf.getFilePointer());
				return;
			}
			raf.writeInt(LAYOUT_KEYS);
			raf.writeInt(keypad.length * 21 + 4);
			raf.writeInt(keypad.length);
			for (VirtualKey key : keypad) {
				raf.writeInt(key.hashCode());
				raf.writeBoolean(key.visible);
				raf.writeInt(key.snapOrigin);
				raf.writeInt(key.snapMode);
				PointF snapOffset = key.snapOffset;
				raf.writeFloat(snapOffset.x);
				raf.writeFloat(snapOffset.y);
			}
			raf.writeInt(LAYOUT_SCALES);
			raf.writeInt(keyScales.length * 4 + 4);
			raf.writeInt(keyScales.length);
			for (float keyScale : keyScales) {
				raf.writeFloat(keyScale);
			}
			raf.writeInt(LAYOUT_EOF);
			raf.writeInt(0);
			raf.setLength(raf.getFilePointer());
		} catch (IOException e) {
			e.printStackTrace();
		}
	}

	private int readLayoutType() {
		try (DataInputStream dis = new DataInputStream(new FileInputStream(saveFile))) {
			if (dis.readInt() != LAYOUT_SIGNATURE) {
				throw new IOException("file signature not found");
			}
			int version = dis.readInt();
			if (version < 1 || version > LAYOUT_VERSION) {
				throw new IOException("incompatible file version");
			}
			int custom = 0;
			while (true) {
				int block = dis.readInt();
				int length = dis.readInt();
				switch (block) {
					case LAYOUT_EOF -> {
						return custom == 3 ? 0 : -1;
					}
					case LAYOUT_TYPE -> {
						return dis.read();
					}
					case LAYOUT_KEYS -> {
						if (version >= 2) {
							int count = dis.readInt();
							length = count * 21;
						}
						if (dis.skipBytes(length) != length) {
							return -1;
						}
						custom |= 1;
					}
					case LAYOUT_SCALES -> {
						if (dis.skipBytes(length) != length) {
							return -1;
						}
						custom |= 2;
					}
					default -> {
						if (dis.skipBytes(length) != length) {
							return -1;
						}
					}
				}
			}
		} catch (FileNotFoundException e) {
			Log.w(TAG, "readLayoutType() threw an FileNotFoundException: " + e.getMessage());
		} catch (IOException e) {
			e.printStackTrace();
		}
		return -1;
	}

	private void readLayout() throws IOException {
		try (DataInputStream dis = new DataInputStream(new FileInputStream(saveFile))) {
			if (dis.readInt() != LAYOUT_SIGNATURE) {
				throw new IOException("file signature not found");
			}
			int version = dis.readInt();
			if (version < 1 || version > LAYOUT_VERSION) {
				throw new IOException("incompatible file version");
			}
			while (true) {
				int block = dis.readInt();
				int length = dis.readInt();
				int count;
				switch (block) {
					case LAYOUT_EOF -> {
						return;
					}
					case LAYOUT_KEYS -> {
						count = dis.readInt();
						for (int i = 0; i < count; i++) {
							int hash = dis.readInt();
							boolean found = false;
							for (VirtualKey key : keypad) {
								if (key.hashCode() == hash) {
									if (version >= 2) {
										key.visible = dis.readBoolean();
									}
									key.snapOrigin = dis.readInt();
									key.snapMode = dis.readInt();
									key.snapOffset.x = dis.readFloat();
									key.snapOffset.y = dis.readFloat();
									found = true;
									break;
								}
							}
							if (!found) {
								dis.skipBytes(version >= 2 ? 17 : 16);
							}
						}
					}
					case LAYOUT_SCALES -> {
						count = dis.readInt();
						if (version >= 3) {
							for (int i = 0; i < count; i++) {
								keyScales[i] = dis.readFloat();
							}
						} else if (count * 2 <= keyScales.length) {
							for (int i = 0, len = count * 2; i < len; ) {
								float v = dis.readFloat();
								keyScales[i++] = v;
								keyScales[i++] = v;
							}
						} else {
							dis.skipBytes(count * 4);
						}
					}
					default -> dis.skipBytes(length);
				}
			}
		}
	}

	public String[] getKeyNames() {
		String[] names = new String[KEYBOARD_SIZE];
		for (int i = 0; i < KEYBOARD_SIZE; i++) {
			names[i] = keypad[i].label;
		}
		return names;
	}

	public boolean[] getKeysVisibility() {
		boolean[] states = new boolean[KEYBOARD_SIZE];
		for (int i = 0; i < KEYBOARD_SIZE; i++) {
			states[i] = !keypad[i].visible;
		}
		return states;
	}

	public void setKeysVisibility(boolean[] states) {
		for (int i = 0; i < KEYBOARD_SIZE; i++) {
			keypad[i].visible = !states[i];
		}
		overlayView.postInvalidate();
	}

	@Override
	public void setTarget(Canvas canvas) {
		target = canvas;
		highlightGroup(-1);
	}

	private void setSnap(int key, int origin, int mode, boolean visible) {
		VirtualKey vKey = keypad[key];
		vKey.snapOrigin = origin;
		vKey.snapMode = mode;
		vKey.snapOffset.set(0, 0);
		vKey.snapValid = false;
		vKey.visible = visible;
	}

	private boolean findSnap(int target, int origin) {
		VirtualKey tk = keypad[target];
		VirtualKey ok = keypad[origin];
		tk.snapMode = RectSnap.getSnap(tk.rect, ok.rect, snapRadius, RectSnap.COARSE_MASK, true);
		if (tk.snapMode != RectSnap.NO_SNAP) {
			tk.snapOrigin = origin;
			tk.snapOffset.set(0, 0);
			for (int i = 0; i < keypad.length; i++) {
				origin = keypad[origin].snapOrigin;
				if (origin == SCREEN) {
					return true;
				}
			}
		}
		return false;
	}

	private void snapKey(int key, int level) {
		if (level >= snapStack.length) {
			Log.d(TAG, "Snap loop detected: ");
			for (int i = 1; i < snapStack.length; i++) {
				System.out.print(snapStack[i]);
				System.out.print(", ");
			}
			Log.d(TAG, String.valueOf(key));
			return;
		}
		snapStack[level] = key;
		VirtualKey vKey = keypad[key];
		if (vKey.snapOrigin == SCREEN) {
			RectSnap.snap(vKey.rect, layoutVariant == TYPE_MONIKA ? snapArea : screen, vKey.snapMode, vKey.snapOffset);
		} else {
			if (!keypad[vKey.snapOrigin].snapValid) {
				snapKey(vKey.snapOrigin, level + 1);
			}
			RectSnap.snap(vKey.rect, keypad[vKey.snapOrigin].rect,
					vKey.snapMode, vKey.snapOffset);
		}
		vKey.snapValid = true;
	}

	private void snapKeys() {
		obscuresVirtualScreen = false;
		for (int i = 0; i < keypad.length; i++) {
			snapKey(i, 0);
			VirtualKey key = keypad[i];
			RectF rect = key.rect;
			// Aow Monika: bo tròn hẳn (viên thuốc / tròn) thay vì góc 25%.
			key.corners = (int) (Math.min(rect.width(), rect.height()) * (MONIKA_STYLE ? 0.5F : 0.25F));
			if (RectF.intersects(rect, virtualScreen)) {
				if (key.visible) {
					obscuresVirtualScreen = true;
				}
				key.opaque = false;
			} else {
				key.opaque = settings.vkForceOpacity;
			}
			// V185: làm sẵn hộp chạm cho bước tìm phím (tâm gần điểm chạm nhất).
			hitBoxes[i] = new AowMonikaKeypad.Box(rect.left, rect.top, rect.right, rect.bottom);
			hitVisible[i] = key.visible;
		}
	}

	public boolean isPhone() {
		return layoutVariant == TYPE_PHONE || layoutVariant == TYPE_PHONE_ARROWS || layoutVariant == TYPE_MONIKA;
	}

	private void highlightGroup(int group) {
		for (VirtualKey aKeypad : keypad) {
			aKeypad.selected = false;
		}
		if (group >= 0) {
			for (int key = 0; key < keyScaleGroups[group].length; key++) {
				keypad[keyScaleGroups[group][key]].selected = true;
			}
		}
	}

	public int getLayoutEditMode() {
		return layoutEditMode;
	}

	public void setLayoutEditMode(int mode) {
		layoutEditMode = mode;
		editedIndex = -1;
		highlightGroup(-1);
		handler.removeCallbacks(this);
		visible = true;
		overlayView.postInvalidate();
		hide();
	}

	private void resizeKey(int key, float w, float h) {
		VirtualKey vKey = keypad[key];
		vKey.resize(w, h);
		vKey.snapValid = false;
	}

	private void resizeKeyGroup(int group) {
		float sizeX = keySize * keyScales[group * 2];
		float sizeY = keySize * keyScales[group * 2 + 1];
		for (int key = 0; key < keyScaleGroups[group].length; key++) {
			resizeKey(keyScaleGroups[group][key], sizeX, sizeY);
		}
	}

	@Override
	public void resize(RectF screen, float left, float top, float right, float bottom) {
		this.screen = screen;
		virtualScreen.set(left, top, right, bottom);
		if (layoutVariant == TYPE_MONIKA) {
			// Cụm phím cách mép; xoay máy → đổi bố cục (dọc: dưới màn, ngang: 2 bên).
			snapArea.set(screen);
			snapArea.inset(dp(MONIKA_EDGE), dp(MONIKA_EDGE));
			boolean land = screen.width() > screen.height();
			if (land != monikaLandscape || !monikaLaidOut) {
				monikaLandscape = land;
				monikaLaidOut = true;
				resetLayout(TYPE_MONIKA);
			}
		}
		snapRadius = keyScales[0];
		for (int i = 1; i < keyScales.length; i++) {
			if (keyScales[i] < snapRadius) {
				snapRadius = keyScales[i];
			}
		}

		RectF keyArea = layoutVariant == TYPE_MONIKA ? snapArea : screen;
		// V161: máy ngang — cỡ phím lấy theo cả màn (AowLandscapePad tự trừ mép), để 2 cụm phím
		// chỉ chiếm 2 mép và chừa khung game ở giữa.
		float keySize = layoutVariant == TYPE_MONIKA && monikaLandscape
				? AowLandscapePad.keySize(screen.width(), screen.height(), dp(1))
				: getKeySize(keyArea.width(), keyArea.height());
		snapRadius = keySize * snapRadius / 8;
		this.keySize = keySize;
		for (int group = 0; group < keyScaleGroups.length; group++) {
			resizeKeyGroup(group);
		}
		snapKeys();
		overlayView.postInvalidate();
		if (layoutListener != null) layoutListener.run();
		int delay = settings.vkHideDelay;
		if (delay > 0 && obscuresVirtualScreen && layoutEditMode == LAYOUT_EOF) {
			for (int i = 0; i < KEYBOARD_SIZE; i++) {
				if (presses.held(i) >= 0) {
					return;
				}
			}
			handler.postDelayed(this, delay);
		}
	}

	private float getKeySize(float screenWidth, float screenHeight) {
		if (isPhone()) {
			// V161: máy ngang dùng cỡ phím nhỏ theo 2 cụm mép (xem AowLandscapePad).
			if (layoutVariant == TYPE_MONIKA && AowLandscapePad.isLandscape(screenWidth, screenHeight)) {
				return AowLandscapePad.keySize(screenWidth, screenHeight, dp(1));
			}
			return screenWidth / 6.0f;
		} else if (screenWidth > screenHeight) {
			return Math.min(screenWidth / 12.0f, screenHeight / 6.0f);
		} else {
			return Math.min(screenWidth / 6.0f, screenHeight / 12.0f);
		}
	}

	@Override
	public void paint(CanvasWrapper g) {
		// V162: người chơi/tay cầm đã ẩn → không vẽ cả nền bàn phím lẫn phím (trừ lúc đang sửa bố cục).
		if (userHidden && layoutEditMode == LAYOUT_EOF) return;
		if (layoutVariant == TYPE_MONIKA && screen != null) paintMonikaSkin(g);
		// V85c: phím kiểu Monika luôn đục và bỏ qua vkAlpha → luôn vẽ, kể cả khi vkAlpha = 0 (AowKeyPalette.keysVisible).
		if (visible && AowKeyPalette.keysVisible(layoutEditMode != LAYOUT_EOF, settings.vkAlpha, paintsAowKeys())) {
			for (VirtualKey key : keypad) {
				if (key.visible) {
					key.paint(g);
				}
			}
		}
	}

	@Override
	public boolean pointerPressed(int pointer, float x, float y) {
		// V162: bàn phím đang ẩn thì nhường chạm cho game (không bấm nhầm phím vô hình).
		if (userHidden && layoutEditMode == LAYOUT_EOF) return false;
		switch (layoutEditMode) {
			case LAYOUT_EOF -> {
				// V185: sức chứa ngón là nguồn số DUY NHẤT (Presses.capacity()); ngón vượt sức chứa bị bỏ
				// qua NGAY, trước khi nhấn phím — nếu không phím sẽ nhấn mà không được theo dõi/nhả (kẹt).
				if (!presses.accepts(pointer)) {
					return false;
				}
				// V185: chọn phím có tâm gần điểm chạm nhất (không phụ thuộc thứ tự keypad) để 4 phím góc
				// 1/3/7/9 không bị phím chồng lấn "nuốt" cú chạm.
				int index = AowMonikaKeypad.hitTest(hitBoxes, hitVisible, x, y);
				if (index >= 0) {
					vibrate();
					int previous = presses.press(pointer, index);
					if (previous >= 0) {
						keypad[previous].onUp();
					}
					keypad[index].onDown();
					overlayView.postInvalidate();
				}
			}
			case LAYOUT_KEYS -> {
				editedIndex = -1;
				for (int i = 0; i < keypad.length; i++) {
					if (keypad[i].contains(x, y)) {
						editedIndex = i;
						RectF rect = keypad[i].rect;
						offsetX = x - rect.left;
						offsetY = y - rect.top;
						break;
					}
				}
			}
			case LAYOUT_SCALES -> {
				int index = -1;
				for (int group = 0; group < keyScaleGroups.length && index < 0; group++) {
					for (int key = 0; key < keyScaleGroups[group].length && index < 0; key++) {
						if (keypad[keyScaleGroups[group][key]].contains(x, y)) {
							index = group;
						}
					}
				}
				if (editedIndex == index) {
					editedIndex = -1;
					highlightGroup(-1);
					overlayView.postInvalidate();
				} else if (index >= 0) {
					editedIndex = index;
					highlightGroup(index);
					overlayView.postInvalidate();
				}
				if (editedIndex >= 0) {
					prevScaleX = keyScales[editedIndex * 2];
					prevScaleY = keyScales[editedIndex * 2 + 1];
				}
				offsetX = x;
				offsetY = y;
			}
		}
		return false;
	}

	@Override
	public boolean pointerDragged(int pointer, float x, float y) {
		switch (layoutEditMode) {
			case LAYOUT_EOF -> {
				if (!presses.accepts(pointer)) {
					return false;
				}
				int held = presses.held(pointer);
				if (held < 0) {
					pointerPressed(pointer, x, y);
				} else if (!keypad[held].contains(x, y)) {
					presses.release(pointer);
					keypad[held].onUp();
					overlayView.postInvalidate();
					pointerPressed(pointer, x, y);
				}
			}
			case LAYOUT_KEYS -> {
				if (editedIndex >= 0) {
					VirtualKey key = keypad[editedIndex];
					RectF rect = key.rect;
					rect.offsetTo(x - offsetX, y - offsetY);
					key.snapMode = RectSnap.NO_SNAP;
					for (int i = 0; i < keypad.length; i++) {
						if (i != editedIndex && findSnap(editedIndex, i)) {
							break;
						}
					}
					if (key.snapMode == RectSnap.NO_SNAP) {
						key.snapMode = RectSnap.getSnap(rect, screen, key.snapOffset);
						key.snapOrigin = SCREEN;
						if (Math.abs(key.snapOffset.x) <= snapRadius) {
							key.snapOffset.x = 0;
						}
						if (Math.abs(key.snapOffset.y) <= snapRadius) {
							key.snapOffset.y = 0;
						}
					}
					snapKey(editedIndex, 0);
					overlayView.postInvalidate();
				}
			}
			case LAYOUT_SCALES -> {
				if (editedIndex == -1) {
					break;
				}
				float dx = x - offsetX;
				float dy = offsetY - y;
				int index = editedIndex * 2;
				float scale = prevScaleX + dx / Math.min(screen.centerX(), screen.centerY());
				if (scale <= 0.0f) {
					scale = Float.MIN_VALUE;
				}
				if (Math.abs(1 - scale) <= SCALE_SNAP_RADIUS) {
					scale = 1;
				} else {
					for (int i = 0; i < keyScales.length; i += 2) {
						if (i != index && Math.abs(keyScales[i] - scale) <= SCALE_SNAP_RADIUS) {
							scale = keyScales[i];
							break;
						}
					}
				}
				keyScales[index++] = scale;
				scale = prevScaleY + dy / Math.min(screen.centerX(), screen.centerY());
				if (scale <= 0.0f) {
					scale = Float.MIN_VALUE;
				}
				if (Math.abs(1 - scale) <= SCALE_SNAP_RADIUS) {
					scale = 1;
				} else {
					for (int i = 1; i < keyScales.length; i += 2) {
						if (i != index && Math.abs(keyScales[i] - scale) <= SCALE_SNAP_RADIUS) {
							scale = keyScales[i];
							break;
						}
					}
				}
				keyScales[index] = scale;
				resizeKeyGroup(editedIndex);
				snapKeys();
				overlayView.postInvalidate();
			}
		}
		return false;
	}

	@Override
	public boolean pointerReleased(int pointer, float x, float y) {
		if (layoutEditMode == LAYOUT_EOF) {
			if (!presses.accepts(pointer)) {
				return false;
			}
			int held = presses.release(pointer);
			if (held >= 0) {
				keypad[held].onUp();
				overlayView.postInvalidate();
			}
		} else if (layoutEditMode == LAYOUT_KEYS) {
			for (int key = 0; key < keypad.length; key++) {
				VirtualKey vKey = keypad[key];
				if (vKey.snapOrigin == editedIndex) {
					vKey.snapMode = RectSnap.NO_SNAP;
					for (int i = 0; i < KEYBOARD_SIZE; i++) {
						if (i != key && findSnap(key, i)) {
							break;
						}
					}
					if (vKey.snapMode == RectSnap.NO_SNAP) {
						vKey.snapMode = RectSnap.getSnap(vKey.rect, screen, vKey.snapOffset);
						vKey.snapOrigin = SCREEN;
						if (Math.abs(vKey.snapOffset.x) <= snapRadius) {
							vKey.snapOffset.x = 0;
						}
						if (Math.abs(vKey.snapOffset.y) <= snapRadius) {
							vKey.snapOffset.y = 0;
						}
					}
					snapKey(key, 0);
				}
			}
			snapKeys();
			editedIndex = -1;
		}
		return false;
	}

	@Override
	public void show() {
		if (settings.vkHideDelay > 0 && obscuresVirtualScreen) {
			handler.removeCallbacks(this);
			if (!visible) {
				visible = true;
				overlayView.postInvalidate();
			}
		}
	}

	@Override
	public void hide() {
		long delay = settings.vkHideDelay;
		if (delay > 0 && obscuresVirtualScreen && layoutEditMode == LAYOUT_EOF) {
			handler.postDelayed(this, delay);
		}
	}

	@Override
	public void cancel() {
		// V185: huỷ cử chỉ phải NHẢ hết phím đang giữ; trước đây chỉ bỏ tô sáng nên MIDlet nhận keyPressed
		// mà không có keyReleased → phím kẹt "đang giữ", bấm lại không ăn.
		for (int index : presses.cancelAll()) {
			VirtualKey key = keypad[index];
			key.selected = false;
			handler.removeCallbacks(key);
			if (target != null) {
				key.onUp();
			}
		}
		for (VirtualKey key : keypad) {
			key.selected = false;
			handler.removeCallbacks(key);
		}
	}

	@Override
	public void run() {
		visible = false;
		overlayView.postInvalidate();
	}

	@Override
	public boolean keyPressed(int keyCode) {
		int hashCode = 31 * (31 + keyCode);
		for (VirtualKey key : keypad) {
			if (key.hashCode() == hashCode) {
				key.selected = true;
				overlayView.postInvalidate();
				break;
			}
		}
		return false;
	}

	@Override
	public boolean keyRepeated(int keyCode) {
		return false;
	}

	@Override
	public boolean keyReleased(int keyCode) {
		int hashCode = 31 * (31 + keyCode);
		for (VirtualKey key : keypad) {
			if (key.hashCode() == hashCode) {
				key.selected = false;
				overlayView.postInvalidate();
				break;
			}
		}
		return false;
	}

	private void vibrate() {
		if (settings.vkFeedback) ContextHolder.vibrateKey(FEEDBACK_DURATION);
	}

	public void setView(View view) {
		overlayView = view;
		AowPadSkin.setListener(view == null ? null : view::postInvalidate);
	}

	public int getKeyStatesVodafone() {
		int keyStates = 0;
		for (int i = 0; i < keypad.length; i++) {
			VirtualKey key = keypad[i];
			if (key.selected) {
				keyStates |= getKeyBit(i);
			}
		}
		return keyStates;
	}

	private int getKeyBit(int vKey) {
		return switch (vKey) {
			case KEY_NUM0       -> 1      ; //  0 0
			case KEY_NUM1       -> 1 <<  1; //  1 1
			case KEY_NUM2       -> 1 <<  2; //  2 2
			case KEY_NUM3       -> 1 <<  3; //  3 3
			case KEY_NUM4       -> 1 <<  4; //  4 4
			case KEY_NUM5       -> 1 <<  5; //  5 5
			case KEY_NUM6       -> 1 <<  6; //  6 6
			case KEY_NUM7       -> 1 <<  7; //  7 7
			case KEY_NUM8       -> 1 <<  8; //  8 8
			case KEY_NUM9       -> 1 <<  9; //  9 9
			case KEY_STAR       -> 1 << 10; // 10 *
			case KEY_POUND      -> 1 << 11; // 11 #
			case KEY_UP         -> 1 << 12; // 12 Up
			case KEY_LEFT       -> 1 << 13; // 13 Left
			case KEY_RIGHT      -> 1 << 14; // 14 Right
			case KEY_DOWN       -> 1 << 15; // 15 Down
			case KEY_FIRE       -> 1 << 16; // 16 Select
			case KEY_SOFT_LEFT  -> 1 << 17; // 17 Softkey 1
			case KEY_SOFT_RIGHT -> 1 << 18; // 18 Softkey 2
			// TODO: 05.08.2020 Softkey3 mapped to KEY_C
			case KEY_C          -> 1 << 19; // 19 Softkey 3
			case KEY_UP_RIGHT   -> 1 << 20; // 20 Upper Right
			case KEY_UP_LEFT    -> 1 << 21; // 21 Upper Left
			case KEY_DOWN_RIGHT -> 1 << 22; // 22 Lower Right
			case KEY_DOWN_LEFT  -> 1 << 23; // 23 Lower Left
			default             -> 0      ;
		};
	}

	public void saveScreenParams() {
		float scale = virtualScreen.width() / screen.width();
		settings.screenScaleRatio = Math.round(scale * 100);
		settings.screenGravity = 1;
		ProfilesManager.saveConfig(settings);
	}

	private class VirtualKey implements Runnable {
		final String label;
		final int keyCode;
		final RectF rect = new RectF();
		final PointF snapOffset = new PointF();
		int snapOrigin;
		int snapMode;
		boolean snapValid;
		boolean selected;
		boolean visible = true;
		boolean opaque = true;
		int corners;
		private final int hashCode;
		private int repeatCount;

		VirtualKey(int keyCode, String label) {
			this.keyCode = keyCode;
			this.label = label;
			hashCode = 31 * (31 + this.keyCode);
		}

		void resize(float width, float height) {
			rect.right = rect.left + width;
			rect.bottom = rect.top + height;
		}

		boolean contains(float x, float y) {
			return visible && rect.contains(x, y);
		}

		void paint(CanvasWrapper g) {
			int bgColor;
			int fgColor;
			if (selected) {
				bgColor = settings.vkBgColorSelected;
				fgColor = settings.vkFgColorSelected;
			} else {
				bgColor = settings.vkBgColor;
				fgColor = settings.vkFgColor;
			}
			int alpha = (opaque || layoutEditMode != LAYOUT_EOF ? 0xFF : settings.vkAlpha) << 24;
			if (MONIKA_STYLE && settings.vkButtonShape != SHAPE_RECT) {
				paintMonika(g, alpha, bgColor, fgColor);
				return;
			}
			g.setFillColor((layoutEditMode != LAYOUT_EOF ? (0xFF / 3) << 24 : alpha) | bgColor);
			g.setTextColor(alpha | fgColor);
			g.setDrawColor(alpha | settings.vkOutlineColor);

			switch (settings.vkButtonShape) {
				case SHAPE_ROUND_RECT -> {
					g.fillRoundRect(rect, corners, corners);
					g.drawRoundRect(rect, corners, corners);
				}
				case SHAPE_RECT -> {
					g.fillRect(rect);
					g.drawRect(rect);
				}
				case SHAPE_OVAL -> {
					g.fillArc(rect, 0, 360);
					g.drawArc(rect, 0, 360);
				}
			}
			g.drawString(label, rect.centerX(), rect.centerY());
		}

		private final RectF face = new RectF();
		private final RectF depth = new RectF();
		/** Lúc bắt đầu vòng sáng khi nhấn (`uptimeMillis`); 0 = không tỏa. */
		long burstAt;

		/**
		 * Aow Monika: phím có khối (lớp bóng lệch xuống), viền sáng mảnh, chữ trắng đậm.
		 * Nhấn: phím lún (co 6%, mất bóng) + gradient cam → san hô → hồng (nếu user chưa đổi màu nhấn).
		 */
		private void paintMonika(CanvasWrapper g, int alpha, int bgColor, int fgColor) {
			if (layoutVariant == TYPE_MONIKA) { paintMonikaPhone(g); return; }
			float density = ContextHolder.getAppContext().getResources().getDisplayMetrics().density;
			float min = Math.min(rect.width(), rect.height());
			face.set(rect);
			if (selected) face.inset(min * 0.03f, min * 0.03f);
			float radius = settings.vkButtonShape == SHAPE_OVAL ? min / 2f : Math.min(corners, min / 2f);
			int a = alpha >>> 24;

			if (!selected) {
				// Lớp khối phía dưới: tạo cảm giác phím nổi 3D, đè lên nhau không tốn thêm bộ nhớ.
				depth.set(face);
				depth.offset(0, 3 * density);
				g.setFillColor(((int) (a * 0.55f) << 24));
				g.fillRoundRect(depth, radius, radius);
			}

			if (selected && settings.vkBgColorSelected == MONIKA_ACCENT) {
				g.setFillShader(new android.graphics.LinearGradient(face.left, face.top, face.right, face.bottom,
						MONIKA_GRADIENT, MONIKA_GRADIENT_STOPS, android.graphics.Shader.TileMode.CLAMP));
				g.setFillColor(0xFF000000);
				g.fillRoundRect(face, radius, radius);
				g.setFillShader(null);
			} else {
				g.setFillColor(alpha | bgColor);
				g.fillRoundRect(face, radius, radius);
			}

			g.setDrawColor(((int) (a * 0.6f) << 24) | settings.vkOutlineColor);
			g.setStrokeWidth(density);
			g.drawRoundRect(face, radius, radius);
			g.setStrokeWidth(0);

			g.setTextColor(Math.max(a, 0xE0) << 24 | fgColor);
			g.setTextBold(true);
			g.drawString(label, face.centerX(), face.centerY());
			g.setTextBold(false);
		}

		/**
		 * Aow Monika: phím kiểu máy cầm tay — ảnh `monika_key*` (phím OK: cam-hồng), nhấn thì đổi ảnh lún có viền sáng và tỏa một vòng.
		 * Số có chữ ABC nhỏ bên dưới. Bố cục và mã phím không đổi.
		 */
		private void paintMonikaPhone(CanvasWrapper g) {
			float d = ContextHolder.getAppContext().getResources().getDisplayMetrics().density;
			boolean primary = keyCode == Canvas.KEY_FIRE;
			// Trên mặt máy phím đục hẳn; chỉ bán trong suốt khi máy ngang mà phím bị dời lên khung game.
			int faceAlpha = AowLandscapePad.keyAlpha(layoutVariant == TYPE_MONIKA && monikaLandscape
					&& RectF.intersects(rect, virtualScreen));
			face.set(rect);
			face.inset(d, d);
			AowPadSkin.Skin skin = AowPadSkin.get();
			AowPadSkin.Face custom = skin == null ? null : skin.face(keyCode);
			g.drawDrawable(custom == null ? keyArt(primary, selected) : selected ? custom.pressed : custom.normal, face, faceAlpha);
			paintBurst(g, d);
			// Nhãn đặt giữa mặt phím trong ảnh.
			float unit = face.height() / AowKeyPalette.ART_HEIGHT;
			float height = unit * AowKeyPalette.ART_FACE_HEIGHT;
			float cx = face.centerX();
			float cy = face.top + unit * (selected ? AowKeyPalette.ART_CENTER_PRESSED : AowKeyPalette.ART_CENTER);
			String text = primary ? "OK" : this.label;
			String sub = monikaLetters(keyCode);
			g.setTextColor(custom == null ? AowKeyPalette.label(primary, selected) : custom.ink);
			g.setTextOutline(custom != null && custom.outlined ? 3 * d : 0);
			g.setTextBold(true);
			if (sub == null) {
				g.drawString(text, cx, cy);
			} else {
				g.drawString(text, cx, cy - height * 0.12f);
				g.setTextBold(false);
				g.setTextScale(0.45f);
				if (custom == null) g.setTextColor(AowKeyPalette.subLabel(primary, selected)); // màu đục đã trộn, không dùng alpha
				g.drawString(sub, cx, cy + height * 0.26f);
				g.setTextScale(1f);
			}
			g.setTextBold(false);
			g.setTextOutline(0);
		}

		/** Vòng sáng tỏa ra một lần; nhả tay sớm vẫn chạy hết. */
		private void paintBurst(CanvasWrapper g, float d) {
			if (burstAt == 0) return;
			float p = (android.os.SystemClock.uptimeMillis() - burstAt) / (float) MONIKA_BURST_MS;
			if (p >= 1f) {
				burstAt = 0;
				return;
			}
			depth.set(face);
			depth.inset(-p * 8 * d, -p * 8 * d);
			float radius = depth.height() * 0.32f;
			g.setDrawColor(((int) ((1f - p) * 0.8f * 255) << 24) | (AowKeyPalette.SUNRISE_MID & 0xFFFFFF));
			g.setStrokeWidth(3 * d);
			g.drawRoundRect(depth, radius, radius);
			g.setStrokeWidth(0);
			if (overlayView != null) overlayView.postInvalidateOnAnimation();
		}

		@NonNull
		public String toString() {
			return "[" + label + ": " + rect.left + ", " + rect.top + ", " + rect.right + ", " + rect.bottom + "]";
		}

		public int hashCode() {
			return hashCode;
		}

		@Override
		public void run() {
			if (target == null) {
				selected = false;
				repeatCount = 0;
				return;
			}
			if (selected) {
				onRepeat();
			} else {
				repeatCount = 0;
			}
		}

		public void onRepeat() {
			handler.postDelayed(this, repeatCount > 6 ? 80 : REPEAT_INTERVALS[repeatCount++]);
			target.postKeyRepeated(keyCode);
		}

		protected void onDown() {
			selected = true;
			if (pressEffects) burstAt = android.os.SystemClock.uptimeMillis();
			target.postKeyPressed(keyCode);
			handler.postDelayed(this, 400);
		}

		public void onUp() {
			selected = false;
			handler.removeCallbacks(this);
			target.postKeyReleased(keyCode);
		}
	}

	private class DualKey extends VirtualKey {

		final int secondKeyCode;
		private final int hashCode;

		DualKey(int keyCode, int secondKeyCode, String label) {
			super(keyCode, label);
			if (secondKeyCode == 0) throw new IllegalArgumentException();
			this.secondKeyCode = secondKeyCode;
			hashCode = 31 * (31 + this.keyCode) + this.secondKeyCode;
		}

		@Override
		protected void onDown() {
			super.onDown();
			target.postKeyPressed(secondKeyCode);
		}

		@Override
		public void onUp() {
			super.onUp();
			target.postKeyReleased(secondKeyCode);
		}

		@Override
		public void onRepeat() {
			super.onRepeat();
			target.postKeyRepeated(secondKeyCode);
		}

		@Override
		public int hashCode() {
			return hashCode;
		}
	}

	private class MenuKey extends VirtualKey {

		MenuKey() {
			super(KeyMapper.KEY_OPTIONS_MENU, "M");
		}

		@Override
		protected void onDown() {
			selected = true;
			handler.postDelayed(this, 500);
		}

		@Override
		public void onUp() {
			if (selected) {
				selected = false;
				handler.removeCallbacks(this);
				MicroActivity activity = ContextHolder.getActivity();
				if (activity != null) {
					activity.openOptionsMenu();
				}
			}
		}

		@Override
		public void run() {
			selected = false;
			MicroActivity activity = ContextHolder.getActivity();
			if (activity != null) {
				activity.runOnUiThread(activity::showExitConfirmation);
			}
		}
	}

	private static String monikaLetters(int keyCode) {
		switch (keyCode) {
			case Canvas.KEY_NUM2: return "ABC";
			case Canvas.KEY_NUM3: return "DEF";
			case Canvas.KEY_NUM4: return "GHI";
			case Canvas.KEY_NUM5: return "JKL";
			case Canvas.KEY_NUM6: return "MNO";
			case Canvas.KEY_NUM7: return "PQRS";
			case Canvas.KEY_NUM8: return "TUV";
			case Canvas.KEY_NUM9: return "WXYZ";
			case Canvas.KEY_NUM0: return "+";
			default: return null;
		}
	}
}
