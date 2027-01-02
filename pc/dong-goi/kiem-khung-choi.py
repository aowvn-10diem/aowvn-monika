#!/usr/bin/env python3
"""Chơi thử trong khung Monika như người dùng thật (V217), trên Windows:

    kiem-khung-choi.py <thư mục ra> <MonikaPC.exe> <màu.jar>

Mở tệp .exe, bấm vào game trong Thư viện rồi đọc màu ngay trên màn hình: hình game phải nằm trong cửa sổ Monika, không có cửa sổ nào khác,
cửa sổ không tự đổi cỡ. Phím thật vào game, menu, lưu nhanh, F11, đổi cỡ cửa sổ, chạm màn dưới của NDS, mã cheat, thoát về Thư viện,
mở lại còn save. Game Java dùng màu.jar mà kiem-java.py vừa dựng (thu-java/chung/MauRms.java). Game thử và ý nghĩa từng màu: scripts/choi-thu-rom.py. Ảnh từng bước in vào nhật ký bằng in-anh.py. Cần Pillow.
"""
import ctypes
import importlib.util
import os
import shutil
import subprocess
import sys
import time
from ctypes import wintypes as W
from pathlib import Path

from PIL import Image, ImageGrab

O_DAY = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("rom", O_DAY.parents[1] / "scripts/choi-thu-rom.py")
rom = importlib.util.module_from_spec(spec)
spec.loader.exec_module(rom)

A, B, ESC, F2, F4, F11, ENTER, CTRL = 0x58, 0x5A, 0x1B, 0x71, 0x73, 0x7A, 0x0D, 0x11
XUONG, PHAI = 0x28, 0x27
CUE = b'FILE "game.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n'
# Tệp của từng hệ; phím làm game đổi màu; thư mục lõi; hai mã cheat; chỗ nhìn màu trên hình (phần của bề cao).
HE = {
    "gba": ({"Chơi thử.gba": rom.gba}, A, "mGBA", "3200A000 0055\n3200A001 00AA", 0.5),
    "nds": ({"Chơi thử.nds": rom.nds}, A, "melonDS DS", "0200A000 00000055\n0200A004 000000AA", 0.25),
    "ps1": ({"game.bin": rom.ps1, "Chơi thử.cue": lambda: CUE}, B, "PCSX-ReARMed", "80100000 0055\n80100002 00AA", 0.5),
}
JAVA = ({}, 0x35, "Java", "", 0.5)
LE, THANH = 14, 36  # lề bóng đổ và dải tiêu đề (FrameUi.kt), ở tỉ lệ 100%
MAU = {"đỏ": (1, 0, 0), "xanh lá": (0, 1, 0), "xanh dương": (0, 0, 1), "vàng": (1, 1, 0), "tím": (1, 0, 1), "xanh lơ": (0, 1, 1)}

u = ctypes.windll.user32
u.SetProcessDPIAware()
u.FindWindowW.restype = W.HWND
u.FindWindowW.argtypes = [W.LPCWSTR, W.LPCWSTR]
loi: list[str] = []


def kiem(dat: bool, ten: str) -> None:
    print(f"{'ĐẠT' if dat else 'LỖI'}: {ten}", flush=True)
    if not dat:
        loi.append(ten)


def phim(*ma: int) -> None:
    rong = (0x25, 0x26, 0x27, 0x28)  # mũi tên là phím mở rộng
    for m in ma:
        u.keybd_event(m, u.MapVirtualKeyW(m, 0), m in rong, 0)
        time.sleep(0.05)
    for m in reversed(ma):
        u.keybd_event(m, u.MapVirtualKeyW(m, 0), 2 | (m in rong), 0)
        time.sleep(0.05)


def chuot(x: float, y: float, bam: bool = True) -> None:
    u.SetCursorPos(int(x), int(y))
    time.sleep(0.1)
    if bam:
        u.mouse_event(2, 0, 0, 0, 0)
        time.sleep(0.12)
        u.mouse_event(4, 0, 0, 0, 0)
        time.sleep(0.1)


