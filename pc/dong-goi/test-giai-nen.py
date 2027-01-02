#!/usr/bin/env python3
"""Kiểm pc/khung/giai-nen.c: ra đúng từng byte với mọi kiểu .zip hay gặp, và tệp hỏng hay lạ thì thoát mã khác 0 để Monika dùng cách cũ."""
import importlib.util
import io
import random
import subprocess
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

O_DAY = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("dung", O_DAY / "dung-giai-nen.py")
dung = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dung)
tam = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
T = Path(tam.name) / "Trò chơi"
CHAY = T / "giai-nen.exe"


def goi(tep: dict, **k: object) -> bytes:
    ra = io.BytesIO()
    with zipfile.ZipFile(ra, "w", zipfile.ZIP_DEFLATED) as z:
        for ten, ruot in tep.items():
            with z.open(zipfile.ZipInfo(ten) if k.get("tho") else ten, "w", force_zip64=bool(k.get("z64"))) as f:
                f.write(ruot)
    return ra.getvalue()


def chay(zip_: bytes, muc: list | None = None) -> tuple[int, list[bytes]]:
    tep = T / "Đo.zip"
    tep.write_bytes(zip_)
    if muc is None:
        muc = [(i, m.file_size, m.CRC) for i, m in enumerate(zipfile.ZipFile(tep).infolist())]
    for f in T.glob("ra *"):
        f.unlink()
    dan = f"{tep}\n" + "".join(f"{i}\t{co}\t{ma}\t{T / f'ra {i}'}\n" for i, co, ma in muc)
    p = subprocess.run([CHAY], input=dan.encode(), capture_output=True, timeout=20)
    return p.returncode, [(T / f"ra {i}").read_bytes() for i, *_ in muc] if not p.returncode else []


class TestGiaiNen(unittest.TestCase):
    RUOT = {"Đĩa/Game (Track 1).bin": bytes(b & 31 for b in random.Random(2).randbytes(3_000_000)), "Đĩa/Game.cue": b"FILE", "trống.txt": b"", "lặp": b"abc" * 500_000}

    def test_dung_tung_byte(self) -> None:
        for k in ({}, {"z64": True}, {"tho": True}):  # nén thường, số kiểu zip64, không nén
            self.assertEqual((0, list(self.RUOT.values())), chay(goi(self.RUOT, **k)), k)

    def test_chi_lay_muc_can(self) -> None:
        z = goi(self.RUOT)
        m = zipfile.ZipFile(io.BytesIO(z)).infolist()[3]
        self.assertEqual((0, [self.RUOT["lặp"]]), chay(z, [(3, m.file_size, m.CRC)]))

    def test_tep_tu_bung_va_co_loi_ghi(self) -> None:
        ra = io.BytesIO(b"MZ" + bytes(5000))
        with zipfile.ZipFile(ra, "a", zipfile.ZIP_DEFLATED) as z:
            z.writestr("a", b"xin chao" * 9)
            z.comment = "ghi chú".encode()
        self.assertEqual((0, [b"xin chao" * 9]), chay(ra.getvalue()))
        self.assertEqual((0, [b"1"]), chay(bytes(777) + goi({"a": b"1"}), [(0, 1, 0x83DCEFB7)]))  # phần thừa mà mục lục không biết

    def test_hong_thi_bao(self) -> None:
        z, muc = goi(self.RUOT), [(0, 3_000_000, 1)]
        self.assertNotEqual(0, chay(z, muc)[0], "mã kiểm khác mục lục")
        self.assertNotEqual(0, chay(z, [(9, 1, 1)])[0], "mục không có")
        self.assertNotEqual(0, chay(z[:-30], muc)[0], "cắt cụt")
        self.assertNotEqual(0, chay(b"khong phai zip" * 9, muc)[0])
        self.assertNotEqual(0, chay(b"", muc)[0])
        dung_ra = [(i, m.file_size, m.CRC) for i, m in enumerate(zipfile.ZipFile(io.BytesIO(z)).infolist())]
        self.assertNotEqual(0, chay(z[:9000] + b"\xff" * 64 + z[9064:], dung_ra)[0], "ruột hỏng")
        khoa = bytearray(z)
        khoa[khoa.rindex(b"PK\x01\x02", 0, khoa.index(b"PK\x01\x02") + 4) + 8] |= 1
        self.assertNotEqual(0, chay(bytes(khoa), dung_ra)[0], "có mật khẩu")

    def test_muc_luc_pha_hoai_khong_lam_sai(self) -> None:
        """Đổi bừa vài byte ở mục lục: hoặc ra đúng, hoặc báo hỏng, không bao giờ ra sai mà báo được."""
        ruot = {"a": b"mot" * 3000, "b": b"hai" * 50}
        z, r = goi(ruot, z64=True), random.Random(7)
        dau = z.index(b"PK\x01\x02")
        muc = [(i, m.file_size, m.CRC) for i, m in enumerate(zipfile.ZipFile(io.BytesIO(z)).infolist())]
        for _ in range(300):
            hong = bytearray(z)
            for _ in range(r.randint(1, 4)):
                hong[r.randrange(dau, len(z))] = r.choice((0, 255, r.randrange(256)))
            ma, ra = chay(bytes(hong), muc)
            self.assertIn(ma, (0, 1))
            if not ma:
                self.assertEqual(list(ruot.values()), ra)


if __name__ == "__main__":
    T.mkdir()
    dung.dung(CHAY, "", *(["-static"] if sys.platform == "win32" else ["-fsanitize=address,undefined"] if "--soi" in sys.argv else []))
    if "--soi" in sys.argv:
        sys.argv.remove("--soi")
    unittest.main(verbosity=2)
