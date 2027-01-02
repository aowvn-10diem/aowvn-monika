#!/usr/bin/env python3
"""V198: dựng thử từ nguồn ghim; chỉ tạo artifact, không đăng hay sửa config."""
import argparse
import configparser
import hashlib
import json
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SHA = re.compile(r"[0-9a-f]{40}")
ABIS = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
PSP_SUBMODULE_REPOS = {
    "ext/OpenXR-SDK": "https://github.com/KhronosGroup/OpenXR-SDK.git",
    "ext/SPIRV-Cross": "https://github.com/KhronosGroup/SPIRV-Cross.git",
    "ext/aemu_postoffice": "https://github.com/Kethen/aemu_postoffice.git",
    "ext/armips": "https://github.com/Kingcom/armips.git",
    "ext/armips/ext/filesystem": "https://github.com/Kingcom/filesystem.git",
    "ext/cpu_features": "https://github.com/google/cpu_features.git",
    "ext/glslang": "https://github.com/hrydgard/glslang.git",
    "ext/libadrenotools": "https://github.com/bylaws/libadrenotools.git",
    "ext/libadrenotools/lib/linkernsbypass": "https://github.com/bylaws/liblinkernsbypass/",
    "ext/libchdr": "https://github.com/rtissera/libchdr.git",
    "ext/lua": "https://github.com/hrydgard/ppsspp-lua.git",
    "ext/miniupnp": "https://github.com/miniupnp/miniupnp.git",
    "ext/rapidjson": "https://github.com/Tencent/rapidjson.git",
    "ext/rapidjson/thirdparty/gtest": "https://github.com/google/googletest.git",
    "ext/rcheevos": "https://github.com/RetroAchievements/rcheevos.git",
    "ext/zstd": "https://github.com/facebook/zstd.git",
    "libretro/libretro-common": "https://github.com/libretro/libretro-common.git"
}
PSP_UNUSED_SUBMODULES = [
    "SDL/macOS",
    "assets/debugger",
    "ext/discord-rpc",
    "ext/freetype",
    "ext/nanosvg",
    "ext/oboe",
    "frametests",
    "ios/MoltenVK",
    "pspautotests"
]
PSP_LICENSE_FILES = [
    "LICENSE.TXT",
    "ext/OpenXR-SDK/COPYING.adoc",
    "ext/OpenXR-SDK/LICENSE",
    "ext/OpenXR-SDK/LICENSES/Apache-2.0.txt",
    "ext/OpenXR-SDK/LICENSES/BSD-3-Clause.txt",
    "ext/OpenXR-SDK/LICENSES/BSL-1.0.txt",
    "ext/OpenXR-SDK/LICENSES/CC-BY-4.0.txt",
    "ext/OpenXR-SDK/LICENSES/CC0-1.0.txt",
    "ext/OpenXR-SDK/LICENSES/ISC.txt",
    "ext/OpenXR-SDK/LICENSES/LicenseRef-Khronos-Free-Use-License-for-Software-and-Documentation.txt",
    "ext/OpenXR-SDK/LICENSES/LicenseRef-KhronosSpecCopyright-WithNormativeWording-v10.txt",
    "ext/OpenXR-SDK/LICENSES/LicenseRef-jsoncpp-public-domain.txt",
    "ext/OpenXR-SDK/LICENSES/MIT.txt",
    "ext/OpenXR-SDK/LICENSES/OFL-1.1-RFN.txt",
    "ext/OpenXR-SDK/LICENSES/Unlicense.txt",
    "ext/OpenXR-SDK/LICENSES/Zlib.txt",
    "ext/OpenXR-SDK/src/external/jnipp/LICENSE",
    "ext/OpenXR-SDK/src/external/jsoncpp/LICENSE",
    "ext/SPIRV-Cross/LICENSE",
    "ext/SPIRV-Cross/LICENSES/Apache-2.0.txt",
    "ext/SPIRV-Cross/LICENSES/CC-BY-4.0.txt",
    "ext/SPIRV-Cross/LICENSES/LicenseRef-KhronosFreeUse.txt",
    "ext/SPIRV-Cross/LICENSES/MIT.txt",
    "ext/aemu_postoffice/LICENSE",
    "ext/aemu_postoffice/ext/tinyalloc-master/LICENSE",
    "ext/armips/LICENSE.txt",
    "ext/armips/ext/filesystem/LICENSE",
    "ext/cityhash/COPYING",
    "ext/cpu_features/LICENSE",
    "ext/ffmpeg/COPYING.LGPLv2.1",
    "ext/ffmpeg/LICENSE.md",
    "ext/gason/LICENSE",
    "ext/glslang/LICENSE.txt",
    "ext/glslang/license-checker.cfg",
    "ext/libadrenotools/LICENSE",
    "ext/libadrenotools/lib/linkernsbypass/LICENSE",
    "ext/libchdr/LICENSE.txt",
    "ext/libchdr/deps/lzma-24.05/LICENSE",
    "ext/libchdr/deps/zlib-1.3.1/LICENSE",
    "ext/libchdr/deps/zlib-1.3.1/contrib/dotzlib/LICENSE_1_0.txt",
    "ext/libchdr/deps/zstd-1.5.6/COPYING",
    "ext/libchdr/deps/zstd-1.5.6/LICENSE",
    "ext/libchdr/deps/zstd-1.5.6/build/LICENSE",
    "ext/libdeflate/COPYING",
    "ext/miniupnp/LICENSE",
    "ext/naett-lib/LICENSE",
    "ext/portable-file-dialogs/COPYING",
    "ext/rapidjson/bin/jsonschema/LICENSE",
    "ext/rapidjson/contrib/natvis/LICENSE",
    "ext/rapidjson/license.txt",
    "ext/rapidjson/thirdparty/gtest/googlemock/LICENSE",
    "ext/rapidjson/thirdparty/gtest/googlemock/scripts/generator/LICENSE",
    "ext/rapidjson/thirdparty/gtest/googletest/LICENSE",
    "ext/rcheevos/LICENSE",
    "ext/snappy/COPYING",
    "ext/udis86/LICENSE",
    "ext/zlib/LICENSE",
    "ext/zstd/COPYING",
    "ext/zstd/LICENSE",
    "ext/zstd/build/LICENSE",
    "libretro/libretro-common/formats/h264/COPYING.MIT",
    "libretro/libretro-common/formats/h264/COPYING.OpenH264"
]
CITRA_SUBMODULE_REPOS = {
    "externals/boost": "https://github.com/PabloMK7/ext-boost.git",
    "externals/catch2": "https://github.com/catchorg/Catch2",
    "externals/cpp-jwt": "https://github.com/arun11299/cpp-jwt.git",
    "externals/cryptopp": "https://github.com/weidai11/cryptopp.git",
    "externals/cryptopp-cmake": "https://github.com/abdes/cryptopp-cmake.git",
    "externals/cubeb": "https://github.com/mozilla/cubeb",
    "externals/dds-ktx": "https://github.com/septag/dds-ktx",
    "externals/discord-rpc": "https://github.com/PabloMK7/discord-rpc.git",
    "externals/dynarmic": "https://github.com/azahar-emu/dynarmic.git",
    "externals/enet": "https://github.com/lsalzman/enet.git",
    "externals/faad2/faad2": "https://github.com/knik0/faad2",
    "externals/fmt": "https://github.com/fmtlib/fmt.git",
    "externals/glslang": "https://github.com/KhronosGroup/glslang",
    "externals/inih/inih": "https://github.com/benhoyt/inih.git",
    "externals/libadrenotools": "https://github.com/bylaws/libadrenotools",
    "externals/libadrenotools/lib/linkernsbypass": "https://github.com/bylaws/liblinkernsbypass/",
    "externals/library-headers": "https://github.com/PabloMK7/ext-library-headers.git",
    "externals/libressl": "https://github.com/PabloMK7/ext-libressl-portable.git",
    "externals/libusb/libusb": "https://github.com/libusb/libusb.git",
    "externals/libyuv": "https://github.com/lemenkov/libyuv.git",
    "externals/lodepng/lodepng": "https://github.com/lvandeve/lodepng.git",
    "externals/nihstro": "https://github.com/neobrain/nihstro.git",
    "externals/oaknut": "https://github.com/merryhime/oaknut.git",
    "externals/openal-soft": "https://github.com/kcat/openal-soft",
    "externals/sdl2/SDL": "https://github.com/libsdl-org/SDL",
    "externals/sirit": "https://github.com/PabloMK7/sirit",
    "externals/sirit/externals/SPIRV-Headers": "https://github.com/KhronosGroup/SPIRV-Headers",
    "externals/soundtouch": "https://codeberg.org/soundtouch/soundtouch.git",
    "externals/teakra": "https://github.com/wwylele/teakra.git",
    "externals/vma": "https://github.com/GPUOpen-LibrariesAndSDKs/VulkanMemoryAllocator",
    "externals/vulkan-headers": "https://github.com/KhronosGroup/Vulkan-Headers",
    "externals/xbyak": "https://github.com/herumi/xbyak.git",
    "externals/zstd": "https://github.com/facebook/zstd.git"
}
# Nhánh lồng mà bản dựng LIBRETRO cho Android không đọc tới (test, công cụ, driver Adreno).
CITRA_UNUSED_SUBMODULES = [
    "externals/cubeb/cmake/sanitizers-cmake",
    "externals/cubeb/googletest",
]
CITRA_LICENSE_FILES = [
    "externals/boost/LICENSE_1_0.txt",
    "externals/catch2/LICENSE.txt",
    "externals/cpp-jwt/LICENSE",
    "externals/cryptopp-cmake/LICENSE",
    "externals/cryptopp/License.txt",
    "externals/cubeb/LICENSE",
    "externals/dds-ktx/LICENSE",
    "externals/discord-rpc/LICENSE",
    "externals/dynarmic/LICENSE.txt",
    "externals/dynarmic/externals/catch/LICENSE.txt",
    "externals/dynarmic/externals/fmt/LICENSE.rst",
    "externals/dynarmic/externals/mcl/LICENSE",
    "externals/dynarmic/externals/oaknut/LICENSE",
    "externals/dynarmic/externals/robin-map/LICENSE",
    "externals/dynarmic/externals/xbyak/COPYRIGHT",
    "externals/dynarmic/externals/zycore/LICENSE",
    "externals/dynarmic/externals/zydis/LICENSE",
    "externals/enet/LICENSE",
    "externals/faad2/faad2/COPYING",
    "externals/fmt/LICENSE",
    "externals/glslang/LICENSE.txt",
    "externals/glslang/LICENSES/AML-glslang.txt",
    "externals/glslang/LICENSES/Apache-2.0.txt",
    "externals/glslang/LICENSES/BSD-2-Clause.txt",
    "externals/glslang/LICENSES/BSD-3-Clause.txt",
    "externals/glslang/LICENSES/Bison-exception-2.2.txt",
    "externals/glslang/LICENSES/GPL-3.0-or-later.txt",
    "externals/glslang/LICENSES/MIT-Khronos-old.txt",
    "externals/glslang/LICENSES/MIT.txt",
    "externals/inih/inih/LICENSE.txt",
    "externals/libadrenotools/LICENSE",
    "externals/libadrenotools/lib/linkernsbypass/LICENSE",
    "externals/library-headers/fdk-aac/NOTICE",
    "externals/library-headers/ffmpeg/COPYING.GPLv2",
    "externals/library-headers/ffmpeg/COPYING.GPLv3",
    "externals/library-headers/ffmpeg/COPYING.LGPLv2.1",
    "externals/library-headers/ffmpeg/COPYING.LGPLv3",
    "externals/library-headers/ffmpeg/LICENSE.md",
    "externals/libressl/COPYING",
    "externals/libusb/libusb/COPYING",
    "externals/libyuv/LICENSE",
    "externals/lodepng/lodepng/LICENSE",
    "externals/nihstro/license.txt",
    "externals/oaknut/LICENSE",
    "externals/openal-soft/COPYING",
    "externals/sdl2/SDL/LICENSE.txt",
    "externals/sdl2/SDL/Xcode-iOS/Demos/data/bitmapfont/license.txt",
    "externals/sdl2/SDL/Xcode/SDL/pkg-support/resources/License.txt",
    "externals/sdl2/SDL/src/hidapi/LICENSE-bsd.txt",
    "externals/sdl2/SDL/src/hidapi/LICENSE-gpl3.txt",
    "externals/sdl2/SDL/src/hidapi/LICENSE-orig.txt",
    "externals/sdl2/SDL/src/hidapi/LICENSE.txt",
    "externals/sdl2/SDL/src/video/yuv2rgb/LICENSE",
    "externals/sdl2/SDL/test/COPYING",
    "externals/sdl2/SDL/visualtest/COPYING.txt",
    "externals/sirit/LICENSE.txt",
    "externals/sirit/externals/SPIRV-Headers/LICENSE",
    "externals/soundtouch/COPYING.TXT",
    "externals/teakra/LICENSE",
    "externals/vma/LICENSE.txt",
    "externals/vulkan-headers/LICENSE.md",
    "externals/vulkan-headers/LICENSES/Apache-2.0.txt",
    "externals/vulkan-headers/LICENSES/MIT.txt",
    "externals/xbyak/COPYRIGHT",
    "externals/zstd/COPYING",
    "externals/zstd/LICENSE",
    "externals/zstd/build/LICENSE",
    "license.txt"
]
CITRA_OUTPUT = "citra_libretro_android.so"
# V212: PS1 cho bản Play. libpicofe chỉ dùng cho bản dựng máy tính/handheld, không cho Android.mk.
PCSX_UNUSED_SUBMODULES = ["frontend/libpicofe"]
PCSX_LICENSE_FILES = [
    "COPYING",
    "deps/libchdr/LICENSE.txt",
    "deps/libchdr/deps/lzma-26.02/LICENSE",
]
# V212: NDS arm64 cho bản Play. melonDS DS kéo phụ thuộc bằng FetchContent lúc cấu hình; recipe ghim
# từng nguồn theo SHA, lấy trước vào FETCHCONTENT_BASE_DIR và tắt mạng của FetchContent.
MDS_DEPS_DIR = ".monika-deps"
MDS_FETCH_REPOS = {
    "melonDS": "https://github.com/JesseTG/melonDS.git",
    "libretro-common": "https://github.com/libretro/libretro-common.git",
    "embed-binaries": "https://github.com/andoalon/embed-binaries.git",
    "glm": "https://github.com/g-truc/glm.git",
    "libslirp": "https://github.com/JesseTG/libslirp-mirror.git",
    "pntr": "https://github.com/robloach/pntr.git",
    "fmt": "https://github.com/fmtlib/fmt.git",
    "yamc": "https://github.com/yohhoy/yamc.git",
    "span-lite": "https://github.com/martinmoene/span-lite.git",
    "date": "https://github.com/HowardHinnant/date.git",
    "zlib": "https://github.com/madler/zlib.git",
}
MDS_LICENSE_FILES = [
    "LICENSE",
    ".monika-deps/melonds-src/LICENSE",
    ".monika-deps/melonds-src/freebios/drastic_bios_readme.txt",
    ".monika-deps/melonds-src/src/blip-buf/license.txt",
    ".monika-deps/melonds-src/src/dolphin/license_dolphin.txt",
    ".monika-deps/melonds-src/src/fatfs/LICENSE.txt",
    ".monika-deps/melonds-src/src/teakra/LICENSE",
    ".monika-deps/melonds-src/src/tiny-AES-c/unlicense.txt",
    ".monika-deps/embed-binaries-src/LICENSE",
    ".monika-deps/glm-src/copying.txt",
    ".monika-deps/libslirp-src/COPYRIGHT",
    ".monika-deps/pntr-src/LICENSE.md",
    ".monika-deps/fmt-src/LICENSE",
    ".monika-deps/yamc-src/LICENSE",
    ".monika-deps/span-lite-src/LICENSE.txt",
    ".monika-deps/date-src/LICENSE.txt",
    ".monika-deps/zlib-src/LICENSE",
]
MDS_OUTPUT = "melondsds_libretro_android.so"
# codeberg hay trả 429 cho máy CI; SHA đã ghim nên bản sao cho đúng cùng nội dung.
FETCH_MIRRORS = {
    "https://codeberg.org/soundtouch/soundtouch.git": "https://github.com/azahar-emu/soundtouch.git",
}
RECIPES = {
    "fceumm": {
        "recipe": "fceumm-ndk-v1",
        "repository": "https://github.com/libretro/libretro-fceumm.git",
        "androidMk": "jni/Android.mk",
        "license": "GPL-2.0-or-later",
        "licenseFiles": ["Copying", "src/ntsc/license.txt"],
    },
    "gambatte": {
        "recipe": "gambatte-ndk-v1",
        "repository": "https://github.com/libretro/gambatte-libretro.git",
        "androidMk": "libgambatte/libretro/jni/Android.mk",
        "license": "GPL-2.0-only",
        "licenseFiles": ["COPYING"],
    },
    "mgba": {
        "recipe": "mgba-cmake-v1",
        "repository": "https://github.com/libretro/mgba.git",
        "license": "MPL-2.0",
        "licenseFiles": ["LICENSE", "src/third-party/inih/LICENSE.txt"],
    },
    "ppsspp": {
        "recipe": "ppsspp-cmake-v1",
        "repository": "https://github.com/hrydgard/ppsspp.git",
        "license": "GPL-2.0-or-later",
        "licenseFiles": PSP_LICENSE_FILES,
        "submodules": PSP_SUBMODULE_REPOS,
        "unused": PSP_UNUSED_SUBMODULES,
    },
    "citra": {
        "recipe": "citra-cmake-v2",
        "repository": "https://github.com/libretro/citra.git",
        "license": "GPL-2.0-or-later",
        "licenseFiles": CITRA_LICENSE_FILES,
        "submodules": CITRA_SUBMODULE_REPOS,
        "unused": CITRA_UNUSED_SUBMODULES,
        # Cần C++20 nên NDK 22 chung không dựng được; NDK và API theo CI của upstream.
        "toolchain": {"ndk": "29.0.14206865", "api": 21},
        "abis": {"arm64-v8a"},
    },
    "pcsx_rearmed": {
        "recipe": "pcsx-rearmed-ndk-v1",
        "repository": "https://github.com/libretro/pcsx_rearmed.git",
        "androidMk": "jni/Android.mk",
        "license": "GPL-2.0-only",
        "licenseFiles": PCSX_LICENSE_FILES,
        "submodules": {},
        "unused": PCSX_UNUSED_SUBMODULES,
    },
    "melondsds": {
        "recipe": "melondsds-cmake-v1",
        "repository": "https://github.com/JesseTG/melonds-ds.git",
        "license": "GPL-3.0-or-later",
        "licenseFiles": MDS_LICENSE_FILES,
        "fetchContent": MDS_FETCH_REPOS,
        # Bản vá của Monika: nơi áp (None = cây nguồn chính, hoặc tên một nguồn trong fetchContent).
        "patches": {
            "engines/patches/melondsds/libretro-rom-mmap.patch": None,
            "engines/patches/melondsds/melonds-it-ram.patch": "melonDS",
        },
        # C++17 + libc++ mới hơn NDK 22; dùng NDK đã có sẵn trong bộ đệm CI của citra.
        "toolchain": {"ndk": "29.0.14206865", "api": 26},
        "abis": {"arm64-v8a"},
    },
}
CMAKE_CORES = {"mgba", "ppsspp", "citra", "melondsds"}
SYMBOL_CORES = {"ppsspp", "citra"}  # bắt buộc giữ debug info để giải crash
# Lõi dựng lâu (số phút CI tối đa; mặc định 25): PR chỉ dựng khi mục lock của lõi đó đổi.
TIMEOUT_MINUTES = {"citra": 120, "melondsds": 60}
NEEDED = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so"}
PSP_NEEDED = NEEDED | {"libGLESv2.so", "libEGL.so", "libOpenSLES.so", "libz.so", "libvulkan.so"}
NEEDED_BY_CORE = {"ppsspp": PSP_NEEDED, "citra": NEEDED | {"libOpenSLES.so"},
                  "pcsx_rearmed": NEEDED | {"libz.so"},
                  "melondsds": NEEDED | {"libz.so", "libGLESv2.so", "libEGL.so"}}
