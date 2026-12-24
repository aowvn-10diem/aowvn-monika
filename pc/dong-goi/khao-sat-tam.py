"""TẠM: tìm commit nguồn của lõi PSP, 3DS. Xóa trước khi bỏ nháp."""
import importlib.util, re, subprocess
from pathlib import Path
spec = importlib.util.spec_from_file_location("goi", Path(__file__).with_name("goi-loi.py"))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
m.retroarch.cache = m.HERE.parent / "build" / "tai-ve"
W = Path("/tmp/ks"); RA = m.retroarch
cores = RA.fetch("RetroArch_cores.7z"); main = RA.fetch("RetroArch.7z")
for c in ("ppsspp", "citra"):
    subprocess.run(["7z", "e", "-y", "-bso0", "-bsp0", f"-o{W}", str(cores), f"{RA.ROOT}cores/{c}_libretro.dll"], check=True)
    d = (W / f"{c}_libretro.dll").read_bytes()
    print("==", c)
    for pat in (rb"[ -~]{0,60}v?1\.1\d\.[ -~]{1,40}", rb"[ -~]{0,40}-g[0-9a-f]{7,10}[ -~]{0,20}", rb"[ -~]{0,30}20(?:19|2\d)-[01]\d-[0-3]\d[ -~]{0,30}",
                rb"(?:Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec) [ 0-3]\d 20\d\d", rb"[ -~]{0,80}(?:2e8b42f|007fb63e)[ -~]{0,60}", rb"[ -~]{0,40}(?:refs/heads|HEAD|master|libretro)[ -~]{0,40}"):
        print("  ", pat[:30], sorted({x.decode() for x in re.findall(pat, d)})[:25])
    at = d.find({"ppsspp": b"2e8b42f", "citra": b"007fb63e"}[c]); print("  quanh:", d[max(0, at - 200):at + 200])
print(subprocess.run("7z l " + str(main) + " | grep -i -E 'ppsspp|dolphin-emu' | head", shell=True, capture_output=True, text=True).stdout)
