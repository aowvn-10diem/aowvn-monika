"""dia.py <khung> <lõi ps1> <tao-rom-thu.py>: lõi PS1 có đọc đĩa qua khung không, và cần bao nhiêu byte đầu mới ra hình."""
import importlib.util, os, struct, subprocess, sys, tempfile, threading, time
sys.path.insert(0, os.path.dirname(sys.argv[3]))
sp = importlib.util.spec_from_file_location("rom", sys.argv[3]); rom = importlib.util.module_from_spec(sp); sp.loader.exec_module(rom)
dia = rom.ps1(); co = len(dia) + 600 * (1 << 20) // 2352 * 2352
print("ruột", len(dia), "đĩa", co)
for co_san in (len(dia), 0):
    with tempfile.TemporaryDirectory() as t:
        with open(t + "/Đo.bin", "wb") as f: f.write(dia); f.truncate(co)
        open(t + "/Đo.cue", "w").write('FILE "Đo.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n')
        p = subprocess.Popen([sys.argv[1]], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=open(t + "/log", "wb"))
        def gui(k, d): p.stdin.write(k + struct.pack("<I", len(d)) + d); p.stdin.flush()
        bat = time.time()
        gui(b"O", f"core={sys.argv[2]}\nrom={t}/Đo.cue\nsystem={t}\nsavedir={t}\nsave={t}/s.srm\ndan={co}\tĐo.bin".encode())
        gui(b"G", f"{co_san}\tĐo.bin".encode())
        mau = {}
        def doc():
            while len(h := p.stdout.read(5)) == 5:
                b = p.stdout.read(struct.unpack("<I", h[1:])[0])
                if h[:1] == b"F":
                    w, c = struct.unpack("<HH", b[:4]); i = 12 + (c // 2 * w + w // 2) * 4; mau.setdefault(bytes(b[i:i + 3]), round(time.time() - bat, 2))
        threading.Thread(target=doc, daemon=True).start(); time.sleep(6)
        print(f"có sẵn {co_san}: màu giữa (BGR) lần đầu thấy lúc", mau)
        gui(b"q", b"")
        try: p.wait(8)
        except subprocess.TimeoutExpired: print("không thoát"); p.kill()
        print("\n".join("  " + x for x in open(t + "/log", errors="replace").read().splitlines()[-12:]))