EXPORTS = {
    "retro_api_version", "retro_init", "retro_deinit", "retro_get_system_info",
    "retro_get_system_av_info", "retro_set_environment", "retro_set_video_refresh",
    "retro_set_audio_sample", "retro_set_audio_sample_batch", "retro_set_input_poll",
    "retro_set_input_state", "retro_set_controller_port_device", "retro_reset",
    "retro_run", "retro_serialize_size", "retro_serialize", "retro_unserialize",
    "retro_cheat_reset", "retro_cheat_set", "retro_load_game",
    "retro_load_game_special", "retro_unload_game", "retro_get_region",
    "retro_get_memory_data", "retro_get_memory_size",
}


def run(args, cwd=None):
    done = subprocess.run([str(a) for a in args], cwd=cwd, text=True, stdout=subprocess.PIPE)
    if done.returncode:
        # Ninja in lỗi biên dịch ra stdout; không in lại thì log CI chỉ còn mã thoát.
        print(done.stdout[-12000:], file=sys.stderr, flush=True)
        done.check_returncode()
    return done.stdout.strip()


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def load_lock(path, config_path):
    lock = json.loads(path.read_text())
    config = json.loads(config_path.read_text())
    if lock["schemaVersion"] != 1:
        raise ValueError("Phiên bản lock chưa hỗ trợ")
    inventory = lock["inventory"]
    for key in ("cores", "modules"):
        names = inventory[key]
        if len(set(names)) != len(names) or set(names) != set(config[key]):
            raise ValueError("Kiểm kê không khớp config: " + key)
    if (len(inventory["additional"]) != 3 or
            set(inventory["additional"]) != {"renpy8", "ruffle", "ppsspp-system"}):
        raise ValueError("Thiếu engine web/native phụ trợ")
    tools = lock["toolchain"]
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", tools["ndk"]):
        raise ValueError("NDK phải là phiên bản cố định")
    if tools["api"] != 26:
        raise ValueError("Chưa kiểm API này")
    if (tools.get("cmake") != "3.22.1" or tools.get("cmakeBuild") != "3.22.1-g37088a8"
            or tools.get("ninja") != "1.10.2"):
        raise ValueError("CMake/Ninja phải khớp phiên bản recipe đã kiểm")
    if not lock["cores"] or set(lock["cores"]) - set(inventory["cores"]):
        raise ValueError("Không có recipe hoặc recipe ngoài kiểm kê")
    for name, core in lock["cores"].items():
        recipe = RECIPES.get(name)
        if recipe is None:
            raise ValueError("Recipe mới cần triển khai và tiền duyệt")
        if any(core.get(key) != recipe[key] for key in
               ("recipe", "repository", "license", "licenseFiles")):
            raise ValueError("Nguồn/giấy phép chưa khớp recipe")
        if not SHA.fullmatch(core["commit"]):
            raise ValueError("Nguồn phải ghim SHA đầy đủ")
        if (not core["abis"] or len(set(core["abis"])) != len(core["abis"])
                or set(core["abis"]) - recipe.get("abis", ABIS.keys())):
            raise ValueError("ABI chưa kiểm hoặc trùng")
        if core.get("toolchain") != recipe.get("toolchain"):
            raise ValueError("Toolchain riêng chưa khớp recipe")
        repos = recipe.get("submodules")
        if repos is not None:
            modules = core["submodules"]
            if (not isinstance(modules, list) or len(modules) != len(repos)
                    or any(not isinstance(m, dict) or set(m) != {"path", "repository", "commit"}
                           or any(not isinstance(v, str) for v in m.values()) for m in modules)
                    or {m["path"]: m["repository"] for m in modules} != repos
                    or any(not SHA.fullmatch(m["commit"]) for m in modules)):
                raise ValueError("Submodule phải ghim đủ đường/nguồn/SHA đã duyệt: " + name)
        elif core["submodules"] != []:
            raise ValueError("Recipe chưa hỗ trợ submodule")
        fetches = recipe.get("fetchContent")
        if fetches is not None:
            pinned = core.get("fetchContent")
            if (not isinstance(pinned, list) or len(pinned) != len(fetches)
                    or any(not isinstance(m, dict) or set(m) != {"name", "repository", "commit"}
                           or any(not isinstance(v, str) for v in m.values()) for m in pinned)
                    or {m["name"]: m["repository"] for m in pinned} != fetches
                    or any(not SHA.fullmatch(m["commit"]) for m in pinned)):
                raise ValueError("FetchContent phải ghim đủ tên/nguồn/SHA đã duyệt: " + name)
        elif core.get("fetchContent", []) != []:
            raise ValueError("Recipe chưa hỗ trợ FetchContent")
        if core["dependencies"] != []:
            raise ValueError("Recipe đầu chưa hỗ trợ phụ thuộc ngoài cây nguồn")
        check_patches(name, core["patches"], recipe.get("patches", {}))
    return lock


