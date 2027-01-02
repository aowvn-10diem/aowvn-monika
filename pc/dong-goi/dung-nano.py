#!/usr/bin/env python3
"""Dựng nano_j2me (MIT): trình chạy game Java không cần máy Java, là một lõi libretro chạy trong monika-khung (V217 mục 12). Lấy đúng commit đã ghim.

Cần git, CMake và gcc của MinGW-w64, có sẵn trên máy dựng Windows của GitHub; trên Linux dùng x86_64-w64-mingw32-gcc.
Ra pc/build/kem-theo/windows/nano. Chạy sau chuan-bi-retroarch.py. Sửa thêm dòng nào của bản gốc thì thêm vào SUA: danh sách đó được ghi
thành SUA-DOI.txt phát kèm. Không bật phần mạng của nó.
"""
import hashlib
import re
import shutil
import subprocess
import sys
from pathlib import Path

GOC = Path(__file__).resolve().parents[2]
NGUON = "https://github.com/lucinhu/nano_j2me"
COMMIT = "c2ef602c1c0a220b748e0fe536a2ed7c980bfc08"  # bản 0.6.5
CONG = "src/port/libretro/nj_port_libretro.c"
RMS = "src/midp/nj_lib_rms.c"
# Các dòng AowVN sửa (tệp, dòng cũ, dòng mới):
SUA = [
    # Monika đã cho mỗi game một thư mục save riêng; tên thư mục của bản gốc bỏ hết chữ có dấu.
    (CONG, 'snprintf(s->base_dir, sizeof s->base_dir, "%s/nano_j2me/%s",\n             s->save_dir, s->stem);', 'snprintf(s->base_dir, sizeof s->base_dir, "%s", s->save_dir);'),
    # Nhận mọi cỡ màn hình mà Monika đoán ra từ game, không chỉ bốn cỡ trong bảng chọn.
    (CONG, 'if (known && sscanf(v, "%dx%d", &w, &h) == 2 &&\n            w >= 128 && w <= 640 && h >= 128 && h <= 640) {', '(void)known;\n        if (sscanf(v, "%dx%d", &w, &h) == 2 &&\n            w >= 64 && w <= 800 && h >= 64 && h <= 800) {'),
    # Phông mặc định là phông Trung: nặng 38 MB RAM mà thiếu chữ Việt. Arial có trên mọi máy Windows, đủ dấu, và là phông máy Java vẫn dùng.
    (CONG, '"Fonts/msyh.ttc", "Fonts/simsun.ttc", "Fonts/segoeui.ttf"', '"Fonts/arial.ttf", "Fonts/tahoma.ttf", "Fonts/segoeui.ttf"'),
    # Chờ game vẽ xong lượt này rồi mới đưa hình ra (nhiều nhất 4 ms, game ngủ thì thôi ngay): bản gốc luôn đưa hình của lượt trước nên phím trễ thêm một lượt.
    (CONG, "static void lr_sleep_ms(void *ud, nj_u4 ms)\n{", "static unsigned long long vm_ngu_toi;\nstatic void lr_sleep_ms(void *ud, nj_u4 ms)\n{"),
    (CONG, "            lr_cond_broadcast(&s->cond);\n#endif\n            lr_cond_wait(&s->cond, &s->lock);\n#if NJ_LIBRETRO_HW\n            s->hw.parked = 0;\n#endif\n        }\n        lr_mutex_unlock(&s->lock);\n        return;\n    }\n\n    /* Teardown",
     "#endif\n            vm_ngu_toi = target;\n            lr_cond_broadcast(&s->cond);\n            lr_cond_wait(&s->cond, &s->lock);\n            vm_ngu_toi = 0;\n#if NJ_LIBRETRO_HW\n            s->hw.parked = 0;\n#endif\n        }\n        lr_mutex_unlock(&s->lock);\n        return;\n    }\n\n    /* Teardown"),
    (CONG, "    lr_cond_broadcast(&s->cond);\n#if NJ_LIBRETRO_HW\n    if (hw_active) {\n        lr_mutex_unlock(&s->lock);", "    lr_cond_broadcast(&s->cond);\n    unsigned long long da_ve = s->posted;\n    for (int cho = 0; cho < 4 && !s->fastforward && s->posted == da_ve && vm_ngu_toi <= lr_virtual_ms(s); cho++) {\n        (void)lr_cond_wait_ms(&s->cond, &s->lock, 1u);\n    }\n#if NJ_LIBRETRO_HW\n    if (hw_active) {\n        lr_mutex_unlock(&s->lock);"),
    # Vẽ đủ màu như máy Java. Mặc định là 16 bit màu: chuyển màu bị thành vệt.
    (CONG, "enum retro_pixel_format fmt = RETRO_PIXEL_FORMAT_RGB565;\n    size_t pixel_size;", "enum retro_pixel_format fmt = RETRO_PIXEL_FORMAT_XRGB8888;\n    size_t pixel_size;"),
    # Đồng hồ của bản gốc trên Windows chỉ nhích 15,6 ms một lần: cứ một phần tư giây game lại giật một lượt. Dùng đồng hồ đếm nhịp của Windows.
    (CONG, "    return (uint64_t)GetTickCount64() * 1000ull;", "    LARGE_INTEGER dem, moi_giay;\n    QueryPerformanceFrequency(&moi_giay);\n    QueryPerformanceCounter(&dem);\n    return (uint64_t)((double)dem.QuadPart / (double)moi_giay.QuadPart * 1e6);"),
    # Save ghi ra tệp bên cạnh rồi mới thay tệp cũ: bản gốc xóa trắng tệp cũ rồi ghi đè, văng hay mất điện giữa chừng là mất save.
    (RMS, '#include "nj_midp.h"\n', '#include "nj_midp.h"\n#include <errno.h>\n#include <io.h>\n#include <stdio.h>\n__declspec(dllimport) int __stdcall MoveFileExA(const char *, const char *, unsigned long);\n__declspec(dllimport) void __stdcall Sleep(unsigned long);\n'),
    (RMS, "} rs_writer;", "    char path[320];\n} rs_writer;"),
    (RMS, "    w->fp = fopen(path, \"wb\");\n    return w->fp != NULL;", "    {\n        char half[330];\n        snprintf(w->path, sizeof w->path, \"%s\", path);\n        snprintf(half, sizeof half, \"%s.tam\", path);\n        w->fp = fopen(half, \"wb\");\n    }\n    return w->fp != NULL;"),
    (RMS, "        if (fclose(w->fp) != 0) {\n            ok = 0;\n        }\n        w->fp = NULL;\n    }\n#endif\n    return ok;\n}\n\n/* ---- reader", "        char half[330];\n        int i;\n        snprintf(half, sizeof half, \"%s.tam\", w->path);\n        if (fflush(w->fp) != 0 || _commit(_fileno(w->fp)) != 0) ok = 0;\n        if (fclose(w->fp) != 0) ok = 0;\n        w->fp = NULL;\n        /* Trình diệt virus có khi đang giữ tệp cũ một lát. */\n        for (i = 0; ok && !MoveFileExA(half, w->path, 1 /* thay tệp đã có */); i++) {\n            if (i == 20) ok = 0; else Sleep(50);\n        }\n        if (!ok) remove(half);\n    }\n#endif\n    return ok;\n}\n\n/* ---- reader"),
    # Có save mà tệp đang bị giữ thì chờ, không coi như chưa có save.
    (RMS, "    r->fp = fopen(path, \"rb\");\n    return r->fp != NULL;", "    {\n        int i;\n        for (i = 0; !(r->fp = fopen(path, \"rb\")) && errno != ENOENT && i < 40; i++) Sleep(50);\n    }\n    return r->fp != NULL;"),
]
CUA_WINDOWS = {"kernel32.dll", "msvcrt.dll"}


