#!/usr/bin/env python3
"""Dữ liệu trang ghép một game (ghep/va/<tên>/ trên nhánh trang-web) cho workflow tao-trang-ghep.yml.

`kiem`: đọc đầu vào của lượt chạy, tải gói .monikapatch ở đúng commit đã gửi, đối chiếu gói với nội dung Pack rồi ghi
ban-va.monikapatch và goi.json (chưa có link). `link`: điền link Pixeldrain vào goi.json.
Gói chỉ chứa bản vá và mã kiểm tra; ROM không bao giờ được gửi lên.
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import os
import re
import sys
import time
from pathlib import Path


def _load(name: str, file: str):
    spec = importlib.util.spec_from_file_location(name, Path(__file__).with_name(file))
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


build_pack = _load("build_pack", "build-pack.py")
sign_pack = _load("sign_pack", "sign-pack.py")
PackError = build_pack.PackError

RAW = "https://raw.githubusercontent.com/aowvn-10diem/aowvn-monika"
PACK_NAME = "ban-va.monikapatch"
REGIONS = {"USA": "Mỹ (USA)", "Europe": "Châu Âu (Europe)", "Japan": "Nhật (Japan)", "UK": "Anh (UK)"}
MAX_PACK = 41 * 1024 * 1024
PIXELDRAIN = re.compile(r"https://pixeldrain\.com/u/[A-Za-z0-9]+")


def read_inputs(event: dict) -> tuple[str, str, bool, str]:
    inputs = event.get("inputs") or {}
    folder, commit = str(inputs.get("thu_muc", "")), str(inputs.get("commit", ""))
    if not re.fullmatch(r"[a-z0-9-]{1,64}", folder):
        raise PackError("tên trang chỉ gồm chữ thường không dấu, số và gạch ngang, tối đa 64 ký tự")
    if not re.fullmatch(r"[0-9a-f]{40}", commit):
        raise PackError("commit chứa gói phải là mã 40 ký tự")
    return folder, commit, str(inputs.get("ghi_de", "")).lower() == "true", str(inputs.get("goi", ""))


def check(event: dict, config: dict, web: Path, out: Path, fetcher=build_pack.fetch_patch) -> dict:
    folder, commit, replace, goi = read_inputs(event)
    if (web / "ghep/va" / folder).exists() and not replace:
        raise PackError(f"trang {folder} đã có. Đánh dấu “Cập nhật trang đã có” nếu muốn thay")
    pack = build_pack.check_pack(build_pack.resolve(goi, config), config)
    if pack["formatVersion"] != 1 or len(pack["patches"]) != 1:
        raise PackError("trang ghép chỉ nhận gói một game, một bản ROM")
    entry = pack["patches"][0]
    base = f"{RAW}/{commit}/ghep/va/{folder}/"
    if not entry["patchUrl"].startswith(base):
        raise PackError("tệp bản vá không nằm trong commit đã gửi")

    out.mkdir(parents=True, exist_ok=True)
    target = out / PACK_NAME
    for attempt in range(3):  # commit vừa tạo có thể chưa hiện ngay trên raw.githubusercontent.com
        try:
            with target.open("wb") as sink:
                fetcher(base + PACK_NAME, MAX_PACK, sink.write)
            break
        except PackError:
            if attempt == 2:
                raise
            time.sleep(5)
    manifest = json.loads(sign_pack.read_manifest(target).decode("utf-8-sig"))
    sources = manifest.get("sources") or [{}]
    pairs = {
        "id": (manifest.get("id"), entry["id"]),
        "tên game": (manifest.get("game"), entry["title"]),
        "hệ máy": (manifest.get("system"), entry["system"]),
        "phiên bản": (manifest.get("version"), entry.get("version")),
        "mã bản vá": (str(manifest.get("patchSha256")).lower(), entry["patchSha256"].lower()),
        "CRC32 của ROM": (str(sources[0].get("crc32")).lower(), entry["romCrc32"].lower()),
        "cỡ ROM": (sources[0].get("size"), entry.get("romSize")),
    }
    wrong = [name for name, (a, b) in pairs.items() if a != b]
    if len(sources) != 1 or wrong:
        raise PackError("gói .monikapatch và nội dung Pack không khớp: " + ", ".join(wrong or ["số bản ROM"]))
    system = next(s for s in config["systems"] if s["id"] == entry["system"])
    region = entry.get("romRegion", "")
    page = {
        "title": entry["title"], "system": system.get("name") or system["id"], "version": entry.get("version", ""),
        "romName": sources[0].get("nameHint") or entry["title"],
        **({"region": REGIONS.get(region, region)} if region else {}), "pack": PACK_NAME,
    }
    write(out, page)
    return page


def write(folder: Path, page: dict) -> None:
    (folder / "goi.json").write_text(json.dumps(page, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def add_links(folder: Path, apk: str, pc: str, version: str, run: str) -> dict:
    for link in (apk, pc):
        if not PIXELDRAIN.fullmatch(link):
            raise PackError("chưa có đủ link Pixeldrain")
    if not re.fullmatch(r"\d+(\.\d+)+", version) or not run.isdigit():
        raise PackError("thiếu số bản app hoặc số lượt chạy")
    page = json.loads((folder / "goi.json").read_text(encoding="utf-8"))
    # `luot`: trang tạo dựa vào đây để biết web đã nhận đúng lượt vừa chạy.
    page |= {"apk": apk, "apkVersion": version, "pc": pc, "luot": int(run)}
    write(folder, page)
    return page


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    k = sub.add_parser("kiem")
    k.add_argument("--event", type=Path, required=True)
    k.add_argument("--web", type=Path, required=True, help="bản checkout của nhánh trang-web")
    k.add_argument("--out", type=Path, required=True)
    li = sub.add_parser("link")
    li.add_argument("--trang", type=Path, required=True)
    for name in ("--apk", "--pc", "--ban", "--luot"):
        li.add_argument(name, required=True)
    args = parser.parse_args(argv)
    try:
        if args.command == "kiem":
            event = json.loads(args.event.read_text(encoding="utf-8"))
            config = json.loads(build_pack.CONFIG.read_text(encoding="utf-8"))
            page = check(event, config, args.web, args.out)
            output = os.environ.get("GITHUB_OUTPUT")
            if output:  # thu_muc và commit đã qua regex ở read_inputs nên an toàn cho các bước sau
                with open(output, "a", encoding="utf-8") as f:
                    f.write(f"thu_muc={event['inputs']['thu_muc']}\ncommit={event['inputs']['commit']}\n")
        else:
            page = add_links(args.trang, args.apk, args.pc, args.ban, args.luot)
        print(json.dumps(page, ensure_ascii=False))
    except PackError as error:
        print(f"::error::{error}" if os.environ.get("GITHUB_ACTIONS") == "true" else f"LỖI: {error}")
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
