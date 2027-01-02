#!/usr/bin/env python3
"""Chạy cùng một bài bấm phím trên hai trình chạy, ghi lại từng game: vào được không, có hình không, có phản ứng với phím không, RAM, CPU, save.

    so.py <thư mục ra> <thư mục game .jar> <MonikaGame.exe> <freej2me.jar> <may-chu.exe> <nano_j2me_libretro.dll> [--phan 0/4]
"""
import json, os, re, shutil, struct, subprocess, sys, threading, time
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import psutil
from PIL import Image

ra, kho, java, trinh, chu, loi = map(lambda p: Path(p).resolve(), sys.argv[1:7])
phan, tong = map(int, sys.argv[sys.argv.index("--phan") + 1].split("/")) if "--phan" in sys.argv else (0, 1)
U, D, L, R, FIRE, MR, ML, N5 = 0, 1, 2, 3, 7, 8, 9, 18
BAI = [FIRE, FIRE, FIRE, N5, ML, FIRE, D, FIRE, R, U, FIRE, L, N5, FIRE, R, D]  # mỗi 0,7 giây một phím, từ giây thứ ba
GIAY = 16


class Doc(threading.Thread):
    def __init__(self, p):
        super().__init__(daemon=True)
        self.p, self.hinh, self.dem, self.dau, self.that, self.luc, self.dung = p, None, 0, None, None, [], False
        self.start()

    def run(self):
        d = self.p.stdout
        while len(h := d.read(5)) == 5:
            n = struct.unpack("<I", h[1:])[0]
            b = d.read(n)
            if h[:1] != b"F" or len(b) < n:
                continue
            t = time.perf_counter()
            w, c = struct.unpack("<HH", b[:4])
            self.hinh, self.dem = (w, c, b[12:]), self.dem + 1
            self.luc.append(t)
            self.dau = self.dau or t
            if not self.that and len({b[i:i + 4] for i in range(12, n, 4 * 37)}) >= 3:
                self.that = t

    def anh(self, tep):
        if self.hinh:
            w, h, d = self.hinh
            Image.frombuffer("RGBA", (w, h), d, "raw", "BGRA", 0, 1).convert("RGB").save(tep)


def rieng(p):  # cột Memory của Task Manager gần bằng phần riêng đang nằm trong RAM
    m = p.memory_full_info()
    return m.private / 2**20, getattr(m, "uss", 0) / 2**20


def mot(jar, may):
    nha = ra / "nha" / may / jar.stem
    shutil.rmtree(nha, ignore_errors=True)
    nha.mkdir(parents=True)
    kq = {"game": jar.stem, "may": may}
    lenh = [java, "--choi-java", trinh, jar, nha, "240", "320", "khung"] if may == "java" else [chu, loi, jar, nha]
    env = os.environ | {"JAVA_TOOL_OPTIONS": "-Dfile.encoding=ISO_8859_1 -XX:+UseSerialGC -Xms4m -Xmn3m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=20 -Xmx512m"}
    nk = ra / f"{may}-{jar.stem}.txt"
    with open(nk, "wb") as f:
        t0 = time.perf_counter()
        p = subprocess.Popen(lenh, cwd=nha, env=env, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=f)
        d = Doc(p)
        try:
            p.stdin.write(b"O\0\0\0\0"); p.stdin.flush()
            con = lambda: p.poll() is None
            i = 0
            dem_truoc = {}
            while con() and (t := time.perf_counter() - t0) < GIAY:
                if i < len(BAI) and t > 3 + 0.7 * i:
                    if i == 0:
                        d.anh(ra / f"{may}-{jar.stem}-dau.png"); dem_truoc["dau"] = d.dem
                    for x in (1, 0):
                        p.stdin.write(struct.pack("<cIBB", b"K", 2, BAI[i], x)); p.stdin.flush()
                        time.sleep(0.09)
                    i += 1
                time.sleep(0.02)
            kq["sống"] = con()
            if con():
                q = psutil.Process(p.pid)
                con_chau = [q, *q.children(recursive=True)]
                to = max(con_chau, key=lambda c: c.memory_info().rss)
                kq["ram"], kq["ram_tm"] = (round(x, 1) for x in rieng(to))
                a = sum(to.cpu_times()[:2]); time.sleep(2); kq["cpu"] = round((sum(to.cpu_times()[:2]) - a) * 50, 1)
                d.anh(ra / f"{may}-{jar.stem}.png")
        except OSError as e:
            kq["lỗi ống"] = str(e)
        try:
            p.stdin.close()
            kq["mã"] = p.wait(8)
        except (subprocess.TimeoutExpired, OSError):
            kq["mã"] = "không chịu thoát"
            for c in psutil.Process(p.pid).children(recursive=True) if p.poll() is None else []:
                c.kill()
            p.kill()
    kq |= {"hình đầu": round((d.dau - t0) * 1000) if d.dau else None, "hình thật": round((d.that - t0) * 1000) if d.that else None, "số hình": d.dem,
           "đổi sau phím": d.dem - dem_truoc.get("dau", d.dem), "tệp save": sum(1 for f in nha.rglob("*") if f.is_file() and f.suffix not in (".log", ".txt"))}
    chu_nk = nk.read_text(encoding="utf-8", errors="replace")
    kq["nhật ký"] = [x[:200] for x in chu_nk.splitlines() if any(k in x for k in ("xception", "Error", "rror:", "unsupported", "mẫu có tiếng", "not found", "missing"))][:6]
    print(json.dumps(kq, ensure_ascii=False), flush=True)
    return kq


ra.mkdir(parents=True, exist_ok=True)
games = sorted(kho.glob("*.jar"))[phan::tong]
with ThreadPoolExecutor(2) as nhom:  # hai tiến trình một lúc, máy bốn nhân
    for jar in games:
        list(nhom.map(lambda m: mot(jar, m), ("java", "nano")))


def luu():
    """Game thử của dự án: mỗi lần mở tăng số đếm trong save rồi tô màn theo số đó. Lần hai phải ra màu khác."""
    jar = kho.parent / "rieng/MauRms.jar"
    for may in ("java", "nano"):
        nha = ra / "nha" / f"{may}-luu"
        shutil.rmtree(nha, ignore_errors=True); nha.mkdir(parents=True)
        mau = []
        for _ in (1, 2):
            lenh = [java, "--choi-java", trinh, jar, nha, "240", "320", "khung"] if may == "java" else [chu, loi, jar, nha]
            p = subprocess.Popen(lenh, cwd=nha, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            d = Doc(p)
            p.stdin.write(b"O\0\0\0\0"); p.stdin.flush(); time.sleep(4)
            for k in (0, 1, 2, 3, 7, 18, 10, 12, 13, 9, 8):
                for x in (1, 0):
                    p.stdin.write(struct.pack("<cIBB", b"K", 2, k, x)); p.stdin.flush(); time.sleep(0.08)
            time.sleep(0.5)
            if d.hinh:
                w, h, b = d.hinh
                mau.append("%02x%02x%02x" % tuple(reversed(b[4 * (w * h // 2 + w // 2):][:3])))
            p.stdin.close(); e = p.stderr.read().decode("utf-8", "replace"); p.wait(10)
        print(json.dumps({"save": may, "màu hai lần mở": mau, "phím game nhận": re.findall(r"PHIM (-?\d+)", e), "âm": re.findall(r"AM .*", e), "tệp": [str(f.relative_to(nha)) for f in nha.rglob("*") if f.is_file()]}, ensure_ascii=False), flush=True)


if phan == 0:
    luu()
