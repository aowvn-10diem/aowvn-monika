#!/usr/bin/env python3
"""Thử nano_j2me với game bị hỏng hoặc cố ý làm sai: lật byte trong lớp và ảnh, chạy bản có bộ bắt lỗi bộ nhớ (ASan, UBSan).
Một lỗi ghi ra ngoài vùng nhớ nghĩa là tệp .jar xấu có thể chiếm tiến trình, mà trình này không có rào như máy Java.

    pha.py <thư mục ra> <thư mục game> <may-chu> <lõi.so> [số bản hỏng mỗi game]
"""
import collections, io, random, re, subprocess, sys, tempfile, time, zipfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

ra, kho, chu, loi = map(lambda p: Path(p).resolve(), sys.argv[1:5])
moi = int(sys.argv[5]) if len(sys.argv) > 5 else 20
ra.mkdir(parents=True, exist_ok=True)
DAU = re.compile(r"ERROR: AddressSanitizer: ([\w-]+)|runtime error: (.+)")


def hong(goc: bytes, hat: int) -> bytes:
    r = random.Random(hat)
    o = io.BytesIO()
    with zipfile.ZipFile(io.BytesIO(goc)) as v, zipfile.ZipFile(o, "w", zipfile.ZIP_DEFLATED) as z:
        ten = [n for n in v.namelist() if n.endswith((".class", ".png", ".mid", ".wav", ".m3g", ".dat", ".bin"))]
        chon = set(r.sample(ten, min(len(ten), r.choice((1, 2, 4))))) if hat else set()
        for n in v.namelist():
            b = bytearray(v.read(n))
            if n in chon and len(b) > 12:
                for _ in range(r.choice((1, 2, 5, 20))):
                    b[r.randrange(8, len(b))] = r.choice((0, 1, 0x7F, 0x80, 0xFF, r.randrange(256)))
            z.writestr(n, bytes(b))
    return o.getvalue()


def chay(viec):
    jar, hat = viec
    with tempfile.TemporaryDirectory() as t:
        t = Path(t)
        (t / "g.jar").write_bytes(hong(jar.read_bytes(), hat))
        (t / "nha").mkdir()
        p = subprocess.Popen([chu, loi, t / "g.jar", t / "nha"], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, cwd=t,
                             env={"PATH": "/usr/bin", "ASAN_OPTIONS": "detect_leaks=0:abort_on_error=0", "UBSAN_OPTIONS": "print_stacktrace=1", "HOME": str(t)})
        try:
            for i in range(12):
                time.sleep(0.3)
                if p.poll() is not None:
                    break
                for x in (1, 0):
                    p.stdin.write(bytes((75, 2, 0, 0, 0, (7, 7, 18, 9, 7, 1, 7, 3)[i % 8], x))); p.stdin.flush()
        except OSError:
            pass
        treo = False
        try:
            _, e = p.communicate(timeout=10)
        except subprocess.TimeoutExpired:
            p.kill(); treo = True
            _, e = p.communicate()
        e = e.decode("utf-8", "replace")
        loai = [a or "ub: " + b[:70] for a, b in DAU.findall(e)]
        cho = re.search(r"#\d+ .*? in (nj_\w+|\w+) [^\n]*/src/([^\n: ]+:\d+)", e[e.find("ERROR: Addr"):] if "ERROR: Addr" in e else e)
        return jar.stem, hat, p.returncode, treo, loai, f"{cho[1]} {cho[2]}" if cho else "", e


games = sorted(kho.glob("*.jar"))
viec = [(g, h) for g in games for h in range(moi + 1)]
dem, cho_loi, mau = collections.Counter(), collections.Counter(), {}
with ThreadPoolExecutor(4) as nhom:
    for ten, hat, ma, treo, loai, cho, e in nhom.map(chay, viec):
        nhom_loi = "treo" if treo else "ASan" if any(not x.startswith("ub") for x in loai) else "UB" if loai else f"chết vì tín hiệu {-ma}" if ma and ma < 0 else "ổn"
        dem["nguyên vẹn, " + nhom_loi if hat == 0 else "bị hỏng, " + nhom_loi] += 1
        for x in set(loai):
            cho_loi[f"{x} @ {cho}"] += 1
        if nhom_loi != "ổn" and (nhom_loi, cho) not in mau:
            mau[nhom_loi, cho] = 1
            i = e.find("ERROR: Addr")
            print(f"== {ten} hạt {hat}: {nhom_loi} {loai[:2]}\n" + "\n".join(e[max(i, 0):].splitlines()[:9])[:1100], flush=True)
print("\n### Tổng", len(viec), "lượt")
for k, v in dem.most_common():
    print(f"| {k} | {v} |")
for k, v in cho_loi.most_common(30):
    print(f"- {v}: {k}")
