#!/usr/bin/env python3
"""Thử APK Monika Pack trên máy ảo như người chưa từng có Monika (xem .github/workflows/emulator-test.yml).

`prepare`: viết monika-pack.json trỏ tới bản vá giả trong repo (đúng commit đang chạy).
`run`: cài mới APK Pack, mở từ icon, từ chối quyền thông báo, chọn ROM giả trong Tải về, ghép, mở lại.
Chỉ dùng dữ liệu giả tự sinh; không cần game.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
import zlib
from pathlib import Path

PKG = "com.aow.monika"
ROM_NAME = "thu-pack.gba"
ROM = (b"AOW-PACK-TEST-ROM\n" * 300)[:4096]
PATCH = Path(__file__).resolve().parent / "emulator-pack/thu.ips"


def prepare(out: Path, patches: Path | None = None) -> None:
    if patches is not None:  # build-pack inject nhét tệp này vào APK, máy ảo ghép bằng tệp trong gói
        patches.mkdir(parents=True, exist_ok=True)
        (patches / hashlib.sha256(PATCH.read_bytes()).hexdigest()).write_bytes(PATCH.read_bytes())
    sha = os.environ["GITHUB_SHA"]
    repo = os.environ["GITHUB_REPOSITORY"]
    entry = {
        "id": "thu-may-ao", "title": "Game thử máy ảo", "system": "gba",
        "romCrc32": "%08x" % zlib.crc32(ROM), "romSize": len(ROM), "version": "1.0",
        "patchUrl": f"https://raw.githubusercontent.com/{repo}/{sha}/scripts/emulator-pack/thu.ips",
        "patchSha256": hashlib.sha256(PATCH.read_bytes()).hexdigest(),
    }
    out.write_text(json.dumps({"formatVersion": 1, "patches": [entry]}, ensure_ascii=False), encoding="utf-8")


def adb(*args: str, check: bool = True) -> str:
    done = subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=300)
    if check and done.returncode:
        raise SystemExit(f"adb {' '.join(args)} lỗi: {done.stdout}{done.stderr}")
    return done.stdout


def nodes(out: Path) -> list[ET.Element]:
    adb("shell", "rm", "-f", "/sdcard/ui.xml", check=False)
    adb("shell", "uiautomator", "dump", "/sdcard/ui.xml", check=False)
    xml = adb("shell", "cat", "/sdcard/ui.xml", check=False)
    if not xml.startswith("<?xml"):
        return []
    (out / "man-hinh.xml").write_text(xml, encoding="utf-8")
    return list(ET.fromstring(xml).iter("node"))


def center(node: ET.Element) -> tuple[str, str]:
    x1, y1, x2, y2 = map(int, re.findall(r"\d+", node.get("bounds", "")))
    return str((x1 + x2) // 2), str((y1 + y2) // 2)


def tap(node: ET.Element) -> None:
    adb("shell", "input", "tap", *center(node))


def press(node: ET.Element, millis: int) -> None:
    x, y = center(node)
    adb("shell", "input", "swipe", x, y, x, y, str(millis))


def shot(out: Path, name: str) -> None:
    with open(out / f"{name}.png", "wb") as f:
        subprocess.run(["adb", "exec-out", "screencap", "-p"], stdout=f, check=False, timeout=60)


def wait(out: Path, wanted: str, seconds: int = 90, helpers: tuple[str, ...] = ()) -> ET.Element:
    """Đợi phần tử có chữ [wanted]; gặp chữ/mô tả trong [helpers] thì bấm (hộp quyền, ngăn chọn tệp)."""
    end = time.time() + seconds
    pressed: set[str] = set()
    while time.time() < end:
        found = nodes(out)
        for n in found:
            if n.get("text") == wanted:
                return n
        for n in found:
            rid = n.get("resource-id", "")
            if "permission_deny" in rid:  # lần hỏi sau là "deny_and_dont_ask_again"
                print("Từ chối quyền thông báo")
                tap(n)
                break
            label = n.get("text") or n.get("content-desc") or ""
            if label == "Để sau":  # hộp "Cho Monika quét cả máy?": bài này chọn ROM bằng tay
                tap(n)
                break
            if label in helpers and label not in pressed:
                pressed.add(label)
                tap(n)
                break
        else:
            if helpers:
                adb("shell", "input", "swipe", "500", "1500", "500", "700", "300", check=False)
        time.sleep(2)
    shot(out, "loi")
    (out / "logcat-pack.txt").write_text(adb("logcat", "-d", check=False), encoding="utf-8")
    raise SystemExit(f"Không thấy “{wanted}” sau {seconds} giây")


def in_picker(out: Path) -> list[ET.Element]:
    """Các phần tử của trình chọn tệp hệ thống đang hiện; rỗng khi nó đã đóng."""
    return [n for n in nodes(out) if n.get("package", "").endswith("documentsui")]


def pick_rom(out: Path) -> None:
    """Chọn ROM trong trình chọn tệp. Cách xếp tệp khác nhau theo bản Android nên thử lần lượt nhiều kiểu bấm."""
    time.sleep(3)  # ngăn chọn tệp còn đang trượt thì tọa độ vừa đọc bị cũ
    as_list = [n for n in in_picker(out) if n.get("content-desc") == "List view"]
    if as_list:
        print("Đổi trình chọn tệp sang dạng danh sách")
        tap(as_list[0])
    for way in ("chạm", "nhấn", "giữ rồi bấm Mở", "bàn phím") * 2:
        time.sleep(3)
        hit = [n for n in in_picker(out) if n.get("text") == ROM_NAME]
        if not hit:
            return
        print(f"Bấm tệp ({way}) tại {hit[-1].get('bounds')}")
        if way == "chạm":
            tap(hit[-1])
        elif way == "nhấn":
            press(hit[-1], 150)
        elif way == "giữ rồi bấm Mở":
            press(hit[-1], 1200)
            time.sleep(2)
            confirm = [n for n in in_picker(out)
                       if (n.get("text") or n.get("content-desc") or "").lower() in ("open", "select")]
            if confirm:
                tap(confirm[0])
        else:  # đưa tiêu điểm xuống danh sách tệp rồi Enter
            adb("shell", "input", "keyevent", "KEYCODE_TAB", "KEYCODE_DPAD_DOWN", "KEYCODE_ENTER")
        shot(out, "chon-tep")


def launch() -> None:
    adb("shell", "monkey", "-p", PKG, "-c", "android.intent.category.LAUNCHER", "1")


def run(apk: str, out: Path) -> None:
    out.mkdir(parents=True, exist_ok=True)
    rom = out / ROM_NAME
    rom.write_bytes(ROM)
    adb("uninstall", PKG, check=False)
    adb("push", str(rom), f"/sdcard/Download/{ROM_NAME}")
    rom.unlink()
    adb("install", apk)
    adb("logcat", "-c", check=False)

    launch()
    wait(out, "Bạn cần tìm bản ROM đúng mã hash")
    shot(out, "1-mo-lan-dau")
    print("ĐẠT: cài mới, mở app là vào thẳng màn ghép")

    tap(wait(out, "Chọn tệp ROM"))
    wait(out, ROM_NAME, helpers=("Show roots", "Downloads"))
    pick_rom(out)
    wait(out, "Đã tìm thấy ROM tương thích")
    shot(out, "2-thay-rom")
    tap(wait(out, "Ghép ngay"))
    wait(out, "Xong rồi")
    shot(out, "3-ghep-xong")
    print("ĐẠT: chọn tệp ROM trong Tải về và ghép xong")

    adb("shell", "am", "force-stop", PKG)
    launch()
    wait(out, "Có trong máy, chưa chơi")  # kệ đầu Trang chủ: game vừa ghép nằm ở đây, luôn trong màn đầu
    shot(out, "4-mo-lai")
    if any(n.get("text") == "Ghép bản Việt hóa" for n in nodes(out)):
        raise SystemExit("Đã ghép xong mà vẫn tự mở màn ghép")
    print("ĐẠT: mở lại vào Trang chủ")
    crash = [line for line in adb("logcat", "-d", check=False).splitlines() if "FATAL EXCEPTION" in line]
    if crash:
        raise SystemExit("App văng: " + crash[0])


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="command", required=True)
    p = sub.add_parser("prepare")
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--patches", type=Path)
    r = sub.add_parser("run")
    r.add_argument("--apk", required=True)
    r.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if args.command == "prepare":
        prepare(args.out, args.patches)
    else:
        run(args.apk, args.out)
    return 0


if __name__ == "__main__":
    sys.exit(main())
