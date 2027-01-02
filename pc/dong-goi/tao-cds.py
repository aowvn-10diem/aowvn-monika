#!/usr/bin/env python3
"""Ghi sẵn các lớp Java mà Monika PC cần lúc mở (kho CDS của máy Java), để lần mở nào cũng khỏi đọc và kiểm lại từng lớp:

    tao-cds.py <thư mục MonikaPC>

Chạy trên Windows, sau createDistributable: mở app thật một lượt rồi đóng như người dùng, máy Java ghi kho lúc thoát.
"""
import ctypes
import os
import subprocess
import sys
import tempfile
import time
from pathlib import Path


def chay(app: Path, tuy_chon: str, du_lieu: str, dong: bool) -> None:
    p = subprocess.Popen([app / "MonikaPC.exe"], env=os.environ | {"LOCALAPPDATA": du_lieu, "_JAVA_OPTIONS": tuy_chon})
    if dong:
        u = ctypes.windll.user32
        u.FindWindowW.restype = ctypes.c_void_p
        het = time.time() + 60
        while not (h := u.FindWindowW(None, "AowVN Monika")):
            if time.time() > het or p.poll() is not None:
                sys.exit("LỖI: app không mở được cửa sổ")
            time.sleep(0.2)
        time.sleep(8)
        u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)
    ma = p.wait(120)
    print(f"{tuy_chon}: mã thoát {ma}")


def main() -> None:
    app = Path(sys.argv[1]).resolve()
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        subprocess.run(["attrib", "-R", str(app / "*"), "/S"], check=True)
        chay(app, "-Xshare:dump", tam, False)
        kho = app / "app" / "monika.jsa"
        kho.unlink(missing_ok=True)
        chay(app, f"-XX:ArchiveClassesAtExit={kho}", tam, True)
    for t in (kho, *app.rglob("classes*.jsa")):
        print(f"{t.relative_to(app)}: {t.stat().st_size / 2**20:.1f} MB")


if __name__ == "__main__":
    main()
