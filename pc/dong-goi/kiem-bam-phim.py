#!/usr/bin/env python3
"""Chơi thử bằng bàn phím trên Windows: mở game bằng tệp .exe của Monika qua RetroArch (cách chơi dự phòng), bấm phím thật cho tới khi đóng, rồi mở lại.

    kiem-bam-phim.py <thư mục ra> <config đã ký> <MonikaPC.exe>

Game thử của scripts/choi-thu-rom.py: đỏ lúc mở lần đầu, nhận phím thì ghi save và ra xanh lá, mở lại đọc được save thì ra xanh dương.
Khung hình cuối do RetroArch chụp (--tu-kiem). Cần Pillow.
"""
import ctypes
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import time
from pathlib import Path

from PIL import Image

GOC = Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location("rom", GOC / "scripts/choi-thu-rom.py")
rom = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rom)

# Phím mặc định của RetroArch: X = nút A, Z = nút B (× của PlayStation).
HE = {
    "gba": ({"Bấm phím.gba": rom.gba}, 0x58),
    "nds": ({"Bấm phím.nds": rom.nds}, 0x58),
    "ps1": ({"game.bin": rom.ps1, "Bấm phím.cue": lambda: b'FILE "game.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n'}, 0x5A),
}


def tieu_de(cua_so: int) -> str:
    chu = ctypes.create_unicode_buffer(200)
    ctypes.windll.user32.GetWindowTextW(cua_so, chu, 200)
    return chu.value


def dua_len_truoc() -> str:
    """Cửa sổ RetroArch phải đang được chọn thì phím mới tới game; trên máy Windows của GitHub có lúc cửa sổ khác giữ chỗ. Trả về tên cửa sổ đang chọn."""
    u = ctypes.windll.user32
    truoc = u.GetForegroundWindow()
    game = u.FindWindowW("RetroArch", None)
    if game and game != truoc:
        # Windows chỉ cho đổi cửa sổ khi luồng gọi dùng chung hàng đợi phím với cửa sổ đang chọn.
        ta, no = ctypes.windll.kernel32.GetCurrentThreadId(), u.GetWindowThreadProcessId(truoc, None)
        u.AttachThreadInput(ta, no, True)
        u.BringWindowToTop(game)
        u.SetForegroundWindow(game)
        u.AttachThreadInput(ta, no, False)
        truoc = u.GetForegroundWindow()
    return tieu_de(truoc) or "không tên"


def bam(phim: int) -> None:
    ban_phim = ctypes.windll.user32
    ma = ban_phim.MapVirtualKeyW(phim, 0)
    ban_phim.keybd_event(phim, ma, 0, 0)
    time.sleep(0.12)
    ban_phim.keybd_event(phim, ma, 2, 0)
    time.sleep(0.12)


def mau(anh: Path) -> str:
    """Màu trội của nửa trên khung hình (NDS chỉ tô màn trên)."""
    if not anh.is_file():
        return "không có ảnh"
    h = Image.open(anh).convert("RGB")
    diem = list(h.crop((0, 0, h.width, max(1, h.height // 2))).resize((40, 30), 0).getdata())
    dem = [sum(1 for p in diem if p[i] > 100 and all(p[i] > 1.5 * p[j] for j in range(3) if j != i)) for i in range(3)]
    return ("đỏ", "xanh lá", "xanh dương")[dem.index(max(dem))] if max(dem) > len(diem) * 0.3 else "màu khác"


ra, config, app = (Path(a).resolve() for a in sys.argv[1:4])
u32 = ctypes.windll.user32
for ham in (u32.GetForegroundWindow, u32.FindWindowW):
    ham.restype = ctypes.c_void_p
u32.FindWindowW.argtypes = [ctypes.c_wchar_p, ctypes.c_wchar_p]
u32.GetWindowTextW.argtypes = [ctypes.c_void_p, ctypes.c_wchar_p, ctypes.c_int]
u32.GetWindowThreadProcessId.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
u32.BringWindowToTop.argtypes = u32.SetForegroundWindow.argtypes = [ctypes.c_void_p]
shutil.rmtree(ra, ignore_errors=True)
kq = {}
for he, (tep, phim) in HE.items():
    kho = ra / "kho" / he
    kho.mkdir(parents=True)
    for ten, tao in tep.items():
        (kho / ten).write_bytes(tao())
    thay, chon = [], []
    for lan in ("bam", "mo-lai"):
        out = ra / f"{he}-{lan}"
        out.mkdir()
        p = subprocess.Popen([app, "--tu-kiem", kho, out, config, "retroarch"], env=os.environ | {"LOCALAPPDATA": str(ra / "du-lieu")})
        het = time.time() + 120
        while p.poll() is None and time.time() < het:
            if lan == "bam":
                ten = dua_len_truoc()
                if ten not in chon:
                    chon.append(ten)
                bam(phim)
            else:
                time.sleep(0.5)
        if p.poll() is None:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
        thay.append(mau(out / f"0-{he}.png"))
    kq[he] = {"bam": thay[0] == "xanh lá", "save": thay[1] == "xanh dương"}
    print(f"{he}: bấm phím ra {thay[0]}, mở lại ra {thay[1]} (cửa sổ nhận phím: {', '.join(chon)})", flush=True)
(ra / "bam-phim.json").write_text(json.dumps(kq), encoding="utf-8")
shutil.rmtree(ra / "kho")
loi = [he for he, k in kq.items() if not all(k.values())]
print("ĐẠT" if not loi else "LỖI: " + ", ".join(loi))
sys.exit(bool(loi))
