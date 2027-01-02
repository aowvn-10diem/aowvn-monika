"""truoc.py <khung> <thư mục lõi> <thư mục game> <số game mỗi hệ>: chạy trước với game mã mở thật. In mỗi game một dòng."""
import collections, concurrent.futures as cf, json, os, random, re, struct, subprocess, sys, tempfile, threading, time
from pathlib import Path
khung, loi, kho, moi = sys.argv[1], Path(sys.argv[2]), Path(sys.argv[3]), int(sys.argv[4])
LOI = {".gbc": "gambatte", ".gb": "gambatte", ".gba": "mgba", ".nes": "fceumm"}
MO = re.compile(r"MIT|GPL|BSD|Apache|zlib|CC|Unlicense|public", re.I)
theo = collections.defaultdict(list)
for j in sorted(kho.rglob("game.json")):
    try: g = json.loads(j.read_text(encoding="utf-8"))
    except Exception: continue
    if g.get("typetag") != "game" or not MO.search(str(g.get("license") or g.get("gameLicense") or "")): continue
    for f in g.get("files", []):
        p = j.parent / f.get("filename", "")
        if f.get("playable") and p.suffix.lower() in LOI and p.is_file(): theo[p.suffix.lower()].append(p); break
print({k: len(v) for k, v in theo.items()}, flush=True)
def mot(rom):
    with tempfile.TemporaryDirectory() as t:
        p = subprocess.Popen([khung], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=subprocess.PIPE)
        def gui(k, d):
            try: p.stdin.write(k + struct.pack("<I", len(d)) + d); p.stdin.flush()
            except (OSError, ValueError): pass
        duoi = rom.suffix.lower()
        gui(b"O", f"core={loi / (LOI[duoi] + '_libretro.so')}\nrom={rom}\nsystem={t}\nsavedir={t}\nsave={t}/s.srm\nchung=1\nmax_frames=12000\nnhanh=1".encode())
        r = random.Random(rom.name); het = time.time() + 100
        def bam():
            while p.poll() is None and time.time() < het:
                k = r.choice([8, 8, 8, 0, 3, 4, 5, 6, 7, 3])
                gui(b"I", struct.pack("<HBhh", 1 << k, 1, 0, 0)); time.sleep(r.choice([.01, .03, .05]))
                gui(b"I", struct.pack("<HBhh", 0, 1, 0, 0)); time.sleep(r.choice([.01, .03]))
        threading.Thread(target=bam, daemon=True).start()
        ra = []; doc = threading.Thread(target=lambda: ra.append(p.stderr.read())); doc.start()
        try: p.wait(110)
        except subprocess.TimeoutExpired: p.kill()
        doc.join(); loi_ra = ra[0].decode("utf-8", "replace")
        d = " | ".join(x[8:] for x in loi_ra.splitlines() if "chạy trước" in x or "lượt hình" in x)
        return f"{duoi} {rom.parent.name}: mã {p.returncode} {d}"
chon = [r for k in theo for r in random.Random(3).sample(theo[k], min(moi, len(theo[k])))]
with cf.ThreadPoolExecutor(4) as x:
    for d in x.map(mot, chon): print(d, flush=True)

def tieng(rom, truoc):
    """Chơi 25 giây thật, trả về tiếng đã phát và dòng thống kê."""
    with tempfile.TemporaryDirectory() as t:
        p = subprocess.Popen([khung], stdin=subprocess.PIPE, stdout=subprocess.DEVNULL, stderr=open(t + "/log", "wb"), env=os.environ | {"MONIKA_LOA_TEP": t + "/tieng.raw"})
        def gui(k, d): p.stdin.write(k + struct.pack("<I", len(d)) + d); p.stdin.flush()
        duoi = rom.suffix.lower()
        gui(b"O", f"core={loi / (LOI[duoi] + '_libretro.so')}\nrom={rom}\nsystem={t}\nsavedir={t}\nsave={t}/s.srm\nsdl={os.getcwd()}/loa.so\nchung=1\ntruoc={truoc}".encode())
        r = random.Random(rom.name); het = time.time() + 25
        while time.time() < het:
            k = r.choice([8, 8, 8, 0, 3, 4, 5, 6, 7, 3])
            gui(b"I", struct.pack("<HBhh", 1 << k, 1, 0, 0)); time.sleep(r.choice([.05, .1, .2]))
            gui(b"I", struct.pack("<HBhh", 0, 1, 0, 0)); time.sleep(r.choice([.05, .1]))
        gui(b"q", b""); p.wait(10)
        import numpy as np
        x = np.fromfile(t + "/tieng.raw", dtype=np.int16)[::2].astype(np.int32)
        return x, " | ".join(d[8:] for d in open(t + "/log", errors="replace").read().splitlines() if "chạy trước" in d or "lượt hình" in d or "tiếng:" in d)
def so(rom):
    import numpy as np
    a, _ = tieng(rom, 0); b, d = tieng(rom, 1)
    if len(a) < 1000 or len(b) < 1000: return f"TIẾNG {rom.parent.name}: không có tiếng | {d}"
    da, db = abs(np.diff(a, 2)), abs(np.diff(b, 2)); moc = max(np.percentile(da, 99.9), 200)
    return f"TIẾNG {rom.suffix} {rom.parent.name}: bước nhảy quá {moc:.0f}: {(da > moc).mean() * 1e6:.0f} và {(db > moc).mean() * 1e6:.0f} phần triệu; lớn nhất {da.max()} và {db.max()} | {d}"
nghe = [r for k in theo for r in random.Random(3).sample(theo[k], min(6, len(theo[k])))]
with cf.ThreadPoolExecutor(6) as x:
    for d in x.map(so, nghe): print(d, flush=True)
