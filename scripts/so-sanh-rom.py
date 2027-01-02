#!/usr/bin/env python3
"""Game đo tự viết cho bài so Monika với giả lập khác (so-sanh-pc.py, so-sanh-android.py). Không chứa mã hay dữ liệu của ai.

Game nào cũng cùng một kiểu hình để đo được MỌI giả lập từ bên ngoài, chỉ bằng ảnh màn hình, không cần giả lập đó chịu hợp tác:
    nửa trên  ĐỎ khi không bấm, XANH LÁ khi đang giữ nút A (× trên PlayStation)  → mở tới hình đầu, bấm phím tới lúc hình đổi
    nửa dưới  số khung game đã chạy, viết bằng các cột đen (0) trắng (1), bit cao bên trái → tốc độ thật, khung bị bỏ, tốc độ tua
Mỗi khung: chờ màn quét xong, đọc nút, vẽ. Như game thật, và như nhau ở mọi hệ.

Dùng: so-sanh-rom.py <thư mục ra>
"""
from __future__ import annotations

import importlib.util
import struct
import sys
from pathlib import Path

_spec = importlib.util.spec_from_file_location("choi_thu_rom", Path(__file__).with_name("choi-thu-rom.py"))
ct = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ct)

# Số bit của bộ đếm, và dòng đọc bộ đếm: cách đáy nửa trên bao nhiêu lần chiều cao nửa trên.
SO_BIT = {"gba": 15, "nds": 16, "ps1": 20, "psp": 16, "nes": 16}
DONG = {"gba": 0.5, "nds": 0.5, "ps1": 0.5, "psp": 0.5, "nes": 0.55}


