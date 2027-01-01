#!/usr/bin/env python3
"""Dựng icon 512×512 và ảnh bìa 1024×500 cho hồ sơ Google Play từ logo "Mặt cáo là tay cầm".

Không dùng tên, ảnh hay nhân vật của game nào. Chạy lại được: `python3 scripts/tao-anh-cua-hang.py`.
Đầu vào: docs/play/anh/nguon-*.webp (cáo kính lỏng, chữ Monika, hai ảnh nền),
phông app/src/main/res/font/manrope.ttf.
Đầu ra: docs/play/anh/icon-512.png, docs/play/anh/anh-bia-1024x500.png
(nền đặc cả hai; icon là PNG 32-bit, ảnh bìa là PNG 24-bit theo yêu cầu của Play).
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs/play/anh"
FONT = ROOT / "app/src/main/res/font/manrope.ttf"
TEXT = (255, 255, 255)
# Không ghi tên hệ máy có nhãn hiệu (Nintendo, Sony…) lên ảnh cửa hàng: dễ bị Play coi là dùng nhãn hiệu người khác.
TAGLINE = "Chơi game bạn có,\nnhiều hệ máy trong một app"


def source(name, mode="RGBA"):
    return Image.open(OUT / f"nguon-{name}.webp").convert(mode)


def paste_fit(base, overlay, box):
    """Dán overlay (RGBA) vừa khung box=(x, y, w, h), giữ tỉ lệ, căn giữa."""
    x, y, w, h = box
    scale = min(w / overlay.width, h / overlay.height)
    fitted = overlay.resize((round(overlay.width * scale), round(overlay.height * scale)), Image.LANCZOS)
    base.paste(fitted, (x + (w - fitted.width) // 2, y + (h - fitted.height) // 2), fitted)


def icon():
    img = source("nen-icon", "RGB").resize((512, 512), Image.LANCZOS)
    paste_fit(img, source("cao"), (52, 52, 408, 408))  # vùng an toàn: Play tự bo góc
    return img


def font(size, weight=700):
    f = ImageFont.truetype(str(FONT), size)
    try:
        f.set_variation_by_axes([weight])
    except (OSError, AttributeError):
        pass
    return f


def feature():
    # Chữ và cáo cách mép ít nhất 50 px: Play có thể cắt rìa ảnh bìa.
    img = source("nen-bia", "RGB")
    paste_fit(img, source("cao"), (584, 50, 390, 400))
    paste_fit(img, source("chu"), (72, 112, 440, 110))
    ImageDraw.Draw(img).multiline_text((74, 268), TAGLINE, font=font(36, 700), fill=TEXT, spacing=12)
    return img


def main():
    # Play đòi icon PNG 32-bit: có kênh alpha nhưng nền vẫn đặc.
    icon().convert("RGBA").save(OUT / "icon-512.png", optimize=True)
    feature().save(OUT / "anh-bia-1024x500.png", optimize=True)
    for name in ("icon-512.png", "anh-bia-1024x500.png"):
        im = Image.open(OUT / name)
        print(f"{name}: {im.size[0]}×{im.size[1]} {im.mode} {(OUT / name).stat().st_size // 1024} KB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
