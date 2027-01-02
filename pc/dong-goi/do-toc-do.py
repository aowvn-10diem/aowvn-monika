#!/usr/bin/env python3
"""Đo tốc độ khung chơi bằng tệp .exe thật, trên Windows:

    do-toc-do.py <thư mục ra> <tên bản>=<thư mục app>[?<tùy chọn java>] [...] [--vong 2] [--kieu "640x480"]

Đưa hai bản vào thì đo xen kẽ trên cùng một máy, nên số so được với nhau. Dùng lõi đo tự viết (pc/khung/loi-do.c) thay lõi GBA trong một
bản chép của app, không cần game. Mỗi kiểu hình đo: thời gian mở game, bấm phím tới lúc màn hình đổi, CPU của hai tiến trình, RAM, và hai
dòng số đo trong nhật ký lần chơi (khoảng cách giữa hai hình, hình nằm chờ, tiếng). Loa là loa giả (pc/khung/loa-gia.c): lấy tiếng đúng nhịp
như loa thật, đếm số lần bị ngắt. Kiểu "Mở app" không chơi game: đo lúc mở app, lúc mở Thư viện 300 game có ảnh bìa, và RAM ở từng chỗ. Số CPU gồm cả phần vẽ bằng phần mềm khi máy không có card đồ họa. Cần psutil, Pillow, gcc và javac.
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
    "Game Java": "",
    "Mở app": "",
}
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
    tep_game = "monikagame.exe" if la_java else "monika-khung.exe"
    (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={kho.as_posix()}\ngiaoDien=DARK\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
    p = subprocess.Popen([app / "MonikaPC.exe"], env=os.environ | {"LOCALAPPDATA": str(ra), "MONIKA_LOA_LECH": "300", "_JAVA_OPTIONS": java})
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
        mo_xe(ho["monikapc.exe"].pid, java, "lúc chơi")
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


def mo_xe(pid: int, java: str, luc: str) -> None:
    """Bản chạy với -XX:NativeMemoryTracking=summary thì in RAM từng phần của máy Java."""
    if "NativeMemoryTracking" in java:
        chu = subprocess.run(["jcmd", str(pid), "VM.native_memory", "summary", "scale=MB"], capture_output=True, text=True, errors="replace").stdout
        phan = re.findall(r"^(?:-\s+)?(\S.*?)(?: \(|:) ?reserved=(\d+)MB, committed=(\d+)MB", chu, re.M)
        print(f"    [nmt {luc}] " + ", ".join(f"{t.strip()} {c}" for t, _, c in phan if c != "0"), flush=True)
        dong = subprocess.run(["jcmd", str(pid), "GC.heap_info"], capture_output=True, text=True, errors="replace").stdout
        print(f"    [heap {luc}] " + " | ".join(d.strip() for d in dong.splitlines()[1:]), flush=True)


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
    p = subprocess.Popen([app / "MonikaPC.exe"], env=os.environ | {"LOCALAPPDATA": str(ra), "_JAVA_OPTIONS": java})
    try:
        while not (h := u.FindWindowW(None, "AowVN Monika")) or not u.IsWindowVisible(ctypes.c_void_p(h)):
            if time.perf_counter() > t0 + 40:
                return {"lỗi": "không thấy cửa sổ"}
            time.sleep(0.005)
        so["thấy cửa sổ (ms)"] = (time.perf_counter() - t0) * 1000
        diem = [(TRAI + x, TREN + y) for x, y in ((30, 600), (450, 50), (860, 600))]
        so["vào được trang chủ (ms)"] = (lang(diem, 6)[-1][0] - t0) * 1000
        ma = [c.pid for c in [psutil.Process(p.pid), *psutil.Process(p.pid).children(recursive=True)] if c.name().lower() == "monikapc.exe"]
        tt = max((psutil.Process(m) for m in ma), key=lambda c: c.memory_info().private)
        so["CPU để mở app (ms)"] = sum(tt.cpu_times()[:2]) * 1000

        def ram(luc: str) -> None:
            bo = tt.memory_full_info()
            so[f"RAM {luc} (MB)"], so[f"RAM {luc}, phần đang nằm trong máy (MB)"] = bo.private / 2**20, bo.uss / 2**20
            mo_xe(tt.pid, java, luc)

        ram("trang chủ")
        u.SetForegroundWindow(ctypes.c_void_p(h))
        phim(CTRL, False)
        t = time.perf_counter()
        phim(SO_2, False)
        phim(SO_2, True)
        phim(CTRL, True)
        so["mở Thư viện (ms)"] = (lang([(TRAI + x, TREN + y) for x, y in ((200, 300), (450, 300), (700, 300))], 2.5)[-1][0] - t) * 1000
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


def main() -> None:
    chu = [a for a in sys.argv[1:] if not a.startswith("--")]
    vong = 2
    if "--vong" in sys.argv:
        vong = int(sys.argv[sys.argv.index("--vong") + 1])
        chu.remove(str(vong))
    kieu_do = list(KIEU)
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
    trinh_chay = next(Path(chu[1].partition("=")[2].partition("?")[0]).rglob("freej2me.jar"))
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
        shutil.copy(ra / "loi-do.dll", o / "app/resources/retroarch/cores/mgba_libretro.dll")
        shutil.copy(ra / "loa-gia.dll", o / "app/resources/retroarch/SDL2.dll")
    ket: dict = {}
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
