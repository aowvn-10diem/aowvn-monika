"""tre.py <khung.exe> <do.jar> <SDL2.dll hay -> <tên>=<lõi.dll>,<fps> ...: bấm phím bao lâu thì hình đổi, tính ngay ở ống của monika-khung."""
import random, statistics as st, struct, subprocess, sys, tempfile, threading, time
import psutil
khung, jar = sys.argv[1:3]
for chu in sys.argv[4:]:
    ten, _, x = chu.partition("="); loi, fps = x.split(",")
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
        p = subprocess.Popen([khung], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(t + "/log.txt", "wb"))
        def gui(k, d): p.stdin.write(k + struct.pack("<I", len(d)) + d); p.stdin.flush()
        import os; os.mkdir(t + "/s")
        gui(b"O", f"core={loi}\nrom={jar}\nrao={t}/s\nsavedir=.\nsystem={t}\ntay_cam=monika\nopt.nano_j2me_fps={fps}\nopt.nano_j2me_heap=32".encode())
        mau, hinh = [], []
        def doc():
            while len(h := p.stdout.read(5)) == 5:
                n = struct.unpack("<I", h[1:])[0]; b = p.stdout.read(n)
                if h[:1] == b"F":
                    w, c = struct.unpack("<HH", b[:4]); i = 12 + (c // 2 * w + w // 2) * 4
                    hinh.append(time.perf_counter()); mau.append((time.perf_counter(), b[i + 1] > 128))
        threading.Thread(target=doc, daemon=True).start(); time.sleep(2.5)
        q = psutil.Process(p.pid); q.cpu_percent(); tre = []
        for i in range(40):
            for xuong in (True, False):
                time.sleep(0.15 + random.random() * 0.05); a = time.perf_counter(); gui(b"K", bytes([18, xuong]))
                het = a + 0.5
                while time.perf_counter() < het:
                    r = next((x for x, m in reversed(mau) if x > a and m == xuong), None)
                    if r: r = min(x for x, m in mau[-40:] if x > a and m == xuong); tre.append((r - a) * 1000); break
                    time.sleep(0.0005)
        d = [b - a for a, b in zip(hinh, hinh[1:])]
        print(f"{ten}: trễ giữa {st.median(tre):.1f} ms, 95% {sorted(tre)[int(len(tre) * .95)]:.1f}, {len(tre)}/120 lần, {1 / st.mean(d):.1f} hình/giây, lệch nhịp {st.pstdev(d) * 1000:.1f} ms, CPU {q.cpu_percent():.1f}%", flush=True)
        gui(b"q", b""); p.wait(5)
        print("  " + " | ".join(open(t + "/log.txt", errors="replace").read().splitlines()[-4:])[:400])
