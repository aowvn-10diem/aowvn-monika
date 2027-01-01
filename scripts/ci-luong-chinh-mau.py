#!/usr/bin/env python3
"""Tệp mẫu cho test máy ảo luồng chính: chép tệp nén mẫu của test và sinh một game GBA tự viết.

Game GBA (mã ARM viết tay, không có logo hay dữ liệu của hãng nào): tô màn hình cam rồi ghi 32 KB save,
byte thứ i = (7*i + 11) & 255, để test biết chính xác lõi phải lưu ra cái gì.
"""
import argparse
import shutil
import struct
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SAMPLES = ["rar/plain.rar", "rar/pass5.rar", "rar/header.rar", "rar/multi.part1.rar", "rar/multi.part2.rar",
           "rar/multi.part3.rar", "7z/plain.7z", "7z/pass.7z", "7z/pass-header.7z", "7z/split.7z.001", "7z/split.7z.002"]


def gba_rom():
    code, literals, fixups = [], [], []

    def load(register, value):
        fixups.append((len(code), register, len(literals)))
        code.append(0)
        literals.append(value)

    load(0, 0x04000000)
    load(1, 0x0403)                     # chế độ 3, bật BG2
    code.append(0xE1C010B0)             # strh r1,[r0]
    load(0, 0x06000000)
    load(1, 0x021F)                     # cam
    load(2, 240 * 160)
    code += [0xE0C010B2, 0xE2522001, 0x1AFFFFFC]    # strh r1,[r0],#2 / subs r2,#1 / bne
    load(0, 0x0E000000)
    code += [0xE3A01000,                # mov r1,#0
             0xE0613181, 0xE283300B,    # r3 = r1*7 + 11
             0xE7C03001, 0xE2811001,    # strb r3,[r0,r1] / r1++
             0xE3510902, 0x1AFFFFF9,    # cmp r1,#0x8000 / bne
             0xEAFFFFFE]
    for index, register, literal in fixups:
        offset = (len(code) + literal - index) * 4 - 8
        assert 0 <= offset < 4096
        code[index] = 0xE59F0000 | (register << 12) | offset
    body = struct.pack("<%dI" % (len(code) + len(literals)), *code, *literals)
    rom = bytearray(64 * 1024)
    rom[0:4] = struct.pack("<I", 0xEA00002E)        # b 0x080000C0
    rom[0xA0:0xAC] = b"MAU SAVE D2\0"
    rom[0xAC:0xB0] = b"MD2E"
    rom[0xB2] = 0x96
    rom[0xBD] = (-(0x19 + sum(rom[0xA0:0xBD]))) & 255
    rom[0xC0:0xC0 + len(body)] = body
    rom[0x1000:0x100C] = b"SRAM_V113\0\0\0"          # dấu nhận loại save SRAM
    return bytes(rom)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--out", type=Path, required=True)
    out = parser.parse_args().out
    out.mkdir(parents=True, exist_ok=True)
    for name in SAMPLES:
        shutil.copyfile(ROOT / "app/src/test/resources" / name, out / Path(name).name)
    (out / "Mau GBA.gba").write_bytes(gba_rom())
    print("Đã tạo", len(SAMPLES) + 1, "tệp mẫu")


if __name__ == "__main__":
    main()
