#!/usr/bin/env python3
"""Tạo ROM thử tự viết (không chứa mã hay dữ liệu của ai) để CI chạy thật từng hệ máy.

Mỗi ROM chỉ tô kín màn hình một màu rồi lặp mãi: NDS (màn trên) và Game Boy Color màu xanh lá, các hệ khác màu đỏ.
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


def place(size: int, *parts: tuple[int, bytes]) -> bytes:
    rom = bytearray(size)
    for at, data in parts:
        rom[at:at + len(data)] = data
    return bytes(rom)


def gbc() -> bytes:
    """Xóa bộ nhớ hình rồi đặt màu số 0 của cả tám bảng màu thành xanh lá."""
    code = bytes.fromhex(
        "AF E0 40 21 00 80 01 00 20"  # tắt màn; hl = 0x8000, bc = 0x2000
        "AF 22 0B 78 B1 20 F9"  # xóa hết
        "3E 80 E0 68 06 20"  # bảng màu nền, tự tăng; 32 màu
        "3E E0 E0 69 3E 03 E0 69 05 20 F5"
        "3E 91 E0 40 18 FE"
    )
    rom = bytearray(place(0x8000, (0x100, bytes.fromhex("00 C3 50 01")), (0x134, b"MONIKATHU"), (0x143, b"\x80"), (0x150, code)))
    rom[0x14D] = (-sum(rom[0x134:0x14D]) - 25) & 0xFF
    return bytes(rom)


def nes() -> bytes:
    """Ô hình trống nên chỉ thấy màu nền 0x16 (đỏ)."""
    code = bytes.fromhex(
        "78 D8 A2 FF 9A A9 00 8D 00 20 8D 01 20"
        "2C 02 20 2C 02 20 10 FB 2C 02 20 10 FB"  # chờ hai lần quét
        "A9 3F 8D 06 20 A9 00 8D 06 20 A9 16 8D 07 20"
        "A9 20 8D 06 20 A9 00 8D 06 20 A0 04 A2 00 8D 07 20 E8 D0 FA 88 D0 F7"  # xóa bảng ô
        "8D 05 20 8D 05 20 2C 02 20 10 FB A9 0A 8D 01 20"
    )
    code += b"\x4C" + struct.pack("<H", 0xC000 + len(code))
    prg = place(0x4000, (0, code), (0x3FFA, struct.pack("<3H", 0xC000, 0xC000, 0xC000)))
    return b"NES\x1A\x01\x01".ljust(16, b"\0") + prg + bytes(0x2000)


def pce() -> bytes:
    """Cả 512 màu đều là đỏ; lớp nền bật với bộ nhớ hình trống."""
    registers = {0x05: 0x0080, 0x09: 0x0010, 0x0A: 0x0202, 0x0B: 0x041F, 0x0C: 0x0F02, 0x0D: 0x00EF, 0x0E: 0x0003}
    code = bytes.fromhex(
        "78 D4 D8 A9 FF 53 01 A9 F8 53 02 A2 FF 9A"  # cổng vào ra và RAM
        "9C 00 04 9C 02 04 9C 03 04 A0 02 A2 00"
        "A9 38 8D 04 04 9C 05 04 E8 D0 F5 88 D0 F2"
    )
    for register, value in registers.items():
        code += bytes([0x03, register, 0x13, value & 0xFF, 0x23, value >> 8])
    code += b"\x80\xFE"
    return place(0x8000, (0, code), (0x1FF6, struct.pack("<5H", *[0xE000] * 5)))


def a2600() -> bytes:
    """Tự vẽ từng khung: 3 dòng đồng bộ, 37 dòng trống, 192 dòng màu đỏ, 30 dòng trống."""
    def lines(count: int) -> bytes:
        return bytes([0xA2, count, 0x85, 0x02, 0xCA, 0xD0, 0xFB])

    start = bytes.fromhex("78 D8 A2 FF 9A A9 00 95 00 CA D0 FB")
    frame = (
        bytes.fromhex("A9 02 85 00 85 01") + lines(3) + bytes.fromhex("A9 00 85 00") + lines(37)
        + bytes.fromhex("A9 42 85 09 A9 00 85 01") + lines(192) + bytes.fromhex("A9 02 85 01") + lines(30)
    )
    code = start + frame + b"\x4C" + struct.pack("<H", 0xF000 + len(start))
    return place(0x1000, (0, code), (0xFFA, struct.pack("<3H", 0xF000, 0xF000, 0xF000)))


def a7800() -> bytes:
    """Danh sách hiển thị trống ở mọi dòng nên chỉ thấy màu nền."""
    code = bytes.fromhex("78 D8 A9 07 85 01 A2 FF 9A A9 42 85 20 A9 C1 85 2C A9 00 85 30 A9 40 85 3C")
    code += b"\x4C" + struct.pack("<H", 0xC000 + len(code))
    zones = bytes([0x0F, 0xC2, 0x00]) * 32
    rom = place(0x4000, (0, code), (0x100, zones), (0x3FFA, struct.pack("<3H", 0xC000, 0xC000, 0xC000)))
    header = place(128, (0, b"\x01ATARI7800"), (17, b"MONIKATHU"), (49, struct.pack(">I", len(rom))), (55, b"\x01\x01"), (100, b"ACTUAL CART DATA STARTS HERE"))
    return header + rom


def wsc() -> bytes:
    """Chế độ màu, tắt mọi lớp, màu nền là màu số 0."""
    code = bytes.fromhex("FA B0 80 E6 60 31 C0 8E D8 C7 06 00 FE 00 0F B0 00 E6 01 E6 00 B0 01 E6 14 EB FE")
    rom = bytearray(place(0x10000, (0, code), (0xFFF0, bytes.fromhex("EA 00 00 00 F0 00 00 01 00 00 01 00 04 00"))))
    rom[-2:] = struct.pack("<H", sum(rom[:-2]) & 0xFFFF)
    return bytes(rom)


def ngc() -> bytes:
    """Bật màu nền riêng và đặt màu đó thành đỏ."""
    code = bytes.fromhex("F1 E0 83 02 0F 00 F1 18 81 00 80 68 FE")
    return place(0x10000, (0x1C, struct.pack("<I", 0x200040)), (0x23, b"\x10"), (0x24, b"MONIKATHU"), (0x40, code))


def lnx() -> bytes:
    """Tệp tự chạy kiểu BS93 (không cần BIOS): cả 16 màu đều là đỏ nên bộ nhớ hình có gì cũng ra một màu."""
    at = 0x0200
    code = bytes.fromhex(
        "78 D8 A2 FF 9A 9C F9 FF A2 0F 9E A0 FD A9 0F 9D B0 FD CA 10 F5"
        "A9 9E 8D 00 FD A9 18 8D 01 FD A9 68 8D 08 FD A9 1F 8D 09 FD A9 29 8D 93 FD"  # nhịp dòng và khung
        "9C 94 FD A9 20 8D 95 FD A9 09 8D 92 FD 80 FE"
    )
    return b"\x80\x08" + struct.pack(">2H", at, len(code) + 10) + b"BS93" + code


if __name__ == "__main__":
    out = Path(sys.argv[1])
    # Tên có dấu, có khoảng trắng và nằm trong .zip: đúng những thứ hay làm hỏng đường dẫn trên Windows.
    (out / "Trò chơi thử").mkdir(parents=True, exist_ok=True)
    (out / "Trò chơi thử" / "Đỏ thắm Việt Hóa.gba").write_bytes(gba())
    (out / "Xanh lá.nds").write_bytes(nds())
    with zipfile.ZipFile(out / "Xanh nén.zip", "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("trong/Xanh nén.nds", nds())
    for name, rom in (
        ("Xanh màu.gbc", gbc()), ("Đỏ 8 bit.nes", nes()), ("Đỏ PC Engine.pce", pce()), ("Đỏ 2600.a26", a2600()),
        ("Đỏ 7800.a78", a7800()), ("Đỏ WonderSwan.wsc", wsc()), ("Đỏ Neo Geo.ngc", ngc()), ("Đỏ Lynx.lnx", lnx()),
    ):
        (out / name).write_bytes(rom)