def check_patches(name, patches, allowed):
    """Bản vá trong lock phải đúng danh sách của recipe và khớp sha256 của tệp trong repo."""
    if (not isinstance(patches, list)
            or any(not isinstance(p, dict) or set(p) != {"file", "sha256"} for p in patches)
            or [p["file"] for p in patches] != sorted(allowed)):
        raise ValueError("Bản vá không khớp recipe đã duyệt: " + name)
    for patch in patches:
        if digest(ROOT / patch["file"]) != patch["sha256"]:
            raise ValueError("Bản vá đã đổi mà lock chưa ghi sha256 mới: " + patch["file"])


def apply_patches(core, recipe, source):
    """Áp bản vá rồi ghi thành commit trong cây nguồn tạm: gói nguồn đính kèm (GPL) là đúng mã đã dựng."""
    for patch in core["patches"]:
        target = recipe["patches"][patch["file"]]
        tree = source if target is None else fetch_content_dir(source, target)
        run(["git", "apply", "--index", "--whitespace=nowarn", ROOT / patch["file"]], tree)
        run(["git", "-c", "user.name=Aow Monika", "-c", "user.email=monika@aow.vn", "commit", "-q",
             "-m", "Aow Monika: " + Path(patch["file"]).name], tree)


def toolchain_of(lock, core_id):
    """Toolchain chung, trừ các khóa recipe của lõi ghi đè."""
    return {**lock["toolchain"], **RECIPES[core_id].get("toolchain", {})}


