#!/usr/bin/env python3
"""Tách từng lõi Windows từ gói RetroArch đã ghim thành ZIP riêng, kèm giấy phép và nguồn, để Monika PC tải khi cần ([A123]).

Chỉ chuẩn bị tệp, không phát hành. Thiếu lõi, thiếu giấy phép hay không rõ commit nguồn thì dừng. Cần 7z, objdump và gh.
"""
import argparse
import hashlib
import importlib.util
import json
import re
import shutil
import subprocess
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("retroarch", HERE / "chuan-bi-retroarch.py")
retroarch = importlib.util.module_from_spec(spec)
spec.loader.exec_module(retroarch)

PACKS = "aowvn-10diem/aowvn-monika-packs"
TAG = re.compile(r"cores-windows-[1-9][0-9]*")
# Đợt 1: giấy phép cho phát hành lại, không cần BIOS. snes9x và genesis_plus_gx cấm dùng thương mại nên để ngoài.
CORES = {
    "gambatte": ("libretro/gambatte-libretro", "GPL-2.0"),
    "fceumm": ("libretro/libretro-fceumm", "GPL-2.0"),
    "mednafen_pce_fast": ("libretro/beetle-pce-fast-libretro", "GPL-2.0"),
    "handy": ("libretro/libretro-handy", "Zlib"),
    "stella2014": ("libretro/stella2014-libretro", "GPL-2.0"),
    "prosystem": ("libretro/prosystem-libretro", "GPL-2.0"),
    "mednafen_wswan": ("libretro/beetle-wswan-libretro", "GPL-2.0"),
    "mednafen_ngp": ("libretro/beetle-ngp-libretro", "GPL-2.0"),
}
# Câu phải có trong giấy phép, để không gói nhầm tệp khác.
LICENSE_TEXT = {
    "GPL-2.0": r"GNU GENERAL PUBLIC LICENSE\s+Version 2, June 1991",
    "Zlib": r"provided ['\"]as-is['\"], without any express or implied\s+warranty",
}
# Kho chỉ ghi lời khai theo GPLv2 mà không kèm toàn văn: giữ lời khai và thêm toàn văn chuẩn.
GPL2_NOTICE = re.compile(r"GNU General Public License[\s\S]{0,400}?version 2\b", re.IGNORECASE)
GPL2_FULL = HERE.parent.parent / "app/src/play/assets/licenses/spdx/GPL-2.0.txt"
LICENSE_NAME = re.compile(r"(copying|licen[cs]e)(\.(txt|md))?", re.IGNORECASE)
# Thư viện có sẵn trong mọi máy Windows 10 trở lên; lõi cần thêm tệp khác thì phải xem lại chứ không gói thiếu.
SYSTEM_DLLS = {
    "advapi32.dll", "d3dcompiler_47.dll", "gdi32.dll", "iphlpapi.dll", "kernel32.dll", "msvcrt.dll", "mswsock.dll", "ole32.dll", "opengl32.dll",
    "shell32.dll", "user32.dll", "winmm.dll", "ws2_32.dll",
}


def gh(path: str, *extra: str) -> bytes:
    return subprocess.run(["gh", "api", path, *extra], check=True, capture_output=True).stdout


def check_dll(data: bytes) -> None:
    """Đúng là thư viện Windows 64-bit."""
    at = int.from_bytes(data[0x3C:0x40], "little")
    if data[:2] != b"MZ" or data[at:at + 4] != b"PE\0\0" or data[at + 4:at + 6] != b"\x64\x86":
        raise ValueError("không phải DLL Windows x86_64")


def missing_dlls(objdump: str) -> list[str]:
    names = {n.lower() for n in re.findall(r"DLL Name: (\S+)", objdump)}
    if not names:
        raise ValueError("không đọc được danh sách thư viện của lõi")
    return sorted(names - SYSTEM_DLLS)


def commit_marks(data: bytes) -> list[str]:
    """Mã commit rút gọn libretro ghi sau số phiên bản, ví dụ `v0.5.0 d9d6cd0`."""
    return sorted({m.decode() for m in re.findall(rb"[ -~] ([0-9a-f]{7,10})\0", data)})