def co_chay(ten: str) -> bool:
    return ten.lower() in subprocess.run(["tasklist", "/FI", f"IMAGENAME eq {ten}"], capture_output=True, text=True, errors="replace").stdout.lower()


class Ban:
    """Một lần mở Monika."""

    def __init__(self, he: str, lan: str) -> None:
        self.he, self.lan = he, lan
        self.tep, self.nut, self.loi, self.cheat, self.cao = HE.get(he, JAVA)
        self.goc = ra / "du-lieu" / he
        self.du_lieu = self.goc / "AowVN Monika PC"
        self.du_lieu.mkdir(parents=True, exist_ok=True)
        kho = (ra / "kho" / he).as_posix()
        (self.du_lieu / "cai-dat.properties").write_text(f"thuMucGame={kho}\ngiaoDien=DARK\nbaiViet=false\ncuaSo=40,20,900,640,false\n", encoding="utf-8")
        self.p = subprocess.Popen([app], env=os.environ | {"LOCALAPPDATA": str(self.goc)})
        self.h = None
        het = time.time() + 40
        while not self.h and time.time() < het:
            time.sleep(0.1)
            h = u.FindWindowW(None, "AowVN Monika")
            self.h = h if h and u.IsWindowVisible(W.HWND(h)) else None
        if not self.h:
            raise SystemExit("LỖI: không thấy cửa sổ Monika")
        time.sleep(4)
        u.SetForegroundWindow(W.HWND(self.h))

    def khung(self) -> tuple[int, int, int, int]:
        r = W.RECT()
        u.GetWindowRect(W.HWND(self.h), ctypes.byref(r))
        return r.left, r.top, r.right, r.bottom

    def hinh(self, toan_man: bool = False) -> tuple[int, int, int, int]:
        """Phần dành cho hình game."""
        t, r, p, d = self.khung()
        return (t, r, p, d) if toan_man else (t + LE, r + LE + THANH, p - LE, d - LE)

    def mau(self, toan_man: bool = False) -> str:
        t, r, p, d = self.hinh(toan_man)
        x, y = (t + p) // 2, int(r + (d - r) * self.cao)
        o = ImageGrab.grab((x - 30, y - 20, x + 30, y + 20)).convert("RGB").resize((6, 4), Image.Resampling.BOX)
        diem = [tuple(int(k > 110) for k in m) for m in o.getdata()]
        hay = max(set(diem), key=diem.count)
        return next((ten for ten, m in MAU.items() if m == hay), f"màu khác {o.getpixel((3, 2))}")

    def cho(self, can: str, giay: float = 20, toan_man: bool = False, lam=None) -> str:
        het = time.time() + giay
        while (thay := self.mau(toan_man)) != can and time.time() < het:
            if lam:
                lam()
            time.sleep(0.15)
        return thay

    def anh(self, ten: str) -> None:
        tep = ra / f"{self.he}-{self.lan}-{ten}.png"
        ImageGrab.grab().convert("RGB").save(tep)
        subprocess.run([sys.executable, str(O_DAY / "in-anh.py"), str(tep), f"{self.he}-{self.lan}-{ten}"], check=True)

    def choi(self, can: str) -> bool:
        phim(CTRL, 0x32)  # Thư viện
        time.sleep(1.5)
        t, r, _, _ = self.khung()
        # Thẻ game đầu tiên: cửa sổ 900 điểm thì thanh trái thu gọn còn 80.
        chuot(t + LE + 200, r + LE + 290)
        time.sleep(1)
        phim(ENTER)
        thay = self.cho(can, 30)
        kiem(thay == can, f"{self.he}, {self.lan}: hình game trong cửa sổ Monika màu {thay}, cần {can}")
        return thay == can

    def dong(self) -> None:
        u.PostMessageW(W.HWND(self.h), 0x0010, 0, 0)
        try:
            self.p.wait(15)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(self.p.pid)], capture_output=True)
            kiem(False, f"{self.he}, {self.lan}: đóng cửa sổ mà Monika không tắt")
        time.sleep(0.5)
        kiem(not co_chay("monika-khung.exe") and not co_chay("MonikaGame.exe"), f"{self.he}, {self.lan}: đóng Monika thì game cũng tắt")

    def nhat_ky(self) -> None:
        tep = self.du_lieu / "nhat-ky" / "lan-choi-cuoi.txt"
        dong = tep.read_text(encoding="utf-8", errors="replace").splitlines() if tep.is_file() else ["không có nhật ký"]
        print("\n".join(f"    {d}" for d in dong if "[khung]" in d or loi), flush=True)


