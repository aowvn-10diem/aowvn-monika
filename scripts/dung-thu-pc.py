#!/usr/bin/env python3
"""Dùng thử Monika PC như một người chơi trên Windows thật: mở tệp .exe, nhìn màn hình, bấm chuột vào chữ mình thấy, chụp từng bước.

    dung-thu-pc.py <thư mục chứa MonikaPC.exe> <thư mục game thử của choi-thu-rom.py> <thư mục ảnh> [nhãn]

Chỗ bấm tìm bằng cách đọc chữ trên ảnh (doc-chu.ps1), không dùng tọa độ viết sẵn, nên đổi bố cục vẫn chạy. Mỗi bước in số lần bấm, số giây
và ảnh nhỏ ra nhật ký. Ảnh để người nhìn rồi chấm, không phải cửa chặn: bước kẹt không làm đỏ. Game là tệp tự viết, không có game thật.
"""
from __future__ import annotations

import base64
import ctypes
import difflib
import io
import json
import os
import re
import shutil
import subprocess
import sys
import time
import unicodedata
import zipfile
from ctypes import wintypes as W
from pathlib import Path

from PIL import Image, ImageGrab

O_DAY = Path(__file__).resolve().parent
LE, THANH = 14, 36  # lề bóng đổ và dải tiêu đề của khung tự vẽ (FrameUi.kt), ở tỉ lệ 100%
ESC, ENTER, CTRL, F2, F11, TAB = 0x1B, 0x0D, 0x11, 0x71, 0x7A, 0x09

u = ctypes.windll.user32
u.SetProcessDPIAware()
u.FindWindowW.restype = W.HWND
u.FindWindowW.argtypes = [W.LPCWSTR, W.LPCWSTR]


class Ket(Exception):
    """Người chơi không làm tiếp được."""


# ---------- Máy ----------

class CheDoMan(ctypes.Structure):
    _fields_ = [("ten", W.WCHAR * 32), ("bo1", W.WORD * 2), ("co", W.WORD), ("them", W.WORD), ("truong", W.DWORD), ("bo2", ctypes.c_byte * 16),
                ("bo3", W.SHORT * 5), ("phong", W.WCHAR * 32), ("bo4", W.WORD), ("bit", W.DWORD), ("rong", W.DWORD), ("cao", W.DWORD),
                ("bo5", W.DWORD * 2), ("bo6", W.DWORD * 8)]


def doi_man(rong: int, cao: int) -> str:
    """Màn CI mặc định 1024x768, không giống máy người chơi."""
    d = CheDoMan()
    d.co = ctypes.sizeof(d)
    i, co = 0, set()
    while u.EnumDisplaySettingsW(None, i, ctypes.byref(d)):
        co.add((d.rong, d.cao))
        i += 1
    d.co, d.rong, d.cao, d.truong = ctypes.sizeof(d), rong, cao, 0x80000 | 0x100000
    kq = u.ChangeDisplaySettingsW(ctypes.byref(d), 0)
    return f"màn {u.GetSystemMetrics(0)}x{u.GetSystemMetrics(1)} (kết quả {kq}, {len(co)} cỡ: {sorted(co)[-6:]})"


def phim(*ma: int) -> None:
    rong = (0x25, 0x26, 0x27, 0x28)
    for m in ma:
        u.keybd_event(m, u.MapVirtualKeyW(m, 0), m in rong, 0)
        time.sleep(0.05)
    for m in reversed(ma):
        u.keybd_event(m, u.MapVirtualKeyW(m, 0), 2 | (m in rong), 0)
        time.sleep(0.05)


