cmake_minimum_required(VERSION 3.13.2)

# now build app's shared lib
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -std=c++17 -Wall")

add_definitions("-DVFS_FRONTEND -DHAVE_STRL")

# Let's include oboe
set (OBOE_DIR oboe)
add_subdirectory (${OBOE_DIR} oboe)
include_directories (${OBOE_DIR}/include)
include_directories (${OBOE_DIR}/src)

include_directories("libretro/libretro-common/include")

set (LIBRETRO_COMMON
        libretro/libretro-common/vfs/vfs_implementation.c
        libretro/libretro-common/string/stdstring.c
        libretro/libretro-common/encodings/encoding_utf.c
        libretro/libretro-common/file/file_path.c
        libretro/libretro-common/time/rtime.c
)

# Aow Monika: rcheevos (MIT, v12.5.0) cho RetroAchievements trong game. Bỏ file RAIntegration (chỉ dành cho Windows).
file(GLOB RC_SRC
        rcheevos/src/*.c
        rcheevos/src/rapi/*.c
        rcheevos/src/rcheevos/*.c
        rcheevos/src/rhash/*.c
)
list(FILTER RC_SRC EXCLUDE REGEX ".*rc_client_raintegration\\.c$")

add_library(libretrodroid SHARED
        libretrodroidjni.h
        libretrodroidjni.cpp
        libretrodroid.h
        libretrodroid.cpp
        log.h
        core.h
        core.cpp
        video.h
        video.cpp
        immersivemode.h
        immersivemode.cpp
        videolayout.h
        videolayout.cpp
        renderers/renderer.h
        renderers/renderer.cpp
        renderers/es3/es3utils.h
        renderers/es3/es3utils.cpp
        renderers/es3/framebufferrenderer.h
        renderers/es3/framebufferrenderer.cpp
        renderers/es2/imagerendereres2.h
        renderers/es2/imagerendereres2.cpp
        renderers/es3/imagerendereres3.h
        renderers/es3/imagerendereres3.cpp
        audio.h
        audio.cpp
        resamplers/resampler.h
        resamplers/linearresampler.h
        resamplers/linearresampler.cpp
        resamplers/sincresampler.h
        resamplers/sincresampler.cpp
        fpssync.h
        fpssync.cpp
        environment.h
        environment.cpp
        input.h
        input.cpp
        shadermanager.h
        shadermanager.cpp
        rumble.h
        rumble.cpp
        rumblestate.h
        rumblestate.cpp
        utils/javautils.h
        utils/javautils.cpp
        utils/utils.cpp
        utils/utils.h
        utils/jnistring.h
        utils/jnistring.cpp
        utils/libretrodroidexception.h
        utils/libretrodroidexception.cpp
        utils/rect.h
        utils/rect.cpp
        errorcodes.h
        errorcodes.cpp
        diag.h
        perfstats.h
        inputqueue.h
        vsyncgate.h
        vsyncgate.cpp
        presenttracker.h
        presenttracker.cpp
        diag.cpp
        vfs/vfs.h
        vfs/vfs.cpp
        vfs/vfsfile.h
        vfs/vfsfile.cpp
        vfs/fdwrapper.h
        vfs/fdwrapper.cpp
        microphone/microphone.h
        microphone/microphone.cpp
        microphone/microphoneinterface.h
        microphone/microphoneinterface.cpp
        ${LIBRETRO_COMMON}
        achievements.h
        achievements.cpp
        achievementsjni.cpp
        ${RC_SRC}
)
target_include_directories(libretrodroid PRIVATE rcheevos/include rcheevos/src)
# rc_client_begin_identify_and_load_game chỉ khai báo khi có RC_CLIENT_SUPPORTS_HASH (áp cho cả mã rcheevos lẫn achievements.cpp).
target_compile_definitions(libretrodroid PRIVATE RC_CLIENT_SUPPORTS_HASH)

# Support 16k pages for Android 15
target_link_options(libretrodroid PRIVATE "-Wl,-z,max-page-size=16384")
# Aow Monika (V212): NDK r22 trở xuống cần thêm common-page-size=16384 thì PT_LOAD mới căn 16 KB thật
# (lỗi của trình liên kết cũ); kiểm bằng scripts/check-play-apk.py.
target_link_options(libretrodroid PRIVATE "-Wl,-z,common-page-size=16384")
# V205: BuildId sha1 để tombstone khớp đúng .so khi giải mã ký hiệu (scripts/crash-report-detail.py,
# scripts/package-native-symbols.py). Không thêm -s ở bước link: giữ ký hiệu cho gói gỡ lỗi phát hành.
target_link_options(libretrodroid PRIVATE "-Wl,--build-id=sha1")

# add lib dependencies
target_link_libraries(libretrodroid
                      android
                      log 
                      EGL
                      oboe
                      GLESv3
)