# Đổi một trong các tệp này thì mọi lõi có thể ra khác → PR dựng lại tất cả.
BUILD_FILES = ("scripts/prepare-core-build.py", "scripts/package-native-symbols.py",
               ".github/workflows/build-cores.yml")


def plan(lock, only=None):
    """Ma trận lõi × ABI. only=None thì mọi lõi; ngược lại chỉ các lõi có tên trong only (rỗng = không dựng gì)."""
    return {"include": [{"core": name, "abi": abi, "ndk": toolchain_of(lock, name)["ndk"],
                         "timeout": TIMEOUT_MINUTES.get(name, 25)}
                        for name, core in sorted(lock["cores"].items())
                        if only is None or name in only
                        for abi in core["abis"]]}


def changed_cores(root, base_rev, lock, config):
    """Lõi mà PR (so từ điểm tách khỏi base_rev) có thể làm đổi bản dựng. None = không đọc được base, dựng tất cả."""
    def git(*args):
        return subprocess.run(["git", "-C", str(root), *args], check=True, capture_output=True,
                              text=True, encoding="utf-8").stdout

    try:
        fork = git("merge-base", base_rev, "HEAD").strip()
        files = git("diff", "--name-only", "--no-renames", fork, "HEAD").splitlines()
        base_lock = json.loads(git("show", fork + ":engines/sources.lock.json"))
        base_cores = json.loads(git("show", fork + ":config/monika-config.json"))["cores"]
        if set(files) & set(BUILD_FILES) or any(
                base_lock[key] != lock[key] for key in ("schemaVersion", "toolchain")):
            return set(lock["cores"])
        return {name for name, core in lock["cores"].items()
                if base_lock["cores"].get(name) != core or base_cores.get(name) != config["cores"].get(name)}
    except (subprocess.CalledProcessError, OSError, ValueError, KeyError, TypeError, AttributeError) as error:
        print(f"Không đọc được nhánh đích ({type(error).__name__}): dựng đủ mọi lõi.", file=sys.stderr)
        return None


