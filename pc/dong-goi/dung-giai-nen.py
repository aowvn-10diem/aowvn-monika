#!/usr/bin/env python3
"""Dựng monika-giai-nen.exe (pc/khung/giai-nen.c): giải nén game trong .zip bằng libdeflate (MIT), dựng từ đúng commit đã ghim (V217 mục 15).

    dung-giai-nen.py            dựng cho Windows, ra pc/build/kem-theo/windows/khung
    dung-giai-nen.py <tệp ra>   dựng cho chính máy này, để test-giai-nen.py chạy thử

Cần git và gcc của MinGW-w64 như dung-khung.py.
"""
import re
import shutil
import subprocess
import sys
from pathlib import Path

GOC = Path(__file__).resolve().parents[2]
NGUON = "https://github.com/ebiggers/libdeflate"
COMMIT = "c8c56a20f8f621e6a966b716b31f1dedab6a41e3"  # v1.25
TEP = ("utils.c", "deflate_decompress.c", "crc32.c", "x86/cpu_features.c", "arm/cpu_features.c")
CUA_WINDOWS = {"kernel32.dll", "msvcrt.dll"}


def dung(ra: Path, dau: str = "", *them: str) -> Path:
    """Dựng ra tệp [ra], trả về thư mục mã nguồn của libdeflate."""
    ma = GOC / "pc/build/libdeflate"
    if not (ma / ".git").is_dir():
        ma.mkdir(parents=True)
        subprocess.run(["git", "init", "-q", str(ma)], check=True)
    for lenh in (["fetch", "-q", "--depth", "1", NGUON, COMMIT], ["-c", "core.autocrlf=false", "checkout", "-q", "--force", COMMIT]):
        subprocess.run(["git", "-C", str(ma), *lenh], check=True)
    ra.parent.mkdir(parents=True, exist_ok=True)
    gcc, o = [dau + "gcc", "-O2", f"-I{ma}"], GOC / "pc/build/giai-nen.o"
    subprocess.run([*gcc, "-Wall", "-Wextra", "-Werror", "-c", str(GOC / "pc/khung/giai-nen.c"), "-o", str(o)], check=True)
    subprocess.run([*gcc, str(o), *(str(ma / "lib" / t) for t in TEP), "-s", "-o", str(ra), "-lpthread", *them], check=True)
    return ma


def main() -> None:
    win = sys.platform == "win32"
    if len(sys.argv) > 1:
        dung(Path(sys.argv[1]), "", *(["-static"] if win else []))
        return
    dau = "" if win else "x86_64-w64-mingw32-"
    ra = GOC / "pc/build/kem-theo/windows/khung/monika-giai-nen.exe"
    ma = dung(ra, dau, "-static", "-mwindows")
    can = {t.lower() for t in re.findall(r"DLL Name: (\S+)", subprocess.run([dau + "objdump", "-p", str(ra)], check=True, capture_output=True, text=True).stdout)}
    if la := {t for t in can if t not in CUA_WINDOWS and not t.startswith("api-ms-win-crt-")}:
        sys.exit(f"LỖI: cần thêm tệp {', '.join(sorted(la))}")
    giay_phep = GOC / "pc/build/kem-theo/windows/giay-phep/libdeflate"
    giay_phep.mkdir(parents=True, exist_ok=True)
    shutil.copy(ma / "COPYING", giay_phep)
    (giay_phep / "NGUON.txt").write_text(f"{NGUON}/tree/{COMMIT}\n", encoding="utf-8", newline="\n")
    print(f"ĐẠT: {ra.name} {ra.stat().st_size} byte, chỉ cần {', '.join(sorted(can))}")


if __name__ == "__main__":
    main()
