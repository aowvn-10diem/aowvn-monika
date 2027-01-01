#!/usr/bin/env python3
"""#783: chạy lõi Citra trên máy ảo x86_64 có dịch ARM, bản tự dựng đối chứng bản buildbot.

Chỉ dùng trong CI (.github/workflows/citra-emulator.yml). Không chụp màn hình ra tệp và không ghi
tên game: kết quả chỉ gồm số liệu và log đã lọc theo nhãn của app/hệ thống.
"""
import argparse
import hashlib
import json
from pathlib import Path
import re
import struct
import subprocess
import time

ROOT = Path(__file__).resolve().parents[1]
PKG = "com.aow.monika"
DATA = f"/data/data/{PKG}/files"
LIBRARY = "citra_libretro_android.so"
FIRST_FRAME_LIMIT = 300  # giây; dịch ARM chậm hơn máy thật nhiều
WATCH_SECONDS = 75
REQUIRED_SECONDS = 60
# Chỉ các nhãn này được đưa vào bằng chứng; log của lõi có thể chứa tên game nên bỏ.
LOG_TAGS = ("MonikaGame", "DEBUG", "libc", "AndroidRuntime", "ndk_translation", "linker", "libndk_translation")


def adb(*args, binary=False, check=True, timeout=600):
    result = subprocess.run(["adb", *args], capture_output=True, timeout=timeout)
    if check and result.returncode:
        raise SystemExit(f"adb {args[0]} lỗi (mã {result.returncode})")
    return result.stdout if binary else result.stdout.decode("utf-8", "replace")


def shell(command, check=True):
    return adb("shell", command, check=check).strip()


