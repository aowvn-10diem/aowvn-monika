#!/usr/bin/env python3
"""So Monika PC với giả lập mã nguồn mở khác trên CÙNG một máy Windows, cùng game đo (so-sanh-rom.py), cùng cỡ cửa sổ.

    so-sanh-pc.py --monika <thư mục app> --goi <thư mục tải về> --rom <thư mục game đo> --ra <thư mục> [--he gba,nds] [--vong 3] [--ai "mGBA;Monika"]

Chỉ nhìn từ ngoài: chụp màn hình, bấm phím thật, đọc CPU và RAM của tiến trình. Không giả lập nào phải chịu hợp tác, nên số so được với nhau.
Các giả lập chạy xen kẽ, đổi thứ tự sau mỗi vòng; bảng ghi trung vị và khoảng thấp nhất tới cao nhất. Giả lập khác tải từ trang chính thức,
khóa phiên bản và mã SHA-256 (BAN), giữ thiết lập mặc định của chúng, trừ những gì ghi ở cột "Đã chỉnh".
Cần psutil và 7z. Máy GitHub không có card đồ họa: mọi bên đều vẽ bằng CPU, nên số tuyệt đối khác máy người chơi.
"""
from __future__ import annotations

import argparse
import ctypes
import hashlib
import json
import os
import random
import shutil
import statistics
import subprocess
import sys
import time
import urllib.request
from ctypes import wintypes as w
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]
GH = "https://github.com/"
BAN = {  # tên: (phiên bản, giấy phép, [(địa chỉ chính thức, SHA-256)])
    "mGBA": ("0.11.0", "MPL-2.0", [(GH + "mgba-emu/mgba/releases/download/0.11.0/mGBA-0.11.0-win64.7z", "a8843824ae7bb27ad91f34319e4b7eda1968d3ced6b5ab00d744c20644db033a")]),
    "melonDS": ("1.1", "GPL-3.0", [(GH + "melonDS-emu/melonDS/releases/download/1.1/melonDS-1.1-windows-x86_64.zip", "9f3f8a244103be20b5b657af5b0ed1b2a66bb20a7181476a6d294c9a53d4f8c8")]),
    "SkyEmu": ("v5", "MIT", [(GH + "skylersaleh/SkyEmu/releases/download/v5/SkyEmu-v5-Windows.exe", "730f9a6aa5a0ef005b00997dce061fa43d331a1a71484bda4138745aa62b168d")]),
    "RetroArch": ("1.22.2", "GPL-3.0", [
        ("https://buildbot.libretro.com/stable/1.22.2/windows/x86_64/RetroArch.7z", "b2139b1d0f9d4526dc6b5ce23cbb3efdc766096fa6f2c3df016818b486ac6372"),
        ("https://buildbot.libretro.com/stable/1.22.2/windows/x86_64/RetroArch_cores.7z", "86b871e11b9b4772ac644b40a38f2c8e9449da1f355eae7da08aa061148547b0")]),
}
LOI = {"gba": "mgba", "nds": "melondsds", "ps1": "pcsx_rearmed", "nes": "fceumm"}  # lõi Monika dùng; RetroArch chạy đúng lõi này
TEP = {"gba": "gba/do.gba", "nds": "nds/do.nds", "ps1": "ps1/do.cue", "nes": "nes/do.nes"}
TEN_HE = {"gba": "GBA", "nds": "Nintendo DS", "ps1": "PlayStation 1", "nes": "NES"}
TRAI, TREN, RONG, CAO = 40, 20, 900, 700  # cửa sổ của mọi giả lập; màn máy CI là 1024 x 768
X, TAB, L, ENTER, CTRL, SO_2, CACH, J = 0x58, 0x09, 0x4C, 0x0D, 0x11, 0x32, 0x20, 0x4A
GIAY = 8

