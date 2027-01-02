#!/usr/bin/env python3
"""Monika Pack (G4b): kiểm nội dung gói, rồi nhét assets/monika-pack.json (kèm tệp vá) vào APK chính thức.

`prepare` nhận đầu vào ở biến môi trường GOI hoặc tệp sự kiện workflow (--event): nội dung monika-pack.json,
hoặc id một mục trong `patches` của config, hoặc URL tệp monika-pack.json. Với `--patches DIR` nó tải tệp vá,
kiểm SHA-256 và định dạng rồi cất vào DIR. `inject` tạo APK CHƯA ký (workflow ký sau): APK đọc được tệp vá
trong gói (có MARKER) thì nhét luôn tệp vá và bỏ mọi link; APK cũ thì mọi link phải là link app tải được.
Không đụng khóa ký, không phát hành gì. Luật kiểm phải giống app (PackFile.kt, PatchEntry.safePatchUrl).
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import posixpath
import re
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

ASSET = "assets/monika-pack.json"
PATCH_DIR = "assets/monika-patch/"
MARKER = PATCH_DIR + "ho-tro.txt"  # app đọc được tệp vá nằm trong APK thì có tệp này
MARKER_V2 = PATCH_DIR + "goi-2.txt"  # app ghép được gói dạng 2: nhiều bản ROM, mỗi bản một tệp vá (V214)
CONFIG = Path(__file__).resolve().parents[1] / "config/monika-config.json"
MAX_PACK_BYTES = 64 * 1024
MAX_PATCH_BYTES = 256 * 1024 * 1024
MAX_TOTAL_PATCH_BYTES = 512 * 1024 * 1024
MAX_PATCH_SECONDS = 600
# Đầu tệp của các định dạng app áp được (PatchFormats.detect). Tệp khác, gồm ROM và trang web, bị từ chối.
PATCH_MAGICS = (b"PATCH", b"BPS1", b"UPS1", b"\xd6\xc3\xc4", b"PPF10", b"PPF20", b"PPF30", b"APS1", b"NINJA2")
MAX_ENTRIES = 16
MAX_ROMS = 16  # số bản ROM của một mục dạng 2, kể cả bản chính
MAX_PLAIN_PATCH = 8 * 1024 * 1024
MAX_TEXT = 256
# Tệp bắt buộc của bản Windows. Tệp tải về đã khớp SHA-256 của bản phát hành; danh sách này chặn trường hợp bản phát hành tự nó thiếu.
PC_NEEDED = ("MonikaPC.exe", "retroarch.exe", "freej2me.jar", "melondsds_libretro.dll", "mgba_libretro.dll", "pcsx_rearmed_libretro.dll")
PC_CODE_020 = 5  # Monika PC 0.2.0: chơi trong khung, game Java chạy bằng MonikaGame.exe, có màn chào
PC_NEEDED_020 = ("monika-khung.exe", "MonikaGame.exe", "MonikaGame.cfg", "chao.png")

# Bản sao của MonikaConfig.kt; test-build-pack.py báo đỏ khi hai bên lệch nhau.
ALLOWED_HOSTS = {
    "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com",
    "raw.githubusercontent.com", "codeload.github.com", "buildbot.libretro.com", "cdn.jsdelivr.net",
    "monika.aow.vn", "api.monika.aow.vn", "aow.vn", "www.aow.vn",
}
REDIRECT_ONLY_HOSTS = {"objects.githubusercontent.com", "release-assets.githubusercontent.com"}
PATH_PREFIXES = {
    "github.com": "/aowvn-10diem/",
    "raw.githubusercontent.com": "/aowvn-10diem/",
    "codeload.github.com": "/aowvn-10diem/",
    "cdn.jsdelivr.net": "/npm/@ruffle-rs/ruffle",
    "api.monika.aow.vn": "/pack/",
}

ENTRY_KEYS = {"id", "title", "system", "romCrc32", "romSha1", "romSize", "patchUrl", "patchSha256", "version", "note", "romRegion"}
MULTI_KEYS = {"outputSha1", "outputSize", "otherRoms"}
ROM_KEYS = {"romCrc32", "romSha1", "romSize", "romRegion", "patchUrl", "patchSha256"}
ID_RE = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]{0,127}")


class PackError(Exception):
    pass


def url_problem(url: str) -> str | None:
    """None nếu app tải được URL này làm URL gốc."""
    # Cùng những ký tự mà java.net.URI (app) từ chối: khoảng trắng, [ ] < > " { } | \ ^ ` và % không đúng dạng.
    if not isinstance(url, str) or len(url) > 2048 or re.search(r"""[\x00-\x20\x7f\[\]<>"{}|\\^`]|%(?![0-9A-Fa-f]{2})""", url):
        return "URL rỗng, quá dài hoặc có ký tự lạ"
    try:
        u = urllib.parse.urlsplit(url)
        port = u.port
    except ValueError:
        return "URL không hợp lệ"
    if u.scheme != "https" or "@" in u.netloc or port is not None:
        return "URL phải là https://, không kèm tài khoản hay cổng"
    host = (u.hostname or "").lower()
    if host not in ALLOWED_HOSTS or host in REDIRECT_ONLY_HOSTS:
        return f"app không tải từ máy chủ {host!r}"
    path = urllib.parse.unquote(u.path)
    prefix = PATH_PREFIXES.get(host)
    if ".." in path or (path and posixpath.normpath(path) != path.rstrip("/")):
        return "đường dẫn URL không chuẩn"
    if prefix and not (path.startswith(prefix) and (prefix.endswith("/") or path[len(prefix):][:1] in ("", "/", "@"))):
        return f"đường dẫn trên {host} phải bắt đầu bằng {prefix}"
    return None