def fetch_pinned(repository, commit, directory):
    directory.mkdir(parents=True, exist_ok=True)
    run(["git", "init", "-q", directory])
    run(["git", "fetch", "-q", "--depth=1", repository, commit], directory)
    run(["git", "checkout", "-q", "--detach", "FETCH_HEAD"], directory)
    if run(["git", "rev-parse", "HEAD"], directory) != commit:
        raise ValueError("Commit checkout không khớp lock")


def verify_gitlinks(directory, prefix, modules, unused):
    """Đối chiếu gitlink và .gitmodules, không chạy git submodule update/--remote."""
    entries = {}
    for line in run(["git", "ls-tree", "-r", "HEAD"], directory).splitlines():
        meta, name = line.split("\t", 1)
        mode, kind, commit = meta.split()
        if kind == "commit":
            entries[name] = commit
    urls = {}
    module_file = directory / ".gitmodules"
    if module_file.exists():
        parser = configparser.RawConfigParser()
        parser.read_string(module_file.read_text())
        for section in parser.sections():
            path = parser[section]["path"]
            if path in urls:
                raise ValueError("Đường submodule bị trùng")
            urls[path] = parser[section]["url"]
    found = set()
    for path, commit in entries.items():
        full = prefix + "/" + path if prefix else path
        if full in unused:
            continue  # phần recipe không dựng (giao diện, test, nền tảng khác)
        expected = modules.get(full)
        if expected is None or expected["commit"] != commit or expected["repository"] != urls.get(path):
            raise ValueError("Gitlink/URL/SHA submodule không khớp lock: " + full)
        found.add(full)
    return found


def fetch_content_dir(source, name):
    """Thư mục FetchContent tự tìm khi FETCHCONTENT_FULLY_DISCONNECTED=ON."""
    return source / MDS_DEPS_DIR / (name.lower() + "-src")


