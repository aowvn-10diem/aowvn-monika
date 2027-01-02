"""tieng.py <lõi> <kho>: quay lại một lượt rồi chạy lại (không lấy tiếng) có làm tiếng khác đi không. Cùng lõi, cùng game, không bấm gì: hai bên phải y hệt."""
import ctypes as C, sys, json, random, collections, subprocess, os, tempfile, re
import numpy as np
from pathlib import Path
if len(sys.argv) == 5:  # một lượt: <lõi> <rom> <kiểu> <ra>
    loi, rom, kieu, ra = sys.argv[1:]; L = C.CDLL(loi); t = tempfile.mkdtemp().encode(); giu = []; lay = [True]; tieng = []; phim = [0]
    class Log(C.Structure): _fields_ = [("f", C.c_void_p)]
    @C.CFUNCTYPE(C.c_bool, C.c_uint, C.c_void_p)
    def env(cmd, d):
        cmd &= 0xFFFF
        if cmd in (9, 31): C.cast(d, C.POINTER(C.c_char_p))[0] = t; return True
        if cmd == 10: return True
        return False
    @C.CFUNCTYPE(None, C.c_void_p, C.c_uint, C.c_uint, C.c_size_t)
    def hinh(*a): pass
    @C.CFUNCTYPE(C.c_size_t, C.POINTER(C.c_int16), C.c_size_t)
    def loat(p, n):
        if lay[0]: tieng.append(np.ctypeslib.as_array(p, (n * 2,)).copy())
        return n
    @C.CFUNCTYPE(None, C.c_int16, C.c_int16)
    def mau(a, b):
        if lay[0]: tieng.append(np.array([a, b], dtype=np.int16))
    @C.CFUNCTYPE(None)
    def hoi(): pass
    @C.CFUNCTYPE(C.c_int16, C.c_uint, C.c_uint, C.c_uint, C.c_uint)
    def nut(p, d, i, k): return (phim[0] >> k & 1) if p == 0 and k < 16 else (phim[0] if k == 256 and p == 0 else 0)
    for f, c in (("environment", env), ("video_refresh", hinh), ("audio_sample_batch", loat), ("audio_sample", mau), ("input_poll", hoi), ("input_state", nut)): getattr(L, "retro_set_" + f)(c)
    L.retro_init(); d = Path(rom).read_bytes()
    class G(C.Structure): _fields_ = [("path", C.c_char_p), ("data", C.c_char_p), ("size", C.c_size_t), ("meta", C.c_char_p)]
    g = G(rom.encode(), d, len(d), None); L.retro_load_game.argtypes = [C.POINTER(G)]; assert L.retro_load_game(C.byref(g))
    L.retro_serialize_size.restype = C.c_size_t; L.retro_serialize.argtypes = L.retro_unserialize.argtypes = [C.c_void_p, C.c_size_t]
    r = random.Random(5); truoc = None; n = 0
    for i in range(3000):
        if i % 9 == 0: phim[0] = 0 if r.random() < .5 else 1 << r.choice([8, 0, 3, 4, 5, 6, 7])
        co = L.retro_serialize_size()
        if kieu != "thuong" and i > 60:
            if i % 4 == 0 and truoc and truoc[1] == co:
                L.retro_unserialize(truoc[0], co); lay[0] = False; giua = phim[0]; phim[0] = truoc[2]; L.retro_run(); phim[0] = giua; lay[0] = True; n += 1
            truoc = (C.create_string_buffer(co), co); L.retro_serialize(truoc[0], co); truoc = truoc + (phim[0],)
        L.retro_run()
    (np.concatenate(tieng) if tieng else np.zeros(2, np.int16)).tofile(ra); sys.exit()
loi, kho = Path(sys.argv[1]), Path(sys.argv[2])
LOI = {".gbc": "gambatte", ".gb": "gambatte", ".gba": "mgba", ".nes": "fceumm"}
theo = collections.defaultdict(list); MO = re.compile(r"MIT|GPL|BSD|Apache|zlib|CC|Unlicense|public", re.I)
for j in sorted(kho.rglob("game.json")):
    try: g = json.loads(j.read_text(encoding="utf-8"))
    except Exception: continue
    if g.get("typetag") != "game" or not MO.search(str(g.get("license") or g.get("gameLicense") or "")): continue
    for f in g.get("files", []):
        p = j.parent / f.get("filename", "")
        if f.get("playable") and p.suffix.lower() in LOI and p.is_file(): theo[p.suffix.lower()].append(p); break
for k in theo:
    chon = random.Random(3).sample(theo[k], min(14, len(theo[k])))
    for rom in chon:
        kq = []
        for kieu in ("thuong", "thuong", "lui"):
            subprocess.run([sys.executable, __file__, str(loi / (LOI[k] + "_libretro.so")), str(rom), kieu, "x.raw"], capture_output=True); kq.append(np.fromfile("x.raw", np.int16)[::2].astype(int)); os.remove("x.raw")
        a, b, c = kq; n = min(len(a), len(c))
        kh = abs(a[:n] - c[:n]); print(f"{k} {rom.parent.name[:24]}: to nhất {abs(a).max()}; chạy thường hai lần giống hệt {np.array_equal(a, b)}; quay lui: dài {len(a)} và {len(c)}, mẫu khác {(kh > 0).mean()*100:.2f}%, lệch lớn nhất {kh.max()}, mẫu lệch quá 500 {(kh > 500).mean()*1e6:.0f} phần triệu; bước nhảy lớn nhất {abs(np.diff(a, 2)).max()} và {abs(np.diff(c, 2)).max()}", flush=True)
