#!/usr/bin/env python3
"""Game nặng tự viết để đo giả lập (do-giai-lap.py), không chứa mã hay dữ liệu của ai. Game thử ở choi-thu-rom.py quá nhẹ,
chip hình gần như không làm gì nên không thấy được máy yếu bị chậm ở đâu.

    to/nds-to.nds  nds.nds của choi-thu-rom.py đóng như game bán ngoài tiệm, độn cho đủ 256 MB trên máy ảo: đo lõi giữ ROM lớn thế nào
    nds-3d.nds   mỗi khung vẽ 4 hình 3D kín màn, chồng lên nhau, trong suốt: nặng phần vẽ 3D bằng CPU của melonDS DS
    ps1-nang/    mỗi khung vẽ 20 hình chuyển màu kín màn, lật hai vùng hình như game thật

Dùng: do-giai-lap-rom.py <thư mục ra>
"""
from __future__ import annotations

import importlib.util
import struct
import sys
from pathlib import Path

_spec = importlib.util.spec_from_file_location("choi_thu_rom", Path(__file__).with_name("choi-thu-rom.py"))
ct = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ct)


def ban_le(rom: bytes) -> bytes:
    """ROM tự viết → dạng game bán lẻ (mã game riêng, vùng bảo mật đã giải mã ở 0x4000). Lõi coi ROM tự viết là homebrew
    và dựng thẻ nhớ ảo chứa cả tệp, không đúng cách nó giữ game thật."""
    dau = bytearray(rom[:0x200])
    a9, a9_vao, a9_ram, a9_dai = struct.unpack_from("<4I", dau, 0x20)
    a7, a7_vao, a7_ram, a7_dai = struct.unpack_from("<4I", dau, 0x30)
    bao_mat = (struct.pack("<I", 0xE7FFDEFF) * 2).ljust(0x800, b"\0")
    arm9 = bao_mat + rom[a9:a9 + a9_dai]
    a7_moi = (0x4000 + len(arm9) + 0x1FF) & ~0x1FF
    dau[0:16] = b"MONIKATHU\0\0\0ZMKE"
    struct.pack_into("<4I", dau, 0x20, 0x4000, a9_vao, a9_ram + 0x400000 - 0x800, len(arm9))
    struct.pack_into("<4I", dau, 0x30, a7_moi, a7_vao, a7_ram, a7_dai)
    struct.pack_into("<H", dau, 0x15C, 0xCF56)
    crc = 0xFFFF
    for b in dau[:0x15E]:
        crc ^= b
        for _ in range(8):
            crc = crc >> 1 ^ 0xA001 if crc & 1 else crc >> 1
    struct.pack_into("<H", dau, 0x15E, crc)
    ra = bytearray(a7_moi + a7_dai)
    ra[:0x200] = dau
    ra[0x4000:0x4000 + len(arm9)] = arm9
    ra[a7_moi:] = rom[a7:a7 + a7_dai]
    return bytes(ra)


def nds_3d(so_hinh: int = 4) -> bytes:
    a = ct.Arm()
    a.ghi(0x04000304, 0x820F, 2)           # bật hai màn, phần tính và phần vẽ 3D
    a.ghi(0x04000000, 0x00010108)          # màn trên: lớp nền 0 là hình 3D
    a.ghi(0x04001000, 0x00010000)
    a.ghi(0x04000060, 0x0018, 2)           # trong suốt, khử răng cưa
    a.ghi(0x04000350, 0x001F0000)
    a.ghi(0x04000354, 0x7FFF, 2)
    a.ghi(0x04000580, 0xBFFF0000)          # khung nhìn 256x192
    for che_do in (0, 2):
        a.ghi(0x04000440, che_do)
        a.ghi(0x04000454, 0)
    a.li(8, 0x04000480)                    # màu; +0x0C = đỉnh 16 bit
    a.o("khung")
    a.ghi(0x040004A4, 0x000F00C0)          # hai mặt, độ đục 15/31
    a.ghi(0x04000500, 1)                   # hình bốn cạnh
    a.li(6, so_hinh)
    a.li(7, 0x0F00)                        # độ sâu, giảm dần nên hình nào cũng được vẽ
    a.o("hinh")
    for mau, x, y in ((0x001F, -1, -1), (0x03E0, 1, -1), (0x7C00, 1, 1), (0x7FFF, -1, 1)):
        a.li(1, mau)
        a.str(1, 8)
        a.li(1, (x * 0x1000 & 0xFFFF) | (y * 0x1000 & 0xFFFF) << 16)
        a.str(1, 8, 0x0C)
        a.str(7, 8, 0x0C)
    a(0xE2477010)                          # sub r7,r7,#16
    a(0xE2566001)                          # subs r6,r6,#1
    a.b("hinh", a.NE)
    a.ghi(0x04000504, 0)
    a.ghi(0x04000540, 0)                   # đổi khung; lệnh sau tự chờ tới lúc màn quét xong
    a.b("khung")
    b = ct.Arm()
    b.o("lap")
    b.b("lap")
    return ct.rom.nds(False, a.xong(), b.xong())


def ps1_nang(so_hinh: int = 20) -> bytes:
    m = ct.Mips()
    Z, T1, T2, S0, S1 = m.ZERO, m.T1, m.T2, m.S0, m.S1
    m.li(S0, 0x1F801810)
    m.li(S1, 0x1F801070)                   # cờ ngắt; đọc thẳng, không cần bật ngắt
    for v in (0x00000000, 0x08000001, 0x05000000, 0x06C60260, 0x07040010, 0x03000000):
        m.li(T1, v)
        m.sw(T1, S0, 4)
    m.li(T1, 0xE1000600)                   # có trộn điểm, cho vẽ vào vùng đang chiếu
    m.sw(T1, S0)
    m.o("khung")
    for y in (0, 240):                     # hai vùng hình thay phiên như game thật: vẽ vùng này, chiếu vùng kia
        for v in (0xE3000000 | y << 10, 0xE4000000 | (y + 239) << 10 | 319, 0xE5000000 | y << 11):
            m.li(T1, v)
            m.sw(T1, S0)
        m.li(T2, so_hinh)
        m.o(f"ve{y}")                      # hình bốn cạnh chuyển màu, nửa trong suốt, kín màn
        for v in (0x3A0000FF, 0x00000000, 0x0000FF00, 0x00000140, 0x00FF0000, 0x00F00000, 0x00FFFFFF, 0x00F00140):
            m.li(T1, v)
            m.sw(T1, S0)
        m.addiu(T2, T2, -1)
        m.bne(T2, Z, f"ve{y}")
        m.sw(Z, S1)
        m.o(f"cho{y}")                     # chờ màn quét xong một khung rồi mới lật
        m.lw(T1, S1)
        m.andi(T1, T1, 1)
        m.beq(T1, Z, f"cho{y}")
        m.li(T1, 0x05000000 | y << 10)
        m.sw(T1, S0, 4)
    m.beq(Z, Z, "khung")
    return ct.rom.ps1(m.xong(0x80010000))


def tao(ra: Path) -> None:
    for ten, data in {
        "nds-3d.nds": nds_3d(), "to/nds-to.nds": ban_le(ct.nds()), "ps1-nang/game.bin": ps1_nang(),
        "ps1-nang/game.cue": b'FILE "game.bin" BINARY\n  TRACK 01 MODE2/2352\n    INDEX 01 00:00:00\n',
    }.items():
        (ra / ten).parent.mkdir(parents=True, exist_ok=True)
        (ra / ten).write_bytes(data)


if __name__ == "__main__":
    tao(Path(sys.argv[1]))