def checkout(core, directory):
    fetch_pinned(core["repository"], core["commit"], directory)
    recipe = next((r for r in RECIPES.values() if r["recipe"] == core["recipe"]), {})
    if "submodules" not in recipe:
        if (directory / ".gitmodules").exists():
            raise ValueError("Có submodule chưa ghim; không tự tải")
    else:
        modules = {m["path"]: m for m in core["submodules"]}
        unused = recipe["unused"]
        found = verify_gitlinks(directory, "", modules, unused)
        for path in sorted(modules, key=lambda p: (p.count("/"), p)):
            if path not in found:
                raise ValueError("Submodule thiếu gitlink trước khi tải: " + path)
            module = modules[path]
            target = directory / path  # đường cố định trong recipe, không nhận path tự do
            # SHA đã ghim nên lấy từ bản sao nào cũng ra đúng nội dung.
            fetch_pinned(FETCH_MIRRORS.get(module["repository"], module["repository"]),
                         module["commit"], target)
            found |= verify_gitlinks(target, path, modules, unused)
        if found != set(modules):
            raise ValueError("Thiếu gitlink submodule trong nguồn")
    for module in core.get("fetchContent", []):
        # Đường cố định theo quy ước FetchContent (<tên thường>-src); tên đã đối chiếu recipe ở load_lock.
        fetch_pinned(module["repository"], module["commit"], fetch_content_dir(directory, module["name"]))
    for name in core["licenseFiles"]:
        file = directory / name
        if not file.is_file() or file.is_symlink() or not file.resolve().is_relative_to(directory.resolve()):
            raise ValueError("Thiếu giấy phép trong nguồn")


def elf_metadata(path, abi, readelf, nm, allowed_needed=NEEDED):
    data = path.read_bytes()
    cls, machine = ABIS[abi]
    if (len(data) < 20 or data[:4] != b"\x7fELF" or data[4] != cls or data[5] != 1
            or int.from_bytes(data[18:20], "little") != machine
            or int.from_bytes(data[16:18], "little") != 3):
        raise ValueError("ELF sai ABI hoặc không phải thư viện động")
    dynamic = run([readelf, "-d", path])
    needed = sorted(set(re.findall(r"Shared library: \[([^\]]+)\]", dynamic)))
    if set(needed) - allowed_needed:
        raise ValueError("Phụ thuộc không có trong gói/NDK: " + ",".join(needed))
    symbols = run([nm, "-D", "--defined-only", path])
    exported = {line.split()[-1] for line in symbols.splitlines() if line.split()}
    if EXPORTS - exported:
        raise ValueError("Thiếu hợp đồng libretro: " + ",".join(sorted(EXPORTS - exported)))
    notes = run([readelf, "-n", path])
    build_id = re.search(r"Build ID: ([0-9a-f]+)", notes)
    if not build_id:
        raise ValueError("Thiếu BuildId để giải ký hiệu")
    return {"needed": needed, "buildId": build_id.group(1)}


def require_debug_symbols(path, readelf):
    sections = run([readelf, "-S", path])
    if ".debug_info" not in sections or ".symtab" not in sections:
        raise ValueError("Thiếu debug info/symbol table; không nhận symbols dynamic-only")