COT = [  # khóa, tên, đơn vị, True = càng lớn càng tốt
    ("mo_app", "Mở app tới lúc thấy cửa sổ", "ms", False), ("mo_game", "Từ lúc mở tới hình đầu của game", "ms", False),
    ("ram", "RAM lúc chơi, cột Memory của Task Manager", "MB", False), ("ram_xin", "RAM đã xin lúc chơi", "MB", False),
    ("cpu", "CPU lúc chơi", "% một nhân", False),
    ("tre", "Bấm phím tới lúc hình đổi, giữa", "ms", False), ("tre95", "Bấm phím tới lúc hình đổi, 95% dưới", "ms", False),
    ("toc", "Tốc độ game", "% tốc độ máy thật", None), ("hinh", "Hình mới lên màn", "/giây", True), ("bo", "Khung game bị bỏ", "%", False),
    ("cach99", "Hai hình cách nhau, 99% dưới", "ms", False), ("tua", "Tua nhanh nhất", "lần tốc độ thật", True),
]
HZ = {"gba": 59.7275, "nds": 59.8261, "ps1": 59.826, "nes": 60.0988}


def so_rom():
    import importlib.util
    s = importlib.util.spec_from_file_location("so_sanh_rom", GOC / "scripts/so-sanh-rom.py")
    m = importlib.util.module_from_spec(s)
    s.loader.exec_module(m)
    return m


# ---- Hàm thuần, có test ở test-so-sanh.py ----

def doc_dem(dong: bytes, so_bit: int) -> int:
    """Một dòng ảnh BGRX cắt ngang dải đếm → số khung. Lấy điểm giữa mỗi cột."""
    rong = len(dong) // 4
    ra = 0
    for i in range(so_bit):
        ra = ra << 1 | (dong[int((i + 0.5) * rong / so_bit) * 4 + 1] > 127)
    return ra


def tom_dem(ghi: list[tuple[float, int]], so_bit: int, hz: float) -> dict[str, float]:
    """Các lần dải đếm đổi [(giây, số khung)] → tốc độ game, hình mới mỗi giây, khung bị bỏ, nhịp."""
    if len(ghi) < 3:
        return {}
    buoc = [(b - a) % (1 << so_bit) for (_, a), (_, b) in zip(ghi, ghi[1:])]
    dai = ghi[-1][0] - ghi[0][0]
    cach = sorted((b - a) * 1000 for (a, _), (b, _) in zip(ghi, ghi[1:]))
    tong = sum(buoc)
    return {"toc": 100 * tong / dai / hz, "hinh": len(buoc) / dai, "bo": 100 * (tong - len(buoc)) / tong if tong else 0, "cach99": cach[int(len(cach) * 0.99)]}


def vung_do(anh: bytes, rong: int, cao: int) -> tuple[int, int, int, int] | None:
    """Khung chữ nhật của nửa trên màu đỏ trong ảnh BGRX: dòng có vệt đỏ liền dài nhất quyết định bề ngang."""
    vet = []
    for y in range(0, cao, 2):
        dong = anh[y * rong * 4:(y + 1) * rong * 4]
        dau = dai = tot = tot_dau = 0
        for x in range(rong):
            b, g, r = dong[x * 4:x * 4 + 3]
            if r > 170 and g < 90 and b < 90:
                if not dai:
                    dau = x
                dai += 1
                if dai > tot:
                    tot, tot_dau = dai, dau
            else:
                dai = 0
        vet.append((y, tot_dau, tot))
    lon = max(v[2] for v in vet)
    if lon < 100:
        return None
    hop = [v for v in vet if v[2] >= lon * 0.98]
    return hop[0][1], hop[0][0], lon, hop[-1][0] + 2 - hop[0][0]


def tom(mau: list[dict]) -> dict[str, tuple[float, float, float]]:
    """Trung vị, thấp nhất, cao nhất của từng số đo."""
    khoa = {k for m in mau for k, v in m.items() if isinstance(v, (int, float))}
    return {k: (statistics.median(x), min(x), max(x)) for k in khoa if (x := [m[k] for m in mau if isinstance(m.get(k), (int, float))])}


def viet(v: float) -> str:
    return f"{v:.0f}" if abs(v) >= 100 else f"{v:.1f}"