def check_bundled(dll: Path, folder: Path) -> None:
    """Lõi đóng kèm trong gói app: commit ghi ở NGUON.txt phải là commit nằm trong chính tệp lõi, và có giấy phép đúng loại."""
    data = dll.read_bytes()
    check_dll(data)
    extra = missing_dlls(subprocess.run(["objdump", "-p", str(dll)], check=True, capture_output=True, text=True).stdout)
    if extra:
        raise ValueError(f"cần thêm thư viện: {', '.join(extra)}")
    about = (folder / "NGUON.txt").read_text(encoding="utf-8")
    kind, commit = re.search(r"^Giấy phép: (\S+)$", about, re.MULTILINE), re.search(r"/tree/([0-9a-f]{40})$", about, re.MULTILINE)
    if not kind or not commit:
        raise ValueError("NGUON.txt thiếu giấy phép hoặc commit nguồn")
    marks = commit_marks(data)
    if not any(commit[1].startswith(m) for m in marks):
        raise ValueError(f"NGUON.txt ghi commit {commit[1]}, trong lõi là {marks}")
    if kind[1] == "GPL-2.0":
        shutil.copy(GPL2_FULL, folder / "GPL-2.0.txt")
    if not any(re.search(LICENSE_TEXT[kind[1]], f.read_text(encoding="utf-8")) for f in folder.glob("*.txt")):
        raise ValueError(f"không có toàn văn giấy phép {kind[1]}")


def source_commit(repo: str, marks: list[str], ask=gh) -> str:
    """Commit đầy đủ. Chỉ nhận khi đúng một mã trong lõi có thật ở kho nguồn; không đoán theo HEAD."""
    found = set()
    for mark in marks:
        try:
            sha = json.loads(ask(f"repos/{repo}/commits/{mark}"))["sha"]
        except subprocess.CalledProcessError as e:
            if b"HTTP 404" in e.stderr or b"HTTP 422" in e.stderr:
                continue
            raise
        if sha.startswith(mark):
            found.add(sha)
    if len(found) != 1:
        raise ValueError(f"{repo}: không xác định được đúng một commit nguồn (mã trong lõi: {marks}, có thật: {sorted(found)})")
    return found.pop()


def licenses(repo: str, commit: str, kind: str, ask=gh) -> dict[str, str]:
    """Tệp giấy phép ở đúng commit nguồn. Lấy mọi tệp khớp, ít nhất một."""
    tree = json.loads(ask(f"repos/{repo}/git/trees/{commit}?recursive=1"))
    paths = [t["path"] for t in tree["tree"] if t["type"] == "blob" and LICENSE_NAME.fullmatch(t["path"].rsplit("/", 1)[-1])]
    texts = {p: ask(f"repos/{repo}/contents/{p}?ref={commit}", "-H", "Accept: application/vnd.github.raw").decode("utf-8", "replace") for p in paths}
    if any(re.search(LICENSE_TEXT[kind], t) for t in texts.values()):
        return texts
    if kind == "GPL-2.0" and any(GPL2_NOTICE.search(t) for t in texts.values()):
        return texts | {"GPL-2.0.txt": GPL2_FULL.read_text(encoding="utf-8")}
    seen = "\n".join(f"--- {p}\n{t[:1500]}" for p, t in texts.items())
    raise ValueError(f"{repo}: không thấy giấy phép {kind} ở commit {commit}. Đã xem:\n{seen}")


def info_of(text: str) -> dict[str, str]:
    return dict(re.findall(r'^(\w+) = "(.*)"$', text, re.MULTILINE))


def write_zip(path: Path, files: dict[str, bytes]) -> None:
    """Ngày giờ cố định để cùng nội dung thì cùng mã SHA-256."""
    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        for name in sorted(files):
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), files[name], zipfile.ZIP_DEFLATED, 9)