def go(chu: str) -> None:
    """Gõ chữ kiểu Unicode, không phụ thuộc bàn phím."""
    class Phim(ctypes.Structure):
        _fields_ = [("vk", W.WORD), ("ma", W.WORD), ("co", W.DWORD), ("luc", W.DWORD), ("them", ctypes.c_void_p)]

    class Vao(ctypes.Structure):
        _fields_ = [("kieu", W.DWORD), ("p", Phim), ("dem", ctypes.c_byte * 8)]

    for k in chu:
        for co in (4, 6):
            v = Vao(1, Phim(0, ord(k), co, 0, None))
            u.SendInput(1, ctypes.byref(v), ctypes.sizeof(v))
        time.sleep(0.03)


def khong_dau(s: str) -> str:
    s = unicodedata.normalize("NFD", s.replace("đ", "d").replace("Đ", "D"))
    return re.sub(r"[^a-z0-9 ]+", "", "".join(c for c in s if not unicodedata.combining(c)).lower()).strip()


def cam_hong(man: Image.Image, x: int, y: int) -> bool:
    h, s, v = man.getpixel((min(max(x, 0), man.width - 1), min(max(y, 0), man.height - 1)))
    return s > 90 and v > 200 and (h < 36 or h > 215)


# ---------- Người chơi ----------

