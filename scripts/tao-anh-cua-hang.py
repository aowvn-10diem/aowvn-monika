#!/usr/bin/env python3
"""Dựng icon 512×512 và ảnh bìa 1024×500 cho hồ sơ Google Play từ logo và wordmark có sẵn.

Không dùng tên, ảnh hay nhân vật của game nào. Chạy lại được: `python3 scripts/tao-anh-cua-hang.py`.
Đầu vào: docs/play/anh/nguon-logo-trong-suot.png (logo chữ M nền trong suốt),
app/src/main/res/drawable-nodpi/monika_wordmark_on_dark.webp, phông app/src/main/res/font/manrope.ttf.
Đầu ra: docs/play/anh/icon-512.png, docs/play/anh/anh-bia-1024x500.png (PNG không trong suốt, Play yêu cầu).
"""
import sys
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "docs/play/anh"
LOGO = OUT / "nguon-logo-trong-suot.png"
WORDMARK = ROOT / "app/src/main/res/drawable-nodpi/monika_wordmark_on_dark.webp"
FONT = ROOT / "app/src/main/res/font/manrope.ttf"
# Nền tối của icon app (logo gốc), hai đầu chuyển màu nhẹ.
BG_TOP = (48, 45, 45)
BG_BOTTOM = (30, 30, 32)
TEXT = (236, 232, 228)
TEXT_DIM = (176, 170, 166)
TAGLINE = "Chơi game bạn có, nhiều hệ máy trong một app"
# Không ghi tên hệ máy có nhãn hiệu (Nintendo, Sony…) lên ảnh cửa hàng: dễ bị Play coi là dùng nhãn hiệu người khác.
SYSTEMS = "Máy cầm tay · Máy nhà · Điện thoại đời cũ · Game web"


def background(size):
    w, h = size
    img = Image.new("RGB", size, BG_TOP)
    draw = ImageDraw.Draw(img)
    for y in range(h):
        t = y / max(1, h - 1)
        draw.line([(0, y), (w, y)], fill=tuple(round(a + (b - a) * t) for a, b in zip(BG_TOP, BG_BOTTOM)))
    return img


def paste_fit(base, overlay, box):
    """Dán overlay (RGBA) vừa khung box=(x, y, w, h), giữ tỉ lệ, căn giữa."""
    x, y, w, h = box
    scale = min(w / overlay.width, h / overlay.height)
    fitted = overlay.resize((round(overlay.width * scale), round(overlay.height * scale)), Image.LANCZOS)
    base.paste(fitted, (x + (w - fitted.width) // 2, y + (h - fitted.height) // 2), fitted)


def icon(logo):
    img = background((512, 512))
    paste_fit(img, logo, (64, 64, 384, 384))  # vùng an toàn: Play tự bo góc
    return img


def font(size, weight=700):
    f = ImageFont.truetype(str(FONT), size)
    try:
        f.set_variation_by_axes([weight])
    except (OSError, AttributeError):
        pass
    return f


def feature(wordmark):
    # Wordmark đã có chữ M của logo, nên ảnh bìa chỉ dùng wordmark (không lặp logo).
    img = background((1024, 500))
    scale = 560 / wordmark.width
    mark = wordmark.resize((560, round(wordmark.height * scale)), Image.LANCZOS)
    img.paste(mark, (80, 70), mark)
    draw = ImageDraw.Draw(img)
    draw.text((92, 300), TAGLINE, font=font(38, 700), fill=TEXT)
    draw.text((92, 362), SYSTEMS, font=font(24, 500), fill=TEXT_DIM)
    return img


def main():
    logo = Image.open(LOGO).convert("RGBA")
    wordmark = Image.open(WORDMARK).convert("RGBA")
    OUT.mkdir(parents=True, exist_ok=True)
    icon(logo).save(OUT / "icon-512.png", optimize=True)
    feature(wordmark).save(OUT / "anh-bia-1024x500.png", optimize=True)
    for name in ("icon-512.png", "anh-bia-1024x500.png"):
        im = Image.open(OUT / name)
        print(f"{name}: {im.size[0]}×{im.size[1]} {im.mode} {(OUT / name).stat().st_size // 1024} KB")
    return 0


if __name__ == "__main__":
    sys.exit(main())