def link_problem(url: str) -> str | None:
    """None nếu bước dựng gói được phép tải URL này: https bất kỳ, vì người chơi không bao giờ thấy link."""
    if not isinstance(url, str) or len(url) > 2048 or re.search(r"""[\x00-\x20\x7f\[\]<>"{}|\\^`]""", url):
        return "URL rỗng, quá dài hoặc có ký tự lạ"
    try:
        u = urllib.parse.urlsplit(url)
        u.port
    except ValueError:
        return "URL không hợp lệ"
    if u.scheme != "https" or "@" in u.netloc or not u.hostname:
        return "URL phải là https://, không kèm tài khoản"
    return None


def direct_link(url: str) -> str:
    """Trang xem tệp của Pixeldrain → link tải thẳng."""
    found = re.fullmatch(r"https://pixeldrain\.com/u/([A-Za-z0-9]+)", url)
    return f"https://pixeldrain.com/api/file/{found[1]}" if found else url


def system_ids(config: dict) -> set[str]:
    return {s["id"] for s in config.get("systems", [])}


def suspicious_patch(patch_bytes: int, rom_size: int) -> bool:
    """Bản vá lớn bất thường (có thể chứa gần cả game): hơn 8 MB và hơn 50% cỡ ROM. Cùng luật với app."""
    return patch_bytes > MAX_PLAIN_PATCH and rom_size > 0 and patch_bytes > rom_size // 2


def rom_list(entry: dict) -> list[dict]:
    """Mọi bản ROM của một mục: bản chính rồi các bản trong otherRoms."""
    return [entry, *entry.get("otherRoms", [])]


