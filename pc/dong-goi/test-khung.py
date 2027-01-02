#!/usr/bin/env python3
"""Kiểm trình chạy lõi pc/khung/khung.c bằng lõi đo và loa giả, không cần màn hình, game hay loa. Chạy được trên Linux và Windows, cần gcc."""
import mmap
import os
import queue
import struct
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path

GOC = Path(__file__).resolve().parents[2]
WIN = sys.platform == "win32"
tam = tempfile.TemporaryDirectory(ignore_cleanup_errors=True)
T = Path(tam.name)


def dung() -> None:
    gcc = ["gcc", "-O2", "-Wall", "-Wextra", "-Werror", f"-I{GOC / 'libretrodroid/src/main/cpp/libretro/libretro-common/include'}"]
    rieng = ["-static"] if WIN else ["-fPIC"]
    for lenh in (
        [*gcc, GOC / "pc/khung/khung.c", "-o", T / "khung.exe", *(["-static", "-lwinmm", "-lpthread"] if WIN else ["-ldl", "-lpthread", "-lm"])],
        [*gcc, "-Wno-parentheses", "-shared", *rieng, GOC / "pc/khung/loi-do.c", "-o", T / "loi.dll", "-lm"],
        [*gcc, "-shared", *rieng, GOC / "pc/khung/loa-gia.c", "-o", T / "loa.dll"],
    ):
        subprocess.run([str(x) for x in lenh], check=True)


