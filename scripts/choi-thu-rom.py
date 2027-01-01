#!/usr/bin/env python3
"""Tạo game thử TƯƠNG TÁC cho máy ảo Android (choi-thu-android.py). Toàn bộ tự viết, không chứa mã hay dữ liệu của ai.

Bảy hệ ưu tiên (GBA, NDS, PS1, PSP, Java, Flash, web) và ONScripter cùng một kịch bản, đọc kết quả bằng màu:
    ĐỎ = mở lần đầu, chưa có save · XANH LÁ = đã nhận phím/chạm và ghi save · XANH DƯƠNG = mở lại, đọc được save
    VÀNG = cả hai mã cheat cùng chạy liên tục · TÍM = nhận nút B của tay cầm · XANH LƠ = nhận chạm màn dưới (NDS)
Các hệ còn lại chỉ tô kín một màu đỏ (dùng lại pc/dong-goi/tao-rom-thu.py) hoặc mở game mẫu của EasyRPG.

Dùng: choi-thu-rom.py <thư mục ra>
"""
from __future__ import annotations

import importlib.util
import struct
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]
_spec = importlib.util.spec_from_file_location("tao_rom_thu", GOC / "pc/dong-goi/tao-rom-thu.py")
rom = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(rom)

DAU = 0x5A  # byte đánh dấu "đã có save"
CHEAT = (0x55, 0xAA)  # hai mã cheat ghi hai giá trị này; game xóa ngay khi thấy, đủ 3 lần mỗi mã mới đổi màu
LAN = 3


class Ma:
    """Khung chung của hai bộ hợp dịch tí hon: danh sách lệnh, nhãn, hằng số."""

    def __init__(self) -> None:
        self.lenh: list = []
        self.nhan: dict[str, int] = {}

    def __call__(self, *words: int) -> None:
        self.lenh.extend(words)

    def o(self, ten: str) -> None:
        self.nhan[ten] = len(self.lenh)


class Arm(Ma):
    EQ, NE, LT, AL = 0x0, 0x1, 0xB, 0xE

    def __init__(self) -> None:
        super().__init__()
        self.hang: list[int] = []

    def li(self, r: int, v: int) -> None:
        self.hang.append(v & 0xFFFFFFFF)
        self.lenh.append(("li", r, len(self.hang) - 1))

    def b(self, nhan: str, dk: int = AL, goi: bool = False) -> None:
        self.lenh.append(("b", nhan, dk, goi))

    def ldr(self, r: int, n: int, i: int = 0) -> None: self(0xE5900000 | n << 16 | r << 12 | i)
    def str(self, r: int, n: int, i: int = 0) -> None: self(0xE5800000 | n << 16 | r << 12 | i)
    def ldrb(self, r: int, n: int, i: int = 0) -> None: self(0xE5D00000 | n << 16 | r << 12 | i)
    def strb(self, r: int, n: int, i: int = 0) -> None: self(0xE5C00000 | n << 16 | r << 12 | i)
    def ldrh(self, r: int, n: int, i: int = 0) -> None: self(0xE1D000B0 | n << 16 | r << 12 | (i & 0xF0) << 4 | i & 15)
    def strh(self, r: int, n: int, i: int = 0) -> None: self(0xE1C000B0 | n << 16 | r << 12 | (i & 0xF0) << 4 | i & 15)
    def mov(self, r: int, v: int) -> None: self(0xE3A00000 | r << 12 | v)
    def add(self, r: int, n: int, v: int) -> None: self(0xE2800000 | n << 16 | r << 12 | v)
    def cmp(self, n: int, v: int) -> None: self(0xE3500000 | n << 16 | v)
    def tst(self, n: int, v: int) -> None: self(0xE3100000 | n << 16 | v)

    def ghi(self, dia_chi: int, v: int, co: int = 4) -> None:
        self.li(0, dia_chi)
        self.li(1, v)
        {4: self.str, 2: self.strh, 1: self.strb}[co](1, 0)

    def xong(self) -> bytes:
        ra = b""
        for i, op in enumerate(self.lenh):
            if isinstance(op, tuple) and op[0] == "li":
                xa = (len(self.lenh) + op[2] - i) * 4 - 8
                op = (0xE59F0000 if xa >= 0 else 0xE51F0000) | op[1] << 12 | abs(xa)
            elif isinstance(op, tuple):
                op = op[2] << 28 | (0x0B000000 if op[3] else 0x0A000000) | (self.nhan[op[1]] - i - 2) & 0xFFFFFF
            ra += struct.pack("<I", op)
        return ra + b"".join(struct.pack("<I", v) for v in self.hang)