def check_entry(entry: object, systems: set[str], version: int = 1) -> dict:
    if not isinstance(entry, dict):
        raise PackError("mỗi mục patches phải là một đối tượng")
    extra = set(entry) - ENTRY_KEYS - (MULTI_KEYS if version == 2 else set())
    if extra:
        raise PackError(f"trường lạ: {', '.join(sorted(extra))}")

    def text(key: str, required: bool = False, limit: int = MAX_TEXT, where: dict = entry) -> str:
        value = where.get(key, "")
        if not isinstance(value, str) or len(value) > limit or re.search(r"[\x00-\x1f]", value):
            raise PackError(f"trường {key} sai kiểu, quá dài hoặc có ký tự điều khiển")
        if required and not value.strip():
            raise PackError(f"thiếu trường {key}")
        return value

    ident = text("id", True)
    if not ID_RE.fullmatch(ident):
        raise PackError("id chỉ gồm chữ không dấu, số, dấu chấm, gạch")
    text("title", True)
    if text("system", True) not in systems:
        raise PackError(f"hệ máy {entry['system']!r} không có trong config")
    def number(key: str, where: dict) -> int:
        value = where.get(key, 0)
        if not isinstance(value, int) or isinstance(value, bool) or not 0 <= value < 2 ** 63:
            raise PackError(f"{key} phải là số nguyên không âm")
        return value

    def rom(where: dict) -> None:
        if not re.fullmatch(r"[0-9a-fA-F]{8}", text("romCrc32", True, where=where)):
            raise PackError("romCrc32 phải đúng 8 ký tự hex")
        if not re.fullmatch(r"(?:[0-9a-fA-F]{40})?", text("romSha1", where=where)):
            raise PackError("romSha1 phải đúng 40 ký tự hex")
        number("romSize", where)
        problem = link_problem(text("patchUrl", True, 2048, where))
        if problem:
            raise PackError(f"patchUrl: {problem}")
        if not re.fullmatch(r"[0-9a-fA-F]{64}", text("patchSha256", True, where=where)):
            raise PackError("patchSha256 phải đúng 64 ký tự hex")
        text("romRegion", where=where)

    rom(entry)
    text("version")
    text("note")
    if MULTI_KEYS & set(entry):
        if not re.fullmatch(r"[0-9a-fA-F]{40}", text("outputSha1", True)):
            raise PackError("outputSha1 phải đúng 40 ký tự hex")
        if number("outputSize", entry) <= 0:
            raise PackError("thiếu outputSize (cỡ ROM kết quả)")
        others = entry.get("otherRoms", [])
        if not isinstance(others, list) or len(others) >= MAX_ROMS:
            raise PackError(f"otherRoms tối đa {MAX_ROMS - 1} bản")
        for other in others:
            if not isinstance(other, dict) or set(other) - ROM_KEYS:
                raise PackError("mỗi mục otherRoms chỉ gồm " + ", ".join(sorted(ROM_KEYS)))
            rom(other)
    return entry


def check_pack(pack: object, config: dict) -> dict:
    if not isinstance(pack, dict) or set(pack) - {"formatVersion", "patches"}:
        raise PackError("monika-pack.json chỉ gồm formatVersion và patches")
    version = pack.get("formatVersion", 1)
    if version not in (1, 2):
        raise PackError("formatVersion phải là 1 hoặc 2")
    patches = pack.get("patches")
    if not isinstance(patches, list) or not 1 <= len(patches) <= MAX_ENTRIES:
        raise PackError(f"patches cần từ 1 đến {MAX_ENTRIES} mục")
    systems = system_ids(config)
    entries = [check_entry(e, systems, version) for e in patches]
    if len({e["id"] for e in entries}) != len(entries):
        raise PackError("id bị trùng")
    return {"formatVersion": version, "patches": entries}


class _HttpsRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        if link_problem(newurl):
            raise PackError("link tệp vá chuyển hướng sang địa chỉ không phải https")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch_patch(url: str, limit: int, sink) -> None:
    """Tải tệp vá: chỉ https, có trần dung lượng và tổng thời gian. Lỗi chỉ nêu tên máy chủ, không nêu link."""
    host = urllib.parse.urlsplit(url).hostname
    deadline = time.monotonic() + MAX_PATCH_SECONDS
    total = 0
    try:
        opener = urllib.request.build_opener(_HttpsRedirect)
        with opener.open(urllib.request.Request(url, headers={"User-Agent": "monika-build-pack"}), timeout=60) as res:
            while block := res.read1(65536):
                total += len(block)
                if total > limit:
                    raise PackError(f"tệp vá quá lớn (tối đa {limit // (1024 * 1024)} MB)")
                if time.monotonic() > deadline:
                    raise PackError(f"tải tệp vá từ {host} quá {MAX_PATCH_SECONDS} giây")
                sink(block)
    except PackError:
        raise
    except Exception as error:  # http.client và urllib hay chép cả URL vào lỗi
        reason = f"HTTP {error.code}" if hasattr(error, "code") else type(error).__name__
        raise PackError(f"không tải được tệp vá từ {host}: {reason}") from None


class _SafeRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        u = urllib.parse.urlsplit(newurl)
        if u.scheme != "https" or (u.hostname or "").lower() not in ALLOWED_HOSTS:
            raise PackError(f"URL chuyển hướng ra ngoài danh sách: {u.hostname}")
        return super().redirect_request(req, fp, code, msg, headers, newurl)