def bang(he: str, ket: dict[str, list[dict]]) -> list[str]:
    """Bảng của một hệ: mỗi dòng một số đo, mỗi cột một giả lập; bên tốt nhất in đậm."""
    t = {ai: tom(m) for ai, m in ket.items()}
    ra = [f"### {TEN_HE.get(he, he)}", "", "| Số đo | " + " | ".join(t) + " |", "|---|" + "---:|" * len(t)]
    for k, ten, dv, lon in COT:
        co = {ai: x[k] for ai, x in t.items() if k in x}
        if not co:
            continue
        nhat = None if lon is None else (max if lon else min)(v[0] for v in co.values())
        o = []
        for ai in t:
            if ai not in co:
                o.append("–")
                continue
            g, a, b = co[ai]
            chu = viet(g) if viet(a) == viet(b) else f"{viet(g)} ({viet(a)} tới {viet(b)})"
            o.append(f"**{chu}**" if nhat is not None and viet(g) == viet(nhat) else chu)
        ra.append(f"| {ten} ({dv}) | " + " | ".join(o) + " |")
    return ra


# ---- Windows ----

if sys.platform == "win32":
    import psutil
    u, g = ctypes.WinDLL("user32"), ctypes.WinDLL("gdi32")
    u.SetProcessDPIAware()
    u.GetDC.restype = g.CreateCompatibleDC.restype = g.CreateDIBSection.restype = g.SelectObject.restype = ctypes.c_void_p
    u.GetDC.argtypes = [ctypes.c_void_p]
    g.CreateCompatibleDC.argtypes = [ctypes.c_void_p]
    g.SelectObject.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
    g.BitBlt.argtypes = [ctypes.c_void_p, *[ctypes.c_int] * 4, ctypes.c_void_p, ctypes.c_int, ctypes.c_int, ctypes.c_uint32]
    g.CreateDIBSection.argtypes = [ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint, ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint32]
    u.SetWindowPos.argtypes = [w.HWND, w.HWND, *[ctypes.c_int] * 4, ctypes.c_uint]
    DEM = ctypes.WINFUNCTYPE(ctypes.c_bool, w.HWND, w.LPARAM)


class Mat:
    """Chụp một vùng màn hình thật nhanh: giữ sẵn chỗ chứa cho từng vùng."""
    def __init__(self, x: int, y: int, rong: int, cao: int):
        import struct
        self.o = x, y, rong, cao
        self.man = u.GetDC(None)
        self.dc = g.CreateCompatibleDC(self.man)
        dau = ctypes.create_string_buffer(struct.pack("<IiiHHIIiiII", 40, rong, -cao, 1, 32, 0, 0, 0, 0, 0, 0))
        self.p = ctypes.c_void_p()
        self.hinh = g.CreateDIBSection(self.dc, dau, 0, ctypes.byref(self.p), None, 0)
        g.SelectObject(self.dc, self.hinh)

    def chup(self) -> bytes:
        x, y, rong, cao = self.o
        g.BitBlt(self.dc, 0, 0, rong, cao, self.man, x, y, 0x00CC0020)
        g.GdiFlush()
        return ctypes.string_at(self.p, rong * cao * 4)


def phim(ma: int, tha: bool) -> None:
    u.keybd_event(ma, u.MapVirtualKeyW(ma, 0), 2 if tha else 0, 0)


def go(*ma: int) -> None:
    for m in ma:
        phim(m, False)
        time.sleep(0.04)
    for m in reversed(ma):
        phim(m, True)
        time.sleep(0.04)


def bam(x: int, y: int) -> None:
    u.SetCursorPos(x, y)
    time.sleep(0.1)
    u.mouse_event(2, 0, 0, 0, 0)
    time.sleep(0.05)
    u.mouse_event(4, 0, 0, 0, 0)


def la_do(c: bytes) -> bool:
    return c[2] > 170 and c[1] < 90 and c[0] < 90


def la_xanh(c: bytes) -> bool:
    return c[1] > 170 and c[2] < 120 and c[0] < 120