class NguoiChoi:
    def __init__(self, app: Path, nhan: str, ra: Path, goc: Path) -> None:
        self.app, self.nhan, self.ra, self.goc = app, nhan, ra, goc
        self.so = self.cham = 0
        self.bang: list[dict] = []
        self.p = self.h = None

    def mo(self, cho: float = 5) -> None:
        self.p = subprocess.Popen([self.app / "MonikaPC.exe"], env=os.environ | {"LOCALAPPDATA": str(self.goc)})
        het = time.time() + 40
        self.h = None
        while not self.h:
            if time.time() > het:
                raise Ket("không thấy cửa sổ Monika sau 40 giây")
            time.sleep(0.03)
            h = u.FindWindowW(None, "AowVN Monika")
            self.h = h if h and u.IsWindowVisible(W.HWND(h)) else None
        time.sleep(cho)
        u.SetForegroundWindow(W.HWND(self.h))

    def dong(self) -> None:
        u.PostMessageW(W.HWND(self.h), 0x0010, 0, 0)
        try:
            self.p.wait(15)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(self.p.pid)], capture_output=True)
            raise Ket("đóng cửa sổ mà Monika không tắt") from None

    def co_cua_so(self, x: int, y: int, rong: int, cao: int) -> None:
        u.SetWindowPos(W.HWND(self.h), None, x - LE, y - LE, rong + 2 * LE, cao + 2 * LE, 0x14)
        time.sleep(1.5)

    def khung(self, ca_man: bool = False) -> tuple[int, int, int, int]:
        """Phần người chơi thấy. Hộp thoại của Windows nằm ngoài cửa sổ nên lúc đó nhìn cả màn."""
        if ca_man or not self.h or not u.IsWindow(W.HWND(self.h)):
            return 0, 0, u.GetSystemMetrics(0), u.GetSystemMetrics(1)
        r = W.RECT()
        u.GetWindowRect(W.HWND(self.h), ctypes.byref(r))
        le = 0 if u.IsZoomed(W.HWND(self.h)) or r.right - r.left >= u.GetSystemMetrics(0) else LE
        return max(0, r.left + le), max(0, r.top + le), min(u.GetSystemMetrics(0), r.right - le), min(u.GetSystemMetrics(1), r.bottom - le)

    # ---- Nhìn ----

    def nhin(self, ca_man: bool = False) -> Image.Image:
        return ImageGrab.grab(self.khung(ca_man)).convert("RGB")

    def chup(self, ten: str, ca_man: bool = False) -> None:
        self.so += 1
        ten = f"{self.nhan}-{self.so:02d}-{ten}"
        anh = self.nhin(ca_man)
        anh.save(self.ra / f"{ten}.png")
        nho = anh.copy()
        nho.thumbnail((1280, 1280))
        out = io.BytesIO()
        nho.save(out, "WEBP", quality=72, method=6)
        chu = base64.b64encode(out.getvalue()).decode()
        for i in range(0, len(chu), 6000):
            print(f"ANH {ten} {i // 6000} {chu[i:i + 6000]}")
        print(f"ANH-HET {ten} {(len(chu) + 5999) // 6000}", flush=True)

    def chu(self, ca_man: bool = False) -> list[list[tuple[str, int, int, int, int]]]:
        """Chữ trên màn, theo dòng; khung tính trên màn hình thật."""
        t, r, _, _ = self.khung(ca_man)
        anh = self.nhin(ca_man)
        anh = anh.resize((anh.width * 2, anh.height * 2), Image.Resampling.LANCZOS)
        tep = self.ra / "_doc.png"
        anh.save(tep)
        kq = subprocess.run(["powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass", "-File", str(O_DAY / "doc-chu.ps1"), str(tep)], capture_output=True, text=True, encoding="utf-8", errors="replace")
        if kq.returncode or not kq.stdout.strip():
            raise Ket("không đọc được chữ: " + kq.stderr.strip()[:300])
        dong = json.loads(kq.stdout)
        return [[(w[0], t + w[1] // 2, r + w[2] // 2, w[3] // 2, w[4] // 2) for w in d] for d in dong if d]

    def tim(self, mau: str, giay: float = 8, ca_man: bool = False, chon=None, diem: float = 0.72, nut: bool = False):
        """Chỗ giữa của cụm chữ giống [mau] nhất. [chon]: lọc theo (x, y) trong cửa sổ, tính 0..1. [nut]: chữ nằm trên nút cam hồng."""
        can = khong_dau(mau)
        so_tu = len(can.split())
        het = time.time() + giay
        while True:
            t, r, p, d = self.khung(ca_man)
            hay = []
            dong = self.chu(ca_man)
            man = ImageGrab.grab().convert("HSV") if nut else None
            for ds in dong:
                for n in {so_tu, so_tu + 1, max(1, so_tu - 1)}:
                    for i in range(len(ds) - n + 1):
                        cum = ds[i:i + n]
                        giong = difflib.SequenceMatcher(None, can, khong_dau(" ".join(w[0] for w in cum))).ratio()
                        x = (cum[0][1] + cum[-1][1] + cum[-1][3]) / 2
                        y = sum(w[2] + w[4] / 2 for w in cum) / n
                        if nut and not cam_hong(man, int(cum[0][1]) - 5, int(y)):
                            continue
                        if giong >= diem and (chon is None or chon((x - t) / (p - t), (y - r) / (d - r))):
                            hay.append((giong, x, y))
            if hay:
                return max(hay)[1:]
            if time.time() > het:
                raise Ket(f"không thấy “{mau}”; đang thấy: " + " | ".join(" ".join(w[0] for w in ds) for ds in dong)[:700])
            time.sleep(0.5)

    # ---- Làm ----

    def chuot(self, x: float, y: float, bam: bool = True, hai: bool = False) -> None:
        u.SetCursorPos(int(x), int(y))
        time.sleep(0.15)
        if bam:
            self.cham += 1
            for _ in range(2 if hai else 1):
                u.mouse_event(2, 0, 0, 0, 0)
                time.sleep(0.07)
                u.mouse_event(4, 0, 0, 0, 0)
                time.sleep(0.08)

    def bam(self, mau: str, cho: float = 1.2, **k) -> None:
        self.chuot(*self.tim(mau, **k))
        time.sleep(cho)

    def re(self, mau: str, **k) -> None:
        self.chuot(*self.tim(mau, **k), bam=False)
        time.sleep(0.6)

    def cuon(self, nac: int = -4, tai_cho: bool = False) -> None:
        if not tai_cho:
            t, r, p, d = self.khung()
            u.SetCursorPos(t + (p - t) * 6 // 10, (r + d) // 2)
        for _ in range(abs(nac)):
            u.mouse_event(0x0800, 0, 0, 120 if nac > 0 else ctypes.c_ulong(-120 & 0xFFFFFFFF), 0)
            time.sleep(0.08)
        time.sleep(0.9)

    def phim(self, *ma: int, cho: float = 0.8) -> None:
        phim(*ma)
        self.cham += 1
        time.sleep(cho)

    def buoc(self, ten: str, viec=lambda: None, anh: bool = True, ca_man: bool = False) -> bool:
        cham, moc = self.cham, time.time()
        try:
            viec()
            loi = ""
        except Ket as e:
            loi = str(e)
        except Exception as e:  # lỗi của bài thử: ghi rõ rồi đi tiếp
            loi = f"bài thử lỗi: {type(e).__name__}: {e}"[:300]
        giay = round(time.time() - moc, 1)
        if anh or loi:
            self.chup(ten + ("-KET" if loi else ""), ca_man)
        dong = {"ten": ten, "cham": self.cham - cham, "giay": giay, "loi": loi}
        self.bang.append(dong)
        print(f"BUOC {self.nhan} {json.dumps(dong, ensure_ascii=False)}", flush=True)
        return not loi


# ---------- Game mẫu ----------

def dat_game(rom: Path, kho: Path) -> None:
    shutil.rmtree(kho, ignore_errors=True)

    def ghi(ten: str, data: bytes) -> None:
        (kho / ten).parent.mkdir(parents=True, exist_ok=True)
        (kho / ten).write_bytes(data)

    lay = lambda ten: (rom / ten).read_bytes()
    ghi("Cuộc phiêu lưu của Cáo Nhỏ (Việt hóa).gba", lay("gba.gba"))
    for ten in ("Vườn rau của Mìn", "Thị trấn trong sương", "Đảo giấu vàng", "Kỵ sĩ cuối cùng", "Phượng Hoàng Lửa"):
        ghi(f"{ten}.gba", lay("gba.gba") + ten.encode())
    ghi("Nintendo DS/Thung lũng trăng - Bản Việt hóa đầy đủ phần một.nds", lay("nds.nds"))
    ghi("Nintendo DS/Game hỏng.nds", bytes(range(256)) * 400)
    ghi("PS1/Xe tăng sa mạc/Xe tăng sa mạc.cue", lay("ps1/game.cue"))
    ghi("PS1/Xe tăng sa mạc/game.bin", lay("ps1/game.bin"))
    ghi("Rừng xanh.nes", lay("nes.nes"))
    ghi("Kiếm khách biển Đông.sfc", lay("snes.sfc"))
    ghi("Nhím chạy nhanh.md", lay("genesis.md"))
    ghi("Bóng đá đường phố.gbc", lay("gbc.gbc"))
    ghi("Java/Ninja 2010.jar", lay("java.jar"))
    nen = io.BytesIO()
    with zipfile.ZipFile(nen, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("Lâu đài bay.gba", lay("gba.gba") + b"zip")
    ghi("Lâu đài bay.zip", nen.getvalue())


# ---------- Đi một vòng ----------

def trong_game(p: NguoiChoi, ten: str, day_du: bool) -> None:
    p.buoc(f"{ten}-trong-game", lambda: time.sleep(6))
    if not p.buoc(f"{ten}-menu", lambda: p.phim(ESC, cho=1.2)):
        return
    if day_du:
        p.buoc(f"{ten}-luu", lambda: p.bam("Lưu ô nhanh", cho=1.5))
        p.buoc(f"{ten}-tuy-chon", lambda: p.bam("Tùy chọn giả lập", cho=1.5))
        p.buoc(f"{ten}-tuy-chon-cuon", lambda: p.cuon(-6))
        p.buoc(f"{ten}-cheat", lambda: (p.phim(ESC), p.bam("Mã cheat", cho=1.2)))
        p.buoc(f"{ten}-toan-man", lambda: (p.phim(ESC), p.phim(ESC), p.phim(F11, cho=1.5)))
        p.buoc(f"{ten}-toan-man-menu", lambda: p.phim(ESC, cho=1.2))
        p.buoc(f"{ten}-thu-ve", lambda: p.bam("Thu về cửa sổ", cho=1.5))
        p.buoc(f"{ten}-menu-lai", lambda: p.phim(ESC, cho=1.2), anh=False)
    p.buoc(f"{ten}-thoat", lambda: p.bam("Thoát game", cho=3))


def di_vong(p: NguoiChoi, kho: Path) -> None:
    giua = lambda x, y: x > 0.2
    trai = lambda x, y: x < 0.2
    p.buoc("mo-lan-dau", lambda: p.mo(0.6))
    p.buoc("trang-chu-trong", lambda: time.sleep(5))
    p.buoc("trang-chu-cuon", lambda: p.cuon(-6))
    p.buoc("thu-vien-trong", lambda: p.bam("Thư viện", chon=trai))

    def chon():
        p.bam("Chọn thư mục", chon=lambda x, y: x > 0.2 and y > 0.55, cho=2.5)
    p.buoc("hop-chon-thu-muc", chon, ca_man=True)
    p.buoc("thu-vien-co-game", lambda: (go(str(kho)), p.phim(ENTER, cho=1.5), p.phim(ENTER, cho=4)), ca_man=True)
    p.buoc("thu-vien")
    p.buoc("thu-vien-cuon", lambda: p.cuon(-8))
    p.buoc("re-chuot-the", lambda: (p.cuon(20), p.re("Cuộc phiêu lưu", chon=giua)))
    p.buoc("tim-khong-dau", lambda: (p.phim(CTRL, 0x46), go("phuong hoang"), time.sleep(1)))
    p.buoc("tim-theo-he", lambda: (p.phim(CTRL, 0x41, cho=0.2), go("nds"), time.sleep(1)))
    p.buoc("tim-khong-thay", lambda: (p.phim(CTRL, 0x41, cho=0.2), go("zelda"), time.sleep(1)))
    p.buoc("xoa-bo-loc", lambda: p.bam("Xóa bộ lọc"))
    def loc_he():
        hang = lambda x, y: x > 0.2 and y < 0.35
        for _ in range(4):  # hàng hệ máy cuộn ngang: chưa thấy thì lăn chuột ngay trên hàng đó
            try:
                return p.bam("Nintendo DS", chon=hang)
            except Exception:
                p.re("Game Boy", chon=hang)
                p.cuon(-3, tai_cho=True)
        p.bam("Nintendo DS", chon=hang)
    p.buoc("loc-he", loc_he)
    p.buoc("loc-het", lambda: p.bam("Tất cả", chon=giua), anh=False)
    p.buoc("xep-theo", lambda: p.bam("Xếp theo", chon=giua, diem=0.6))
    p.buoc("trang-game", lambda: p.bam("Cuộc phiêu lưu", chon=giua, cho=1.5))
    p.buoc("trang-game-cuon", lambda: p.cuon(-8))
    if p.buoc("gba-dang-mo", lambda: (p.cuon(20), p.bam("Chơi", nut=True, chon=giua, cho=0.4))):
        trong_game(p, "gba", day_du=True)
    p.buoc("trang-chu-sau-choi", lambda: p.bam("Trang chủ", chon=trai, cho=3))
    p.buoc("choi-tiep", lambda: p.bam("Chơi tiếp", chon=giua, cho=0.5), anh=False)
    trong_game(p, "choi-tiep", day_du=False)

    # Đang ở Trang chủ, lần trước còn mở trang một game: Ctrl+F phải ra ô tìm và gõ được ngay.
    p.buoc("ctrl-f-tu-trang-chu", lambda: (p.phim(CTRL, 0x31), p.phim(CTRL, 0x46), go("thung lung"), time.sleep(1)))
    for tim, ten in (("thung lung", "nds"), ("xe tang", "ps1"), ("rung xanh", "nes"), ("ninja", "java"), ("lau dai", "zip"), ("hong", "hong")):
        def vao(tim=tim):
            p.phim(CTRL, 0x32, cho=1.2)
            p.phim(ESC)
            p.phim(CTRL, 0x46)
            p.phim(CTRL, 0x41, cho=0.2)
            go(tim)
            time.sleep(1)
        p.buoc(f"{ten}-tim", vao, anh=False)
        def choi():
            if ten == "nds":  # một game đi hết bằng bàn phím: gõ tên, xuống, Enter, Enter
                p.phim(0x28)
                p.phim(ENTER, cho=1.5)
                p.phim(ENTER, cho=0.5)
                return
            x, y = p.tim(tim, chon=lambda x, y: x > 0.2 and y > 0.33)
            p.chuot(x, y)
            time.sleep(1.2)
            p.bam("Chơi", nut=True, chon=giua, cho=0.5)
        if p.buoc(f"{ten}-dang-mo", choi):
            trong_game(p, ten, day_du=False)
    p.buoc("phim-bam", lambda: p.bam("Phím bấm", chon=trai))
    p.buoc("phim-bam-cuon", lambda: p.cuon(-8))
    p.buoc("cai-dat", lambda: p.bam("Cài đặt", chon=trai))
    p.buoc("cai-dat-cuon", lambda: p.cuon(-8))
    p.buoc("nen-sang", lambda: (p.cuon(20), p.bam("Sáng", chon=giua, diem=0.9)))
    p.buoc("nen-sang-thu-vien", lambda: (p.bam("Thư viện", chon=trai), p.phim(CTRL, 0x46), p.phim(CTRL, 0x41, cho=0.2), p.phim(0x2E)))
    p.buoc("nen-sang-trang-chu", lambda: p.bam("Trang chủ", chon=trai, cho=2.5))
    for ten, c in (("hep", (40, 20, 900, 640)), ("nho-nhat", (40, 20, 640, 480))):
        p.buoc(f"{ten}-trang-chu", lambda c=c: p.co_cua_so(*c))
        p.buoc(f"{ten}-thu-vien", lambda: p.phim(CTRL, 0x32, cho=1.5))
        p.buoc(f"{ten}-trang-game", lambda: (p.cuon(-2), p.bam("Cuộc phiêu lưu", chon=lambda x, y: y > 0.3)))
        p.buoc(f"{ten}-cai-dat", lambda: (p.phim(ESC), p.phim(CTRL, 0x34, cho=1.2)))
        p.buoc(f"{ten}-ve", lambda: p.phim(CTRL, 0x31), anh=False)
    p.buoc("dong", p.dong, anh=False)
    p.buoc("mo-lai", lambda: p.mo(4))
    p.buoc("dong-han", p.dong, anh=False)


def main() -> int:
    app, rom, ra = (Path(a).resolve() for a in sys.argv[1:4])
    nhan = sys.argv[4] if len(sys.argv) > 4 else "pc"
    ra.mkdir(parents=True, exist_ok=True)
    print(doi_man(1920, 1080), flush=True)
    goc = ra / f"_du-lieu-{nhan}"
    shutil.rmtree(goc, ignore_errors=True)
    goc.mkdir(parents=True)
    kho = Path("D:/Game của tôi") if Path("D:/").exists() else ra / "Game của tôi"
    dat_game(rom, kho)
    p = NguoiChoi(app, nhan, ra, goc)
    try:
        di_vong(p, kho)
    finally:
        for t in goc.rglob("nhat-ky/*.txt"):
            print(f"--- {t.name}\n" + "\n".join(t.read_text(encoding="utf-8", errors="replace").splitlines()[-25:]), flush=True)
        shutil.rmtree(goc, ignore_errors=True)
        (ra / "_doc.png").unlink(missing_ok=True)
    print("bước kẹt:", sum(1 for d in p.bang if d["loi"]), "trên", len(p.bang))
    return 0


if __name__ == "__main__":
    sys.exit(main())