def fetch(url: str, limit: int, sink) -> None:
    """Đọc URL theo khối vào sink(bytes), dừng khi quá limit."""
    opener = urllib.request.build_opener(_SafeRedirect)
    total = 0
    try:
        with opener.open(urllib.request.Request(url, headers={"User-Agent": "monika-build-pack"}), timeout=60) as res:
            while block := res.read(65536):
                total += len(block)
                if total > limit:
                    raise PackError("tệp tải về quá lớn")
                sink(block)
    except OSError as error:
        raise PackError(f"không tải được tệp gói: {type(error).__name__}") from None


def resolve(value: str, config: dict, fetcher=fetch) -> dict:
    """GOI → đối tượng gói (chưa kiểm)."""
    value = value.strip()
    if not value:
        raise PackError("chưa nhập gói")
    if value.startswith("{"):
        raw = value.encode("utf-8")
    elif value.startswith("https://"):
        problem = url_problem(value)
        if problem:
            raise PackError(f"URL gói: {problem}")
        chunks: list[bytes] = []
        fetcher(value, MAX_PACK_BYTES, chunks.append)
        raw = b"".join(chunks)
    else:
        found = [e for e in config.get("patches", []) if e.get("id") == value]
        if not found:
            raise PackError(f"config không có mục patches id {value!r}")
        return {"formatVersion": 1, "patches": found[:1]}
    if len(raw) > MAX_PACK_BYTES:
        raise PackError("monika-pack.json vượt 64 KB")
    try:
        return json.loads(raw.decode("utf-8-sig"))
    except (ValueError, RecursionError):
        raise PackError("nội dung không phải JSON hợp lệ") from None


def fetch_from_pack(pack: Path):
    """Thay cho [fetch_patch] khi đã có sẵn gói .monikapatch: lấy tệp vá trong gói. SHA-256 vẫn được [prepare] kiểm như tệp tải về."""
    def read(url: str, limit: int, sink) -> None:
        with zipfile.ZipFile(pack) as z:
            names = [n for n in z.namelist() if n != "manifest.json"]
            if len(names) != 1:
                raise PackError("gói .monikapatch phải có đúng một tệp vá")
            total = 0
            with z.open(names[0]) as f:
                while block := f.read(1 << 20):
                    total += len(block)
                    if total > limit:
                        raise PackError(f"tệp vá quá lớn (tối đa {limit // (1024 * 1024)} MB)")
                    sink(block)
    return read


def prepare(value: str, config: dict, fetcher=fetch, patch_fetcher=fetch_patch, patches: Path | None = None,
            mask=lambda url: None) -> bytes:
    """Kiểm gói và tải từng tệp vá. Kết quả chỉ giữ patchUrl là link công khai app tải được; link khác bị bỏ."""
    pack = check_pack(resolve(value, config, fetcher), config)
    roms = [(entry, rom) for entry in pack["patches"] for rom in rom_list(entry)]
    for _, rom in roms:
        mask(rom["patchUrl"])
        mask(direct_link(rom["patchUrl"]))
    out = patches
    if out is not None:
        out.mkdir(parents=True, exist_ok=True)
    total = 0
    for entry, rom in roms:
        digest = hashlib.sha256()
        head = bytearray()
        wanted = rom["patchSha256"].lower()
        part = None if out is None else out / (wanted + ".part")
        size = 0
        with open(os.devnull if part is None else part, "wb") as sink:
            def take(block: bytes) -> None:
                nonlocal size
                size += len(block)
                digest.update(block)
                head.extend(block[:8 - len(head)])
                sink.write(block)

            patch_fetcher(direct_link(rom["patchUrl"]), MAX_PATCH_BYTES, take)
        total += size
        if total > MAX_TOTAL_PATCH_BYTES:
            raise PackError(f"tổng các tệp vá quá lớn (tối đa {MAX_TOTAL_PATCH_BYTES // (1024 * 1024)} MB)")
        if digest.hexdigest() != wanted:
            raise PackError(f"{entry['id']}: tệp tại patchUrl không khớp patchSha256")
        if not bytes(head).startswith(PATCH_MAGICS):
            raise PackError(f"{entry['id']}: tệp tại patchUrl không phải bản vá IPS/BPS/UPS/xdelta/PPF/APS/RUP")
        if suspicious_patch(size, rom.get("romSize") or entry.get("outputSize", 0)):
            raise PackError(f"{entry['id']}: bản vá lớn bất thường (hơn 8 MB và hơn nửa game), có thể chứa gần cả game")
        if part is not None:
            part.replace(out / wanted)
    public = without_links(pack["patches"], lambda url: url_problem(url) is not None)
    return pack_bytes(public, pack["formatVersion"])


