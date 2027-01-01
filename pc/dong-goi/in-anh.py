#!/usr/bin/env python3
"""In ảnh nhỏ vào nhật ký CI để xem ngay: in-anh.py <ảnh.png> <tên>. Ghép phần giữa các dòng "ANH|tên|...|" rồi giải base64 ra .webp.

    in-anh.py --nen: phủ nền xanh lá kín màn hình cho tới khi bị tắt, để kiểm góc bo và bóng đổ.
"""
import base64
import io
import sys

if sys.argv[1] == "--nen":
    import tkinter

    nen = tkinter.Tk()
    nen.overrideredirect(True)
    nen.geometry(f"{nen.winfo_screenwidth()}x{nen.winfo_screenheight()}+0+0")
    nen.configure(bg="#00ff00")
    nen.mainloop()
else:
    from PIL import Image

    anh = Image.open(sys.argv[1]).convert("RGB")
    anh.thumbnail((960, 960))
    ra = io.BytesIO()
    anh.save(ra, "WEBP", quality=60)
    chu = base64.b64encode(ra.getvalue()).decode()
    for i in range(0, len(chu), 3000):
        print(f"ANH|{sys.argv[2]}|{chu[i:i + 3000]}|", flush=True)