class Chay:
    """Một giả lập đang chạy: tiến trình, các tiến trình con, cửa sổ."""
    def __init__(self, lenh: list, cwd: Path, env: dict | None = None):
        self.t0 = time.perf_counter()
        self.p = subprocess.Popen([str(c) for c in lenh], cwd=cwd, env=os.environ | (env or {}), stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        self.h = 0

    def ho(self) -> list:
        try:
            p = psutil.Process(self.p.pid)
            return [p, *p.children(recursive=True)]
        except psutil.NoSuchProcess:
            return []

    def cua_so(self, giay: float = 40, xep: bool = True) -> float:
        """Chờ cửa sổ lớn nhất hiện ra, trả ms từ lúc mở; rồi kéo về đúng chỗ, đúng cỡ."""
        het = time.perf_counter() + giay
        while time.perf_counter() < het:
            ma, tot = {c.pid for c in self.ho()}, (0, 0)

            def xem(h, _):
                nonlocal tot
                pid = w.DWORD()
                u.GetWindowThreadProcessId(h, ctypes.byref(pid))
                if pid.value in ma and u.IsWindowVisible(h):
                    r = w.RECT()
                    u.GetWindowRect(h, ctypes.byref(r))
                    dt = (r.right - r.left) * (r.bottom - r.top)
                    if dt > max(tot[0], 30000):
                        tot = dt, h
                return True
            u.EnumWindows(DEM(xem), 0)
            if tot[1]:
                ms = (time.perf_counter() - self.t0) * 1000
                self.h = tot[1]
                if xep:
                    self.xep()
                return ms
            if self.p.poll() is not None:
                raise Hong(f"tự thoát, mã {self.p.returncode}")
            time.sleep(0.004)
        raise Hong("không thấy cửa sổ")

    def xep(self) -> None:
        u.ShowWindow(self.h, 1)
        u.SetWindowPos(self.h, None, TRAI, TREN, RONG, CAO, 0x0044)
        u.SetForegroundWindow(self.h)

    def do_ram(self) -> dict[str, float]:
        ma = [c.pid for c in self.ho()]
        loc = " OR ".join(f"IDProcess={m}" for m in ma)
        lenh = f"(Get-CimInstance Win32_PerfRawData_PerfProc_Process -Filter '{loc}' | Measure-Object WorkingSetPrivate -Sum).Sum"
        chu = subprocess.run(["powershell", "-NoProfile", "-Command", lenh], capture_output=True, text=True).stdout.strip()
        xin = sum(c.memory_info().private for c in self.ho()) / 2**20
        return {"ram": int(float(chu)) / 2**20, "ram_xin": xin} if chu else {"ram_xin": xin}

    def cpu(self) -> float:
        return sum(sum(c.cpu_times()[:2]) for c in self.ho())

    def dong(self) -> None:
        for c in reversed(self.ho()):
            try:
                c.kill()
            except psutil.NoSuchProcess:
                pass
        try:
            self.p.wait(10)
        except subprocess.TimeoutExpired:
            pass
        time.sleep(1)


class Hong(Exception):
    pass


def cho_do(giay: float) -> float:
    """Chờ cột giữa cửa sổ có vệt đỏ đủ cao: hình đầu tiên của game. Trả giờ lúc thấy."""
    m = Mat(TRAI + RONG // 2 - 8, TREN + 40, 1, CAO - 60)
    het = time.perf_counter() + giay
    while time.perf_counter() < het:
        b = m.chup()
        if sum(b[i + 2] > 170 and b[i + 1] < 90 and b[i] < 90 for i in range(0, len(b), 16)) * 4 > 70:
            return time.perf_counter()
    raise Hong("không thấy hình game")


def chup_png(tep: Path) -> bytes:
    from PIL import Image
    m = Mat(0, 0, 1024, 768)
    b = m.chup()
    Image.frombuffer("RGB", (1024, 768), b, "raw", "BGRX", 0, 1).save(tep)
    return b


def ghi_dem(m: Mat, so_bit: int, giay: float) -> tuple[list[tuple[float, int]], int]:
    ghi: list[tuple[float, int]] = []
    het, lan = time.perf_counter() + giay, 0
    while (t := time.perf_counter()) < het:
        n = doc_dem(m.chup(), so_bit)
        lan += 1
        if not ghi or n != ghi[-1][1]:
            ghi.append((t, n))
    return ghi, lan


def do_choi(c: Chay, he: str, phim_a: int, tua: tuple[int, bool], anh: Path, rom) -> dict[str, float]:
    """Game đã lên hình: đo RAM, CPU, độ trễ, nhịp, tua."""
    time.sleep(2.5)
    u.SetCursorPos(1010, 755)
    b = chup_png(anh)
    o = vung_do(b, 1024, 768)
    if not o:
        raise Hong("không tìm được vùng hình game")
    x, y, rong, cao = o
    so_bit = rom.SO_BIT[he]
    dem = Mat(x, y + cao + int(cao * rom.DONG[he]), rong, 1)
    so: dict[str, float] = {"ngang": rong, "doc": cao * 2}
    so |= c.do_ram()
    dau, t = c.cpu(), time.perf_counter()
    time.sleep(GIAY)
    so["cpu"] = (c.cpu() - dau) / (time.perf_counter() - t) * 100
    ghi, lan = ghi_dem(dem, so_bit, GIAY)
    so |= tom_dem(ghi, so_bit, HZ[he])
    so["nhip_chup"] = GIAY * 1000 / lan  # mỗi lần chụp mất bao lâu: sai số của mọi số đo bằng mắt
    diem, tre, lo = Mat(x + rong // 2, y + cao // 2, 1, 1), [], 0
    for i in range(50):
        time.sleep(0.12 + random.random() * 0.05)
        can = la_do if i % 2 else la_xanh
        t = time.perf_counter()
        phim(phim_a, i % 2 == 1)
        while not (thay := can(diem.chup())) and time.perf_counter() < t + 1:
            pass
        if thay:
            tre.append((time.perf_counter() - t) * 1000)
        else:
            lo += 1
    phim(phim_a, True)
    if tre:
        so |= {"tre": statistics.median(tre), "tre95": sorted(tre)[int(len(tre) * 0.95)]}
    so["phim_lo"] = lo
    ma, giu = tua
    if ma:
        time.sleep(0.5)
        phim(ma, False)
        if not giu:
            time.sleep(0.05)
            phim(ma, True)
        time.sleep(1)
        ghi, _ = ghi_dem(dem, so_bit, 4)
        if giu:
            phim(ma, True)
        if t := tom_dem(ghi, so_bit, HZ[he]):
            so["tua"] = t["toc"] / 100
    return so


# ---- Từng giả lập ----

class GiaLap:
    ten, he, phim_a, tua, chinh = "", (), X, (TAB, True), "không"

    def __init__(self, goi: Path, lam: Path):
        self.goi, self.lam = goi, lam

    def chuan_bi(self) -> None: ...
    def lenh(self, rom: Path | None, he: str) -> list: ...
    def env(self) -> dict: return {}

    def thu(self, he: str, rom: Path, anh: Path, r) -> dict:
        """Đo mở app không game, rồi mở thẳng vào game."""
        so = {}
        c = Chay(self.lenh(None, he), self.cho(), self.env())
        try:
            so["mo_app"] = c.cua_so(xep=False)
            time.sleep(2)
        finally:
            c.dong()
        c = Chay(self.lenh(rom, he), self.cho(), self.env())
        try:
            c.cua_so()
            so["mo_game"] = (cho_do(40) - c.t0) * 1000
            c.xep()
            return so | do_choi(c, he, self.phim_a, self.tua, anh, r)
        except Hong:
            chup_png(anh.with_name("HONG-" + anh.name))
            raise
        finally:
            c.dong()

    def cho(self) -> Path:
        return self.lam / self.ten.split(",")[0]


class MGBA(GiaLap):
    ten, he, tua, chinh = "mGBA", ("gba",), (TAB, True), "không hỏi kiểm bản mới lúc mở đầu"

    def chuan_bi(self) -> None:
        d = self.cho()
        giai_nen(self.goi / "mGBA-0.11.0-win64.7z", d)
        self.exe = next(d.rglob("mGBA.exe"))
        (self.exe.parent / "portable.ini").write_text("")
        (self.exe.parent / "config.ini").write_text("[ports.qt]\nupdateAutoCheck=0\n")

    def lenh(self, rom, he): return [self.exe, *([rom] if rom else [])]


class MelonDS(GiaLap):
    ten, he, chinh = "melonDS", ("nds",), "gán phím (bản gốc không gán sẵn phím nào)"

    def chuan_bi(self) -> None:
        d = self.cho()
        giai_nen(self.goi / "melonDS-1.1-windows-x86_64.zip", d)
        self.exe = next(d.rglob("melonDS.exe"))
        (self.exe.parent / "portable").mkdir(exist_ok=True)
        (self.exe.parent / "portable/melonDS.toml").write_text("[Instance0.Keyboard]\nA = 88\nHK_FastForward = 16777217\n")

    def lenh(self, rom, he): return [self.exe, *([rom] if rom else [])]


class SkyEmu(GiaLap):
    ten, he, phim_a = "SkyEmu", ("gba", "nds"), J

    def chuan_bi(self) -> None:
        self.cho().mkdir(parents=True, exist_ok=True)
        self.exe = Path(shutil.copy(self.goi / "SkyEmu-v5-Windows.exe", self.cho() / "SkyEmu.exe"))

    def lenh(self, rom, he): return [self.exe, *([rom] if rom else [])]
    def env(self): return {"APPDATA": str(self.cho()), "LOCALAPPDATA": str(self.cho())}


class RetroArch(GiaLap):
    ten, he, tua = "RetroArch", ("gba", "nds", "ps1", "nes"), (L, True)
    chinh = "tắt thông báo nổi đè lên hình; cùng lõi với Monika"
    them: dict[str, str] = {}

    def chuan_bi(self) -> None:
        d = self.cho()
        if not d.exists():
            giai_nen(self.goi / "RetroArch.7z", d)
            giai_nen(self.goi / "RetroArch_cores.7z", d, *(f"RetroArch-Win64/cores/{x}_libretro.dll" for x in LOI.values()))
        self.exe = next(d.rglob("retroarch.exe"))
        self.cfg = self.exe.parent / f"do-{type(self).__name__}.cfg"
        muc = {"video_font_enable": "false", "config_save_on_exit": "false", "pause_nonactive": "false", "menu_show_start_screen": "false"} | self.them
        self.cfg.write_text("".join(f'{k} = "{v}"\n' for k, v in muc.items()))

    def lenh(self, rom, he): return [self.exe, "-c", self.cfg, *(["-L", self.exe.parent / f"cores/{LOI[he]}_libretro.dll", rom] if rom else ["--menu"])]


class RetroArchNhanh(RetroArch):
    """RetroArch chỉnh để trễ thấp nhất: chạy trước một khung, như người chơi kỹ tính hay bật."""
    ten, chinh = "RetroArch, chạy trước 1 khung", "như trên, thêm run-ahead 1 khung"
    them = {"run_ahead_enabled": "true", "run_ahead_frames": "1", "run_ahead_secondary_instance": "false"}


class Monika(GiaLap):
    ten, he, tua, chinh = "Monika", ("gba", "nds", "ps1", "nes"), (CACH, False), "tắt bài viết từ aow.vn (máy đo không vào được)"
    app = Path()

    def chuan_bi(self) -> None:
        self.exe = self.cho() / "app/MonikaPC.exe"
        if not self.exe.exists():
            shutil.copytree(self.app, self.cho() / "app")
            subprocess.run(["attrib", "-R", str(self.cho() / "app/*"), "/S"], check=True)
            if (self.cho() / "app/app/lop-game.txt").is_file():
                subprocess.run([self.cho() / "app/MonikaGame.exe", "--ghi-kho"], check=False)

    def env(self): return {"LOCALAPPDATA": str(self.cho() / "du-lieu")}

    def thu(self, he, rom, anh, r):
        kho, dl = self.cho() / "kho", self.cho() / "du-lieu/AowVN Monika PC"
        for d in (kho, self.cho() / "du-lieu"):
            shutil.rmtree(d, ignore_errors=True)
        kho.mkdir(parents=True)
        dl.mkdir(parents=True)
        for t in rom.parent.iterdir():
            shutil.copy(t, kho)
        (dl / "cai-dat.properties").write_text(f"thuMucGame={kho.as_posix()}\ngiaoDien=DARK\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
        so = {}
        c = Chay([self.exe], self.exe.parent, self.env())
        try:
            so["mo_app"] = c.cua_so(xep=False)
            time.sleep(5)
            c.xep()
            go(CTRL, SO_2)
            time.sleep(1.5)
            bam(TRAI + 200, TREN + 290)  # thẻ game đầu tiên
            time.sleep(1)
            t = time.perf_counter()
            go(ENTER)
            so["bam_choi"] = (cho_do(30) - t) * 1000
            so["mo_game"] = so["mo_app"] + so["bam_choi"]  # app không mở thẳng vào game được: cộng hai chặng, chưa tính lúc tìm game
            return so | do_choi(c, he, X, self.tua, anh, r)
        except Hong:
            chup_png(anh.with_name("HONG-" + anh.name))
            raise
        finally:
            c.dong()


def giai_nen(tep: Path, ra: Path, *chi: str) -> None:
    ra.mkdir(parents=True, exist_ok=True)
    subprocess.run(["7z", "x", "-y", f"-o{ra}", str(tep), *chi], check=True, stdout=subprocess.DEVNULL)


def tai(goi: Path) -> None:
    goi.mkdir(parents=True, exist_ok=True)
    for ten, (_, _, tep) in BAN.items():
        for dia_chi, sha in tep:
            p = goi / dia_chi.rsplit("/", 1)[1]
            if not p.is_file():
                with urllib.request.urlopen(dia_chi, timeout=180) as r, p.open("wb") as f:
                    shutil.copyfileobj(r, f)
            co = hashlib.sha256(p.read_bytes()).hexdigest()
            if co != sha:
                sys.exit(f"LỖI: {p.name} sai SHA-256 ({co})")
            print(f"{ten}: {p.name} đúng mã", flush=True)


def main() -> None:
    a = argparse.ArgumentParser()
    a.add_argument("--monika", type=Path)
    a.add_argument("--goi", type=Path, required=True)
    a.add_argument("--rom", type=Path)
    a.add_argument("--ra", type=Path)
    a.add_argument("--he", default="gba,nds,ps1,nes")
    a.add_argument("--vong", type=int, default=3)
    a.add_argument("--ai", default="")
    a.add_argument("--chi-tai", action="store_true")
    o = a.parse_args()
    tai(o.goi)
    if o.chi_tai:
        return
    rom = so_rom()
    o.ra.mkdir(parents=True, exist_ok=True)
    Monika.app = o.monika.resolve()
    cac = [k(o.goi.resolve(), o.ra.resolve() / "lam") for k in (Monika, RetroArch, RetroArchNhanh, MGBA, MelonDS, SkyEmu)]
    cac = [k for k in cac if not o.ai or k.ten in o.ai.split(";")]
    for k in cac:
        k.chuan_bi()
    ket: dict[str, dict[str, list]] = {}
    loi: list[str] = []
    for he in o.he.split(","):
        co = [k for k in cac if he in k.he]
        for v in range(-1, o.vong):  # vòng -1 làm nóng, không tính
            xoay = co[max(v, 0) % len(co):] + co[:max(v, 0) % len(co)]
            for k in xoay if v % 2 else reversed(xoay):
                try:
                    so = k.thu(he, o.rom.resolve() / TEP[he], o.ra.resolve() / f"{he}-{k.ten.replace(',', '')}.png", rom)
                    print(f"DO {he} vòng {v} {k.ten}: " + json.dumps({x: round(y, 1) for x, y in so.items()}, ensure_ascii=False), flush=True)
                    if v >= 0:
                        ket.setdefault(he, {}).setdefault(k.ten, []).append(so)
                except Hong as e:
                    print(f"LỖI {he} vòng {v} {k.ten}: {e}", flush=True)
                    loi.append(f"{he}, {k.ten}, vòng {v}: {e}")
    (o.ra / "ket-qua.json").write_text(json.dumps({"ket": ket, "loi": loi}, ensure_ascii=False, indent=1), encoding="utf-8")
    dong = []
    for he, x in ket.items():
        dong += bang(he, {k.ten: x[k.ten] for k in cac if k.ten in x}) + [""]
    dong += ["| Giả lập | Phiên bản | Giấy phép | Đã chỉnh |", "|---|---|---|---|"]
    for k in cac:
        b = BAN.get(k.ten.split(",")[0], ("bản đang đo", "AowVN"))
        dong.append(f"| {k.ten} | {b[0]} | {b[1]} | {k.chinh} |")
    dong += [f"- LỖI {d}" for d in loi]
    chu = "\n".join(dong)
    print(chu)
    (o.ra / "bang.md").write_text(chu, encoding="utf-8")
    if t := os.environ.get("GITHUB_STEP_SUMMARY"):
        Path(t).open("a", encoding="utf-8").write(chu + "\n")


if __name__ == "__main__":
    main()
