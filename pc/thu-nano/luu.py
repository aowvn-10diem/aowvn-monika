"""luu.py <khung.exe> <nano.dll> <game> <ra>: ô lưu nhanh của game Java. Mỗi game: chơi, lưu (đang chạy, rồi lúc dừng), chơi tiếp, tải lại, rồi tải ở tiến trình mới."""
import concurrent.futures as cf, queue, random, struct, subprocess, sys, threading, time
from pathlib import Path
khung, loi, kho, ra = (Path(a).resolve() for a in sys.argv[1:5])
ra.mkdir(parents=True, exist_ok=True)
class Van:
    def __init__(s, jar, nha):
        nha.mkdir(parents=True, exist_ok=True)
        s.p = subprocess.Popen([str(khung)], cwd=nha, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        s.q = queue.Queue(); s.chu = []; s.hinh = None; s.n = 0
        threading.Thread(target=s.doc, daemon=True).start(); threading.Thread(target=lambda: s.chu.append(s.p.stderr.read().decode("utf-8", "replace")), daemon=True).start()
        s.gui(b"O", f"core={loi}\nrom={jar}\nsavedir=.\ntay_cam=monika\nopt.nano_j2me_screen=240x320\nopt.nano_j2me_heap=32\nopt.nano_j2me_fps=60".encode())
    def doc(s):
        while len(d := s.p.stdout.read(5)) == 5:
            r = s.p.stdout.read(struct.unpack("<I", d[1:])[0]); k = chr(d[0])
            if k == "F": s.hinh = r[12:]; s.n += 1
            elif k in "SE": s.q.put((k, r))
        s.q.put(("", b""))
    def gui(s, k, d=b""):
        try: s.p.stdin.write(k + struct.pack("<I", len(d)) + d); s.p.stdin.flush()
        except OSError: pass
    def bam(s, r, lan):
        for _ in range(lan):
            k = r.choice((7, 7, 7, 0, 1, 2, 3, 16, 17, 18, 4))
            for x in (1, 0): s.gui(b"K", bytes((k, x))); time.sleep(0.06)
            time.sleep(0.15)
    def cho(s, k, dau=b"", giay=8):
        het = time.time() + giay
        while time.time() < het:
            try: c, d = s.q.get(timeout=max(0.01, het - time.time()))
            except queue.Empty: return None
            if not c: return None
            if c == k and d.startswith(dau): return d
    def luu(s):
        t = time.time(); s.gui(b"s"); d = s.cho("S"); return d, time.time() - t
    def tai(s, d):
        t = time.time(); s.gui(b"l", d); e = s.cho("E", b"da-tai"); return e == b"da-tai 1", time.time() - t
    def dong(s):
        s.gui(b"q")
        try: return s.p.wait(8)
        except subprocess.TimeoutExpired: s.p.kill(); return "treo"
def khac(a, b):
    if not a or not b or len(a) != len(b): return 999
    return sum(a[i] != b[i] for i in range(1, len(a), 97)) * 100 / (len(a) // 97)
def mot(jar):
    r = random.Random(jar.name); v = Van(jar, ra / jar.stem); time.sleep(2.5); v.bam(r, 8)
    a, ta = v.luu(); ha = v.hinh
    v.gui(b"P", b"\1"); time.sleep(0.2); hb = v.hinh; b, tb = v.luu(); v.gui(b"P", b"\0")
    v.bam(r, 8); hc = v.hinh
    v.gui(b"P", b"\1"); time.sleep(0.2); ok, tt = v.tai(b) if b else (None, 0); v.gui(b"P", b"\0"); time.sleep(0.12); hd = v.hinh
    n = v.n; v.bam(r, 6); song = v.n - n; ma = v.dong()
    ok2 = he = song2 = ma2 = None
    if b:
        w = Van(jar, ra / jar.stem); time.sleep(1.5); ok2, _ = w.tai(b); time.sleep(0.15); he = w.hinh; n = w.n; w.bam(r, 6); song2 = w.n - n; ma2 = w.dong()
    nho = len(b.rstrip(b"\0")) / 2**20 if b else 0
    return (f"{jar.stem[:26]:26} lưu lúc chạy {'được' if a else 'KHÔNG'} {ta*1000:.0f} ms, lúc dừng {'được' if b else 'KHÔNG'} {tb*1000:.0f} ms, {nho:.1f} MB; tải {ok} {tt*1000:.0f} ms, hình khác chỗ lưu {khac(hb, hd):.0f}% (trước khi tải {khac(hb, hc):.0f}%), chạy tiếp {song} hình, mã {ma}"
            f"; tiến trình mới {ok2}, khác {khac(hb, he):.0f}%, {song2} hình, mã {ma2}" + ("" if a and b and ok and ok2 else " | " + " ".join("".join(v.chu).split("\n")[-4:])[:300]))
with cf.ThreadPoolExecutor(4) as x:
    for d in x.map(mot, sorted(kho.glob("*.jar"))): print(d, flush=True)
