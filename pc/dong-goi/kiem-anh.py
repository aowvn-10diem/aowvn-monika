#!/usr/bin/env python3
"""Kiểm kết quả tự chạy: đủ 3 game và mỗi ảnh có đúng màu mà ROM thử đã tô. Cần Pillow."""
import csv
import sys
from pathlib import Path

from PIL import Image

out = Path(sys.argv[1])
if not (out / "ket-qua.tsv").is_file():
    sys.exit("LỖI: app không ghi kết quả (không mở được hoặc bị treo)")
rows = list(csv.reader((out / "ket-qua.tsv").read_text(encoding="utf-8").splitlines(), delimiter="\t"))
errors = [] if len(rows) == 3 else [f"cần 3 game, có {len(rows)}"]
for system, title, result, shot, _ in rows:
    if not (out / shot).is_file():
        errors.append(f"{title}: không có ảnh ({result})")
        continue
    pixels = list(Image.open(out / shot).convert("RGB").getdata())
    channel = 0 if system == "gba" else 1
    hit = sum(1 for p in pixels if p[channel] > 200 and max(p[i] for i in range(3) if i != channel) < 60) / len(pixels)
    need = 0.9 if system == "gba" else 0.3  # NDS chỉ tô màn trên
    print(f"{title}: {hit:.0%} điểm ảnh đúng màu, {result}")
    if hit < need or result != "Played":
        errors.append(f"{title}: sai màu hoặc không thoát sạch")
print("ĐẠT" if not errors else "LỖI: " + "; ".join(errors))
sys.exit(bool(errors))