class Van:
    """Một ván: nói đúng giao thức ở đầu khung.c."""

    def __init__(self, kieu: str, chung: bool = True, moi_truong: dict | None = None) -> None:
        rom = T / f"{time.time_ns()}.gba"
        rom.write_text(kieu)
        self.p = subprocess.Popen([T / "khung.exe"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=os.environ | (moi_truong or {}))
        self.goi: queue.Queue = queue.Queue()
        self.gui("O", f"core={T / 'loi.dll'}\nrom={rom}\nsdl={T / 'loa.dll'}{chr(10) + 'chung=1' if chung else ''}".encode())
        self.loi: list[bytes] = []
        self.luong = [threading.Thread(target=self._doc, daemon=True), threading.Thread(target=lambda: self.loi.append(self.p.stderr.read()), daemon=True)]
        for t in self.luong:
            t.start()

    def _doc(self) -> None:
        while len(dau := self.p.stdout.read(5)) == 5:
            self.goi.put((chr(dau[0]), self.p.stdout.read(struct.unpack("<I", dau[1:])[0])))
        self.goi.put(("", b""))

    def gui(self, loai: str, du_lieu: bytes = b"") -> None:
        self.p.stdin.write(loai.encode() + struct.pack("<I", len(du_lieu)) + du_lieu)
        self.p.stdin.flush()

    def cho(self, loai: str, giay: float = 10) -> bytes:
        het = time.time() + giay
        while True:
            co, du_lieu = self.goi.get(timeout=max(0.01, het - time.time()))
            if co == loai:
                return du_lieu
            if not co:
                raise AssertionError(f"tiến trình thoát khi đang chờ gói {loai}: {self.loi}")

    def dem(self, loai: str, giay: float) -> int:
        """Số gói loại đó trong từng này giây."""
        het, n = time.time() + giay, 0
        while (con := het - time.time()) > 0:
            try:
                n += self.goi.get(timeout=con)[0] == loai
            except queue.Empty:
                break
        return n

    def thoat(self) -> str:
        self.gui("q")
        ma = self.p.wait(10)
        for t in self.luong:
            t.join(5)
        self.p.stdin.close(); self.p.stdout.close(); self.p.stderr.close()
        chu = b"".join(self.loi).decode("utf-8", "replace")
        assert ma == 0, chu
        return chu


class Chung:
    """Bên đọc của vùng nhớ chung, như SharedFrames.kt. Python không đổi ô nguyên khối được nên chỉ đọc lúc game đang dừng."""

    def __init__(self, goi: bytes) -> None:
        ten, co, o = goi.decode().split("\n")
        self.o = int(o)
        if WIN:
            self.nho = mmap.mmap(-1, int(co), tagname=ten)
        else:
            with open(ten, "r+b") as f:
                self.nho = mmap.mmap(f.fileno(), int(co))
        self.cua_minh = 2

    def doc(self) -> tuple[int, int, bytes] | None:
        giua = struct.unpack_from("<I", self.nho, 0)[0]
        if not giua & 4:
            return None
        struct.pack_into("<I", self.nho, 0, self.cua_minh)
        self.cua_minh = giua & 3
        tai = 64 + self.cua_minh * self.o
        rong, cao, kieu = struct.unpack_from("<HHB", self.nho, tai)
        return rong, cao, self.nho[tai + 64:tai + 64 + rong * cao * (2 if kieu == 2 else 4)]


class TestKhung(unittest.TestCase):
    def giua(self, hinh: tuple[int, int, bytes], byte: int) -> bytes:
        rong, cao, diem = hinh
        i = (cao // 2 * rong + rong // 2) * byte
        return diem[i:i + byte]

    def test_hinh_qua_vung_nho_chung(self) -> None:
        for rong, cao, bit, do, xanh in ((240, 160, 16, b"\x00\xf8", b"\xe0\x07"), (640, 480, 32, b"\x00\x00\xff\xff", b"\x00\xff\x00\xff")):
            v = Van(f"{rong} {cao} {bit} 60 dong")
            c = Chung(v.cho("M"))
            v.cho("H")
            v.gui("P", b"\x01")
            time.sleep(0.2)
            hinh = c.doc()
            self.assertEqual((rong, cao, rong * cao * bit // 8), (hinh[0], hinh[1], len(hinh[2])))
            self.assertEqual(do, self.giua(hinh, bit // 8))
            self.assertIsNone(c.doc(), "đang dừng thì không có hình mới")
            v.gui("I", struct.pack("<HBhh", 1 << 8, 1, 0, 0))  # nút A
            v.gui("P", b"\x00")
            time.sleep(0.2)
            v.gui("P", b"\x01")
            time.sleep(0.2)
            self.assertEqual(xanh, self.giua(c.doc(), bit // 8))
            v.gui("P", b"\x00")
            v.thoat()
            c.nho.close()

    def test_khong_doc_duoc_vung_nho_chung_thi_hinh_qua_ong(self) -> None:
        v = Van("240 160 16 60 dong")
        v.cho("M")
        v.gui("h")
        self.assertEqual(12 + 240 * 160 * 2, len(v.cho("F")))
        self.assertGreater(v.dem("F", 1), 40)
        v.thoat()

    def test_hinh_dung_yen_khong_gui_lai(self) -> None:
        v = Van("240 160 16 60 tinh")
        v.cho("H")
        self.assertEqual(0, v.dem("H", 1))
        self.assertIn("giống hệt hình trước", v.thoat())

    def test_tieng_khong_ngat_du_loa_lech_nhip(self) -> None:
        """Loa nhanh hay chậm hơn đồng hồ 0,3% vẫn đủ tiếng; lúc dừng rồi chơi tiếp cũng vậy."""
        van = [Van("240 160 16 59.7275 dong", moi_truong={"MONIKA_LOA_LECH": lech}) for lech in ("3000", "-3000")]
        time.sleep(5)
        for v in van:
            v.gui("P", b"\x01")
        time.sleep(0.5)
        for v in van:
            v.gui("P", b"\x00")
        time.sleep(2)
        for v in van:
            self.assertIn("loa giả bị ngắt 0 lần", v.thoat())

    def test_dung_thi_van_nhan_lenh_ngay(self) -> None:
        v = Van("240 160 16 60 dong")
        v.cho("R")
        v.gui("P", b"\x01")
        time.sleep(0.3)
        t = time.time()
        v.gui("s")
        self.assertEqual(4, len(v.cho("S")))
        self.assertLess(time.time() - t, 0.1)
        v.thoat()

    def test_tay_cam(self) -> None:
        """Nút tay cầm vào game; mở menu thì vào menu (gói E "nut"), không vào game."""
        v = Van("240 160 16 60 tinh", moi_truong={"MONIKA_TAY_CAM": "1"})
        self.assertIn("Tay cầm giả", v.cho("E").decode())
        c = Chung(v.cho("M"))
        for _ in range(4):  # hình đứng yên nên chỉ lúc nút đổi mới có hình
            v.cho("H", 1)
            self.assertIsNotNone(c.doc())
        v.gui("P", b"\x01")
        het = time.time() + 2
        while v.cho("E") != b"nut 256" and time.time() < het:
            pass
        self.assertLess(time.time(), het)
        v.dem("H", 0.1)
        self.assertEqual(0, v.dem("H", 0.8))
        v.thoat()

    @unittest.skipIf(WIN, "màn hình giả chỉ có trên Linux")
    def test_chay_dung_nhip_man(self) -> None:
        for hz, khop in (("60", True), ("59.94", True), ("120", True), ("144", False), ("50", False)):
            v = Van("240 160 16 59.7275 dong", moi_truong={"MONIKA_MAN_GIA": hz})
            time.sleep(1)
            self.assertEqual(khop, "khớp nhịp màn" in v.thoat(), f"màn {hz} Hz")


if __name__ == "__main__":
    dung()
    unittest.main(verbosity=2)