def chay(*lenh: object) -> None:
    r = subprocess.run([str(x) for x in lenh], capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r.returncode:
        sys.exit(f"LỖI: {lenh[0]}\n" + (r.stdout + r.stderr)[-4000:])


def main() -> None:
    win = sys.platform == "win32"
    dau = "" if win else "x86_64-w64-mingw32-"
    ma, dung = GOC / "pc/build/nano/ma-nguon", GOC / "pc/build/nano/dung"
    if not (ma / ".git").is_dir():
        ma.mkdir(parents=True)
        chay("git", "init", "-q", ma)
    chay("git", "-C", ma, "fetch", "-q", "--depth", "1", NGUON, COMMIT)
    chay("git", "-C", ma, "-c", "core.autocrlf=false", "checkout", "-q", "--force", COMMIT)
    for tep, cu, moi in SUA:
        noi_dung = (ma / tep).read_text(encoding="utf-8")
        if noi_dung.count(cu) != 1:
            sys.exit(f"LỖI: {tep} không còn đúng một chỗ cần sửa: {cu[:60]}")
        (ma / tep).write_text(noi_dung.replace(cu, moi), encoding="utf-8", newline="\n")
    tat = [f"-DNJ_BUILD_{x}=OFF" for x in ("TESTS", "CLI", "SDL2", "EMBEDDED_PORTS", "POSIX_NETWORK")]
    may = ["-G", "MinGW Makefiles"] if win else ["-DCMAKE_SYSTEM_NAME=Windows"]
    shutil.rmtree(dung, ignore_errors=True)
    chay("cmake", "-S", ma, "-B", dung, *may, f"-DCMAKE_C_COMPILER={dau}gcc", "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_SHARED_LINKER_FLAGS=-static -s", *tat)
    chay("cmake", "--build", dung, "-j", "4")
    loi = [*dung.rglob("nano_j2me_libretro.dll")]
    if len(loi) != 1:
        sys.exit(f"LỖI: cần đúng một tệp lõi, thấy {loi}")
    can = {t.lower() for t in re.findall(r"DLL Name: (\S+)", subprocess.run([dau + "objdump", "-p", str(loi[0])], check=True, capture_output=True, text=True).stdout)}
    # Lõi này không có lý do gì để gọi mạng, sổ đăng ký hay mở chương trình khác.
    if la := {t for t in can if t not in CUA_WINDOWS and not t.startswith("api-ms-win-crt-")}:
        sys.exit(f"LỖI: lõi đòi thêm thư viện {', '.join(sorted(la))}")

    goi = GOC / "pc/build/kem-theo/windows"
    ra = goi / "nano"
    ra.mkdir(parents=True, exist_ok=True)
    shutil.copy(loi[0], ra)
    giay_phep = goi / "giay-phep/nano_j2me"
    shutil.copytree(GOC / "pc/dong-goi/giay-phep/nano_j2me", giay_phep, dirs_exist_ok=True)
    shutil.copy(ma / "LICENSE", giay_phep)
    shutil.copytree(ma / "docs/licenses", giay_phep / "phan-cua-nguoi-khac", dirs_exist_ok=True)
    if COMMIT not in (giay_phep / "NGUON.txt").read_text(encoding="utf-8"):
        sys.exit("LỖI: NGUON.txt không ghi đúng commit đang dựng")
    (giay_phep / "SUA-DOI.txt").write_text(f"AowVN đã sửa {len(SUA)} chỗ của nano_j2me.\nBản gốc: {NGUON}/tree/{COMMIT}\n" + "".join(f"\n{tep}\n- {cu}\n+ {moi}\n" for tep, cu, moi in SUA),
                                           encoding="utf-8", newline="\n")
    print(f"ĐẠT: {loi[0].name} {loi[0].stat().st_size} byte, sha256 {hashlib.sha256(loi[0].read_bytes()).hexdigest()}, chỉ cần {', '.join(sorted(can))}")


if __name__ == "__main__":
    main()
