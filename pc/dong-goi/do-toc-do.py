#!/usr/bin/env python3
"""Đo tốc độ khung chơi bằng tệp .exe thật, trên Windows:

    do-toc-do.py <thư mục ra> <tên bản>=<thư mục app>[?<tùy chọn java>] [...] [--vong 2] [--kieu "640x480"]

Đưa hai bản vào thì đo xen kẽ trên cùng một máy, nên số so được với nhau. Dùng lõi đo tự viết (pc/khung/loi-do.c) thay lõi GBA trong một
bản chép của app, không cần game. Mỗi kiểu hình đo: thời gian mở game, bấm phím tới lúc màn hình đổi, CPU của hai tiến trình, RAM, và hai
dòng số đo trong nhật ký lần chơi (khoảng cách giữa hai hình, hình nằm chờ, tiếng). Loa là loa giả (pc/khung/loa-gia.c): lấy tiếng đúng nhịp
như loa thật, đếm số lần bị ngắt. Kiểu "Mở game" dùng lõi thật của từng hệ: đo từ lúc bấm Chơi tới hình đầu tiên, lần đầu và mở lại (--game "nds;ps1 lớn" để chọn). Kiểu "Mở app" không chơi game: đo lúc mở app, lúc mở Thư viện 300 game có ảnh bìa, và RAM ở từng chỗ. Số CPU gồm cả phần vẽ bằng phần mềm khi máy không có card đồ họa. Cần psutil, Pillow, gcc và javac.
"""
import ctypes
import hashlib
import importlib.util
import json
import os
import random
import re
import shutil
import statistics
import subprocess
import sys
import time
import zipfile
from pathlib import Path

import psutil
from PIL import Image, ImageGrab

GOC = Path(__file__).resolve().parents[2]
KIEU = {
    "GBA 240x160": "240 160 16 59.7275 dong",
    "Hình đứng yên": "240 160 16 59.7275 tinh",
    "640x480": "640 480 32 60 dong",
    "1280x960": "1280 960 32 60 dong",
    "Game 64 hình mỗi giây": "240 160 16 64 dong",  # bằng nhịp màn của máy CI, để thử phần khớp nhịp
    "Game đáp sau 2 lượt": "240 160 16 59.7275 tre2",  # như phần lớn game thật: đọc nút rồi hai lượt sau hình mới đổi
    "Game Java": "",
    "Mở app": "",
    "Mở game": "",
}
# Kiểu "Mở game": từng hệ với lõi thật và game thử của tao-rom-thu.py, thêm game lớn và game nén như người chơi hay tải về.
GAME = ["gba", "gba lớn, nén", "nds", "nds nén", "nds lớn", "nds lớn, nén", "gbc", "nes", "pce", "a2600", "a7800", "ws", "ngp", "lynx", "ps1", "ps1 lớn", "ps1 lớn, nén", "dreamcast", "dreamcast lớn", "java"]
X, SO_5, ENTER, CTRL, SO_1, SO_2, ESC = 0x58, 0x35, 0x0D, 0x11, 0x31, 0x32, 0x1B
TRAI, TREN, RONG, CAO, THANH = 40, 20, 900, 640, 36  # vừa màn 1024 x 768 của máy CI; cửa sổ 900 thì thanh trái thu gọn
GIAY = 10

u, g = ctypes.windll.user32, ctypes.windll.gdi32
u.SetProcessDPIAware()
u.FindWindowW.restype = u.GetDC.restype = ctypes.c_void_p
u.GetDC.argtypes = [ctypes.c_void_p]
g.GetPixel.argtypes = [ctypes.c_void_p, ctypes.c_int, ctypes.c_int]
man = u.GetDC(None)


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
    time.sleep(0.1)
    u.mouse_event(4, 0, 0, 0, 0)


def mau(x: int, y: int) -> str:
    c = g.GetPixel(man, x, y)
    do, xanh = c & 255, c >> 8 & 255
    return "đỏ" if do > 180 > 90 > xanh else "xanh" if xanh > 180 > 90 > do else ""


