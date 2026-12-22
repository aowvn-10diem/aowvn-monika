APP_STL := c++_shared
# Aow Monika (V212): Google Play bắt buộc mọi .so của app targetSdk 35+ căn trang 16 KB (Android 15+).
# NDK 22 mặc định căn 4 KB; NDK r22 trở xuống cần cả common-page-size do lỗi của trình liên kết cũ.
# APP_LDFLAGS áp cho mọi BUILD_SHARED_LIBRARY trong j2me/src/main/cpp (gles_utils, m3g, micro3d, mmapi_*).
# Kiểm bằng scripts/check-play-apk.py (bước căn trang) trên APK Play.
APP_LDFLAGS += -Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384
