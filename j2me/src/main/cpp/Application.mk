APP_STL := c++_shared
# Aow Monika (V212): Google Play bắt buộc mọi .so của app targetSdk 35+ căn trang 16 KB (Android 15+).
# Từ V212 :j2me dựng bằng NDK r27 (mặc định đã căn 16 KB, libc++_shared đi kèm cũng căn); hai cờ dưới giữ lại
# cho rõ ý và để không lệch nếu ai lùi NDK (r22 trở xuống cần cả common-page-size do lỗi trình liên kết cũ).
# APP_LDFLAGS áp cho mọi BUILD_SHARED_LIBRARY trong j2me/src/main/cpp (gles_utils, m3g, micro3d, mmapi_*).
# Kiểm bằng scripts/check-play-apk.py (bước căn trang) trên APK Play.
APP_LDFLAGS += -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384
# V212: clang NDK r27 coi -Wimplicit-function-declaration và -Wincompatible-function-pointer-types là lỗi;
# giữ -Wint-conversion là lỗi (M3GNativeWindow/Bitmap là số 32 bit, truyền con trỏ thật trên máy 64 bit phải bị chặn).
APP_CFLAGS += -Wno-error=implicit-function-declaration -Wno-error=incompatible-function-pointer-types
