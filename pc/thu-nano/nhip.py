"""nhip.py <khung.exe> <lõi.dll> <ngủ.jar> <không ngủ.jar> <mức>...: hình khác nhau ra cách nhau bao lâu, và game không tự ngủ chạy nhanh cỡ nào."""
import collections, hashlib, os, statistics as st, struct, subprocess, sys, tempfile, threading, time
khung, loi, *jar = sys.argv[1:5]
for muc in sys.argv[5:]:
    for ten, j in zip(("tự ngủ 33 ms", "không ngủ"), jar):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as t:
            p = subprocess.Popen([khung], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(t + "/log.txt", "wb"))
            def gui(k, d): p.stdin.write(k + struct.pack("<I", len(d)) + d); p.stdin.flush()
            os.mkdir(t + "/s")
            gui(b"O", f"core={loi}\nrom={j}\nrao={t}/s\nsavedir=.\nsystem={t}\ntay_cam=monika\nopt.nano_j2me_fps={muc}\nopt.nano_j2me_heap=32".encode())
            luc, truoc, dem, sau = [], None, 0, None
            a = time.perf_counter()
            threading.Timer(9, lambda: gui(b"q", b"")).start()
            while len(h := p.stdout.read(5)) == 5:
                b = p.stdout.read(struct.unpack("<I", h[1:])[0])
                if h[:1] == b"F" and time.perf_counter() - a > 2:
                    m = hashlib.md5(b[12:]).digest()
                    if m != truoc: luc.append(time.perf_counter()); truoc = m
                    w, c = struct.unpack("<HH", b[:4]); do = b[12:12 + w * 4]
                    d16 = b[12 + 2]  # kênh đỏ dòng đầu: tăng 8 mỗi hình game vẽ
                    if sau is not None: dem += ((d16 - sau) % 256) // 8
                    sau = d16
            p.wait(5)
            k = [round((y - x) * 60) for x, y in zip(luc, luc[1:])]; d = luc[-1] - luc[0]
            print(f"mức {muc}, {ten}: game vẽ {dem / d:.1f} hình/giây, hiện {len(luc) / d:.1f}; cách nhau (số lượt 1/60 giây): {dict(sorted(collections.Counter(k).items()))}", flush=True)
            if ten.startswith("tự"): print("\n".join("  " + x for x in open(t + "/log.txt", errors="replace").read().splitlines()[40:200]))
