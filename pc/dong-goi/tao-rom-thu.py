#!/usr/bin/env python3
"""Tạo ROM thử tự viết (không chứa mã hay dữ liệu của ai) để CI chạy thật từng hệ máy.

Mỗi ROM chỉ tô kín màn hình một màu rồi lặp mãi: NDS màu xanh lá (màn trên), các hệ khác màu đỏ.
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
    """Xóa bộ nhớ hình rồi đặt màu số 0 của cả tám bảng màu thành đỏ."""
    code = bytes.fromhex(
        "AF E0 40 21 00 80 01 00 20"  # tắt màn; hl = 0x8000, bc = 0x2000
        "AF 22 0B 78 B1 20 F9"  # xóa hết
        "3E 80 E0 68 06 20"  # bảng màu nền, tự tăng; 32 màu
        "3E 1F E0 69 AF E0 69 05 20 F6"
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


def mips(order: str, writes, start: int, words: int, colour: int) -> bytes:
    """Mã MIPS: ghi các thanh ghi (địa chỉ, giá trị) rồi tô mãi `words` từ 32 bit từ `start`; words = 0 thì đứng yên."""
    def li(register: int, value: int):
        return [0x3C000000 | register << 16 | value >> 16, 0x34000000 | register << 21 | register << 16 | value & 0xFFFF]

    code = []
    for address, value in writes:
        code += [*li(8, address), *li(9, value), 0xAD090000]  # sw $9, 0($8)
    if words:
        body = [*li(8, start), *li(9, colour), *li(10, words), 0xAD090000, 0x25080004, 0x254AFFFF, 0x1540FFFC, 0]
        code += [*body, 0x10000000 | -(len(body) + 1) & 0xFFFF, 0]
    else:
        code += [0x1000FFFF, 0]
    return struct.pack(f"{order}{len(code)}I", *code)


def iso(files: dict[str, bytes], base: int = 0) -> bytes:
    """Đĩa ISO 9660 tối thiểu, sector 2048 byte; `base` là sector đầu của rãnh."""
    def both(n: int) -> bytes:
        return struct.pack("<I", n) + struct.pack(">I", n)

    def record(name: bytes, at: int, size: int, folder: bool) -> bytes:
        length = 33 + len(name) + (len(name) + 1) % 2
        head = bytes([length, 0]) + both(base + at) + both(size) + bytes([126, 12, 24, 0, 0, 0, 0, 2 if folder else 0, 0, 0, 1, 0, 0, 1, len(name)])
        return (head + name).ljust(length, b"\0")

    at, entries, blocks = 22, b"", b""
    for name, data in files.items():
        entries += record(name.encode() + b";1", at, len(data), False)
        block = data.ljust(-(-len(data) // 2048) * 2048, b"\0")
        blocks, at = blocks + block, at + len(block) // 2048
    root = record(b"\0", 20, 2048, True)
    table = struct.pack("<BBIH", 1, 0, base + 20, 1) + b"\0\0", struct.pack(">BBIH", 1, 0, base + 20, 1) + b"\0\0"
    volume = place(
        2048, (0, b"\x01CD001\x01"), (8, b" " * 32), (40, b"MONIKATHU".ljust(32)), (80, both(at)), (120, b"\1\0\0\1" * 2), (128, b"\0\x08\x08\0"),
        (132, both(10)), (140, struct.pack("<I", base + 18)), (148, struct.pack(">I", base + 19)), (156, root), (881, b"\x01"),
    )
    end = place(2048, (0, b"\xFFCD001\x01"))
    folder = root + record(b"\1", 20, 2048, True) + entries
    return bytes(16 * 2048) + volume + end + table[0].ljust(2048, b"\0") + table[1].ljust(2048, b"\0") + folder.ljust(4096, b"\0") + blocks


def ps1() -> bytes:
    """Đĩa PS1 có một chương trình tô kín bộ nhớ hình 320x240 bằng một lệnh của chip hình."""
    draw, control = 0x1F801810, 0x1F801814
    code = mips("<", [
        (control, 0x00000000), (control, 0x08000001), (control, 0x05000000), (control, 0x06C60260), (control, 0x07040010), (control, 0x03000000),
        (draw, 0x020000FF), (draw, 0x00000000), (draw, 0x01000140),
    ], 0, 0, 0)
    size = 2048
    exe = place(4096, (0, b"PS-X EXE"), (0x10, struct.pack("<4I", 0x80010000, 0, 0x80010000, size)), (0x30, struct.pack("<I", 0x801FFFF0)), (2048, code))
    data = iso({"MONIKA.EXE": exe, "SYSTEM.CNF": b"BOOT = cdrom:\\MONIKA.EXE;1\r\nTCB = 4\r\nEVENT = 10\r\nSTACK = 801FFFF0\r\n"})
    data = data.ljust(300 * 2048, b"\0")
    out = b""
    for i in range(len(data) // 2048):  # sector 2352 byte, Mode 2 Form 1
        second, frame = divmod(i + 150, 75)
        clock = bytes(int(str(n), 16) for n in (second // 60, second % 60, frame))
        out += b"\0" + b"\xFF" * 10 + b"\0" + clock + b"\2" + b"\0\0\x08\0" * 2 + data[i * 2048:(i + 1) * 2048] + bytes(280)
    return out


def n64() -> bytes:
    """Chương trình nằm ngay trong đoạn khởi động: bật màn 320x240 16 bit rồi tô mãi bộ nhớ hình."""
    video = 0xA4400000
    values = (0x3302, 0x100000, 320, 2, 0, 0x03E52239, 0x20D, 0xC15, 0x0C150C15, 0x006C02EC, 0x002501FF, 0x000E0204, 0x200, 0x400)
    code = mips(">", [(video + 4 * i, v) for i, v in enumerate(values)], 0xA0100000, 320 * 240 // 2, 0xF801F801)
    return place(0x200000, (0, struct.pack(">4I", 0x80371240, 0xF, 0x80000400, 0x1444)), (0x20, b"MONIKA THU".ljust(20)), (0x3B, b"NMTE"), (0x40, code))


def dreamcast() -> bytes:
    """Rãnh dữ liệu của đĩa Dreamcast: mã SH-4 trong IP.BIN bật khung hình 640x480 16 bit rồi tô mãi."""
    video = 0xA05F8000
    setup = [(video + 0x40, 0x00FF0000), (video + 0x50, 0), (video + 0x54, 0), (video + 0x5C, 0x177D3F), (video + 0x44, 0x5), (video + 0xE8, 0x160000)]
    code, consts = [], []

    def load(register: int, value: int):
        consts.append(value)
        code.append((register, len(consts) - 1))

    for address, value in setup:
        load(0, address)
        load(1, value)
        code.append(0x2012)  # mov.l r1,@r0
    again = len(code)
    load(0, 0xA5000000)
    load(1, 0xF800F800)
    load(2, 640 * 480 // 2)
    code += [0x2012, 0x7004, 0x4210, 0x8BFB]  # mov.l ; add #4,r0 ; dt r2 ; bf
    code += [0xA000 | (again - len(code) - 2) & 0xFFF, 0x0009]
    code += [0x0009] * (len(code) % 2)
    out = b""
    for i, op in enumerate(code):
        if isinstance(op, tuple):
            op = 0xD000 | op[0] << 8 | (len(code) // 2 + op[1] - i // 2 - 1)
        out += struct.pack("<H", op)
    out += b"".join(struct.pack("<I", c) for c in consts)
    boot = place(
        0x8000, (0, b"SEGA SEGAKATANA SEGA ENTERPRISES0000 GD-ROM1/1  JUE     E000F10 T-00000   V1.00020261224        1ST_READ.BIN    MONIKA          "),
        (0x80, b"MONIKA THU".ljust(128)), (0x300, out),
    )
    disc = iso({"1ST_READ.BIN": out.ljust(2048, b"\0")}, base=45000)
    return (boot + disc[len(boot):]).ljust(600 * 2048, b"\0")


def n3ds() -> bytes:
    """Chương trình .3dsx nhờ dịch vụ màn hình của máy tô kín hai màn, không cần tệp hệ thống."""
    base, code, consts = 0x00100000, [], []

    def store(*values: int):
        for i, value in enumerate(values):  # gói lệnh gửi dịch vụ, nằm ở r4
            consts.append(value)
            code.extend([(0, len(consts) - 1), 0xE5840000 | i * 4])

    call, red = 0xEF000032, 0x010000FF  # SendSyncRequest
    code.append((1, 0))
    consts.append(0)  # địa chỉ tên cổng, điền sau
    code += [0xEF00002D, 0xE1A05001, 0xEE1D4F70, 0xE2844080]  # ConnectToPort ; mov r5,r1 ; r4 = vùng lệnh
    store(0x00010002, 0x20)
    code += [0xE1A00005, call]  # srv: RegisterClient
    store(0x00050100, *struct.unpack("<2I", b"gsp::Gpu"), 8, 0)
    code += [0xE1A00005, call, 0xE594600C]  # srv: GetServiceHandle ; ldr r6,[r4,#12]
    colour = []
    for register in (0x202204, 0x202A04):
        store(0x00010082, register, 4, 0x10002, 0)
        colour.append(len(consts) - 1)
        code += [0xE1A00006, call]  # gsp::Gpu WriteHWRegs
    code += [0xE3A00401, 0xE3A01000, 0xEF00000A, 0xEAFFFFFB]  # ngủ rồi lặp
    end = base + (len(code) + len(consts)) * 4
    consts[0] = end
    for i in colour:
        consts[i] = end + 8
    out = b""
    for i, op in enumerate(code):
        if isinstance(op, tuple):
            op = 0xE59F0000 | op[0] << 12 | (len(code) + op[1] - i) * 4 - 8
        out += struct.pack("<I", op)
    out = (out + struct.pack(f"<{len(consts)}I", *consts) + b"srv:".ljust(8, b"\0") + struct.pack("<I", red)).ljust(4096, b"\0")
    return b"3DSX" + struct.pack("<2H6I", 0x20, 8, 0, 0, len(out), 0, 0, 0) + bytes(24) + out


if __name__ == "__main__":
    out = Path(sys.argv[1])
    # Tên có dấu, có khoảng trắng và nằm trong .zip: đúng những thứ hay làm hỏng đường dẫn trên Windows.
    (out / "Trò chơi thử").mkdir(parents=True, exist_ok=True)
    (out / "Trò chơi thử" / "Đỏ thắm Việt Hóa.gba").write_bytes(gba())
    (out / "Xanh lá.nds").write_bytes(nds())
    with zipfile.ZipFile(out / "Xanh nén.zip", "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("trong/Xanh nén.nds", nds())
    for name, rom in (
        ("Đỏ màu.gbc", gbc()), ("Đỏ 8 bit.nes", nes()), ("Đỏ PC Engine.pce", pce()), ("Đỏ 2600.a26", a2600()),
        ("Đỏ 7800.a78", a7800()), ("Đỏ WonderSwan.wsc", wsc()), ("Đỏ Neo Geo.ngc", ngc()), ("Đỏ Lynx.lnx", lnx()),
        ("Đỏ N64.z64", n64()), ("Đỏ 3DS.3dsx", n3ds()),
    ):
        (out / name).write_bytes(rom)
    disc = out / "Đĩa thử"
    disc.mkdir(exist_ok=True)
    (disc / "Đỏ PS1.bin").write_bytes(ps1())
    (disc / "Đỏ PS1.cue").write_text('FILE "Đỏ PS1.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n', encoding="utf-8")
    (disc / "ranh1.bin").write_bytes(bytes(300 * 2048))
    (disc / "ranh2.raw").write_bytes(bytes(300 * 2352))
    (disc / "ranh3.bin").write_bytes(dreamcast())
    (disc / "Đỏ Dreamcast.gdi").write_text("3\n1 0 4 2048 ranh1.bin 0\n2 450 0 2352 ranh2.raw 0\n3 45000 4 2048 ranh3.bin 0\n", encoding="utf-8")
    # Game hỏng hoặc thiếu tệp: app phải báo lỗi, không được đứng im hay tự đóng.
    broken = out / "Game hỏng"
    broken.mkdir(exist_ok=True)
    (broken / "Hỏng thiếu bin.cue").write_text('FILE "khong-co.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n', encoding="utf-8")
    (broken / "Hỏng thiếu rãnh.gdi").write_text("1\n1 0 4 2048 khong-co.bin 0\n", encoding="utf-8")
    for ext in ("chd", "nes", "z64", "cdi"):
        (broken / f"Hỏng ruột {ext}.{ext}").write_bytes(b"khong phai game " * 64)
