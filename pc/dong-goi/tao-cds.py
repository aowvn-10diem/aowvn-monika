#!/usr/bin/env python3
"""Ghi sẵn các lớp Java mà Monika PC cần (kho CDS của máy Java), để lần mở nào cũng khỏi đọc và kiểm lại từng lớp:

    tao-cds.py <thư mục MonikaPC> [<thư mục game thử>]

Chạy trên Windows, sau createReleaseDistributable. Mở app thật, vào Thư viện, chơi thử game đầu tiên rồi đóng như người dùng; máy Java ghi kho lúc
thoát. Kho chỉ dùng được khi giờ của các tệp .jar không đổi, nên đặt hết về [GIO]; cai-dat.iss và phat-hanh.py giữ đúng giờ đó.
"""
import ctypes
import os
import subprocess
import sys
import tempfile
import time
from pathlib import Path

GIO = 1767225600  # 01/01/2026 00:00 UTC
TRAI, TREN, RONG, CAO = 40, 20, 900, 640


def mo(app: Path, du_lieu: Path, java: str) -> subprocess.Popen:
    return subprocess.Popen([app / "MonikaPC.exe"], env=os.environ | {"LOCALAPPDATA": str(du_lieu), "_JAVA_OPTIONS": java})


def dung_thu(p: subprocess.Popen, co_game: bool) -> None:
    """Đi qua các màn hay dùng, để lớp của chúng cũng vào kho."""
    u = ctypes.windll.user32
    u.FindWindowW.restype = ctypes.c_void_p

    def go(*ma: int) -> None:
        for m in ma:
            u.keybd_event(m, u.MapVirtualKeyW(m, 0), 0, 0)
            time.sleep(0.04)
        for m in reversed(ma):
            u.keybd_event(m, u.MapVirtualKeyW(m, 0), 2, 0)
            time.sleep(0.04)

    het = time.time() + 60
    while not (h := u.FindWindowW(None, "AowVN Monika")):
        if time.time() > het or p.poll() is not None:
            sys.exit("LỖI: app không mở được cửa sổ")
        time.sleep(0.2)
    time.sleep(6)
    if co_game:
        u.SetForegroundWindow(ctypes.c_void_p(h))
        go(0x11, 0x32)  # Ctrl+2: Thư viện
        time.sleep(1.5)
        u.SetCursorPos(TRAI + 200, TREN + 290)  # thẻ game đầu tiên
        for co in (2, 4):
            u.mouse_event(co, 0, 0, 0, 0)
            time.sleep(0.1)
        time.sleep(1)
        go(0x0D)
        time.sleep(4)
        go(0x1B)  # Esc: menu trong game
        time.sleep(1.5)
    u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)


def main() -> None:
    app = Path(sys.argv[1]).resolve()
    game = Path(sys.argv[2]).resolve() if len(sys.argv) > 2 else None
    subprocess.run(["attrib", "-R", str(app / "*"), "/S"], check=True)
    for tep in app.rglob("*"):
        os.utime(tep, (GIO, GIO))
    nen, kho = app / "runtime/bin/server/classes.jsa", app / "app/monika.jsa"
    kho.unlink(missing_ok=True)
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        # Kho nền của riêng máy Java, bản đi kèm app không có sẵn.
        ma = mo(app, Path(tam), f"-Xshare:dump -XX:-AutoCreateSharedArchive -XX:SharedArchiveFile={nen}").wait(120)
        print(f"kho nền: mã thoát {ma}")
        du_lieu = Path(tam) / "AowVN Monika PC"
        du_lieu.mkdir(exist_ok=True)
        (du_lieu / "cai-dat.properties").write_text(
            (f"thuMucGame={game.as_posix()}\n" if game else "") + f"baiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
        p = mo(app, Path(tam), "")
        dung_thu(p, game is not None)
        print(f"kho của Monika: mã thoát {p.wait(120)}")
        nhat_ky = du_lieu / "nhat-ky/lan-choi-cuoi.txt"
        if game:
            print("đã chơi thử" if nhat_ky.is_file() else "CẢNH BÁO: game thử không mở, kho thiếu lớp của màn chơi")
    for t in (nen, kho):
        os.utime(t, (GIO, GIO))
        print(f"{t.relative_to(app)}: {t.stat().st_size / 2**20:.1f} MB")


if __name__ == "__main__":
    main()
