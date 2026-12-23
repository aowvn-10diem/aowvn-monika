#!/usr/bin/env python3
"""Monika Pack (G4b): kiểm nội dung gói, rồi nhét assets/monika-pack.json vào APK chính thức.

`prepare` nhận đầu vào ở biến môi trường GOI: nội dung monika-pack.json, hoặc id một mục trong
`patches` của config, hoặc URL tệp monika-pack.json. `inject` tạo APK CHƯA ký (workflow ký sau).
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
import urllib.parse
import urllib.request
import zipfile
from pathlib import Path

ASSET = "assets/monika-pack.json"
CONFIG = Path(__file__).resolve().parents[1] / "config/monika-config.json"
MAX_PACK_BYTES = 64 * 1024
MAX_PATCH_BYTES = 256 * 1024 * 1024
MAX_ENTRIES = 16
MAX_TEXT = 256

# Bản sao của MonikaConfig.kt; test-build-pack.py báo đỏ khi hai bên lệch nhau.
ALLOWED_HOSTS = {
    "github.com", "objects.githubusercontent.com", "release-assets.githubusercontent.com",
    "raw.githubusercontent.com", "codeload.github.com", "buildbot.libretro.com", "cdn.jsdelivr.net",
    "monika.aow.vn", "aow.vn", "www.aow.vn",
}
REDIRECT_ONLY_HOSTS = {"objects.githubusercontent.com", "release-assets.githubusercontent.com"}
PATH_PREFIXES = {
    "github.com": "/aowvn-10diem/",
    "raw.githubusercontent.com": "/aowvn-10diem/",
    "codeload.github.com": "/aowvn-10diem/",
    "cdn.jsdelivr.net": "/npm/@ruffle-rs/ruffle",
}

ENTRY_KEYS = {"id", "title", "system", "romCrc32", "romSha1", "romSize", "patchUrl", "patchSha256", "version", "note", "romRegion"}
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


def system_ids(config: dict) -> set[str]:
    return {s["id"] for s in config.get("systems", [])}


def check_entry(entry: object, systems: set[str]) -> dict:
    if not isinstance(entry, dict):
        raise PackError("mỗi mục patches phải là một đối tượng")
    extra = set(entry) - ENTRY_KEYS
    if extra:
        raise PackError(f"trường lạ: {', '.join(sorted(extra))}")

    def text(key: str, required: bool = False, limit: int = MAX_TEXT) -> str:
        value = entry.get(key, "")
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
    if not re.fullmatch(r"[0-9a-fA-F]{8}", text("romCrc32", True)):
        raise PackError("romCrc32 phải đúng 8 ký tự hex")
    if not re.fullmatch(r"(?:[0-9a-fA-F]{40})?", text("romSha1")):
        raise PackError("romSha1 phải đúng 40 ký tự hex")
    size = entry.get("romSize", 0)
    if not isinstance(size, int) or isinstance(size, bool) or not 0 <= size < 2 ** 63:
        raise PackError("romSize phải là số nguyên không âm")
    problem = url_problem(text("patchUrl", True, 2048))
    if problem:
        raise PackError(f"patchUrl: {problem}")
    if not re.fullmatch(r"[0-9a-fA-F]{64}", text("patchSha256", True)):
        raise PackError("patchSha256 phải đúng 64 ký tự hex")
    text("version")
    text("note")
    text("romRegion")
    return entry


def check_pack(pack: object, config: dict) -> dict:
    if not isinstance(pack, dict) or set(pack) - {"formatVersion", "patches"}:
        raise PackError("monika-pack.json chỉ gồm formatVersion và patches")
    if pack.get("formatVersion", 1) != 1:
        raise PackError("formatVersion phải là 1")
    patches = pack.get("patches")
    if not isinstance(patches, list) or not 1 <= len(patches) <= MAX_ENTRIES:
        raise PackError(f"patches cần từ 1 đến {MAX_ENTRIES} mục")
    systems = system_ids(config)
    entries = [check_entry(e, systems) for e in patches]
    if len({e["id"] for e in entries}) != len(entries):
        raise PackError("id bị trùng")
    return {"formatVersion": 1, "patches": entries}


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
        raise PackError(f"không tải được {url}: {error}") from None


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


def prepare(value: str, config: dict, fetcher=fetch) -> bytes:
    pack = check_pack(resolve(value, config, fetcher), config)
    for entry in pack["patches"]:
        digest = hashlib.sha256()
        fetcher(entry["patchUrl"], MAX_PATCH_BYTES, digest.update)
        if digest.hexdigest() != entry["patchSha256"].lower():
            raise PackError(f"{entry['id']}: tệp tại patchUrl không khớp patchSha256")
    data = json.dumps(pack, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    if len(data) > MAX_PACK_BYTES:
        raise PackError("monika-pack.json vượt 64 KB")
    return data


def inject(apk: Path, pack: Path, out: Path) -> None:
    """Chép APK và thêm assets/monika-pack.json. `zip` bỏ khối chữ ký cũ; workflow zipalign và ký lại."""
    with zipfile.ZipFile(apk) as z:
        if ASSET in z.namelist():
            raise PackError("APK gốc đã có sẵn monika-pack.json")
    out = out.resolve()
    shutil.copyfile(apk, out)
    staging = out.parent / (out.name + ".staging")
    (staging / "assets").mkdir(parents=True)
    try:
        shutil.copyfile(pack, staging / ASSET)
        subprocess.run(["zip", "-q", "-X", str(out), ASSET], cwd=staging, check=True)
    finally:
        shutil.rmtree(staging)


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare")
    p.add_argument("--out", type=Path, required=True)
    i = sub.add_parser("inject")
    i.add_argument("--apk", type=Path, required=True)
    i.add_argument("--pack", type=Path, required=True)
    i.add_argument("--out", type=Path, required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "prepare":
            config = json.loads(CONFIG.read_text(encoding="utf-8"))
            data = prepare(os.environ.get("GOI", ""), config)
            args.out.write_bytes(data)
            ids = [e["id"] for e in json.loads(data)["patches"]]
            print("Gói hợp lệ: " + ", ".join(ids))
        else:
            inject(args.apk, args.pack, args.out)
    except (PackError, OSError, zipfile.BadZipFile, subprocess.CalledProcessError) as error:
        # Thông báo có thể chứa dữ liệu nhập: bỏ xuống dòng để không sinh thêm lệnh ::workflow::.
        print("::error::" + str(error).replace("\r", " ").replace("\n", " ").replace("%", "%25"))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
