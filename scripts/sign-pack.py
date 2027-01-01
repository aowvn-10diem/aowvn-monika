#!/usr/bin/env python3
"""Ký gói `.monikapatch` (docs/dac-ta/GHEP-PATCH.md mục 12): ghi chữ ký Ed25519 vào chú thích zip.

Khóa bí mật: biến môi trường `PACK_ED25519_PRIVKEY` (khóa riêng cho gói, 32 byte hex; không dùng khóa config).
Script không in khóa; thiếu khóa thì dừng, không ghi gói chưa ký. Chỉ ký gói đúng cấu trúc.
"""
import argparse
import hashlib
import importlib.util
import json
import shutil
import sys
import zipfile
from pathlib import Path

DOMAIN = b"monika-pack-sig-v1\n"
PREFIX = "monika-sig:v1:"
MAX_BYTES = 257 * 1024 * 1024
MAX_PLAIN_PATCH = 8 * 1024 * 1024

_spec = importlib.util.spec_from_file_location("sign_config", Path(__file__).with_name("sign-config.py"))
sign_config = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(sign_config)
sign_config.ENV_KEY = "PACK_ED25519_PRIVKEY"  # load_seed() đọc biến này, không đụng khóa config


def check_sizes(manifest, patch_bytes):
    """Không ký bản vá lớn bất thường (hơn 8 MB và hơn 50% cỡ ROM): có thể chứa gần cả game."""
    sources = manifest.get("sources") or []
    multi = manifest.get("formatVersion") == 2
    for source in sources:
        length = source.get("length", 0) if multi else patch_bytes
        if multi and not 0 <= source.get("offset", -1) <= patch_bytes - length:
            raise SystemExit("đoạn vá nằm ngoài patches.bin")
        rom_size = source.get("size") or manifest.get("outputSize") or 0
        if length > MAX_PLAIN_PATCH and rom_size > 0 and length > rom_size // 2:
            raise SystemExit("bản vá lớn bất thường (hơn 8 MB và hơn nửa game): không ký")


def read_manifest(path):
    """Trả bytes manifest.json sau khi kiểm gói: đúng 2 mục, patchSha256 khớp tệp bản vá."""
    if path.stat().st_size > MAX_BYTES:
        raise SystemExit("gói quá lớn")
    try:
        with zipfile.ZipFile(path) as z:
            names = z.namelist()
            if len(names) != 2 or "manifest.json" not in names:
                raise SystemExit("gói phải gồm đúng manifest.json và tệp bản vá")
            if z.getinfo("manifest.json").file_size > 64 * 1024:
                raise SystemExit("manifest.json vượt 64 KB")
            raw = z.read("manifest.json")
            manifest = json.loads(raw.decode("utf-8-sig"))
            patch_name = next(n for n in names if n != "manifest.json")
            if manifest.get("patchFile") != patch_name:
                raise SystemExit("patchFile không khớp tệp trong gói")
            digest = hashlib.sha256()
            total = 0
            with z.open(patch_name) as f:
                while block := f.read(65536):
                    total += len(block)
                    if total > MAX_BYTES:
                        raise SystemExit("gói quá lớn")
                    digest.update(block)
            if digest.hexdigest() != str(manifest.get("patchSha256", "")).lower():
                raise SystemExit("patchSha256 không khớp tệp bản vá")
            check_sizes(manifest, total)
    except (zipfile.BadZipFile, ValueError) as error:
        raise SystemExit(f"gói hỏng: {error}")
    return raw


def sign(source, out, seed):
    manifest = read_manifest(source)
    private_key_cls, _ = sign_config.load_crypto()
    signature = private_key_cls.from_private_bytes(seed).sign(DOMAIN + manifest).hex()
    shutil.copyfile(source, out)
    with zipfile.ZipFile(out, "a") as z:
        z.comment = (PREFIX + signature).encode("ascii")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("out", type=Path)
    args = parser.parse_args(argv)
    seed = sign_config.load_seed()
    if seed is None:
        raise SystemExit(f"Chưa có {sign_config.ENV_KEY}: không ký được.")
    sign(args.source, args.out, seed)
    print(f"Đã ký gói: {args.out.name}")


if __name__ == "__main__":
    sys.exit(main())