def _arm(a, vram: int, rong: int, cao: int, cot: int, quet: int) -> None:
    """Chung cho GBA và NDS: nền 8 bit, màu 1 = nửa trên, màu 2.. = từng cột. Mỗi khung chỉ đổi bảng màu."""
    so = rong // cot
    a.li(0, vram)
    a.li(1, 0x01010101)
    a.li(2, rong * cao // 2 // 4)
    a.o("tren")
    a(0xE4801004, 0xE2522001)                  # str r1,[r0],#4 ; subs r2,r2,#1
    a.b("tren", a.NE)
    a.li(3, cao // 2)
    a.li(5, 0x01010101)
    a.o("dong")
    a.li(1, 0x02020202)
    a.li(4, so)
    a.o("cot")
    a(*[0xE4801004] * (cot // 4), 0xE0811005, 0xE2544001)  # cot/4 lần str ; add r1,r1,r5 ; subs r4,r4,#1
    a.b("cot", a.NE)
    a(0xE2533001)
    a.b("dong", a.NE)
    a.li(5, 0)
    a.li(7, 0x7FFF)
    a.li(8, 0x04000000)
    a.li(9, 0x04000130)
    a.li(10, 0x05000000)
    a.o("khung")
    for dk in (a.EQ, a.NE):                    # ra khỏi dòng đó rồi mới chờ tới lần sau
        a.o(f"cho{dk}")
        a.ldrh(1, 8, 6)
        a(0xE2011000 | 0xFF)                   # and r1,r1,#255
        a.cmp(1, quet)
        a.b(f"cho{dk}", dk)
    a.ldrh(1, 9)
    a.tst(1, 1)
    a(0x13A0101F, 0x03A01E3E)                  # movne r1,#0x1F (đỏ) ; moveq r1,#0x3E0 (xanh lá)
    a.strh(1, 10, 2)
    a.add(5, 5, 1)
    a(0xE1A06005)                              # mov r6,r5
    a.add(0, 10, (1 + so) * 2)                 # màu của cột cuối = bit thấp nhất
    a.li(4, so)
    a.o("bit")
    a(0xE1B060A6, 0xE3A01000, 0x21A01007, 0xE04010B2, 0xE2544001)  # movs r6,r6,lsr#1 ; mov r1,#0 ; movcs r1,r7 ; strh r1,[r0],#-2 ; subs r4,#1
    a.b("bit", a.NE)
    a.b("khung")


def gba() -> bytes:
    a = ct.Arm()
    a.ghi(0x04000000, 0x0404)
    _arm(a, 0x06000000, 240, 160, 16, 160)
    return ct.rom.gba(a.xong())


def nds() -> bytes:
    a = ct.Arm()
    a.ghi(0x04000304, 0x8203, 2)
    a.ghi(0x04000240, 0x81, 1)                 # vùng hình A làm nền của màn trên
    a.ghi(0x04000000, 0x00010805)              # kiểu 5, lớp nền 3
    a.ghi(0x0400000E, 0x4080, 2)               # hình 256x256, 8 bit
    for o, v in ((0x30, 0x100), (0x32, 0), (0x34, 0), (0x36, 0x100)):
        a.ghi(0x04000000 | o, v, 2)
    a.ghi(0x04000038, 0)
    a.ghi(0x0400003C, 0)
    a.ghi(0x04001000, 0x00010000)
    _arm(a, 0x06000000, 256, 192, 16, 192)
    b = ct.Arm()
    b.o("lap")
    b.b("lap")
    return ct.rom.nds(False, a.xong(), b.xong())


def ps1() -> bytes:
    m = ct.Mips()
    Z, T0, T1, S0, S1, S2, S5 = m.ZERO, m.T0, m.T1, m.S0, m.S1, m.S2, m.S5
    A0, A1, A2, A3 = 4, 5, 6, 7

    def bios(bang: int, so: int) -> None:
        m.li(m.T2, bang)
        m(m.T2 << 21 | m.RA << 11 | 9, 0x24000000 | T1 << 16 | so)

    m.li(S0, 0x1F801810)
    for v in (0x00000000, 0x08000001, 0x05000000, 0x06C60260, 0x07040010, 0x03000000):
        m.li(T1, v)
        m.sw(T1, S0, 4)
    m.la(A0, "dem")
    m.li(A1, 34)
    m.la(A2, "dem2")
    m.li(A3, 34)
    bios(0xB0, 0x12)
    bios(0xB0, 0x13)
    m.la(S5, "dem")
    m.li(S1, 0)                                # số khung
    m.o("khung")
    m.li(T0, 0xAA)                             # BIOS ghi lại ô này mỗi lần màn quét xong: vừa là nhịp khung, vừa là nút mới nhất
    m.sb(T0, S5)
    m.o("cho")
    m.lbu(T1, S5)
    m.beq(T1, T0, "cho")
    m.addiu(S1, S1, 1)
    m.li(S2, 0x020000FF)                       # tô vùng, đỏ
    m.bne(T1, Z, "khong")                      # chưa thấy tay cầm
    m.lbu(T0, S5, 3)
    m.andi(T0, T0, 0x40)                       # nút ×, 0 = đang giữ
    m.bne(T0, Z, "khong")
    m.li(S2, 0x0200FF00)
    m.o("khong")
    m.sw(S2, S0)
    m.sw(Z, S0)
    m.li(T1, 120 << 16 | 320)
    m.sw(T1, S0)
    for i in range(20):
        m.li(T0, 0x02000000)
        m(S1 << 16 | T1 << 11 | (19 - i) << 6 | 2)  # srl t1,s1,19-i
        m.andi(T1, T1, 1)
        m.beq(T1, Z, f"den{i}")
        m.li(T0, 0x02FFFFFF)
        m.o(f"den{i}")
        m.sw(T0, S0)
        m.li(T1, 120 << 16 | i * 16)
        m.sw(T1, S0)
        m.li(T1, 120 << 16 | 16)
        m.sw(T1, S0)
    m.beq(Z, Z, "khung")
    m.o("dem")
    m(0x000000FF, *[0] * 31)
    m.o("dem2")
    m(0x000000FF, *[0] * 63)
    return ct.rom.ps1(m.xong(0x80010000))


def psp() -> bytes:
    """Cùng cách dựng đĩa với psp() của choi-thu-rom.py: chỉ thay phần mã vẽ."""
    def ve(m) -> None:
        Z, T0, T1, T2, S0, S1, S2 = m.ZERO, m.T0, m.T1, m.T2, m.S0, m.S1, m.S2
        A0, A1, A2, A3 = 4, 5, 6, 7
        m.li(A0, 0), m.li(A1, 480), m.li(A2, 272)
        m.jal("SetMode")
        m.li(S0, 0x44000000)
        m.li(S1, 0)
        m.o("khung")
        m.jal("WaitVblankStart")
        m.addiu(S1, S1, 1)
        m.la(A0, "phim"), m.li(A1, 1)
        m.jal("PeekBufferPositive")
        m.la(T0, "phim")
        m.lw(T0, T0, 4)
        m.li(S2, 0xFF0000FF)
        m.andi(T0, T0, 0x4000)
        m.beq(T0, Z, "to")
        m.li(S2, 0xFF00FF00)
        m.o("to")
        m.move(T0, S0)
        m.li(T1, 512 * 136)
        m.o("tren")
        m.sw(S2, T0)
        m.addiu(T0, T0, 4)
        m.addiu(T1, T1, -1)
        m.bne(T1, Z, "tren")
        m.li(T1, 136)
        m.o("dong")
        for i in range(16):
            m.li(T2, 0xFF000000)
            m(S1 << 16 | S2 << 11 | (15 - i) << 6 | 2)
            m.andi(S2, S2, 1)
            m.beq(S2, Z, f"den{i}")
            m.li(T2, 0xFFFFFFFF)
            m.o(f"den{i}")
            m.li(S2, 30)
            m.o(f"o{i}")
            m.sw(T2, T0)
            m.addiu(T0, T0, 4)
            m.addiu(S2, S2, -1)
            m.bne(S2, Z, f"o{i}")
        m.addiu(T0, T0, 32 * 4)
        m.addiu(T1, T1, -1)
        m.bne(T1, Z, "dong")
        m.li(A0, 0x04000000), m.li(A1, 512), m.li(A2, 3), m.li(A3, 1)
        m.jal("SetFrameBuf")
        m.beq(Z, Z, "khung")
        m.o("phim")
        m(0, 0, 0, 0)

    return ct.dia_psp(ve, "Monika do")


def nes() -> bytes:
    """Ô 1 = màu nửa trên, ô 2 = trắng, ô 0 = nền đen. Bộ đếm là một dải hai hàng ô, đổi được trong lúc màn quét xong."""
    def dat(dia_chi: int) -> str:
        return f"A9 {dia_chi >> 8:02X} 8D 06 20 A9 {dia_chi & 255:02X} 8D 06 20 "

    dau = bytes.fromhex(
        "78 D8 A2 FF 9A A9 00 8D 00 20 8D 01 20 2C 02 20 2C 02 20 10 FB 2C 02 20 10 FB"
        + dat(0x0000) + "A2 10 A9 00 8D 07 20 CA D0 FA"                          # ô 0 trống
        + "A2 08 A9 FF 8D 07 20 CA D0 FA A2 08 A9 00 8D 07 20 CA D0 FA"          # ô 1: màu 1
        + "A2 08 A9 00 8D 07 20 CA D0 FA A2 08 A9 FF 8D 07 20 CA D0 FA"          # ô 2: màu 2
        + dat(0x3F00) + "A9 0F 8D 07 20 A9 16 8D 07 20 A9 30 8D 07 20 A9 0F 8D 07 20"
        + dat(0x2000) + "A0 02 A2 F0 A9 01 8D 07 20 CA D0 FA 88 D0 F3"           # 480 ô đầu: nửa trên
        + "A0 04 A2 88 A9 00 8D 07 20 CA D0 FA 88 D0 F3"                         # 544 ô còn lại
        + "A9 00 85 00 85 01 8D 05 20 8D 05 20 A9 0A 8D 01 20 A9 80 8D 00 20"    # bật màn, bật ngắt mỗi khung
    )
    lap = len(dau)
    dau += b"\x4C" + struct.pack("<H", 0xC000 + lap)                              # mọi việc làm trong ngắt
    ngat = bytes.fromhex("E6 00 D0 02 E6 01"                                       # tăng bộ đếm 16 bit
                         "A9 01 8D 16 40 A9 00 8D 16 40 AD 16 40 29 03 F0 04 A9 2A D0 02 A9 16 85 02"  # nút A: 2A xanh lá, 16 đỏ
                         + dat(0x3F01) + "A5 02 8D 07 20")
    for hang in (0x22C0, 0x22E0):                                                 # hàng 22, 23
        ngat += bytes.fromhex(dat(hang))
        for o in (1, 0):
            # lda o ; sta 3 ; ldx #8 ; lap: lda #0 ; asl 3 ; rol ; asl ; sta $2007 ; sta $2007 ; dex ; bne lap
            ngat += bytes.fromhex(f"A5 {o:02X} 85 03 A2 08 A9 00 06 03 2A 0A 8D 07 20 8D 07 20 CA D0 F1")
    ngat += bytes.fromhex("A9 20 8D 06 20 A9 00 8D 06 20 8D 05 20 8D 05 20 A9 80 8D 00 20 40")
    prg = ct.rom.place(0x4000, (0, dau), (0x200, ngat), (0x3FFA, struct.pack("<3H", 0xC200, 0xC000, 0xC000)))
    return b"NES\x1A\x01\x00".ljust(16, b"\0") + prg                              # CHR RAM


def tao(ra: Path) -> None:
    for ten, data in {
        "gba/do.gba": gba(), "nds/do.nds": nds(), "nes/do.nes": nes(), "psp/do.iso": psp(), "ps1/do.bin": ps1(),
        "ps1/do.cue": b'FILE "do.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n',
    }.items():
        (ra / ten).parent.mkdir(parents=True, exist_ok=True)
        (ra / ten).write_bytes(data)


if __name__ == "__main__":
    tao(Path(sys.argv[1]))