class Mips(Ma):
    """Mỗi lệnh nhảy và lệnh đọc đều kèm một lệnh trống vì R3000 (PS1) có khe trễ."""
    ZERO, T0, T1, T2, S0, S1, S2, S3, S4, S5, RA = 0, 8, 9, 10, 16, 17, 18, 19, 20, 21, 31

    def li(self, r: int, v: int) -> None: self(0x3C000000 | r << 16 | v >> 16 & 0xFFFF, 0x34000000 | r << 21 | r << 16 | v & 0xFFFF)
    def la(self, r: int, nhan: str) -> None: self.lenh += [("hi", r, nhan), ("lo", r, nhan)]
    def move(self, r: int, s: int) -> None: self(s << 21 | r << 11 | 0x25)
    def addiu(self, r: int, s: int, v: int) -> None: self(0x24000000 | s << 21 | r << 16 | v & 0xFFFF)
    def andi(self, r: int, s: int, v: int) -> None: self(0x30000000 | s << 21 | r << 16 | v)
    def lw(self, r: int, b: int, i: int = 0) -> None: self(0x8C000000 | b << 21 | r << 16 | i, 0)
    def lbu(self, r: int, b: int, i: int = 0) -> None: self(0x90000000 | b << 21 | r << 16 | i, 0)
    def sw(self, r: int, b: int, i: int = 0) -> None: self(0xAC000000 | b << 21 | r << 16 | i)
    def sb(self, r: int, b: int, i: int = 0) -> None: self(0xA0000000 | b << 21 | r << 16 | i)
    def slti(self, r: int, s: int, v: int) -> None: self(0x28000000 | s << 21 | r << 16 | v)
    def beq(self, a: int, b: int, nhan: str) -> None: self.lenh += [("nhay", 0x10000000 | a << 21 | b << 16, nhan), 0]
    def bne(self, a: int, b: int, nhan: str) -> None: self.lenh += [("nhay", 0x14000000 | a << 21 | b << 16, nhan), 0]
    def bltz(self, a: int, nhan: str) -> None: self.lenh += [("nhay", 0x04000000 | a << 21, nhan), 0]
    def jal(self, nhan: str) -> None: self.lenh += [("jal", nhan), 0]

    def chuoi(self, ten: str, data: bytes) -> None:
        self.o(ten)
        data = data.ljust((len(data) + 4) // 4 * 4, b"\0")
        self(*struct.unpack(f"<{len(data) // 4}I", data))

    def xong(self, goc: int) -> bytes:
        def dc(nhan: str) -> int: return goc + self.nhan[nhan] * 4
        ra = []
        for i, op in enumerate(self.lenh):
            if isinstance(op, tuple):
                if op[0] == "nhay": op = op[1] | (self.nhan[op[2]] - i - 1) & 0xFFFF
                elif op[0] == "jal": op = 0x0C000000 | dc(op[1]) >> 2 & 0x3FFFFFF
                elif op[0] == "hi": op = 0x3C000000 | op[1] << 16 | dc(op[2]) >> 16
                elif op[0] == "lo": op = 0x34000000 | op[1] << 21 | op[1] << 16 | dc(op[2]) & 0xFFFF
            ra.append(op)
        return struct.pack(f"<{len(ra)}I", *ra)


# ---- GBA và NDS ----

DO, LA, DUONG, VANG, TIM, LO = (c | c << 16 for c in (0x001F, 0x03E0, 0x7C00, 0x03FF, 0x7C1F, 0x7FE0))  # BGR555


def _cheat(a: Arm, buoc: int) -> None:
    """r9 = hai ô nhớ của mã cheat, r10/r11 = số lần thấy từng mã."""
    for i, (gia_tri, dem) in enumerate(zip(CHEAT, (10, 11))):
        a.ldrb(1, 9, i * buoc)
        a.cmp(1, gia_tri)
        a.b(f"khong-{i}", a.NE)
        a.mov(1, 0)
        a.strb(1, 9, i * buoc)
        a.add(dem, dem, 1)
        a.o(f"khong-{i}")
    for dem in (10, 11):
        a.cmp(dem, LAN)
        a.b("chua-du", a.LT)
    a.li(4, VANG)
    a.o("chua-du")


def _to(a: Arm, vram: int, diem: int) -> None:
    a.li(0, vram)
    a.li(2, diem // 2)
    a.o("to")
    a(0xE4804004, 0xE2522001)  # str r4,[r0],#4 ; subs r2,#1
    a.b("to", a.NE)


def gba() -> bytes:
    a = Arm()
    a.ghi(0x04000000, 0x0403)
    a.li(8, 0x0E000000)
    a.li(9, 0x0200A000)
    a.mov(10, 0)
    a.mov(11, 0)
    a.str(10, 9)
    a.li(4, DO)
    a.ldrb(1, 8)
    a.cmp(1, DAU)
    a.b("lap", a.NE)
    a.li(4, DUONG)
    a.o("lap")
    _to(a, 0x06000000, 240 * 160)
    _cheat(a, 1)
    a.li(0, 0x04000130)
    a.ldrh(1, 0)
    a.tst(1, 1)  # nút A
    a.b("khong-a", a.NE)
    a.li(4, LA)
    a.mov(1, DAU)
    a.strb(1, 8)
    a.o("khong-a")
    a.ldrh(1, 0)
    a.tst(1, 2)  # nút B
    a.b("lap", a.NE)
    a.li(4, TIM)
    a.b("lap")
    return rom.gba(a.xong())


def nds() -> bytes:
    a = Arm()
    a.b("dau")
    a.o("gui")  # gửi r2 qua cổng nối tiếp của thẻ, r1 = điều khiển, trả về r2
    a.strh(1, 0)
    a.strh(2, 0, 2)
    a.o("cho")
    a.ldrh(3, 0)
    a.tst(3, 0x80)
    a.b("cho", a.NE)
    a.ldrh(2, 0, 2)
    a(0xE12FFF1E)  # bx lr
    a.o("lenh-ghi")  # cho phép ghi rồi ghi DAU vào địa chỉ 0; r12 giữ chỗ quay về
    a(0xE1A0C00E)
    a.li(0, 0x040001A0)
    for nhom in ((0x06,), (0x02, 0, 0, DAU)):
        for i, v in enumerate(nhom):
            a.mov(2, v)
            a.li(1, 0xA000 if i == len(nhom) - 1 else 0xA040)
            a.b("gui", goi=True)
    a(0xE12FFF1C)  # bx r12
    a.o("dau")
    a.ghi(0x04000304, 0x8203, 2)
    a.ghi(0x04000240, 0x80, 1)
    a.ghi(0x04000000, 0x00020000)
    a.ghi(0x04001000, 0x00010000)  # màn dưới chỉ có màu nền trắng
    a.ghi(0x05000400, 0x7FFF, 2)
    a.li(9, 0x0200A000)
    a.li(5, 0x0200B000)  # ARM7 chép trạng thái bút chạm vào đây
    a.mov(10, 0)
    a.mov(11, 0)
    a.str(10, 9)
    a.str(10, 9, 4)
    a.mov(1, 0xFF)
    a.str(1, 5)
    a.li(0, 0x040001A0)
    a.ldrh(1, 0, 0x64)
    a(0xE3C11B02)  # ARM9 giữ khe thẻ DS
    a.strh(1, 0, 0x64)
    for i, v in enumerate((0x03, 0, 0, 0)):
        a.mov(2, v)
        a.li(1, 0xA000 if i == 3 else 0xA040)
        a.b("gui", goi=True)
    a.li(4, DO | 0x80008000)
    a(0xE20220FF)  # and r2,#255
    a.cmp(2, DAU)
    a.b("lap", a.NE)
    a.li(4, DUONG | 0x80008000)
    a.o("lap")
    _to(a, 0x06800000, 256 * 192)
    _cheat(a, 4)
    a.ldrh(1, 5)
    a.tst(1, 0x40)  # bit 6 = 0 khi bút đang chạm
    a.b("khong-cham", a.NE)
    a.li(4, LO | 0x80008000)
    a.o("khong-cham")
    a.li(0, 0x04000130)
    a.ldrh(1, 0)
    a.tst(1, 1)
    a.b("lap", a.NE)
    a.li(4, LA | 0x80008000)
    a.b("lenh-ghi", goi=True)
    a.b("lap")
    b = Arm()  # ARM7, nằm ở 0x037F8000
    b.b("dau")
    # Ngắt mỗi khung hình: lõi melonDS chỉ chạy mã cheat lúc ARM7 nhận ngắt này, game thật nào cũng bật.
    b.li(0, 0x04000214)
    b.mov(1, 1)
    b.str(1, 0)
    b(0xE12FFF1E)  # bx lr, về BIOS
    b.o("dau")
    b.ghi(0x0380FFFC, 0x037F8004)
    b.ghi(0x04000004, 0x0008, 2)
    b.ghi(0x04000210, 1)
    b.ghi(0x04000208, 1)
    b(0xE321F01F)  # msr cpsr_c, #0x1F: cho phép ngắt
    b.li(0, 0x04000130)
    b.li(5, 0x0200B000)
    b.o("lap")
    b.ldrh(1, 0, 6)
    b.strh(1, 5)
    b.b("lap")
    return rom.nds(True, a.xong(), b.xong())


# ---- PS1 ----

def ps1() -> bytes:
    m = Mips()
    Z, T0, T1, S0, S1, S2, S3, S4, S5 = m.ZERO, m.T0, m.T1, m.S0, m.S1, m.S2, m.S3, m.S4, m.S5
    A0, A1, A2, A3, V0 = 4, 5, 6, 7, 2

    def bios(bang: int, so: int) -> None:
        m.li(m.T2, bang)
        m(m.T2 << 21 | m.RA << 11 | 9, 0x24000000 | T1 << 16 | so)  # jalr t2 ; (khe trễ) t1 = số hàm

    def mo(che_do: int) -> None:
        m.la(A0, "ten")
        m.li(A1, che_do)
        bios(0xB0, 0x32)

    m.li(S0, 0x1F801810)
    for v in (0x00000000, 0x08000001, 0x05000000, 0x06C60260, 0x07040010, 0x03000000):
        m.li(T1, v)
        m.sw(T1, S0, 4)
    # Tay cầm và thẻ nhớ qua các hàm BIOS mà lõi tự làm lại, không cần tệp BIOS.
    m.la(A0, "dem")
    m.li(A1, 34)
    m.la(A2, "dem2")
    m.li(A3, 34)
    bios(0xB0, 0x12)
    bios(0xB0, 0x13)
    m.li(A0, 0)
    bios(0xB0, 0x5B)
    m.li(A0, 1)
    bios(0xB0, 0x4A)
    bios(0xB0, 0x4B)
    bios(0xA0, 0x70)
    m.li(S1, 0x0000FF)  # đỏ, BBGGRR
    mo(1)
    m.bltz(V0, "chua-co")
    m.move(A0, V0)
    bios(0xB0, 0x36)
    m.li(S1, 0xFF0000)
    m.o("chua-co")
    m.li(S2, 0x80100000)
    m.sw(Z, S2)
    m.li(S3, 0)
    m.li(S4, 0)
    m.la(S5, "dem")
    m.o("lap")
    m.li(T1, 0x02000000)
    m(T1 << 21 | S1 << 16 | T1 << 11 | 0x25)  # or t1,t1,s1
    m.sw(T1, S0)
    m.sw(Z, S0)
    m.li(T1, 0x01000140)
    m.sw(T1, S0)
    m.li(T0, 60000)
    m.o("nghi")
    m.addiu(T0, T0, -1)
    m.bne(T0, Z, "nghi")
    for i, (gia_tri, dem) in enumerate(zip(CHEAT, (S3, S4))):
        m.lbu(T0, S2, i * 2)
        m.li(T1, gia_tri)
        m.bne(T0, T1, f"khong-{i}")
        m.sb(Z, S2, i * 2)
        m.addiu(dem, dem, 1)
        m.o(f"khong-{i}")
    for dem in (S3, S4):
        m.slti(T0, dem, LAN)
        m.bne(T0, Z, "chua-du")
    m.li(S1, 0x00FFFF)
    m.o("chua-du")
    m.lbu(T0, S5)  # 0 = tay cầm trả lời
    m.bne(T0, Z, "lap")
    m.lbu(T0, S5, 1)
    m.beq(T0, Z, "lap")  # chưa đọc lần nào
    m.lbu(T0, S5, 3)
    m.andi(T0, T0, 0x40)  # nút ×
    m.bne(T0, Z, "lap")
    m.li(T0, 0x00FF00)
    m.beq(S1, T0, "lap")
    m.move(S1, T0)
    mo(0x00010200)  # tạo tệp một khối
    m.bltz(V0, "lap")
    m.move(A0, V0)
    bios(0xB0, 0x36)
    mo(2)
    m.bltz(V0, "lap")
    m.move(S5 + 1, V0)
    m.move(A0, V0)
    m.la(A1, "ten")
    m.li(A2, 128)
    bios(0xB0, 0x35)
    m.move(A0, S5 + 1)
    bios(0xB0, 0x36)
    m.beq(Z, Z, "lap")
    m.chuoi("ten", b"bu00:MONIKATHU")
    m.o("dem")
    m(0x000000FF, *[0] * 31)
    m.o("dem2")
    m(0x000000FF, *[0] * 63)
    return rom.ps1(m.xong(0x80010000))


# ---- PSP ----

# Mã số công khai của các hàm hệ thống (NID), lõi PPSSPP tự làm các hàm này.
HAM = {
    "sceDisplay": {"SetMode": 0x0E20F177, "SetFrameBuf": 0x289D82FE, "WaitVblankStart": 0x984C27E7},
    "sceCtrl": {"PeekBufferPositive": 0x3A622550},
    "IoFileMgrForUser": {"Open": 0x109F50BC, "Write": 0x42EC03AC, "Close": 0x810C4BC3, "Mkdir": 0x06A70004},
}


def _sfo(**muc: str | int) -> bytes:
    khoa, du_lieu, bang = b"", b"", b""
    for ten, v in sorted(muc.items()):
        data = struct.pack("<I", v) if isinstance(v, int) else v.encode() + b"\0"
        day = data.ljust(-(-len(data) // 4) * 4, b"\0")
        bang += struct.pack("<2H3I", len(khoa), 0x0404 if isinstance(v, int) else 0x0204, len(data), len(day), len(du_lieu))
        khoa += ten.encode() + b"\0"
        du_lieu += day
    khoa = khoa.ljust(-(-len(khoa) // 4) * 4, b"\0")
    return struct.pack("<4s4I", b"\0PSF", 0x101, 20 + len(bang), 20 + len(bang) + len(khoa), len(muc)) + bang + khoa + du_lieu


def _iso(tep: dict[str, bytes]) -> bytes:
    """ISO 9660 có thư mục con (bản trong tao-rom-thu.py chỉ có tệp ở gốc)."""
    def hai(n: int) -> bytes: return struct.pack("<I", n) + struct.pack(">I", n)

    def muc(ten: bytes, o: int, co: int, thu_muc: bool) -> bytes:
        dai = 33 + len(ten) + (len(ten) + 1) % 2
        return (bytes([dai, 0]) + hai(o) + hai(co) + bytes([126, 12, 24, 0, 0, 0, 0, 2 if thu_muc else 0, 0, 0, 1, 0, 0, 1, len(ten)]) + ten).ljust(dai, b"\0")

    thu_muc = sorted({""} | {"/".join(p.split("/")[:i]) for p in tep for i in range(1, p.count("/") + 1)}, key=lambda p: (p.count("/") if p else -1, p))
    o_thu_muc = {p: 20 + i for i, p in enumerate(thu_muc)}
    o, khoi, o_tep = 20 + len(thu_muc), b"", {}
    for p, data in tep.items():
        o_tep[p] = o
        khoi += data.ljust(-(-len(data) // 2048) * 2048, b"\0")
        o += -(-len(data) // 2048)
    ra = b""
    for p in thu_muc:
        cha = p.rpartition("/")[0]
        con = [(x.rpartition("/")[2].encode(), o_thu_muc[x], 2048, True) for x in thu_muc if x and x.rpartition("/")[0] == p]
        con += [(x.rpartition("/")[2].encode(), o_tep[x], len(tep[x]), False) for x in tep if x.rpartition("/")[0] == p]
        ra += (muc(b"\0", o_thu_muc[p], 2048, True) + muc(b"\1", o_thu_muc[cha], 2048, True) + b"".join(muc(*c) for c in sorted(con))).ljust(2048, b"\0")
    duong = b"".join(
        struct.pack("<BBIH", max(1, len(p.rpartition("/")[2])), 0, o_thu_muc[p], thu_muc.index(p.rpartition("/")[0]) + 1)
        + (p.rpartition("/")[2].encode() or b"\0").ljust(max(1, len(p.rpartition("/")[2])) + len(p.rpartition("/")[2]) % 2 + (0 if p else 1), b"\0")
        for p in thu_muc)
    dau = rom.place(
        2048, (0, b"\x01CD001\x01"), (8, b"PSP GAME".ljust(32)), (40, b"MONIKATHU".ljust(32)), (80, hai(o)), (120, b"\1\0\0\1" * 2), (128, b"\0\x08\x08\0"),
        (132, hai(len(duong))), (140, struct.pack("<I", 18)), (148, struct.pack(">I", 19)), (156, muc(b"\0", 20, 2048, True)), (881, b"\x01"))
    return bytes(16 * 2048) + dau + rom.place(2048, (0, b"\xFFCD001\x01")) + duong.ljust(2048, b"\0") + bytes(2048) + ra + khoi


def psp() -> bytes:
    goc = 0x08804000
    m = Mips()
    Z, T0, T1, S0, S1, S2, S3, S4 = m.ZERO, m.T0, m.T1, m.S0, m.S1, m.S2, m.S3, m.S4
    A0, A1, A2, A3, V0 = 4, 5, 6, 7, 2
    m.li(A0, 0), m.li(A1, 480), m.li(A2, 272)
    m.jal("SetMode")
    m.li(S0, 0x44000000)
    m.li(S1, 0xFF0000FF)  # đỏ, AABBGGRR
    m.la(A0, "tep"), m.li(A1, 1), m.li(A2, 0)
    m.jal("Open")
    m.bltz(V0, "chua-co")
    m.move(A0, V0)
    m.jal("Close")
    m.li(S1, 0xFFFF0000)
    m.o("chua-co")
    m.li(S2, 0x08900000)
    m.sw(Z, S2), m.sw(Z, S2, 4)
    m.li(S3, 0), m.li(S4, 0)
    m.o("lap")
    m.move(T0, S0)
    m.li(T1, 512 * 272)
    m.o("to")
    m.sw(S1, T0)
    m.addiu(T0, T0, 4)
    m.addiu(T1, T1, -1)
    m.bne(T1, Z, "to")
    m.li(A0, 0x04000000), m.li(A1, 512), m.li(A2, 3), m.li(A3, 1)
    m.jal("SetFrameBuf")
    m.jal("WaitVblankStart")
    for i, (gia_tri, dem) in enumerate(zip(CHEAT, (S3, S4))):
        m.lw(T0, S2, i * 4)
        m.li(T1, gia_tri)
        m.bne(T0, T1, f"khong-{i}")
        m.sw(Z, S2, i * 4)
        m.addiu(dem, dem, 1)
        m.o(f"khong-{i}")
    for dem in (S3, S4):
        m.slti(T0, dem, LAN)
        m.bne(T0, Z, "chua-du")
    m.li(S1, 0xFF00FFFF)
    m.o("chua-du")
    m.la(A0, "phim"), m.li(A1, 1)
    m.jal("PeekBufferPositive")
    m.la(T0, "phim")
    m.lw(T0, T0, 4)
    m.andi(T0, T0, 0x4000)  # nút ×
    m.beq(T0, Z, "lap")
    m.li(T0, 0xFF00FF00)
    m.beq(S1, T0, "lap")
    m.move(S1, T0)
    for thu_muc in ("psp", "kho", "save"):
        m.la(A0, thu_muc), m.li(A1, 0o777)
        m.jal("Mkdir")
    m.la(A0, "tep"), m.li(A1, 0x0602), m.li(A2, 0o777)
    m.jal("Open")
    m.bltz(V0, "lap")
    m.move(S4 + 1, V0)
    m.move(A0, V0), m.la(A1, "tep"), m.li(A2, 16)
    m.jal("Write")
    m.move(A0, S4 + 1)
    m.jal("Close")
    m.beq(Z, Z, "lap")
    save = b"ms0:/PSP/SAVEDATA/MONI00001DATA"
    for ten, chu in (("psp", save[:8]), ("kho", save[:17]), ("save", save), ("tep", save + b"/DATA.BIN")):
        m.chuoi(ten, chu)
    m.o("phim")
    m(0, 0, 0, 0)
    for thu_vien, ham in HAM.items():
        m.chuoi("ten-" + thu_vien, thu_vien.encode())
        m.o("nid-" + thu_vien)
        m(*ham.values())
        for ten in ham:
            m.o(ten)
            m(0x03E00008, 0)  # jr ra ; lõi thay bằng lệnh gọi hệ thống lúc nạp
    def dc(nhan: str) -> int: return goc + m.nhan[nhan] * 4
    ma = m.xong(goc)
    o_bang = len(ma)
    bang = b"".join(struct.pack("<IHHBBHII", dc("ten-" + t), 0, 0x4001, 5, 0, len(h), dc("nid-" + t), dc(next(iter(h)))) for t, h in HAM.items())
    o_module = o_bang + len(bang)
    module = struct.pack("<HH28s5I", 0, 0x0101, b"MonikaThu", goc + 0x8000, goc + o_bang, goc + o_bang, goc + o_bang, goc + o_module)
    than = ma + bang + module
    elf = struct.pack("<16s2H5I6H", b"\x7FELF\1\1\1", 2, 8, 1, goc, 52, 0, 0x10A23001, 52, 32, 1, 40, 0, 0)
    elf += struct.pack("<8I", 1, 0x1000, goc, 0x1000 + o_module, len(than), len(than), 7, 16)
    elf = elf.ljust(0x1000, b"\0") + than
    sfo = _sfo(BOOTABLE=1, CATEGORY="UG", DISC_ID="MONI00001", DISC_VERSION="1.00", PSP_SYSTEM_VER="6.60", TITLE="Monika thu")
    return _iso({"UMD_DATA.BIN": b"MONI-00001|0000000000000001|0001|G".ljust(48), "PSP_GAME/PARAM.SFO": sfo, "PSP_GAME/SYSDIR/EBOOT.BIN": elf})


# ---- Máy bốn nút đời cũ mà bản Windows không có: chỉ tô một màu đỏ ----

def snes() -> bytes:
    code = bytes.fromhex("78 D8 A9 80 8D 00 21 9C 2C 21 9C 2D 21 9C 30 21 9C 31 21 9C 21 21 A9 1F 8D 22 21 9C 22 21 A9 0F 8D 00 21 80 FE")
    dau = b"MONIKA THU".ljust(21) + bytes([0x20, 0, 5, 0, 1, 0, 0]) + struct.pack("<2H", 0xFFFF, 0)
    ra = bytearray(rom.place(0x8000, (0, code), (0x7FC0, dau), (0x7FFC, struct.pack("<H", 0x8000))))
    tong = sum(ra) & 0xFFFF
    ra[0x7FDC:0x7FE0] = struct.pack("<2H", tong ^ 0xFFFF, tong)
    return bytes(ra)


def genesis() -> bytes:
    code = bytes.fromhex(
        "46FC2700 1039 00A10001 0200000F 670A 23FC 53454741 00A14000"  # khóa ngắt; máy đời sau đòi chữ nhận dạng
        "41F9 00C00004")
    for v in (0x8004, 0x8144, 0x8230, 0x8407, 0x8700, 0x8B00, 0x8C81, 0x8D3F, 0x8F02, 0x9001):
        code += b"\x30\xBC" + struct.pack(">H", v)  # move.w #v,(a0)
    code += bytes.fromhex("20BC C0000000 33FC 000E 00C00000 60FE")
    dau = b"SEGA MEGA DRIVE (C)MONI 2027.JAN" + b"MONIKA THU".ljust(48) * 2 + b"GM 00000000-00" + b"\0\0" + b"J".ljust(16)
    dau += struct.pack(">4I", 0, 0x1FFFF, 0xFF0000, 0xFFFFFF) + b" " * 64 + b"JUE".ljust(16)
    return rom.place(0x20000, (0, struct.pack(">64I", 0xFFFE00, *[0x200] * 63)), (0x100, dau), (0x200, code))


def sms(gg: bool = False) -> bytes:
    """Cả 32 màu đều đỏ, bộ nhớ hình trống."""
    thanh_ghi = bytes.fromhex("04 80 20 81 FF 82 FF 83 FF 84 FF 85 FB 86 00 87 00 88 00 89 FF 8A")
    code = bytes.fromhex("F3 ED56 31 F0 DF 21 40 00 06 16 0E BF ED B3")  # gửi các thanh ghi
    code += bytes.fromhex("AF D3 BF 3E 40 D3 BF 01 00 40 AF D3 BE 0B 78 B1 20 F8")  # xóa bộ nhớ hình
    code += bytes.fromhex("AF D3 BF 3E C0 D3 BF 06 20")
    code += bytes.fromhex("3E 0F D3 BE AF D3 BE 10 F7" if gg else "3E 03 D3 BE 10 FA")
    code += bytes.fromhex("3E 60 D3 BF 3E 81 D3 BF 18 FE")
    dau = b"TMR SEGA" + bytes(6) + bytes([0, 0x6C if gg else 0x4C])
    # Mã dài hơn 0x40 byte nên bảng thanh ghi nằm sau mã.
    code = code.replace(bytes.fromhex("21 40 00"), b"\x21" + struct.pack("<H", 0x100))
    return rom.place(0x8000, (0, code), (0x100, thanh_ghi), (0x7FF0, dau))


def n64() -> bytes:
    """Chương trình nằm ngay trong đoạn khởi động: bật màn 320x240 16 bit rồi tô mãi bộ nhớ hình."""
    video = 0xA4400000
    values = (0x3302, 0x100000, 320, 2, 0, 0x03E52239, 0x20D, 0xC15, 0x0C150C15, 0x006C02EC, 0x002501FF, 0x000E0204, 0x200, 0x400)
    code = rom.mips(">", [(video + 4 * i, v) for i, v in enumerate(values)], 0xA0100000, 320 * 240 // 2, 0xF801F801)
    return rom.place(0x200000, (0, struct.pack(">4I", 0x80371240, 0xF, 0x80000400, 0x1444)), (0x20, b"MONIKA THU".ljust(20)), (0x3B, b"NMTE"), (0x40, code))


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


# ---- Flash ----

def flash() -> bytes:
    """SWF 6: ba khung đỏ, xanh lá, xanh dương; một nút vô hình phủ kín màn. Save nằm trong SharedObject."""
    rong, cao = 320 * 20, 240 * 20

    def tag(so: int, data: bytes = b"") -> bytes:
        return struct.pack("<H", so << 6 | 0x3F) + struct.pack("<I", len(data)) + data

    def bits(*muc: tuple[int, int]) -> bytes:
        chuoi = "".join(format(v & (1 << n) - 1, f"0{n}b") for v, n in muc)
        return int(chuoi.ljust(-(-len(chuoi) // 8) * 8, "0"), 2).to_bytes(-(-len(chuoi) // 8), "big")

    khung = bits((15, 5), (0, 15), (rong, 15), (0, 15), (cao, 15))

    def hinh(ma: int, mau: bytes) -> bytes:
        canh = [(1, 1), (1, 1), (13, 4)]  # cạnh thẳng, 15 bit mỗi trục
        duong = []
        for dx, dy in ((rong, 0), (0, cao), (-rong, 0), (0, -cao)):
            duong += [*canh, (0, 1), (1 if dy else 0, 1), (dy or dx, 15)]
        return tag(2, struct.pack("<H", ma) + khung + b"\1\0" + mau + b"\0" + b"\x10"
                   + bits((0, 1), (0b00101, 5), (1, 5), (0, 1), (0, 1), (1, 1), *duong, (0, 6)))

    def day(*chu: str | int) -> bytes:
        data = b"".join(b"\7" + struct.pack("<I", c) if isinstance(c, int) else b"\0" + c.encode() + b"\0" for c in chu)
        return b"\x96" + struct.pack("<H", len(data)) + data

    def khung_so(n: int) -> bytes: return b"\x81" + struct.pack("<2H", 2, n) + b"\x07"  # gotoAndStop

    so = day("aow", 1, "SharedObject") + b"\x1C" + day("getLocal") + b"\x52"  # SharedObject.getLocal("aow")
    doc = day("so") + so + b"\x1D" + day("so") + b"\x1C" + day("data") + b"\x4E" + day("v") + b"\x4E"  # so.data.v
    nhay = day(1) + b"\x49\x12"  # bằng 1? phủ định
    roi = khung_so(2)
    mo_dau = b"\x07" + doc + nhay + b"\x9D" + struct.pack("<2H", 2, len(roi)) + roi + b"\0"
    bam = day("so") + b"\x1C" + day("data") + b"\x4E" + day("v", 1) + b"\x4F"  # so.data.v = 1
    bam += day(0, "so") + b"\x1C" + day("flush") + b"\x52\x17" + khung_so(1) + b"\0"
    nut = struct.pack("<H", 9) + b"\x08" + struct.pack("<2H", 1, 1) + b"\0" + b"\0" + bam  # vùng bấm = hình 1
    dat = lambda ma, sau, doi=False: tag(26, bytes([0x03 if doi else 0x02]) + struct.pack("<2H", sau, ma))
    than = khung + b"\0\x0C" + struct.pack("<H", 3) + tag(9, b"\0\0\0")
    than += hinh(1, b"\xFF\0\0") + hinh(2, b"\0\xFF\0") + hinh(3, b"\0\0\xFF") + tag(7, nut)
    than += dat(1, 1) + dat(9, 5) + tag(12, mo_dau) + tag(1) + dat(2, 1, True) + tag(1) + dat(3, 1, True) + tag(1) + tag(0)
    return b"FWS\6" + struct.pack("<I", len(than) + 8) + than


# ---- Game web, ONScripter, Java ----

WEB = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%}canvas{display:block;width:100%;height:100%}</style><canvas id="c" width="816" height="624"></canvas>
<script>
const g = document.getElementById("c").getContext("2d");
const to = m => { g.fillStyle = m; g.fillRect(0, 0, 816, 624); };
fetch("data/System.json").then(r => r.json()).then(d => {  // đọc tệp dữ liệu như RPG Maker MV
  to(localStorage.getItem(d.save) ? "#0000ff" : "#ff0000");
  document.addEventListener("touchstart", () => { localStorage.setItem(d.save, "1"); to("#00ff00"); });
});
</script>
"""

ONS = "*define\ngame\n*start\nbg #ff0000,1\nclick\nbg #00ff00,1\n*lap\nclick\ngoto *lap\n"

JAVA = """
import javax.microedition.lcdui.*;
import javax.microedition.midlet.MIDlet;
import javax.microedition.rms.RecordStore;

public class MonikaThu extends MIDlet {
    int mau = 0xFF0000;

    protected void startApp() {
        try {
            RecordStore kho = RecordStore.openRecordStore("dem", true);
            if (kho.getNumRecords() > 0) mau = 0x0000FF;
            kho.closeRecordStore();
        } catch (Exception e) { mau = 0; }
        Canvas man = new Man(this);
        man.setFullScreenMode(true);
        Display.getDisplay(this).setCurrent(man);
    }

    void bam() {
        try {
            RecordStore kho = RecordStore.openRecordStore("dem", true);
            if (kho.getNumRecords() == 0) kho.addRecord(new byte[] {1}, 0, 1);
            kho.closeRecordStore();
            mau = 0x00FF00;
        } catch (Exception e) { mau = 0; }
    }

    protected void pauseApp() { }

    protected void destroyApp(boolean b) { }
}

class Man extends Canvas {
    final MonikaThu app;
    Man(MonikaThu app) { this.app = app; }
    protected void keyPressed(int ma) { app.bam(); repaint(); }
    protected void paint(Graphics g) { g.setColor(app.mau); g.fillRect(0, 0, getWidth(), getHeight()); }
}
"""

# Chỉ chữ ký các lớp J2ME mà game thử gọi, để javac dịch được; không đóng vào .jar.
KHUON = {
    "javax/microedition/midlet/MIDlet": "public abstract class MIDlet { protected abstract void startApp(); protected abstract void pauseApp(); protected abstract void destroyApp(boolean b); }",
    "javax/microedition/lcdui/Displayable": "public abstract class Displayable { public int getWidth() { return 0; } public int getHeight() { return 0; } }",
    "javax/microedition/lcdui/Graphics": "public class Graphics { public void setColor(int c) { } public void fillRect(int x, int y, int w, int h) { } }",
    "javax/microedition/lcdui/Canvas": "public abstract class Canvas extends Displayable { protected abstract void paint(Graphics g); protected void keyPressed(int c) { } public final void repaint() { } public void setFullScreenMode(boolean b) { } }",
    "javax/microedition/lcdui/Display": "public class Display { public static Display getDisplay(javax.microedition.midlet.MIDlet m) { return null; } public void setCurrent(Displayable d) { } }",
    "javax/microedition/rms/RecordStore": "public class RecordStore { public static RecordStore openRecordStore(String s, boolean b) throws Exception { return null; } public int getNumRecords() throws Exception { return 0; } public int addRecord(byte[] d, int o, int n) throws Exception { return 0; } public void closeRecordStore() throws Exception { } }",
}


def java() -> bytes:
    with tempfile.TemporaryDirectory() as tam:
        goc = Path(tam)
        for ten, than in KHUON.items():
            tep = goc / "khuon" / f"{ten}.java"
            tep.parent.mkdir(parents=True, exist_ok=True)
            tep.write_text(f"package {ten.rpartition('/')[0].replace('/', '.')};\n{than}\n", encoding="utf-8")
        (goc / "MonikaThu.java").write_text(JAVA, encoding="utf-8")
        subprocess.run(["javac", "-nowarn", "--release", "8", "-encoding", "UTF-8", "-d", goc / "ra", "-sourcepath", goc / "khuon", goc / "MonikaThu.java"],
                       check=True, stderr=subprocess.DEVNULL)
        tep_jar = goc / "game.jar"
        with zipfile.ZipFile(tep_jar, "w", zipfile.ZIP_DEFLATED) as z:
            z.writestr("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMIDlet-Name: Monika Thu\r\nMIDlet-Vendor: AowVN\r\nMIDlet-Version: 1.0\r\n"
                       "MIDlet-1: Monika Thu,,MonikaThu\r\nMicroEdition-Configuration: CLDC-1.1\r\nMicroEdition-Profile: MIDP-2.0\r\n\r\n")
            for lop in ("MonikaThu", "Man"):
                data = bytearray((goc / "ra" / f"{lop}.class").read_bytes())
                data[6:8] = struct.pack(">H", 50)  # lớp dạng Java 6: bộ chuyển sang dex của J2ME Loader bỏ qua lớp Java 5 có bảng kiểm ngăn xếp của javac mới
                z.writestr(f"{lop}.class", bytes(data))
        return tep_jar.read_bytes()


def tao(ra: Path) -> None:
    ra.mkdir(parents=True, exist_ok=True)
    for ten, data in {
        "gba.gba": gba(), "nds.nds": nds(), "psp.iso": psp(), "java.jar": java(), "flash.swf": flash(),
        "gbc.gbc": rom.gbc(), "nes.nes": rom.nes(), "pce.pce": rom.pce(), "a2600.a26": rom.a2600(), "a7800.a78": rom.a7800(),
        "ws.wsc": rom.wsc(), "ngp.ngc": rom.ngc(), "lynx.lnx": rom.lnx(), "snes.sfc": snes(), "genesis.md": genesis(),
        "sms.sms": sms(), "gg.gg": sms(True), "n64.z64": n64(), "3ds.3dsx": n3ds(),
        "ps1/game.bin": ps1(), "ps1/game.cue": b'FILE "game.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n',
        "dc/ranh1.bin": bytes(300 * 2048), "dc/ranh2.raw": bytes(300 * 2352), "dc/ranh3.bin": rom.dreamcast(),
        "dc/game.gdi": b"3\n1 0 4 2048 ranh1.bin 0\n2 450 0 2352 ranh2.raw 0\n3 45000 4 2048 ranh3.bin 0\n",
        "web/index.html": WEB.encode(), "web/data/System.json": b'{"save":"monika-thu"}', "onscripter/0.txt": ONS.encode(),
    }.items():
        (ra / ten).parent.mkdir(parents=True, exist_ok=True)
        (ra / ten).write_bytes(data)


if __name__ == "__main__":
    tao(Path(sys.argv[1]))
