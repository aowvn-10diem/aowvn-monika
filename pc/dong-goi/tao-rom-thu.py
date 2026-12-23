#!/usr/bin/env python3
"""Tạo hai ROM thử tự viết (không chứa mã hay dữ liệu của ai) để CI chạy thật NDS và GBA.

Mỗi ROM chỉ tô kín màn hình một màu rồi lặp mãi: GBA màu đỏ, NDS màu xanh lá (màn trên).
Dùng: tao-rom-thu.py <thư mục ra>
"""
import struct
import sys
import zipfile
from pathlib import Path


def fill(display: int, control: int, vram: int, words: int, colour: int, setup=()):
    """Mã ARM: ghi thanh ghi, tô `words` từ 32 bit ở `vram`, rồi đứng yên. Hằng số nằm sau mã."""
    writes = [*setup, (display, control, 4)]
    code, consts = [], []

    def load(register: int, value: int):
        consts.append(value)
        code.append(("ldr", register, len(consts) - 1))

    for address, value, size in writes:
        load(0, address)
        load(1, value)
        code.append({4: 0xE5801000, 2: 0xE1C010B0, 1: 0xE5C01000}[size])  # str / strh / strb r1,[r0]
    load(0, vram)
    load(1, colour | colour << 16)
    load(2, words)
    code += [0xE4801004, 0xE2522001, 0x1AFFFFFC, 0xEAFFFFFE]  # str r1,[r0],#4 ; subs r2,#1 ; bne ; b .
    out = b""
    for i, op in enumerate(code):
        if isinstance(op, tuple):
            offset = (len(code) + op[2] - i) * 4 - 8
            op = (0xE59F0000 if offset >= 0 else 0xE51F0000) | op[1] << 12 | abs(offset)
        out += struct.pack("<I", op)
    return out + b"".join(struct.pack("<I", c) for c in consts)


def gba() -> bytes:
    header = bytearray(0xC0)
    header[0:4] = struct.pack("<I", 0xEA00002E)  # nhảy qua phần đầu tới 0xC0
    header[0xA0:0xAC] = b"MONIKATHU\0\0\0"
    header[0xB2] = 0x96
    header[0xBD] = (-(sum(header[0xA0:0xBD]) + 0x19)) & 0xFF
    body = fill(0x04000000, 0x0403, 0x06000000, 240 * 160 // 2, 0x001F)
    return (bytes(header) + body).ljust(0x8000, b"\0")


def nds() -> bytes:
    arm9 = fill(0x04000000, 0x00020000, 0x06800000, 256 * 192 // 2, 0x03E0 | 0x8000,
                setup=[(0x04000304, 0x8203, 2), (0x04000240, 0x80, 1)])
    arm7 = struct.pack("<I", 0xEAFFFFFE)
    header = bytearray(0x200)
    header[0:10] = b"MONIKATHU\0"
    header[0x0C:0x10] = b"####"  # mã dành cho phần mềm tự viết
    header[0x20:0x30] = struct.pack("<4I", 0x200, 0x02000000, 0x02000000, len(arm9))
    header[0x30:0x40] = struct.pack("<4I", 0x400, 0x037F8000, 0x037F8000, len(arm7))
    rom = (bytes(header) + arm9).ljust(0x400, b"\0") + arm7
    header[0x80:0x88] = struct.pack("<2I", len(rom), 0x200)
    return (bytes(header) + rom[0x200:]).ljust(0x8000, b"\0")


if __name__ == "__main__":
    out = Path(sys.argv[1])
    # Tên có dấu, có khoảng trắng và nằm trong .zip: đúng những thứ hay làm hỏng đường dẫn trên Windows.
    (out / "Trò chơi thử").mkdir(parents=True, exist_ok=True)
    (out / "Trò chơi thử" / "Đỏ thắm Việt Hóa.gba").write_bytes(gba())
    (out / "Xanh lá.nds").write_bytes(nds())
    with zipfile.ZipFile(out / "Xanh nén.zip", "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("trong/Xanh nén.nds", nds())
