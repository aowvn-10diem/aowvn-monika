"""TẠM: đo lõi đợt 2. Xóa trước khi bỏ nháp."""
import importlib.util, json, re, subprocess, sys, zlib
from pathlib import Path
spec = importlib.util.spec_from_file_location("goi", Path(__file__).with_name("goi-loi.py"))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
m.retroarch.cache = m.HERE.parent / "build" / "tai-ve"
W = Path("/tmp/ks"); RA = m.retroarch
C = {"pcsx_rearmed": ["libretro/pcsx_rearmed"], "swanstation": ["libretro/swanstation"], "mednafen_psx": ["libretro/beetle-psx-libretro"], "ppsspp": ["hrydgard/ppsspp"],
     "mupen64plus_next": ["libretro/mupen64plus-libretro-nx"], "parallel_n64": ["libretro/parallel-n64"], "flycast": ["flyinghead/flycast", "libretro/flycast"],
     "citra": ["libretro/citra", "PabloMK7/citra"], "azahar": ["azahar-emu/azahar"], "easyrpg": ["EasyRPG/Player"], "nestopia": ["libretro/nestopia"]}
cores = RA.fetch("RetroArch_cores.7z"); main = RA.fetch("RetroArch.7z")
names = subprocess.run(["7z", "l", "-slt", str(cores)], check=True, capture_output=True, text=True).stdout
have = re.findall(r"Path = .*[\\/](\S+)_libretro\.dll", names)
print(len(have), "lõi:", " ".join(sorted(have)))
sysfiles = subprocess.run(["7z", "l", "-slt", str(main)], check=True, capture_output=True, text=True).stdout
print("thư mục system:", re.findall(r"Path = (.*system.*)", sysfiles)[:40])
for c, repos in C.items():
    if c not in have: print("==", c, "KHÔNG CÓ"); continue
    subprocess.run(["7z", "e", "-y", "-bso0", "-bsp0", f"-o{W}", str(cores), f"{RA.ROOT}cores/{c}_libretro.dll"], check=True)
    subprocess.run(["7z", "e", "-y", "-bso0", "-bsp0", f"-o{W}", str(main), f"{RA.ROOT}info/{c}_libretro.info"], check=True)
    d = (W / f"{c}_libretro.dll").read_bytes()
    imp = sorted(set(re.findall(r"DLL Name: (\S+)", subprocess.run(["objdump", "-p", str(W / f"{c}_libretro.dll")], capture_output=True, text=True).stdout)))
    info = (W / f"{c}_libretro.info").read_text("utf-8")
    print("==", c, f"{len(d)/1e6:.1f} MB, nén {len(zlib.compress(d, 9))/1e6:.1f} MB")
    print("  thiếu:", [i for i in imp if i.lower() not in m.SYSTEM_DLLS and not i.lower().startswith("api-ms-win")])
    print("  info:", re.findall(r'^(?:license|display_version|supported_extensions|firmware\d+_path|firmware\d+_opt|required_hw_api|corename) = .*$', info, re.M))
    marks = sorted({x.decode() for x in re.findall(rb"(?<![0-9A-Za-z])g?([0-9a-f]{7,10}|[0-9a-f]{40})(?=[\0 )\"'-])", d) if re.search(rb"[a-f]", x) and re.search(rb"[0-9]", x)})
    print("  dấu:", len(marks))
    for r in repos:
        for k in marks[:80]:
            try: s = json.loads(m.gh(f"repos/{r}/commits/{k}"))
            except subprocess.CalledProcessError: continue
            print("  COMMIT", r, k, s["sha"], s["commit"]["committer"]["date"]); break
    print("  phiên bản:", [x.decode("latin1") for x in re.findall(rb"(?<![ -~])v?\d+\.\d+(?:\.\d+)?[ -][ -~]{3,40}\0", d)][:12])
    for r in repos:
        try:
            t = json.loads(m.gh(f"repos/{r}/git/trees/HEAD?recursive=1"))
            print("  giấy phép HEAD", r, [x["path"] for x in t["tree"] if m.LICENSE_NAME.fullmatch(x["path"].rsplit("/", 1)[-1])][:30], "submodule:", [x["path"] for x in t["tree"] if x["type"] == "commit"], t["truncated"])
        except subprocess.CalledProcessError as e: print("  lỗi", r, e.stderr[:120])
