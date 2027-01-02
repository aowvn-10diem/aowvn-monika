#!/usr/bin/env python3
"""Dựng monika-khung.exe (pc/khung/khung.c): tiến trình chạy lõi giả lập để hình hiện trong cửa sổ Monika (V217).

Cần gcc của MinGW-w64, có sẵn trên máy dựng Windows của GitHub; trên Linux dùng x86_64-w64-mingw32-gcc.
Ra pc/build/kem-theo/windows/khung. Tệp chỉ được nhờ tới thư viện của chính Windows: thiếu một .dll lạ là máy người chơi không mở được.
"""
import re
import shutil
import subprocess
import sys
from pathlib import Path

GOC = Path(__file__).resolve().parents[2]
CUA_WINDOWS = {"kernel32.dll", "msvcrt.dll", "user32.dll", "winmm.dll", "advapi32.dll"}


def main() -> None:
    dau = "" if sys.platform == "win32" else "x86_64-w64-mingw32-"
    if not shutil.which(dau + "gcc"):
        sys.exit(f"LỖI: không có {dau}gcc")
    ra = GOC / "pc/build/kem-theo/windows/khung/monika-khung.exe"
    ra.parent.mkdir(parents=True, exist_ok=True)
    # Đường dẫn có dấu: lõi chơi game Java và phông chữ mở tệp bằng hàm cũ của C, chỉ đúng khi bảng mã của tiến trình là UTF-8.
    rc = GOC / "pc/build/khung.rc"
    rc.write_text(f'1 24 "{(GOC / "pc/dong-goi/utf8.manifest").as_posix()}"\n', encoding="utf-8")
    subprocess.run([dau + "windres", "-c", "65001", str(rc), str(rc.with_suffix(".o"))], check=True)
    subprocess.run([dau + "gcc", "-O2", "-Wall", "-Wextra", "-Werror", "-s", "-static", "-mwindows", f"-I{GOC / 'libretrodroid/src/main/cpp/libretro/libretro-common/include'}",
                    str(GOC / "pc/khung/khung.c"), str(rc.with_suffix(".o")), "-o", str(ra), "-lwinmm", "-lpthread"], check=True)
    can = subprocess.run([dau + "objdump", "-p", str(ra)], check=True, capture_output=True, text=True).stdout
    can = {t.lower() for t in re.findall(r"DLL Name: (\S+)", can)}
    la = {t for t in can if t not in CUA_WINDOWS and not t.startswith("api-ms-win-crt-")}
    if la:
        sys.exit(f"LỖI: cần thêm tệp {', '.join(sorted(la))}")
    print(f"ĐẠT: {ra.name} {ra.stat().st_size} byte, chỉ cần {', '.join(sorted(can))}")


if __name__ == "__main__":
    main()
