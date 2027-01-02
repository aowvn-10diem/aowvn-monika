#!/usr/bin/env python3
"""Đóng gói bản Windows đã qua kiểm thành .zip để phát hành: kiểm nội dung, ghi SHA-256 và ghi chú bản phát hành ([A131]).

Chỉ chuẩn bị tệp, không đăng. Workflow release-pc.yml gọi, rồi tạo bản phát hành ở dạng nháp.
"""
import argparse
import hashlib
import importlib.util
import json
import os
import re
import shutil
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
REPO = "https://github.com/aowvn-10diem/aowvn-monika"
# Không đuôi nào trong số này được nằm trong gói: gói không kèm game hay BIOS.
GAME_FILES = {".nds", ".gba", ".gb", ".gbc", ".nes", ".fds", ".pce", ".lnx", ".a26", ".a78", ".ws", ".wsc", ".ngp", ".ngc", ".cue", ".gdi", ".chd", ".iso", ".cso", ".sav"}


def cores() -> tuple:
    spec = importlib.util.spec_from_file_location("retroarch", HERE / "chuan-bi-retroarch.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module.CORES


def version(gradle: str) -> tuple[str, int]:
    name, code = re.search(r'^val tenPhienBan = "(\d+\.\d+\.\d+)"$', gradle, re.MULTILINE), re.search(r"^val maPhienBan = (\d+)$", gradle, re.MULTILINE)
    if not name or not code or int(code[1]) < 1:
        raise ValueError("pc/build.gradle.kts phải có tenPhienBan dạng 1.2.3 và maPhienBan từ 1 trở lên")
    return name[1], int(code[1])


def setup_name(name: str) -> str:
    return f"MonikaPC-{name}-cai-dat.exe"


def changes(text: str, name: str) -> str:
    """Mục của bản [name] trong co-gi-moi.md."""
    found = re.search(rf"^## {re.escape(name)}\n(.*?)(?=^## |\Z)", text, re.MULTILINE | re.DOTALL)
    if not found or not found[1].strip():
        raise ValueError(f"co-gi-moi.md chưa có mục {name}: viết vài dòng cho người chơi trước khi phát hành")
    return found[1].strip()


def check_newer(code: int, config: dict) -> None:
    """Quên tăng mã thì người đang dùng bản cũ không bao giờ thấy báo bản mới."""
    announced = config.get("pcApp", {}).get("latestVersionCode", 0)
    if code <= announced:
        raise ValueError(f"maPhienBan là {code} nhưng config đã báo bản {announced}: tăng tenPhienBan và maPhienBan trước khi phát hành")


def check_app(app: Path, code: int, needed: tuple) -> list[Path]:
    """Đúng bản dựng từ kho chính, đủ lõi và giấy phép, không lẫn game. Trả danh sách tệp."""
    files = sorted(f for f in app.rglob("*") if f.is_file())
    names = {f.name for f in files}
    errors = [f"thiếu {n}" for n in ("MonikaPC.exe", "MonikaGame.exe", "MonikaGame.cfg", "jawt.dll", "lop-game.txt", "chao.png", "monika-khung.exe", "monika-giai-nen.exe", "nano_j2me_libretro.dll", "retroarch.exe", "DOC-TRUOC.txt", "AowVN-Monika-GPLv3.txt", "freej2me.jar", "SUA-DOI.txt") if n not in names]
    errors += [f"thiếu lõi {c}" for c in needed if f"{c}_libretro.dll" not in names]
    errors += [f"có tệp game {f.relative_to(app)}" for f in files if f.suffix.lower() in GAME_FILES]
    # Kho lớp ghi cả đường dẫn máy dựng, nên phải do máy người dùng tự ghi; đóng gói theo là thừa 70 MB mà không dùng được.
    errors += [f"kho lớp không được đóng gói {f.relative_to(app)}" for f in files if f.suffix.lower() == ".jsa" and "runtime" not in f.relative_to(app).parts]
    # Thiếu dòng của MonikaGame.cfg thì game Java không dựng được rào.
    for cfg, option in (("MonikaPC.cfg", f"-Dmonika.maPhienBan={code}"), ("MonikaPC.cfg", "-Dmonika.chinhChu=true"), ("MonikaGame.cfg", "-Djava.security.manager=allow")):
        options = "\n".join(f.read_text(encoding="utf-8") for f in files if f.name == cfg)
        if not re.search(rf"^java-options={re.escape(option)}\s*$", options, re.MULTILINE):
            errors.append(f"{cfg} không có {option}")
    if errors:
        raise ValueError("; ".join(errors))
    return files


def notes(name: str, code: int, digests: dict[str, str], commit: str, news: str) -> str:
    tag = f"pc-v{name}"
    sample = json.dumps({"pcApp": {"latestVersionCode": code, "latestVersionName": name, "url": f"{REPO}/releases/tag/{tag}", "changelog": "\n".join(line.removeprefix("- ") for line in news.splitlines())}}, indent=2, ensure_ascii=False)
    setup, archive = setup_name(name), f"MonikaPC-{name}.zip"
    sums = "\n".join(f"- `{file}`: `{digest}`" for file, digest in digests.items())
    return f"""# Monika PC {name}

Bản Windows 64-bit của AowVN Monika.

## Có gì mới
{news}

## Cài đặt
1. Tải `{setup}` rồi mở. Không cần quyền quản trị.
2. Bản này chưa ký số nên Windows có thể hiện cảnh báo: bấm **Thông tin thêm** rồi **Vẫn chạy**.
3. Đang dùng bản cũ thì cứ cài đè lên. Save và cài đặt vẫn giữ nguyên, kể cả khi gỡ app.

Không muốn cài thì tải `{archive}`, giải nén ra một thư mục rồi mở `MonikaPC.exe`.

Gói không kèm game hay BIOS. Giấy phép của từng phần nằm trong thư mục `giay-phep`; mã nguồn của Monika ở [commit {commit[:8]}]({REPO}/tree/{commit}).

SHA-256:
{sums}

<!-- PM: sau khi đăng, thêm vào config rồi tăng configVersion để app báo bản mới:
{sample}
-->
"""


def write_zip(path: Path, app: Path, files: list[Path]) -> None:
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for f in files:
            z.write(f, Path("MonikaPC") / f.relative_to(app))


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", action="store_true", help="chỉ in phiên bản")
    parser.add_argument("--app", type=Path, help="thư mục MonikaPC đã dựng")
    parser.add_argument("--installer", type=Path, help="thư mục chứa bộ cài đã dựng")
    parser.add_argument("--out", type=Path)
    parser.add_argument("--commit")
    args = parser.parse_args()
    root = HERE.parent.parent
    try:
        name, code = version((HERE.parent / "build.gradle.kts").read_text(encoding="utf-8"))
        if args.version:
            print(name)
            return
        if not (args.app and args.installer and args.out and args.commit):
            parser.error("cần đủ --app, --installer, --out, --commit")
        setup = args.installer / setup_name(name)
        if not setup.is_file():
            raise ValueError(f"thiếu bộ cài {setup.name}")
        news = changes((HERE / "co-gi-moi.md").read_text(encoding="utf-8"), name)
        check_newer(code, json.loads((root / "config/monika-config.json").read_text(encoding="utf-8")))
        files = check_app(args.app, code, cores())
    except ValueError as e:
        raise SystemExit(f"LỖI: {e}")
    args.out.mkdir(parents=True, exist_ok=True)
    archive = args.out / f"MonikaPC-{name}.zip"
    write_zip(archive, args.app, files)
    shutil.copy2(setup, args.out)
    digests = {f.name: hashlib.sha256(f.read_bytes()).hexdigest() for f in (args.out / setup.name, archive)}
    (args.out / f"SHA256SUMS-pc-v{name}.txt").write_text("".join(f"{digest}  {file}\n" for file, digest in digests.items()), encoding="utf-8")
    (args.out / "ghi-chu.md").write_text(notes(name, code, digests, args.commit, news), encoding="utf-8")
    if "GITHUB_OUTPUT" in os.environ:
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf-8") as f:
            f.write(f"tag=pc-v{name}\n")
    print(f"ĐẠT: {archive.name}, {archive.stat().st_size / 1e6:.0f} MB, {len(files)} tệp; {setup.name}, {setup.stat().st_size / 1e6:.0f} MB")


if __name__ == "__main__":
    main()
