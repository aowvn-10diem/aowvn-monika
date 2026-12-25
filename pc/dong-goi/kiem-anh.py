#!/usr/bin/env python3
"""Kiểm kết quả tự chạy: đủ game và mỗi ảnh có đúng màu mà ROM thử (tao-rom-thu.py) đã tô. Cần Pillow."""
import csv
import sys
from pathlib import Path

from PIL import Image

out = Path(sys.argv[1])
if not (out / "ket-qua.tsv").is_file():
    sys.exit("LỖI: app không ghi kết quả (không mở được hoặc bị treo)")
rows = list(csv.reader((out / "ket-qua.tsv").read_text(encoding="utf-8").splitlines(), delimiter="\t"))
# Phần màn hình phải đúng màu: NDS chỉ tô màn trên; máy Atari có viền đen quanh hình.
NEED = {"nds": 0.3, "gba": 0.9, "gbc": 0.9, "nes": 0.9, "pce": 0.9, "lynx": 0.9, "a2600": 0.7, "a7800": 0.7, "ws": 0.9, "ngp": 0.9,
        "ps1": 0.9, "dc": 0.9}
signature = (out / "ban-moi.txt").read_text(encoding="utf-8")
print(f"Báo bản mới: {signature}")
transfer = (out / "chuyen-save.txt").read_text(encoding="utf-8")
print(f"Chuyển save: {transfer}")
broken = [r for r in rows if r[1].startswith("Hỏng")]
rows = [r for r in rows if r not in broken]
errors = [] if len(rows) == len(NEED) + 1 else [f"cần {len(NEED) + 1} game, có {len(rows)}"]
for _, title, result, *_ in broken:
    print(f"{title}: {result}")
    if not result.startswith(("Failed(message=Không mở được", "Failed(message=Thiếu tệp đĩa")):
        errors.append(f"{title}: phải báo lỗi")
if signature.startswith("LỖI"):
    errors.append(signature)
if transfer.startswith("LỖI"):
    errors.append(transfer)
if len(broken) != 5:
    errors.append(f"cần 5 game hỏng, có {len(broken)}")
for system, title, result, shot, _ in rows:
    if not (out / shot).is_file():
        errors.append(f"{title}: không có ảnh ({result})")
        continue
    pixels = list(Image.open(out / shot).convert("RGB").getdata())
    channel = 1 if system == "nds" else 0
    # Mỗi lõi có bảng màu riêng nên chỉ đòi một màu trội hẳn, gấp rưỡi hai màu kia: lõi Game Boy giả
    # màn hình máy thật nên đỏ thuần ra (230, 97, 115). Màn trắng, đen hay xám đều không đạt.
    hit = sum(1 for p in pixels if p[channel] > 100 and max(p[i] for i in range(3) if i != channel) * 1.5 < p[channel]) / len(pixels)
    need = NEED[system]
    print(f"{title}: {hit:.0%} điểm ảnh đúng màu, giữa hình {pixels[len(pixels) // 2 + 7]}, {result}")
    if hit < need or result != "Played":
        errors.append(f"{title}: sai màu hoặc không thoát sạch")
print("ĐẠT" if not errors else "LỖI: " + "; ".join(errors))
sys.exit(bool(errors))