def digest(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def frame_stats(raw):
    """(số màu, hash) của vùng khung game (5%–40% chiều cao) từ `screencap` dạng thô."""
    if len(raw) < 12:
        return 0, ""
    width, height = struct.unpack_from("<II", raw)
    header = len(raw) - width * height * 4
    if width < 24 or height < 24 or header not in (12, 16):
        return 0, ""
    colors, seen = set(), hashlib.sha256()
    top, bottom = height * 5 // 100, height * 40 // 100
    for y in range(24):
        row = top + y * (bottom - top) // 24
        for x in range(24):
            offset = header + (row * width + x * width // 24) * 4
            pixel = raw[offset:offset + 3]
            seen.update(pixel)
            colors.add(bytes(channel & 0xF8 for channel in pixel))
    return len(colors), seen.hexdigest()


def filter_log(text):
    """Giữ dòng `-v tag` của các nhãn được phép."""
    pattern = re.compile(r"^[VDIWEF]/(?:%s)\s*[:(]" % "|".join(map(re.escape, LOG_TAGS)))
    return [line for line in text.splitlines() if pattern.match(line)]


def errors_in(lines):
    marks = ("MonikaGame: error", "Fatal signal", "FATAL EXCEPTION")
    return [line for line in lines if any(mark in line for mark in marks)]


def passed(row):
    return bool(row.get("firstFrameSec") is not None and row.get("aliveSec", 0) >= REQUIRED_SECONDS
                and row.get("coreMapped") and row.get("rendered") and row.get("coreUnchanged")
                and not row.get("errors"))


def verdict(rows):
    """Bản tự dựng là đối tượng thử; buildbot là đối chứng trên cùng máy."""
    source, buildbot = passed(rows["source"]), passed(rows["buildbot"])
    if source:
        return "ĐẠT" if buildbot else "ĐẠT (đối chứng buildbot lỗi, cần xem log)"
    if buildbot:
        return "LỖI: bản tự dựng hỏng, buildbot chạy được"
    return "KHÔNG KẾT LUẬN: máy ảo không chạy được cả bản buildbot"


def game_pid():
    return shell(f"pidof {PKG}:game", check=False).split()


def run_variant(name, library, game, version, out):
    adb("shell", "am", "force-stop", PKG)
    core_dir = f"{DATA}/cores/citra"
    shell(f"rm -rf {core_dir}; mkdir -p {core_dir}")
    adb("push", str(library), f"{core_dir}/{LIBRARY}")
    shell(f"printf %s '{version}' > {core_dir}/version")
    owner = shell(f"stat -c %u /data/data/{PKG}")
    shell(f"chown -R {owner}:{owner} {DATA} && restorecon -R {DATA}")
    adb("logcat", "-c")
    shell(f"am start -W -n {PKG}/vn.aow.monika.runner.RetroActivity --es core citra --es game '{game}' "
          "--es system 'Nintendo 3DS' --es system_id 3ds --es pad n3ds --es title CI")
    row = {"sha256": digest(library), "firstFrameSec": None, "aliveSec": 0,
           "coreMapped": False, "rendered": False, "frames": [], "errors": []}
    started = time.monotonic()
    pid, first = None, None
    while time.monotonic() - started < FIRST_FRAME_LIMIT + WATCH_SECONDS:
        time.sleep(5)
        now = time.monotonic()
        current = game_pid()
        if pid is None:
            pid = current[0] if current else None
        elif pid not in current:
            row["diedAtSec"] = round(now - started)
            break
        lines = filter_log(adb("logcat", "-d", "-v", "tag"))
        if errors_in(lines):
            break
        if pid and not row["coreMapped"]:
            row["coreMapped"] = LIBRARY in shell(f"cat /proc/{pid}/maps", check=False)
        if first is None:
            if any("MonikaGame: loading-dismissed" in line for line in lines):
                first = now
                row["firstFrameSec"] = round(now - started)
            elif now - started > FIRST_FRAME_LIMIT:
                break
            continue
        row["aliveSec"] = round(now - first)
        colors, frame = frame_stats(adb("exec-out", "screencap", binary=True))
        row["frames"].append({"colors": colors, "hash": frame[:12]})
        row["rendered"] = row["rendered"] or colors >= 12
        if now - first >= WATCH_SECONDS:
            break
    lines = filter_log(adb("logcat", "-d", "-v", "tag"))
    row["errors"] = errors_in(lines)[:5]
    row["changingFrames"] = len({f["hash"] for f in row["frames"]})
    installed = shell(f"sha256sum {core_dir}/{LIBRARY}", check=False).split()
    row["coreUnchanged"] = bool(installed) and installed[0] == row["sha256"]
    (out / f"{name}-log.txt").write_text("\n".join(lines[-600:]) + "\n", encoding="utf-8")
    adb("shell", "am", "force-stop", PKG)
    return row


def summary(rows, result):
    lines = [f"## Citra trên máy ảo: {result}", "",
             "| Bản | Khung đầu (giây) | Sống sau khung đầu (giây) | Lõi đã nạp | Có vẽ | Khung khác nhau | Lỗi | SHA256 lõi |",
             "|---|---:|---:|---|---|---:|---:|---|"]
    for name, row in rows.items():
        first = row["firstFrameSec"]
        lines.append("| {} | {} | {} | {} | {} | {} | {} | {} |".format(
            name, "không có" if first is None else first, row["aliveSec"],
            "có" if row["coreMapped"] else "không", "có" if row["rendered"] else "không",
            row["changingFrames"], len(row["errors"]), row["sha256"][:16]))
    return "\n".join(lines) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--source", type=Path, required=True, help="lõi tự dựng (.so)")
    parser.add_argument("--buildbot", type=Path, required=True, help="lõi buildbot (.so)")
    parser.add_argument("--game", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    version = json.loads((ROOT / "config/monika-config.json").read_text(encoding="utf-8"))["cores"]["citra"]["version"]

    adb("root")
    adb("wait-for-device")
    time.sleep(5)
    abis = shell("getprop ro.product.cpu.abilist")
    if "arm64-v8a" not in abis.split(","):
        raise SystemExit(f"Ảnh máy ảo không có dịch ARM64 (abilist={abis})")
    adb("install", "-r", "-g", str(args.apk))
    game = f"{DATA}/ci/monika-3ds{args.game.suffix.lower()}"
    shell(f"mkdir -p {DATA}/ci")
    adb("push", str(args.game), game, timeout=1800)

    rows = {}
    for name, library in (("buildbot", args.buildbot), ("source", args.source)):
        rows[name] = run_variant(name, library, game, version, args.out)
        print(json.dumps({name: {k: v for k, v in rows[name].items() if k not in ("frames", "errors")}}))
    result = verdict(rows)
    text = summary(rows, result)
    (args.out / "summary.json").write_text(json.dumps({"abilist": abis, "result": result, "rows": rows}, indent=2) + "\n")
    (args.out / "summary.md").write_text(text, encoding="utf-8")
    print(text)
    if not result.startswith("ĐẠT"):
        raise SystemExit(1)


if __name__ == "__main__":
    main()