def prepare(out: Path, tag: str, work: Path) -> None:
    if not TAG.fullmatch(tag):
        raise ValueError("Tag phải là cores-windows-<số dương>")
    shutil.rmtree(work, ignore_errors=True)
    for archive, folder, suffix in (("RetroArch_cores.7z", "cores", "dll"), ("RetroArch.7z", "info", "info")):
        names = [f"{retroarch.ROOT}{folder}/{c}_libretro.{suffix}" for c in CORES]
        subprocess.run(["7z", "e", "-y", "-bso0", "-bsp0", f"-o{work}", str(retroarch.fetch(archive)), *names], check=True)

    out.mkdir(parents=True, exist_ok=True)
    records, errors = [], []
    for core, (repo, kind) in CORES.items():
        try:
            records.append(pack(out, tag, work, core, repo, kind))
        except (ValueError, OSError) as e:
            errors.append(f"{core}: {e}")
    if errors:
        raise SystemExit("LỖI:\n" + "\n".join(errors))

    (out / "manifest.json").write_text(json.dumps(records, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    (out / "notes.md").write_text(notes(tag, records), encoding="utf-8")
    config = {r["core"]: {k: r[k] for k in ("url", "sha256", "version")} for r in records}
    print(f"ĐẠT: {len(records)} lõi, {sum(r['size'] for r in records) / 1e6:.1f} MB. Chưa phát hành.")
    for r in records:
        print(f"{r['core']}: {r['size']} byte, {r['sourceRepo']}/commit/{r['sourceCommit']}, giấy phép: {', '.join(r['licenseFiles'])}")
    print(json.dumps({"pcCores": config}, indent=2))


def pack(out: Path, tag: str, work: Path, core: str, repo: str, kind: str) -> dict:
    dll, info = work / f"{core}_libretro.dll", work / f"{core}_libretro.info"
    for f in (dll, info):
        if not f.is_file():
            raise ValueError(f"gói {retroarch.VERSION} không có {f.name}")
    data = dll.read_bytes()
    check_dll(data)
    extra = missing_dlls(subprocess.run(["objdump", "-p", str(dll)], check=True, capture_output=True, text=True).stdout)
    if extra:
        raise ValueError(f"cần thêm thư viện: {', '.join(extra)}")
    commit = source_commit(repo, commit_marks(data))
    texts = licenses(repo, commit, kind)
    meta = info_of(info.read_text(encoding="utf-8"))
    source = f"https://github.com/{repo}"
    about = (
        f"{meta.get('display_name', core)}\nPhiên bản: {meta.get('display_version', '')}\nGiấy phép: {kind}\n"
        f"Mã nguồn: {source}/tree/{commit}\nBản sao mã nguồn: https://github.com/{PACKS}/releases/download/{tag}/nguon-{core}.tar.gz\n"
        f"Bản dựng gốc của libretro, không chỉnh sửa: {retroarch.BASE}RetroArch_cores.7z\n"
    )
    archive = out / f"{core}-windows-x86_64.zip"
    write_zip(archive, {
        dll.name: data, info.name: info.read_bytes(), "NGUON.txt": about.encode("utf-8"),
        **{f"GIAY-PHEP/{p}": t.encode("utf-8") for p, t in texts.items()},
    })
    # Kho nguồn có thể đổi chỗ hay biến mất, nên phát hành kèm một bản sao đúng commit.
    (out / f"nguon-{core}.tar.gz").write_bytes(gh(f"repos/{repo}/tarball/{commit}"))
    digest = hashlib.sha256(archive.read_bytes()).hexdigest()
    return {
        "core": core, "file": archive.name, "url": f"https://github.com/{PACKS}/releases/download/{tag}/{archive.name}",
        "sha256": digest, "size": archive.stat().st_size, "version": f"{tag}-{digest[:16]}", "dllSha256": hashlib.sha256(data).hexdigest(),
        "license": kind, "licenseFiles": sorted(texts), "sourceRepo": source, "sourceCommit": commit,
    }


def notes(tag: str, records: list[dict]) -> str:
    rows = "\n".join(f"| {r['core']} | {r['size']} | `{r['sha256']}` | {r['sourceRepo']}/commit/{r['sourceCommit']} | {r['license']} |" for r in records)
    return (
        f"# Lõi Windows cho Monika PC: {tag}\n\nLõi là bản dựng gốc của libretro trong RetroArch {retroarch.VERSION}, không chỉnh sửa. "
        "Mỗi ZIP có giấy phép lấy từ đúng commit nguồn; `nguon-*.tar.gz` là bản sao mã nguồn của commit đó. "
        "Không kèm game hay BIOS. Bản đã đăng không sửa; có thay đổi thì ra số mới.\n\n"
        f"| Lõi | Byte | SHA-256 của ZIP | Nguồn | Giấy phép |\n|---|---:|---|---|---|\n{rows}\n"
    )


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--tag", required=True)
    args = parser.parse_args()
    retroarch.cache = HERE.parent / "build" / "tai-ve"
    prepare(args.out, args.tag, HERE.parent / "build" / "tach-loi")
