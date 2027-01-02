#!/usr/bin/env python3
"""Chạy gói Việt hóa Windows như người chơi: mở MonikaPC.exe, tự tìm game, ghép, bấm Chơi ngay.

    kiem-goi-viet-hoa.py tao <thư mục>               ghi game gốc, monika-pack.json và va/ (game thử tự tạo, không phải game thật)
    kiem-goi-viet-hoa.py chay <thư mục> <MonikaPC>   chạy trên Windows; game gốc nằm cạnh MonikaPC.exe, nơi Monika tự tìm

Chỉ dùng bàn phím: nút chính của mỗi bước là nút nhận phím đầu tiên. Ảnh từng bước in vào nhật ký bằng in-anh.py. Cần Pillow.
"""
import hashlib
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import time
import zlib
from pathlib import Path

O_DAY = Path(__file__).resolve().parent
TEN = "Chơi thử gói"


def game() -> tuple[bytes, bytes, bytes]:
    """Game gốc, game Việt hóa, bản vá IPS (đổi tên trong đầu tệp)."""
    spec = importlib.util.spec_from_file_location("rom", O_DAY / "tao-rom-thu.py")
    rom = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(rom)
    goc = rom.gba()
    moi = goc[:0xA0] + b"MONIKA VIET " + goc[0xAC:]
    return goc, moi, b"PATCH" + (0xA0).to_bytes(3, "big") + (12).to_bytes(2, "big") + moi[0xA0:0xAC] + b"EOF"


def tao(thu: Path) -> None:
    goc, _, va = game()
    sha = hashlib.sha256(va).hexdigest()
    (thu / "va").mkdir(parents=True, exist_ok=True)
    (thu / "goc.gba").write_bytes(goc)
    (thu / "va" / sha).write_bytes(va)
    muc = {"id": "choi-thu", "title": TEN, "system": "gba", "romCrc32": f"{zlib.crc32(goc):08x}", "romSha1": hashlib.sha1(goc).hexdigest(),
           "romSize": len(goc), "patchSha256": sha, "version": "1.0"}
    (thu / "monika-pack.json").write_text(json.dumps({"formatVersion": 1, "patches": [muc]}, ensure_ascii=False), encoding="utf-8")


def chay(thu: Path, app: Path) -> int:
    import ctypes
    from ctypes import wintypes as W

    from PIL import ImageGrab

    u = ctypes.windll.user32
    u.FindWindowW.restype = W.HWND
    u.FindWindowW.argtypes = [W.LPCWSTR, W.LPCWSTR]

    def phim(ma: int) -> None:
        u.keybd_event(ma, u.MapVirtualKeyW(ma, 0), 0, 0)
        time.sleep(0.08)
        u.keybd_event(ma, u.MapVirtualKeyW(ma, 0), 2, 0)
        time.sleep(0.4)

    def anh(ten: str) -> None:
        tep = thu / f"{ten}.png"
        ImageGrab.grab().save(tep)
        subprocess.run([sys.executable, str(O_DAY / "in-anh.py"), str(tep), ten], check=True)

    def cho(dieu_kien, giay: float):
        het = time.time() + giay
        while time.time() < het:
            if kq := dieu_kien():
                return kq
            time.sleep(0.5)
        return None

    def dat(kq, ten: str) -> None:
        print(f"{'ĐẠT' if kq else 'LỖI'}: {ten}", flush=True)
        if not kq:
            anh("loi")
            raise SystemExit(1)

    def co_chay(ten: str) -> bool:
        return ten in subprocess.run(["tasklist", "/FI", f"IMAGENAME eq {ten}"], capture_output=True, text=True, errors="replace").stdout

    def do() -> bool:
        """Game thử tô đỏ cả màn hình: đếm điểm đỏ trên ảnh chụp thu nhỏ."""
        a = ImageGrab.grab().convert("RGB").resize((64, 48))
        return sum(r > 180 and g < 70 and b < 70 for r, g, b in a.getdata()) > 400

    _, moi, _ = game()
    shutil.copy2(thu / "goc.gba", app / "Game gốc của tôi.gba")
    du_lieu = thu / "du-lieu"
    p = subprocess.Popen([str(app / "MonikaPC.exe")], env=os.environ | {"LOCALAPPDATA": str(du_lieu)})
    try:
        cua_so = cho(lambda: u.FindWindowW(None, "AowVN Monika"), 60)
        dat(cua_so, "mở được MonikaPC.exe kèm gói")
        time.sleep(6)
        u.SetForegroundWindow(W.HWND(cua_so))
        anh("1-man-ghep")
        phim(0x09), phim(0x0D)  # Tự động tìm game
        time.sleep(8)
        anh("2-tim-thay")
        phim(0x09), phim(0x0D)  # Ghép ngay
        kq = cho(lambda: [f for f in du_lieu.rglob("*.gba") if f.read_bytes() == moi], 30)
        dat(kq, "ghép ra đúng bản Việt hóa")
        dat((app / "Game gốc của tôi.gba").read_bytes() == game()[0], "game gốc giữ nguyên")
        time.sleep(3)
        anh("3-ghep-xong")
        phim(0x09), phim(0x0D)  # Chơi ngay
        dat(cho(do, 40), "Chơi ngay mở được game")
        anh("4-dang-choi")
        print("Trình chơi:", ", ".join(t for t in ("monika-khung.exe", "retroarch.exe") if co_chay(t)))
    finally:
        subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
    return 0


if __name__ == "__main__":
    if sys.argv[1] == "tao":
        tao(Path(sys.argv[2]))
    else:
        sys.exit(chay(Path(sys.argv[2]).resolve(), Path(sys.argv[3]).resolve()))