def lan_dau(he: str) -> None:
    b = Ban(he, "lan-dau")
    truoc = b.khung()
    if not b.choi("đỏ"):
        b.anh("khong-mo")
        b.nhat_ky()
        b.dong()
        return
    kiem(b.khung() == truoc, f"{he}: mở game không đổi cỡ hay chỗ cửa sổ")
    kiem(not co_chay("retroarch.exe"), f"{he}: không mở RetroArch")
    if he == "nds":
        t, r, p, d = b.hinh()
        chuot((t + p) // 2, r + (d - r) * 0.75)
        kiem(b.cho("xanh lơ", 6) == "xanh lơ", "nds: chuột chạm được màn dưới")
        thay = "xanh lơ"
    thay = b.cho("xanh lá", 12, lam=lambda: phim(b.nut)) if he != "nds" else thay
    if he != "nds":
        kiem(thay == "xanh lá", f"{he}: bấm phím ra màu {thay}, cần xanh lá")
    b.anh("choi")
    if he == "gba":
        gba_day_du(b, thay)
        return
    time.sleep(1)
    if he == "nds":
        phim(b.nut)
        time.sleep(1)
    b.dong()
    b.nhat_ky()


def gba_day_du(b: Ban, mau: str) -> None:
    phim(F2)
    time.sleep(1.2)
    o = b.du_lieu / "save-nhanh/mGBA/Chơi thử.state"
    kiem(o.is_file() and o.read_bytes()[:7] == b"RASTATE" and o.with_name(o.name + ".png").is_file(), "F2 ghi ô lưu đúng chỗ, đúng kiểu của RetroArch")
    phim(ESC)
    time.sleep(1)
    b.anh("menu")
    phim(ESC)
    time.sleep(0.5)
    kiem(b.cho(mau, 5) == mau, "đóng menu thì game chạy tiếp")
    phim(F4)
    time.sleep(1)
    kiem(b.mau() == mau, "F4 tải lại ô lưu")
    phim(F11)
    time.sleep(2)
    k = b.khung()
    kiem(k[0] <= 0 and k[1] <= 0 and k[2] >= u.GetSystemMetrics(0) and k[3] >= u.GetSystemMetrics(1), f"F11 phủ kín màn hình: {k}")
    kiem(b.mau(True) == mau, "toàn màn hình vẫn thấy game")
    b.anh("toan-man-hinh")
    phim(F11)
    time.sleep(1.5)
    u.SetWindowPos(W.HWND(b.h), None, 60, 10, 640, 700, 0x14)
    time.sleep(1.5)
    t, r, p, d = b.hinh()
    giua = ImageGrab.grab((t, r, p, d)).convert("RGB")
    rong, cao = giua.size
    hinh = round(rong / 1.5)  # GBA 240 x 160
    tren = giua.getpixel((rong // 2, (cao - hinh) // 2 - 8))
    kiem(b.mau() == mau and max(tren) < 60, f"cửa sổ dọc {rong}x{cao}: hình giữ tỉ lệ 3:2, phía trên là nền {tren}")
    b.anh("cua-so-doc")
    # Rời cửa sổ thì dừng, quay lại thì chơi tiếp.
    phim(ESC)
    time.sleep(0.8)
    for m in (XUONG, PHAI, PHAI, PHAI, ENTER):
        phim(m)
        time.sleep(0.25)
    time.sleep(2)
    b.anh("ve-thu-vien")
    kiem(not co_chay("monika-khung.exe") and b.mau() != mau, "menu, Thoát game: về lại Thư viện")
    b.nhat_ky()
    b.dong()


def mo_lai(he: str) -> None:
    b = Ban(he, "mo-lai")
    b.choi("xanh dương")
    b.anh("choi")
    srm = b.du_lieu / "save" / b.loi
    print(f"    save: {[f'{f.name} {f.stat().st_size} byte' for f in srm.glob('*')]}", flush=True)
    b.dong()
    b.nhat_ky()
    if he == "gba":
        save_bi_giu(he, "srm")
    ma = b.du_lieu / "ma-cheat" / b.loi / "Chơi thử.txt"
    ma.parent.mkdir(parents=True)
    ma.write_text(b.cheat, encoding="utf-8")
    b = Ban(he, "cheat")
    b.choi("vàng")
    b.dong()


def save_bi_giu(he: str, duoi: str) -> None:
    """Chương trình khác đang giữ tệp save: Monika không được mở game như chưa có save rồi ghi đè, mà phải báo và để yên save."""
    b = Ban(he, "save-bi-giu")
    tep = [f for f in (b.du_lieu / "save").rglob(f"*.{duoi}") if "save-cu" not in f.parts]
    kiem(len(tep) > 0, f"{he}: có save để thử")
    cu = [f.read_bytes() for f in tep]
    k = ctypes.windll.kernel32
    k.CreateFileW.restype = ctypes.c_void_p
    giu = [k.CreateFileW(str(f), 0x80000000, 0, None, 3, 0, None) for f in tep]
    phim(CTRL, 0x32)
    time.sleep(1.5)
    t, r, _, _ = b.khung()
    chuot(t + LE + 200, r + LE + 290)
    time.sleep(1)
    phim(ENTER)
    time.sleep(8)
    b.anh("bao")
    kiem(not co_chay("monika-khung.exe"), f"{he}: save đang bị giữ thì không mở game")
    for g in giu:
        k.CloseHandle(ctypes.c_void_p(g))
    time.sleep(1)
    kiem([f.read_bytes() for f in tep] == cu, f"{he}: save cũ còn nguyên từng byte")
    b.dong()


def java() -> None:
    """Màu đổi theo số lần mở ghi trong save của game: cam (đọc là vàng) rồi xanh lơ."""
    for lan, mau in (("lan-dau", "vàng"), ("mo-lai", "xanh lơ")):
        b = Ban("java", lan)
        truoc = b.khung()
        b.choi(mau)
        kiem(b.khung() == truoc, f"java, {lan}: mở game không đổi cỡ hay chỗ cửa sổ")
        phim(b.nut)
        time.sleep(0.5)
        nhat_ky = b.du_lieu / "nhat-ky" / "lan-choi-cuoi.txt"
        kiem(nhat_ky.is_file() and "PHIM 53" in nhat_ky.read_text(encoding="utf-8", errors="replace"), f"java, {lan}: phím 5 tới game")
        b.anh("choi")
        phim(ESC)
        time.sleep(1)
        b.anh("menu")
        b.dong()
        b.nhat_ky()
    save_bi_giu("java", "rms")


ra, app, jar = (Path(a).resolve() for a in sys.argv[1:4])
shutil.rmtree(ra, ignore_errors=True)
subprocess.run([app.parent / "MonikaGame.exe", "--ghi-kho"])  # như bộ cài; không thì app tự ghi sau 20 giây, đúng lúc bài thử đếm tiến trình
for he, (tep, *_) in HE.items():
    (ra / "kho" / he).mkdir(parents=True)
    for ten, tao in tep.items():
        (ra / "kho" / he / ten).write_bytes(tao())
    lan_dau(he)
    mo_lai(he)
(ra / "kho/java").mkdir()
shutil.copy(jar, ra / "kho/java/màu.jar")
java()
shutil.rmtree(ra / "kho")
print("LỖI: " + "; ".join(loi) if loi else "ĐẠT: khung chơi")
sys.exit(bool(loi))