def without_links(entries: list[dict], drop) -> list[dict]:
    """Bỏ patchUrl (cả trong otherRoms) khi drop(url) đúng."""
    def strip(value: dict) -> dict:
        return {k: v for k, v in value.items() if k != "patchUrl" or not drop(v)}

    out = []
    for entry in entries:
        kept = strip(entry)
        if "otherRoms" in kept:
            kept["otherRoms"] = [strip(r) for r in kept["otherRoms"]]
        out.append(kept)
    return out


def pack_bytes(entries: list[dict], version: int = 1) -> bytes:
    data = json.dumps({"formatVersion": version, "patches": entries}, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    if len(data) > MAX_PACK_BYTES:
        raise PackError("monika-pack.json vượt 64 KB")
    return data


def public_pack(entries: list[dict], version: int = 1) -> bytes:
    """monika-pack.json đi kèm tệp vá: không còn link nào."""
    return pack_bytes(without_links(entries, lambda url: True), version)


def copy_patches(entries: list[dict], patches: Path, folder: Path) -> list[str]:
    """Chép tệp vá đã kiểm vào [folder]/monika-patch/, kiểm lại SHA-256. Trả về tên tệp đã chép."""
    names = sorted({r["patchSha256"].lower() for e in entries for r in rom_list(e)})
    (folder / "monika-patch").mkdir(parents=True, exist_ok=True)
    for sha in names:
        source = patches / sha
        if not source.is_file() or hashlib.sha256(source.read_bytes()).hexdigest() != sha:
            raise PackError("thiếu tệp vá đã kiểm hoặc tệp vá bị đổi")
        shutil.copyfile(source, folder / "monika-patch" / sha)
    return names


def newest_pc(tags: str) -> str:
    """Bản Monika PC mới nhất trong danh sách tag ĐÃ phát hành (mỗi dòng một tag, nơi gọi đã bỏ bản nháp)."""
    found = [t for t in tags.split() if re.fullmatch(r"pc-v\d+\.\d+\.\d+", t)]
    if not found:
        raise PackError("chưa có bản Monika PC nào được phát hành")
    return max(found, key=lambda t: [int(n) for n in t[len("pc-v"):].split(".")])


def check_pc_app(app: Path) -> None:
    """Bản Windows phải đủ thành phần: thiếu freej2me.jar thì game Java không mở, thiếu khung thì không chơi được trong Monika."""
    if not app.is_dir():
        raise PackError(f"không thấy thư mục app {app.name}")
    config = app / "app/MonikaPC.cfg"
    code = re.search(r"^java-options=-Dmonika\.maPhienBan=(\d+)\s*$", config.read_text(encoding="utf-8") if config.is_file() else "", re.MULTILINE)
    if not code:
        raise PackError("bản Windows không có số phiên bản trong app/MonikaPC.cfg")
    needed = {*PC_NEEDED, *(PC_NEEDED_020 if int(code[1]) >= PC_CODE_020 else ())}
    names = {f.name for f in app.rglob("*") if f.is_file()}
    missing = sorted(needed - names)
    if missing:
        raise PackError("bản Windows thiếu: " + ", ".join(missing))


def add_to_pc(pack: Path, patches: Path, app: Path) -> None:
    """Đặt gói cạnh MonikaPC.exe: monika-pack.json và monika-patch/<sha256>."""
    check_pc_app(app)
    content = json.loads(pack.read_bytes())
    entries = content["patches"]
    copy_patches(entries, patches, app)
    (app / "monika-pack.json").write_bytes(public_pack(entries, content.get("formatVersion", 1)))


def inject(apk: Path, pack: Path, out: Path, patches: Path | None = None) -> bytes:
    """Chép APK, thêm assets/monika-pack.json và tệp vá nếu APK đọc được. `zip` bỏ khối chữ ký cũ.

    Trả về nội dung monika-pack.json đã ghi vào APK.
    """
    with zipfile.ZipFile(apk) as z:
        names = set(z.namelist())
    if ASSET in names:
        raise PackError("APK gốc đã có sẵn monika-pack.json")
    content = json.loads(pack.read_bytes())
    entries, version = content["patches"], content.get("formatVersion", 1)
    embed = patches is not None and MARKER in names
    if version == 2 and not (embed and MARKER_V2 in names):
        raise PackError("bản app chính thức mới nhất chưa ghép được gói nhiều bản ROM (dạng 2). Chờ bản app mới")
    if not embed:
        missing = [e["id"] for e in entries if url_problem(e.get("patchUrl", ""))]
        if missing:
            raise PackError(f"{', '.join(missing)}: bản app chính thức mới nhất chưa đọc được tệp vá trong gói. "
                            "Đăng tệp vá lên GitHub của aowvn-10diem hoặc aow.vn, hoặc chờ bản app mới")
    data = public_pack(entries, version) if embed else pack.read_bytes()
    added = [ASSET]
    out = out.resolve()
    shutil.copyfile(apk, out)
    staging = out.parent / (out.name + ".staging")
    (staging / PATCH_DIR).mkdir(parents=True)
    try:
        (staging / ASSET).write_bytes(data)
        if embed:
            added += [PATCH_DIR + sha for sha in copy_patches(entries, patches, staging / "assets")]
        subprocess.run(["zip", "-q", "-X", str(out), *added], cwd=staging, check=True)
    finally:
        shutil.rmtree(staging)
    return data


def mask_in_log(url: str) -> None:
    """Che link trong log GitHub Actions (URL đã qua link_problem nên không chứa xuống dòng)."""
    if os.environ.get("GITHUB_ACTIONS") == "true":
        print("::add-mask::" + url.replace("%", "%25"))


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--patches", type=Path)
    p.add_argument("--goi-san", type=Path, help="gói .monikapatch đã kiểm: lấy tệp vá ở đây, không tải từ patchUrl")
    p.add_argument("--event", type=Path, help="tệp sự kiện workflow_dispatch, đọc inputs.goi")
    i = sub.add_parser("inject")
    i.add_argument("--apk", type=Path, required=True)
    i.add_argument("--pack", type=Path, required=True)
    i.add_argument("--out", type=Path, required=True)
    i.add_argument("--patches", type=Path)
    i.add_argument("--pack-out", type=Path, help="ghi lại monika-pack.json đúng như trong APK")
    sub.add_parser("ban-pc", help="đọc danh sách tag từ stdin, in tag Monika PC mới nhất")
    c = sub.add_parser("pc")
    c.add_argument("--pack", type=Path, required=True)
    c.add_argument("--patches", type=Path, required=True)
    c.add_argument("--app", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            config = json.loads(CONFIG.read_text(encoding="utf-8"))
            value = os.environ.get("GOI", "")
            if args.event:
                value = json.loads(args.event.read_text(encoding="utf-8"))["inputs"]["goi"]
            patch_fetcher = fetch_from_pack(args.goi_san) if args.goi_san else fetch_patch
            data = prepare(value, config, patch_fetcher=patch_fetcher, patches=args.patches, mask=mask_in_log)
            args.out.parent.mkdir(parents=True, exist_ok=True)
            args.out.write_bytes(data)
            ids = [e["id"] for e in json.loads(data)["patches"]]
            print("Gói hợp lệ: " + ", ".join(ids))
        elif args.command == "ban-pc":
            print(newest_pc(sys.stdin.read()))
        elif args.command == "pc":
            add_to_pc(args.pack, args.patches, args.app)
        else:
            data = inject(args.apk, args.pack, args.out, args.patches)
            if args.pack_out:
                args.pack_out.write_bytes(data)
    except (PackError, OSError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        # Thông báo có thể chứa dữ liệu nhập: bỏ xuống dòng để không sinh thêm lệnh ::workflow::.
        print("::error::" + str(error).replace("\r", " ").replace("\n", " ").replace("%", "%25"))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