def write_zip(directory, target):
    """Chỉ đóng gói file thường trong cây do builder tạo."""
    files = sorted(p for p in directory.rglob("*") if p.is_file())
    if not files:
        raise ValueError("Gói rỗng")
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
        for path in files:
            if path.is_symlink() or not path.resolve().is_relative_to(directory.resolve()):
                raise ValueError("Không đóng symlink hoặc đường dẫn ngoài gói")
            info = zipfile.ZipInfo(path.relative_to(directory).as_posix(), (2020, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, path.read_bytes())


def cmake_tools(lock, cmake):
    if cmake is None:
        raise ValueError("Recipe CMake cần công cụ ghim qua --cmake; không tự tìm/tải công cụ")
    cmake = cmake.resolve()
    if run([cmake, "--version"]).splitlines()[0] != "cmake version " + lock["toolchain"]["cmakeBuild"]:
        raise ValueError("CMake không khớp lock")
    ninja = cmake.with_name("ninja")
    if run([ninja, "--version"]) != lock["toolchain"]["ninja"]:
        raise ValueError("Ninja không khớp lock")
    return cmake, ninja


# Play bắt buộc thư viện native căn trang 16 KB (Android 15+); NDK 22 mặc định 4 KB nên phải truyền cờ.
PAGE_16K = "-Wl,-z,max-page-size=16384 -Wl,-z,common-page-size=16384"
SHARED_LINKER_FLAGS = "-DCMAKE_SHARED_LINKER_FLAGS=-Wl,--build-id=sha1 " + PAGE_16K


def build(core_id, source, abi, ndk, cmake=None, ninja=None):
    """Trả ELF cài và ELF giữ ký hiệu; đường/lệnh cố định trong recipe."""
    if core_id not in CMAKE_CORES:
        run([ndk / "ndk-build", "-j2", "NDK_PROJECT_PATH=" + str(source),
             "APP_BUILD_SCRIPT=" + str(source / RECIPES[core_id]["androidMk"]), "APP_ABI=" + abi,
             "APP_PLATFORM=android-26", "APP_STL=c++_static", "NDK_DEBUG=0", "APP_LDFLAGS=" + PAGE_16K], source)
        return source / "libs" / abi / "libretro.so", source / "obj/local" / abi / "libretro.so"
    directory = source.parent / "cmake-build"
    if core_id == "citra":
        # Toolchain kiểu cũ của NDK không chuyển ABI vào phép thử IPO nên upstream tự tắt LTO;
        # kiểu mới bật được LTO như bản buildbot, nhưng phải tự thêm -g cho ký hiệu debug.
        configured = run([cmake, "-S", source, "-B", directory, "-G", "Ninja",
             "-DCMAKE_MAKE_PROGRAM=" + str(ninja),
             "-DCMAKE_TOOLCHAIN_FILE=" + str(ndk / "build/cmake/android.toolchain.cmake"),
             "-DANDROID_USE_LEGACY_TOOLCHAIN_FILE=OFF",
             "-DCMAKE_C_FLAGS_RELEASE=-O3 -DNDEBUG -g", "-DCMAKE_CXX_FLAGS_RELEASE=-O3 -DNDEBUG -g",
             "-DANDROID_ABI=" + abi, "-DANDROID_PLATFORM=android-21", "-DANDROID_STL=c++_static",
             "-DCMAKE_BUILD_TYPE=Release", SHARED_LINKER_FLAGS,
             "-DENABLE_LIBRETRO=ON", "-DENABLE_TESTS=OFF", "-DENABLE_DEDICATED_ROOM=OFF",
             "-DENABLE_SDL2=OFF", "-DENABLE_QT=OFF", "-DENABLE_WEB_SERVICE=OFF",
             "-DENABLE_SCRIPTING=OFF", "-DENABLE_OPENAL=OFF", "-DENABLE_LIBUSB=OFF",
             "-DCITRA_ENABLE_BUNDLE_TARGET=OFF", "-DCITRA_WARNINGS_AS_ERRORS=OFF",
             "-DENABLE_OPT=0", "-DUSE_SANITIZERS=OFF", "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"], source)
        if "-- LTO enabled" not in configured.splitlines():
            raise ValueError("Citra không bật được LTO; không dựng bản khác với upstream")
        run([cmake, "--build", directory, "--target", "citra_libretro", "--parallel", "4"], source)
        library = directory / CITRA_OUTPUT
        return library, library
    if core_id == "melondsds":
        # Mọi phụ thuộc đã lấy theo SHA vào FETCHCONTENT_BASE_DIR; FULLY_DISCONNECTED cấm FetchContent tải thêm.
        run([cmake, "-S", source, "-B", directory, "-G", "Ninja",
             "-DCMAKE_MAKE_PROGRAM=" + str(ninja),
             "-DCMAKE_TOOLCHAIN_FILE=" + str(ndk / "build/cmake/android.toolchain.cmake"),
             "-DANDROID_ABI=" + abi, "-DANDROID_PLATFORM=android-26", "-DANDROID_STL=c++_static",
             "-DCMAKE_BUILD_TYPE=Release", SHARED_LINKER_FLAGS,
             "-DCMAKE_C_FLAGS_RELEASE=-O3 -DNDEBUG -g", "-DCMAKE_CXX_FLAGS_RELEASE=-O3 -DNDEBUG -g",
             "-DFETCHCONTENT_BASE_DIR=" + str(source / MDS_DEPS_DIR),
             "-DFETCHCONTENT_FULLY_DISCONNECTED=ON", "-DENABLE_OPENGL=OFF",
             "-DTRACY_ENABLE=OFF", "-DENABLE_TESTING=OFF"], source)
        run([cmake, "--build", directory, "--target", "melondsds_libretro", "--parallel", "4"], source)
        found = sorted(directory.rglob(MDS_OUTPUT))
        if len(found) != 1:
            raise ValueError("Không thấy đúng một tệp " + MDS_OUTPUT + " sau khi dựng")
        return found[0], found[0]
    if core_id == "ppsspp":
        run([cmake, "-S", source, "-B", directory, "-G", "Ninja",
             "-DCMAKE_MAKE_PROGRAM=" + str(ninja),
             "-DCMAKE_TOOLCHAIN_FILE=" + str(ndk / "build/cmake/android.toolchain.cmake"),
             "-DANDROID_ABI=" + abi, "-DANDROID_PLATFORM=android-26", "-DANDROID_STL=c++_static",
             "-DCMAKE_BUILD_TYPE=RelWithDebInfo", "-DCMAKE_CXX_STANDARD=17",
             SHARED_LINKER_FLAGS, "-DLIBRETRO=ON",
             "-DHEADLESS=OFF", "-DUNITTEST=OFF", "-DATLAS_TOOL=OFF", "-DOPENXR=OFF",
             "-DUSE_DISCORD=OFF", "-DUSE_CCACHE=OFF", "-DUSE_SYSTEM_FFMPEG=OFF",
             "-DUSE_SYSTEM_LIBPNG=OFF", "-DUSE_SYSTEM_ZSTD=OFF", "-DUSE_SYSTEM_LIBCHDR=OFF",
             "-DMOBILE_DEVICE=ON"], source)
        run([cmake, "--build", directory, "--target", "ppsspp_libretro", "--parallel", "2"], source)
        library = directory / "ppsspp_libretro_android.so"
        return library, library
    run([cmake, "-S", source, "-B", directory, "-G", "Ninja",
         "-DCMAKE_MAKE_PROGRAM=" + str(ninja),
         "-DCMAKE_TOOLCHAIN_FILE=" + str(ndk / "build/cmake/android.toolchain.cmake"),
         "-DANDROID_ABI=" + abi, "-DANDROID_PLATFORM=android-26", "-DANDROID_STL=c++_static",
         "-DCMAKE_BUILD_TYPE=RelWithDebInfo", SHARED_LINKER_FLAGS,
         "-DBUILD_LIBRETRO=ON", "-DSKIP_LIBRARY=ON", "-DDISABLE_FRONTENDS=ON",
         "-DDISABLE_DEPS=ON", "-DENABLE_DEBUGGERS=OFF", "-DENABLE_SCRIPTING=OFF",
         "-DUSE_EDITLINE=OFF", "-DUSE_FFMPEG=OFF", "-DUSE_MINIZIP=OFF",
         "-DUSE_LIBZIP=OFF", "-DUSE_ELF=OFF", "-DUSE_LUA=OFF", "-DUSE_LZMA=OFF",
         "-DUSE_EPOXY=OFF", "-DBUILD_GL=OFF", "-DBUILD_GLES2=OFF", "-DBUILD_GLES3=OFF"], source)
    run([cmake, "--build", directory, "--target", "mgba_libretro", "--parallel", "2"], source)
    library = directory / "mgba_libretro.so"
    return library, library


def prepare(lock, core_id, abi, ndk, output, lock_path, cmake=None):
    core = lock["cores"].get(core_id)
    if core is None or abi not in core["abis"]:
        raise ValueError("Core/ABI chưa có recipe đã kiểm; không tải binary thay thế")
    ndk = ndk.resolve()
    toolchain = toolchain_of(lock, core_id)
    properties = (ndk / "source.properties").read_text()
    revision = re.search(r"^Pkg.Revision\s*=\s*(\S+)", properties, re.M)
    if not revision or revision.group(1) != toolchain["ndk"]:
        raise ValueError("NDK không khớp lock")
    ninja = None
    if core_id in CMAKE_CORES:
        cmake, ninja = cmake_tools(lock, cmake)
    if output.exists():
        raise ValueError("Thư mục kết quả đã có; không ghi đè")
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="v198-") as tmp:
        temp = Path(tmp)
        source = temp / "source"
        checkout(core, source)
        apply_patches(core, RECIPES[core_id], source)
        # Chỉ recipe cố định trong mã, không chạy chuỗi lệnh do JSON/input cung cấp.
        library, symbol_library = build(core_id, source, abi, ndk, cmake, ninja)
        tools = ndk / "toolchains/llvm/prebuilt/linux-x86_64/bin"
        metadata = elf_metadata(library, abi, tools / "llvm-readelf", tools / "llvm-nm",
                                NEEDED_BY_CORE.get(core_id, NEEDED))
        if core_id in SYMBOL_CORES:
            require_debug_symbols(symbol_library, tools / "llvm-readelf")
        if run(["git", "status", "--porcelain", "--untracked-files=no"], source):
            raise ValueError("Build đã đổi nguồn tracked; chưa ghi nhận bản vá")
        stage = temp / "result"
        stage.mkdir()
        pack = temp / "pack"
        pack.mkdir()
        target = pack / (core_id + "_libretro_android.so")
        shutil.copyfile(library, target)
        if core_id in CMAKE_CORES:
            run([tools / "llvm-strip", "--strip-unneeded", target])
        for name in core["licenseFiles"]:
            dest = pack / "LICENSES" / name
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source / name, dest)
        recipe_sha = run(["git", "rev-parse", "HEAD"], ROOT)
        if not SHA.fullmatch(recipe_sha):
            raise ValueError("Không xác định được commit builder")
        provenance = {"core": core_id, "abi": abi, "repository": core["repository"],
                      "commit": core["commit"], "recipe": core["recipe"],
                      "builderCommit": recipe_sha, "lockSha256": digest(lock_path),
                      "recipeSha256": digest(Path(__file__)),
                      "toolchain": toolchain, "license": core["license"],
                      "submodules": core["submodules"], "fetchContent": core.get("fetchContent", []),
                      "patches": core["patches"], "dependencies": [], **metadata}
        (pack / "SOURCE.txt").write_text(
            f"{core['repository']}\nCommit: {core['commit']}\nLicense: {core['license']}\n"
            f"Builder: https://github.com/aowvn-10diem/aowvn-monika/commit/{recipe_sha}\n"
            f"Dựng từ nguồn bằng {'CMake/Ninja' if core_id in CMAKE_CORES else 'ndk-build'}; "
            "không lấy .so từ buildbot/AAR.\n"
            + "".join(f"Bản vá Aow Monika: {p['file']} (sha256 {p['sha256']})\n" for p in core["patches"]))
        (pack / "needed.txt").write_text("\n".join(metadata["needed"]) + "\n")
        manifest = {**provenance, "loadOrder": [target.name],
                    "files": {target.name: {"size": target.stat().st_size, "sha256": digest(target)}}}
        (pack / "manifest.json").write_text(json.dumps(manifest, indent=2) + "\n")
        archive = stage / f"{core_id}-{abi}.zip"
        write_zip(pack, archive)
        sources = stage / f"{core_id}-{core['commit']}-source.tar.gz"
        run(["git", "archive", "--format=tar.gz", "--prefix=" + core_id + "/",
             "--output=" + str(sources), "HEAD"], source)
        for module in core["submodules"]:
            name = module["path"].replace("/", "_")
            archive_path = stage / f"{core_id}-{name}-{module['commit']}-source.tar.gz"
            run(["git", "archive", "--format=tar.gz", "--prefix=" + core_id + "/" + module["path"] + "/",
                 "--output=" + str(archive_path), "HEAD"], source / module["path"])
        for module in core.get("fetchContent", []):
            dep = fetch_content_dir(source, module["name"])
            archive_path = stage / f"{core_id}-dep-{module['name']}-{module['commit']}-source.tar.gz"
            run(["git", "archive", "--format=tar.gz", "--prefix=" + core_id + "-deps/" + dep.name + "/",
                 "--output=" + str(archive_path), "HEAD"], dep)
        shutil.copyfile(__file__, stage / "BUILD-RECIPE.py")
        shutil.copyfile(lock_path, stage / "sources.lock.json")
        symbols = stage / f"symbols-{core_id}-{abi}.zip"
        symbol_source = temp / "symbols"
        symbol_source.mkdir()
        shutil.copyfile(symbol_library, symbol_source / target.name)
        run(["python3", ROOT / "scripts/package-native-symbols.py", "--pack", pack,
             "--source-root", symbol_source, "--readelf", tools / "llvm-readelf",
             "--abi", abi, "--output", symbols])
        provenance["artifacts"] = {p.name: {"size": p.stat().st_size, "sha256": digest(p)}
                                   for p in sorted(stage.iterdir())}
        (stage / "provenance.json").write_text(json.dumps(provenance, indent=2) + "\n")
        (stage / "SHA256SUMS").write_text("".join(
            f"{digest(p)}  {p.name}\n" for p in sorted(stage.iterdir()) if p.is_file()))
        # Kết quả chỉ xuất hiện sau khi mọi bước kiểm đã qua.
        shutil.copytree(stage, output)
    print("ĐẠT: " + core_id + "/" + abi + "; chỉ chuẩn bị artifact, chưa đăng.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--lock", type=Path, default=ROOT / "engines/sources.lock.json")
    parser.add_argument("--config", type=Path, default=ROOT / "config/monika-config.json")
    parser.add_argument("--plan", action="store_true")
    parser.add_argument("--base-rev", help="Commit nhánh đích của PR: chỉ lập kế hoạch cho lõi có thay đổi (dùng với --plan)")
    parser.add_argument("--core")
    parser.add_argument("--abi")
    parser.add_argument("--ndk", type=Path)
    parser.add_argument("--cmake", type=Path, help="CMake SDK ghim; Ninja cùng thư mục (mGBA/PSP)")
    parser.add_argument("--out", type=Path)
    args = parser.parse_args()
    lock = load_lock(args.lock, args.config)
    if args.plan:
        only = None
        if args.base_rev:
            only = changed_cores(ROOT, args.base_rev, lock, json.loads(args.config.read_text(encoding="utf-8")))
        print(json.dumps(plan(lock, only), separators=(",", ":")))
        return
    if not all((args.core, args.abi, args.ndk, args.out)):
        parser.error("Cần --plan hoặc đủ --core/--abi/--ndk/--out")
    prepare(lock, args.core, args.abi, args.ndk, args.out.resolve(), args.lock, args.cmake)


if __name__ == "__main__":
    main()
