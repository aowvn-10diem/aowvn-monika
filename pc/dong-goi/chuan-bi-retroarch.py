#!/usr/bin/env python3
"""Tải RetroArch và lõi bản Windows đã ghim, chỉ giữ phần cần dùng, đặt vào pc/build/kem-theo/windows/retroarch.

Bản ổn định trên kho libretro không đổi nội dung; mã SHA-256 sai thì dừng. Cần lệnh 7z và Pillow.
goi-loi.py dùng lại phiên bản, mã SHA-256 và hàm fetch ở đây.
"""
import hashlib
import importlib.util
import re
import shutil
import subprocess
import sys
import urllib.request
from pathlib import Path

VERSION = "1.22.2"
BASE = f"https://buildbot.libretro.com/stable/{VERSION}/windows/x86_64/"
SHA256 = {
    "RetroArch.7z": "b2139b1d0f9d4526dc6b5ce23cbb3efdc766096fa6f2c3df016818b486ac6372",
    "RetroArch_cores.7z": "86b871e11b9b4772ac644b40a38f2c8e9449da1f355eae7da08aa061148547b0",
}
CORES = (
    "melondsds", "mgba", "gambatte", "fceumm", "mednafen_pce_fast", "handy", "stella2014", "prosystem", "mednafen_wswan", "mednafen_ngp",
    "pcsx_rearmed", "mupen64plus_next", "flycast",
)
LICENSED_ABOVE = {"melondsds", "mgba", "pcsx_rearmed", "mupen64plus_next", "flycast"}  # TẠM ba lõi cuối; giấy phép nằm ngay trong giay-phep/
ROOT = "RetroArch-Win64/"
# Bỏ cơ sở dữ liệu, bộ lọc hình, khung viền: hơn 350 MB mà bản này chưa dùng.
FOLDERS = ("assets/ozone", "assets/pkg", "assets/COPYING", "autoconfig")

pc = Path(__file__).resolve().parent.parent
cache = Path(sys.argv[1]) if len(sys.argv) > 1 else pc / "build" / "tai-ve"
target = pc / "build" / "kem-theo" / "windows" / "retroarch"


def fetch(name: str) -> Path:
    path = cache / name
    if not path.is_file():
        cache.mkdir(parents=True, exist_ok=True)
        with urllib.request.urlopen(BASE + name, timeout=120) as r, path.open("wb") as f:
            shutil.copyfileobj(r, f)
    with path.open("rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    if digest != SHA256[name]:
        sys.exit(f"LỖI: {name} sai SHA-256 ({digest})")
    return path


def main() -> None:
    from PIL import Image

    KEEP = {
        "RetroArch.7z": ["retroarch.exe", *FOLDERS, *(f"info/{c}_libretro.info" for c in CORES)],
        "RetroArch_cores.7z": [f"cores/{c}_libretro.dll" for c in CORES],
    }

    work = pc / "build" / "giai-nen"
    shutil.rmtree(work, ignore_errors=True)
    for archive, names in KEEP.items():
        path = fetch(archive)
        subprocess.run(["7z", "x", "-y", "-bso0", "-bsp0", f"-o{work}", str(path), *(ROOT + n for n in names)], check=True)
    subprocess.run(["7z", "e", "-y", "-bso0", "-bsp0", f"-o{work / ROOT}", str(fetch("RetroArch.7z")), ROOT + "*.dll"], check=True)

    # Trình đọc màn hình NVDA: retroarch.exe không liên kết tới, thiếu thì vẫn chạy.
    (work / ROOT / "nvdaControllerClient64.dll").unlink(missing_ok=True)

    shutil.rmtree(target, ignore_errors=True)
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.move(str(work / ROOT.rstrip("/")), target)
    for core in CORES:
        if not (target / "cores" / f"{core}_libretro.dll").is_file():
            sys.exit(f"LỖI: thiếu lõi {core}")

    licenses = target.parent / "giay-phep"
    shutil.copytree(pc / "dong-goi" / "giay-phep", licenses, dirs_exist_ok=True)
    shutil.copy(pc.parent / "LICENSE", licenses / "AowVN-Monika-GPLv3.txt")
    android = pc.parent / "app/src/play/assets/licenses"
    shutil.copy(android / "fluentui-system-icons-LICENSE.txt", licenses / "Fluent-Icons-MIT.txt")
    shutil.copy(android / "spdx/Apache-2.0.txt", licenses / "Apache-2.0.txt")

    # Mỗi lõi trong giay-phep/loi: đúng loại tệp, đúng commit nguồn đã ghi, có giấy phép.
    spec = importlib.util.spec_from_file_location("goi", pc / "dong-goi" / "goi-loi.py")
    goi = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(goi)
    for core in CORES:
        if core not in LICENSED_ABOVE:
            try:
                goi.check_bundled(target / "cores" / f"{core}_libretro.dll", licenses / "loi" / core)
            except (ValueError, OSError) as e:
                sys.exit(f"LỖI: {core}: {e}")

    # Tệp .dll nào phát kèm cũng phải có tên (và giấy phép) trong DOC-TRUOC.txt.
    listed = set(re.findall(r"[\w+.-]+\.dll", (licenses / "DOC-TRUOC.txt").read_text(encoding="utf-8")))
    missing = sorted(f.name for f in target.rglob("*.dll") if f.name not in listed)
    if missing:
        sys.exit(f"LỖI: chưa ghi giấy phép trong giay-phep/DOC-TRUOC.txt: {', '.join(missing)}")

    logo = Image.open(pc.parent / "app/src/main/res/drawable-nodpi/monika_logo.webp").convert("RGBA")
    logo.save(pc / "build" / "monika.ico", sizes=[(16, 16), (32, 32), (48, 48), (256, 256)])
    size = sum(f.stat().st_size for f in target.rglob("*") if f.is_file())
    print(f"ĐẠT: {target} ({size / 1e6:.0f} MB)")


if __name__ == "__main__":
    main()
