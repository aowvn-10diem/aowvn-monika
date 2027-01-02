"""vong2.py <ra> <game> <MonikaGame.exe> <freej2me.jar> <may-chu.exe> <lõi.dll> <Chu.jar>: chữ Việt, và RAM của vài game theo cỡ bộ nhớ của nano."""
import base64, io, os, statistics, struct, subprocess, sys, time
from pathlib import Path
import psutil
from PIL import Image

ra, kho, java, trinh, chu, loi, jar_chu = map(lambda p: Path(p).resolve(), sys.argv[1:8])
ra.mkdir(parents=True, exist_ok=True)


def mo(lenh, chon, giay, ten):
    nha = ra / ten; nha.mkdir(exist_ok=True)
    env = os.environ | {"MAY_CHU_CHON": chon, "JAVA_TOOL_OPTIONS": "-Dfile.encoding=ISO_8859_1 -XX:+UseSerialGC -Xms4m -Xmn3m -XX:MinHeapFreeRatio=10 -XX:MaxHeapFreeRatio=20 -Xmx512m"}
    p = subprocess.Popen([str(x).replace("NHA", str(nha)) for x in lenh], cwd=nha, env=env, stdin=subprocess.PIPE, stdout=open(ra / "hinh", "wb"), stderr=open(ra / f"{ten}.txt", "wb"))
    p.stdin.write(b"O\0\0\0\0"); p.stdin.flush(); time.sleep(3)
    try:
        for k in (7, 7, 18, 7, 3, 7):
            for x in (1, 0):
                p.stdin.write(struct.pack("<cIBB", b"K", 2, k, x)); p.stdin.flush(); time.sleep(0.08)
            time.sleep(0.4)
    except OSError: pass
    time.sleep(giay)
    try:
        q = max([psutil.Process(p.pid), *psutil.Process(p.pid).children(True)], key=lambda c: c.memory_info().rss); m = q.memory_full_info()
        so = (m.private / 2**20, rieng(q.pid))
    except psutil.Error: so = None
    p.stdin.close()
    try: p.wait(8)
    except subprocess.TimeoutExpired: p.kill()
    return so, (ra / "hinh").read_bytes()


def rieng(pid):
    """Đúng cột Memory của Task Manager: phần riêng đang nằm trong RAM."""
    o = subprocess.run(["powershell", "-NoProfile", "-Command", f"(Get-CimInstance Win32_PerfRawData_PerfProc_Process -Filter 'IDProcess={pid}').WorkingSetPrivate"], capture_output=True, text=True).stdout.strip()
    return int(o or 0) / 2**20


def cuoi(d):
    i, anh = 0, None
    while i + 5 <= len(d):
        n = struct.unpack("<I", d[i + 1:i + 5])[0]
        if d[i:i + 1] == b"F" and i + 5 + n <= len(d): anh = d[i + 5:i + 5 + n]
        i += 5 + n
    w, h = struct.unpack("<HH", anh[:4])
    return Image.frombuffer("RGBA", (w, h), anh[12:], "raw", "BGRA", 0, 1).convert("RGB")


J = lambda jar: [java, "--choi-java", trinh, jar, "NHA", "240", "320", "khung"]
N = lambda jar: [chu, loi, jar, "NHA"]
to = Image.new("RGB", (4 * 250, 320), "#333")
for i, (t, l, c) in enumerate((("java", J(jar_chu), ""), ("nano-tu", N(jar_chu), ""), ("nano-san", N(jar_chu), "nano_j2me_font=builtin"), ("nano-vi", N(jar_chu), "nano_j2me_font=auto"))):
    so, d = mo(l, c, 1, "chu-" + t); to.paste(cuoi(d), (i * 250, 0)); print("chữ", t, so, flush=True)
b = io.BytesIO(); to.save(b, "WEBP", quality=70); s = base64.b64encode(b.getvalue()).decode()
for i in range(0, len(s), 3000): print(f"ANH|chu|{s[i:i + 3000]}")
for t, l, c in (("máy Java", J, ""), ("nano tự chọn", N, ""), ("nano 32 MB", N, "nano_j2me_heap=32"), ("nano 16 MB", N, "nano_j2me_heap=16"), ("nano 16 MB, phông sẵn", N, "nano_j2me_heap=16;")):
    so = []
    for g in ("BlockFall", "MotoRush", "zz-VoxelVerse-3D", "zz-nmania", "zz-mobapp-game"):
        o = c.rstrip(";")
        r, d = mo(l(kho / f"{g}.jar"), o, 6, f"ram-{t[:7]}-{g}".replace(" ", "-")); so.append(r)
        print(f"{t} {g}: {r and tuple(round(x, 1) for x in r)}, {len(d) // 300000} hình", flush=True)
    so = [x for x in so if x]
    print(f"## {t}: giữa {statistics.median(x[0] for x in so):.1f} MB, Task Manager {statistics.median(x[1] for x in so):.1f} MB", flush=True)