def cho(x: int, y: int, can: str, giay: float) -> float:
    """Chờ điểm đó ra màu cần; trả về lúc thấy, 0 là không thấy."""
    het = time.perf_counter() + giay
    while time.perf_counter() < het:
        if mau(x, y) == can:
            return time.perf_counter()
    return 0


def co_nano(app: Path) -> bool:
    """Từ 0.4.0 game Java chạy bằng nano_j2me trong monika-khung."""
    return any(app.rglob("nano_j2me_libretro.dll"))


def do(app: Path, java: str, kieu: str, ra: Path, anh: Path | None) -> dict:
    shutil.rmtree(ra, ignore_errors=True)
    kho, du_lieu = ra / "kho", ra / "AowVN Monika PC"
    kho.mkdir(parents=True)
    du_lieu.mkdir()
    la_java = not KIEU[kieu]
    if la_java:
        shutil.copy(ra.parent / "do.jar", kho)
    else:
        (kho / "Đo.gba").write_text(KIEU[kieu] + "\n")
    tep_game = "monikagame.exe" if la_java and not co_nano(app) else "monika-khung.exe"
    (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={kho.as_posix()}\ngiaoDien=DARK\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
    p = subprocess.Popen([app / "MonikaPC.exe", *(d for d in java.split() if d.startswith("-D") and (app / "bin/jawt.dll").is_file())], env=os.environ | {"LOCALAPPDATA": str(ra), "MONIKA_LOA_LECH": "300", "_JAVA_OPTIONS": java})
    so: dict = {}
    try:
        het = time.time() + 40
        while not (h := u.FindWindowW(None, "AowVN Monika")) or not u.IsWindowVisible(ctypes.c_void_p(h)):
            if time.time() > het:
                return {"lỗi": "không thấy cửa sổ"}
            time.sleep(0.1)
        time.sleep(5)
        u.SetForegroundWindow(ctypes.c_void_p(h))
        go(CTRL, SO_2)
        time.sleep(1.2)
        bam(TRAI + 200, TREN + 290)  # thẻ game đầu tiên
        time.sleep(0.8)
        giua = TRAI + RONG // 2, TREN + THANH + (CAO - THANH) // 2
        t = time.perf_counter()
        go(ENTER)
        thay = cho(*giua, "đỏ", 20)
        if not thay:
            so["lỗi"] = "game không hiện"
            tep = ra.parent / "khong-hien.png"
            ImageGrab.grab().convert("RGB").save(tep)
            subprocess.run([sys.executable, str(GOC / "pc/dong-goi/in-anh.py"), str(tep), "khong-hien"], check=True)
            return so
        so["mở game (ms)"] = (thay - t) * 1000
        time.sleep(3)
        u.SetCursorPos(TRAI + RONG // 2, TREN + CAO - 60)
        # CPU và RAM lúc chỉ xem, chưa bấm gì.
        ho = {c.name().lower(): c for c in [psutil.Process(p.pid), *psutil.Process(p.pid).children(recursive=True)]}
        truoc = {n: sum(c.cpu_times()[:2]) for n, c in ho.items()}
        t = time.perf_counter()
        time.sleep(GIAY)
        dai = time.perf_counter() - t
        for ten, tep in (("Monika", "monikapc.exe"), ("khung", tep_game)):
            so[f"CPU {ten} (% một nhân)"] = (sum(ho[tep].cpu_times()[:2]) - truoc[tep]) / dai * 100
            so[f"RAM {ten} (MB)"] = ho[tep].memory_info().private / 2**20
        so["RAM cả hai (MB)"] = so["RAM Monika (MB)"] + so["RAM khung (MB)"]
        so["RAM cả hai, cột Memory của Task Manager (MB)"] = rieng(ho["monikapc.exe"].pid) + rieng(ho[tep_game].pid)
        mo_xe(ho["monikapc.exe"].pid, "lúc chơi")
        if anh:
            ImageGrab.grab().convert("RGB").save(anh)
            subprocess.run([sys.executable, str(GOC / "pc/dong-goi/in-anh.py"), str(anh), anh.stem], check=True)
        # Bấm phím tới lúc điểm giữa màn đổi màu.
        tre, lo = [], 0
        for i in range(40):
            time.sleep(0.12 + random.random() * 0.05)
            t = time.perf_counter()
            phim(SO_5 if la_java else X, i % 2 == 1)
            thay = cho(*giua, "đỏ" if i % 2 else "xanh", 1)
            if thay:
                tre.append((thay - t) * 1000)
            else:
                lo += 1
        so["phím tới hình, giữa (ms)"] = statistics.median(tre) if tre else 0
        so["phím tới hình, 95% (ms)"] = sorted(tre)[int(len(tre) * 0.95)] if tre else 0
        if lo:
            so["phím không thấy"] = lo
        # Lúc mở menu game dừng: máy phải rảnh.
        go(ESC)
        time.sleep(1.5)
        truoc = {n: sum(c.cpu_times()[:2]) for n, c in ho.items()}
        time.sleep(3)
        for ten, tep in (("Monika", "monikapc.exe"), ("khung", tep_game)):
            so[f"CPU {ten} lúc dừng (%)"] = (sum(ho[tep].cpu_times()[:2]) - truoc[tep]) / 3 * 100
    finally:
        h = u.FindWindowW(None, "AowVN Monika")
        if h:
            u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)
        try:
            p.wait(15)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
        cach = du_lieu / "nhat-ky" / "cua-so.txt"
        print("    " + (cach.read_text(encoding="utf-8").strip() if cach.is_file() else "không rõ cách vẽ"), flush=True)
        nhat_ky = du_lieu / "nhat-ky" / "lan-choi-cuoi.txt"
        chu = nhat_ky.read_text(encoding="utf-8", errors="replace") if nhat_ky.is_file() else ""
        if so.get("lỗi"):
            print("    nhật ký: " + chu[:6000].replace("\n", "\n    "), flush=True)
        for dong in chu.splitlines():
            if "[khung]" in dong and ("lượt hình" in dong or "nhận" in dong or "tiếng:" in dong or "Hz" in dong or so.get("lỗi")):
                print(f"    {dong}", flush=True)
    for khoa, mau_re in {
        "hình cách nhau, 95% (ms)": r"cách nhau: .*?95% dưới ([\d.]+)", "hình cách nhau, 99% (ms)": r"cách nhau: .*?99% dưới ([\d.]+)",
        "hình chờ vẽ, giữa (ms)": r"chờ vẽ: giữa ([\d.]+)", "hình chờ vẽ, 95% (ms)": r"chờ vẽ: .*?95% dưới ([\d.]+)",
        "tiếng bị ngắt (lần)": r"bị ngắt (\d+) lần", "đệm tiếng (ms)": r"đệm trung bình (\d+)",
    }.items():
        if m := re.search(mau_re, chu):
            so[khoa] = float(m[1])
    return so


def rieng(pid: int) -> float:
    """Cột Memory của Task Manager (MB): phần RAM chỉ mình tiến trình dùng, không tính trang nhớ đọc thẳng từ tệp."""
    lenh = f"(Get-CimInstance Win32_PerfRawData_PerfProc_Process -Filter 'IDProcess={pid}').WorkingSetPrivate"
    chu = subprocess.run(["powershell", "-NoProfile", "-Command", lenh], capture_output=True, text=True).stdout.strip()
    return int(chu) / 2**20 if chu.isdigit() else 0


class Vung(ctypes.Structure):
    _fields_ = [("dau", ctypes.c_uint64), ("goc", ctypes.c_uint64), ("quyen_goc", ctypes.c_uint32), ("_", ctypes.c_uint32), ("co", ctypes.c_uint64), ("tinh_trang", ctypes.c_uint32), ("quyen", ctypes.c_uint32), ("loai", ctypes.c_uint32), ("__", ctypes.c_uint32)]


def mo_xe(pid: int, luc: str) -> None:
    """RAM riêng của tiến trình nằm ở đâu: phần ghi được của từng tệp .exe, .dll, rồi các vùng xin thêm lúc chạy, to trước nhỏ sau."""
    k, ps = ctypes.windll.kernel32, ctypes.windll.psapi
    k.OpenProcess.restype = ctypes.c_void_p
    ho = ctypes.c_void_p(k.OpenProcess(0x0410, False, pid))
    v, dia_chi, gop = Vung(), 0, {}
    while k.VirtualQueryEx(ho, ctypes.c_void_p(dia_chi), ctypes.byref(v), ctypes.sizeof(v)):
        dia_chi = v.dau + v.co
        if v.tinh_trang != 0x1000 or (v.loai == 0x1000000 and not v.quyen & 0xCC) or v.loai == 0x40000:  # chưa dùng, mã chỉ đọc, tệp ánh xạ
            continue
        ten = ctypes.create_unicode_buffer(260)
        if v.loai == 0x1000000:
            ps.GetModuleBaseNameW(ho, ctypes.c_void_p(v.goc), ten, 260)
        cot = gop.setdefault(v.goc, [ten.value or "vùng", 0, 0])
        cot[1] += v.co
        cot[2] += 1
    k.CloseHandle(ho)
    to = sorted(gop.values(), key=lambda c: -c[1])
    print(f"    [RAM {luc}] tổng {sum(c[1] for c in to) / 2**20:.1f} MB: " + ", ".join(f"{t} {c / 2**20:.1f}" + (f" ({n} mảnh)" if n > 1 else "") for t, c, n in to[:22]), flush=True)


def lang(diem: list[tuple[int, int]], giay: float) -> list[tuple[float, tuple]]:
    """Ghi màu các điểm trong từng này giây; mỗi lần đổi một dòng."""
    ghi: list = []
    het = time.perf_counter() + giay
    while (t := time.perf_counter()) < het:
        m = tuple(g.GetPixel(man, *d) for d in diem)
        if not ghi or ghi[-1][1] != m:
            ghi.append((t, m))
        time.sleep(0.002)
    return ghi


def do_app(app: Path, java: str, ra: Path, anh: Path | None) -> dict:
    """300 game có ảnh bìa nằm sẵn trên đĩa. RAM là phần riêng của tiến trình, như cột Commit size của Task Manager."""
    shutil.rmtree(ra, ignore_errors=True)
    kho, du_lieu = ra / "kho", ra / "AowVN Monika PC"
    kho.mkdir(parents=True)
    (du_lieu / "bo-dem/anh").mkdir(parents=True)
    bia = {}
    mau_anh = [Image.effect_noise((500, 700), 60 + i).convert("RGB") for i in range(6)]
    for i in range(300):
        rom = kho / f"Tro choi {i:03}.gba"
        rom.write_bytes(b"0")
        url = f"https://khong.co/{i}.jpg"
        mau_anh[i % 6].save(du_lieu / "bo-dem/anh" / hashlib.sha1(url.encode()).hexdigest(), "JPEG", quality=80)
        bia[str(rom)] = {"url": url, "checked": int(time.time() * 1000), "withPosts": True}
    (du_lieu / "anh-bia.json").write_text(json.dumps(bia), encoding="utf-8")
    (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={kho.as_posix()}\ngiaoDien=DARK\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
    u.SetCursorPos(1000, 740)
    time.sleep(1)
    so: dict = {}
    t0 = time.perf_counter()
    p = subprocess.Popen([app / "MonikaPC.exe", *(d for d in java.split() if d.startswith("-D") and (app / "bin/jawt.dll").is_file())], env=os.environ | {"LOCALAPPDATA": str(ra), "_JAVA_OPTIONS": java})
    try:
        co = 0
        while not (h := u.FindWindowW(None, "AowVN Monika")) or not u.IsWindowVisible(ctypes.c_void_p(h)):
            co = co or (h and time.perf_counter())
            if time.perf_counter() > t0 + 40:
                return {"lỗi": "không thấy cửa sổ"}
            time.sleep(0.005)
        print(f"    cửa sổ được tạo sau {((co or time.perf_counter()) - t0) * 1000:.0f} ms", flush=True)
        so["thấy cửa sổ (ms)"] = (time.perf_counter() - t0) * 1000
        diem = [(TRAI + x, TREN + y) for x, y in ((30, 600), (450, 50), (860, 600))]
        doi = lang(diem, 6)
        print("    lúc mở app đổi hình lúc " + ", ".join(f"{(t - t0) * 1000:.0f} {m}" for t, m in doi[-12:]), flush=True)
        so["vào được trang chủ (ms)"] = (doi[-1][0] - t0) * 1000
        ma = [c.pid for c in [psutil.Process(p.pid), *psutil.Process(p.pid).children(recursive=True)] if c.name().lower() == "monikapc.exe"]
        tt = max((psutil.Process(m) for m in ma), key=lambda c: c.memory_info().private)
        so["CPU để mở app (ms)"] = sum(tt.cpu_times()[:2]) * 1000

        def ram(luc: str) -> None:
            bo = tt.memory_full_info()
            so[f"RAM {luc} (MB)"], so[f"RAM {luc}, cột Memory của Task Manager (MB)"] = bo.private / 2**20, rieng(tt.pid)
            mo_xe(tt.pid, luc)

        ram("trang chủ")
        u.SetForegroundWindow(ctypes.c_void_p(h))
        phim(CTRL, False)
        t = time.perf_counter()
        phim(SO_2, False)
        phim(SO_2, True)
        phim(CTRL, True)
        doi = lang([(TRAI + x, TREN + y) for x, y in ((200, 300), (450, 300), (700, 300))], 2.5)
        so["mở Thư viện (ms)"] = (doi[-1][0] - t) * 1000
        print("    Thư viện đổi hình lúc " + ", ".join(f"{(d[0] - t) * 1000:.0f}" for d in doi[1:]) + " ms", flush=True)
        if anh:
            ImageGrab.grab().convert("RGB").save(anh)
            subprocess.run([sys.executable, str(GOC / "pc/dong-goi/in-anh.py"), str(anh), anh.stem], check=True)
        ram("thư viện")
        u.SetCursorPos(TRAI + 450, TREN + 400)
        dau = sum(tt.cpu_times()[:2])
        for _ in range(250):
            u.mouse_event(0x0800, 0, 0, ctypes.c_uint(-120 & 0xFFFFFFFF), 0)
            time.sleep(0.02)
        so["CPU để cuộn hết 300 game (ms)"] = (sum(tt.cpu_times()[:2]) - dau) * 1000
        time.sleep(2)
        ram("sau khi cuộn hết")
        go(CTRL, SO_1)
        time.sleep(15)
        ram("quay lại trang chủ")
    finally:
        if h := u.FindWindowW(None, "AowVN Monika"):
            u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)
        try:
            p.wait(15)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
    return so


def bot(co: int) -> bytes:
    """Ruột game giả: nén được một phần, như hình và tiếng trong game thật."""
    mot = bytes(b & 0x3F for b in random.Random(1).randbytes(1 << 20))
    return (mot * (co // len(mot) + 1))[:co]


def tao_game(kho: Path, ten: str) -> None:
    """Đúng một game trong thư mục [kho]."""
    spec = importlib.util.spec_from_file_location("rom", GOC / "pc/dong-goi/tao-rom-thu.py")
    rom = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(rom)
    he, lon, nen = ten.split(" ")[0].rstrip(","), "lớn" in ten, "nén" in ten
    mb = 1 << 20
    if he in ("ps1", "dreamcast"):
        if he == "ps1":
            tep = {"Đo.bin": rom.ps1() + (bot(600 * mb // 2352 * 2352) if lon else b""), "Đo.cue": 'FILE "Đo.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n'.encode()}
        else:
            tep = {"ranh1.bin": bytes(300 * 2048), "ranh2.raw": bytes(300 * 2352), "ranh3.bin": rom.dreamcast() + (bot(1000 * mb) if lon else b""),
                   "Đo.gdi": b"3\n1 0 4 2048 ranh1.bin 0\n2 450 0 2352 ranh2.raw 0\n3 45000 4 2048 ranh3.bin 0\n"}
    elif he == "java":
        shutil.copy(kho.parents[1] / "do.jar", kho / "do.jar")
        return
    else:
        ham, duoi = {"gba": (rom.gba, "gba"), "nds": (rom.nds, "nds"), "gbc": (rom.gbc, "gbc"), "nes": (rom.nes, "nes"), "pce": (rom.pce, "pce"), "a2600": (rom.a2600, "a26"),
                     "a7800": (rom.a7800, "a78"), "ws": (rom.wsc, "wsc"), "ngp": (rom.ngc, "ngc"), "lynx": (rom.lnx, "lnx")}[he]
        ruot = ham()
        if lon:
            ruot += bot({"gba": 32, "nds": 256}[he] * mb - len(ruot))
        tep = {f"Đo.{duoi}": ruot}
    if nen:
        with zipfile.ZipFile(kho / "Đo.zip", "w", zipfile.ZIP_DEFLATED, compresslevel=6) as z:
            for t, r in tep.items():
                z.writestr(t, r)
    else:
        for t, r in tep.items():
            (kho / t).write_bytes(r)


def co_hinh(x: int, tren: int, duoi: int) -> bool:
    """Hình đầu tiên của game thử: một màu đỏ, lục hay lam rực. Nền và nút của Monika không có màu nào như vậy ở giữa cửa sổ."""
    for y in (tren, duoi):
        c = g.GetPixel(man, x, y)
        m = sorted((c & 255, c >> 8 & 255, c >> 16 & 255))
        if m[2] > 100 and m[1] < 125 and m[2] - m[1] > 60:
            return True
    return False


def do_game(app: Path, java: str, ten: str, ra: Path, anh: Path | None) -> dict:
    """Từ lúc bấm Chơi tới lúc hình game hiện trên màn: lần đầu sau khi mở app, rồi thoát ra mở lại."""
    shutil.rmtree(ra, ignore_errors=True)
    kho, du_lieu = ra / "kho", ra / "AowVN Monika PC"
    kho.mkdir(parents=True)
    du_lieu.mkdir()
    tao_game(kho, ten)
    (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={kho.as_posix()}\ngiaoDien=DARK\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
    p = subprocess.Popen([app / "MonikaPC.exe", *(d for d in java.split() if d.startswith("-D") and (app / "bin/jawt.dll").is_file())], env=os.environ | {"LOCALAPPDATA": str(ra), "_JAVA_OPTIONS": java})
    so: dict = {}
    nhat_ky = du_lieu / "nhat-ky/lan-choi-cuoi.txt"
    try:
        het = time.time() + 40
        while not (h := u.FindWindowW(None, "AowVN Monika")) or not u.IsWindowVisible(ctypes.c_void_p(h)):
            if time.time() > het:
                return {"lỗi": "không thấy cửa sổ"}
            time.sleep(0.1)
        time.sleep(5)
        u.SetForegroundWindow(ctypes.c_void_p(h))
        go(CTRL, SO_2)
        time.sleep(1.2)
        bam(TRAI + 200, TREN + 290)  # thẻ game đầu tiên
        x, tren, duoi = TRAI + RONG // 2 + 5, TREN + THANH + (CAO - THANH) // 4, TREN + THANH + (CAO - THANH) // 2 + 5
        for lan in ("lần đầu", "mở lại"):
            time.sleep(1)  # người chơi nhìn thấy trang game rồi mới bấm
            t = time.perf_counter()
            phim(ENTER, False)
            phim(ENTER, True)
            het = t + 30
            while not (thay := co_hinh(x, tren, duoi)) and time.perf_counter() < het:
                time.sleep(0.001)
            so[lan] = (time.perf_counter() - t) * 1000
            if not thay or (anh and lan == "lần đầu"):
                tep = anh or ra.parent / "khong-hien.png"
                ImageGrab.grab().convert("RGB").save(tep)
                subprocess.run([sys.executable, str(GOC / "pc/dong-goi/in-anh.py"), str(tep), tep.stem], check=True)
            if not thay:
                so[lan] = None
                print("    nhật ký: " + (nhat_ky.read_text(encoding="utf-8", errors="replace")[:3000] if nhat_ky.is_file() else "không có"), flush=True)
                return so
            time.sleep(2)
            for dong in nhat_ky.read_text(encoding="utf-8", errors="replace").splitlines():
                if "mở game" in dong or "[java]" in dong:
                    print(f"    {lan}: {dong}", flush=True)
            go(ESC)
            time.sleep(0.6)
            for m in (0x28, *(0x27,) * (3 if ten != "java" else co_nano(app)), ENTER):  # xuống, phải ba lần: Thoát game; game Java có ít ô hơn
                u.keybd_event(m, u.MapVirtualKeyW(m, 0), m != ENTER, 0)
                time.sleep(0.05)
                u.keybd_event(m, u.MapVirtualKeyW(m, 0), 2 | (m != ENTER), 0)
                time.sleep(0.2)
            het = time.time() + 10
            while co_hinh(x, tren, duoi) and time.time() < het:
                time.sleep(0.05)
    finally:
        if h := u.FindWindowW(None, "AowVN Monika"):
            u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)
        try:
            p.wait(15)
        except subprocess.TimeoutExpired:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
    return so


def main() -> None:
    chu = [a for a in sys.argv[1:] if not a.startswith("--")]
    vong = 2
    if "--vong" in sys.argv:
        vong = int(sys.argv[sys.argv.index("--vong") + 1])
        chu.remove(str(vong))
    if "--game" in sys.argv:
        chu.remove(sys.argv[sys.argv.index("--game") + 1])
    kieu_do = [k for k in KIEU if k != "Mở game"]
    if "--kieu" in sys.argv:
        kieu_do = sys.argv[sys.argv.index("--kieu") + 1].split(",")
        chu.remove(",".join(kieu_do))
    ra = Path(chu[0]).resolve()
    shutil.rmtree(ra, ignore_errors=True)
    ra.mkdir(parents=True)
    for ten in ("loi-do", "loa-gia"):
        subprocess.run(["gcc", "-O2", "-s", "-static", "-shared", f"-I{GOC / 'libretrodroid/src/main/cpp/libretro/libretro-common/include'}", str(GOC / f"pc/khung/{ten}.c"), "-o", str(ra / f"{ten}.dll")], check=True)
    spec = importlib.util.spec_from_file_location("dung", GOC / "pc/dong-goi/dung-freej2me.py")
    dung = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(dung)
    trinh_chay = shutil.copy(next(Path(chu[1].partition("=")[2].partition("?")[0]).rglob("freej2me.jar")), ra)  # javac không đọc được đường dẫn có dấu
    dung.dong_jar(ra / "do.jar", dung.bien_dich([GOC / "pc/dong-goi/thu-java/do/DoToc.java"], ra / "lop", "-cp", str(trinh_chay)),
                  "MIDlet-1: Do,,DoToc\nMIDlet-Name: Do\nMIDlet-Vendor: Monika\nMIDlet-Version: 1.0\nMicroEdition-Configuration: CLDC-1.1\nMicroEdition-Profile: MIDP-2.0")
    ban = {}
    for a in chu[1:]:
        ten, _, app = a.partition("=")
        app, _, java = app.partition("?")
        ban[ten] = ra / "app" / ten, java
        o = ban[ten][0]
        shutil.copytree(app, o)
        subprocess.run(["attrib", "-R", str(o / "*"), "/S"], check=True)
        if kieu_do != ["Mở game"]:
            shutil.copy(ra / "loi-do.dll", o / "app/resources/retroarch/cores/mgba_libretro.dll")
        shutil.copy(ra / "loa-gia.dll", o / "app/resources/retroarch/SDL2.dll")
        if (o / "app/lop-game.txt").is_file():
            if subprocess.run([o / "MonikaGame.exe", "--ghi-kho"]).returncode:  # như bộ cài làm sau khi chép tệp
                sys.exit("LỖI: không dựng được kho lớp\n" + (o / "app/kho-lop-nhat-ky.txt").read_text(encoding="utf-8", errors="replace")[-3000:])
    ket: dict = {}
    if kieu_do == ["Mở game"]:
        chi = sys.argv[sys.argv.index("--game") + 1].split(";") if "--game" in sys.argv else GAME
        print("\n### Từ lúc bấm Chơi tới hình đầu tiên (ms)")
        for ten_game in chi:
            for v in range(vong):
                for ten, (app, java) in ban.items() if v % 2 == 0 else reversed(ban.items()):
                    print(f"== vòng {v + 1}, {ten_game}, bản {ten}", flush=True)
                    so = do_game(app, java, ten_game, ra / "du-lieu", ra / f"{ten_game}-{ten}.png" if v == 0 else None)
                    print(f"    {so}", flush=True)
                    for k, x in so.items():
                        ket.setdefault(ten_game, {}).setdefault(k, {}).setdefault(ten, []).append(x)
        print("\n| Game | " + " | ".join(f"{ten}, {lan}" for lan in ("lần đầu", "mở lại") for ten in ban) + " |\n|---|" + "---:|" * len(ban) * 2)
        for ten_game, bang in ket.items():
            o = [[x for x in bang.get(lan, {}).get(ten, []) if x] for lan in ("lần đầu", "mở lại") for ten in ban]
            print(f"| {ten_game} | " + " | ".join(f"{statistics.mean(c):.0f}" if c else "không hiện" for c in o) + " |")
        return
    for v in range(vong):
        for kieu in kieu_do:
            for ten, (app, java) in ban.items() if v % 2 == 0 else reversed(ban.items()):
                print(f"== vòng {v + 1}, {kieu}, bản {ten}", flush=True)
                anh = ra / f"{kieu}-{ten}.png" if v == 0 else None
                so = do_app(app, java, ra / "du-lieu", anh) if kieu == "Mở app" else do(app, java, kieu, ra / "du-lieu", anh)
                print("    " + json.dumps({k: round(x, 1) if isinstance(x, float) else x for k, x in so.items()}, ensure_ascii=False), flush=True)
                if "lỗi" in so:
                    sys.exit(f"LỖI: {so['lỗi']}")
                for k, x in so.items():
                    ket.setdefault(kieu, {}).setdefault(k, {}).setdefault(ten, []).append(x)
    for kieu, bang in ket.items():
        print(f"\n### {kieu}\n\n| Số đo | {' | '.join(ban)} |\n|---|{'---:|' * len(ban)}")
        for k, cot in bang.items():
            o = [cot.get(ten, []) for ten in ban]
            print(f"| {k} | " + " | ".join(f"{statistics.mean(c):.1f}" if c else "" for c in o) + " |")
    sys.stdout.flush()
    (ra / "ket-qua.json").write_text(json.dumps(ket, ensure_ascii=False, indent=1), encoding="utf-8")
    shutil.rmtree(ra / "app", ignore_errors=True)


if __name__ == "__main__":
    main()
