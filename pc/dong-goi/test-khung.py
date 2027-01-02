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

    def __init__(self, kieu: str, chung: bool = True, moi_truong: dict | None = None, them: str = "") -> None:
        rom = T / f"{time.time_ns()}.gba"
        rom.write_text(kieu)
        self.p = subprocess.Popen([T / "khung.exe"], stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE, env=os.environ | (moi_truong or {}), cwd=T)
        self.goi: queue.Queue = queue.Queue()
        self.gui("O", f"core={T / 'loi.dll'}\nrom={rom}\nsdl={T / 'loa.dll'}{chr(10) + 'chung=1' if chung else ''}{chr(10) + them if them else ''}".encode())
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
        do, xanh = b"\x00\x00\xff\xff", b"\x00\xff\x00\xff"
        for rong, cao, bit in ((240, 160, 16), (640, 480, 32)):
            v = Van(f"{rong} {cao} {bit} 60 dong")
            c = Chung(v.cho("M"))
            v.cho("H")
            v.gui("P", b"\x01")
            time.sleep(0.2)
            hinh = c.doc()
            self.assertEqual((rong, cao, rong * cao * 4), (hinh[0], hinh[1], len(hinh[2])))
            self.assertEqual(do, self.giua(hinh, 4))
            self.assertIsNone(c.doc(), "đang dừng thì không có hình mới")
            v.gui("I", struct.pack("<HBhh", 1 << 8, 1, 0, 0))  # nút A
            v.gui("P", b"\x00")
            time.sleep(0.2)
            v.gui("P", b"\x01")
            time.sleep(0.2)
            self.assertEqual(xanh, self.giua(c.doc(), 4))
            v.gui("P", b"\x00")
            v.thoat()
            c.nho.close()

    def test_khong_doc_duoc_vung_nho_chung_thi_hinh_qua_ong(self) -> None:
        v = Van("240 160 16 60 dong")
        v.cho("M")
        v.gui("h")
        self.assertEqual(12 + 240 * 160 * 4, len(v.cho("F")))
        self.assertGreater(v.dem("F", 1), 40)
        v.thoat()

    def test_chay_thu_xong_van_cho_lay_hinh_cuoi(self) -> None:
        v = Van("240 160 16 60 dong", them="max_frames=30\nnhanh=1")
        goi = v.cho("M")
        time.sleep(0.7)  # Monika mở vùng nhớ chậm hơn cả ván
        c = Chung(goi)
        self.assertEqual(b"\x00\x00\xff\xff", self.giua(c.doc(), 4))
        self.assertEqual(0, v.p.wait(1), "lấy xong là thoát ngay")
        c.nho.close()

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
        self.assertEqual(12, len(v.cho("S")))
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

    def mau_giua(self, v: Van, c: Chung, can: bytes, giay: float = 2) -> None:
        """Chờ ô giữa ra màu [can]: đỏ, xanh, lam hay trắng, theo thứ tự byte lam, lục, đỏ."""
        het, thay = time.time() + giay, b""
        while time.time() < het:
            v.cho("H")
            if (hinh := c.doc()) and (thay := self.giua(hinh, 4)[:3]) == can:
                return
        self.assertEqual(can, thay)

    def test_save_trong_game(self) -> None:
        """Save đọc lúc mở, ghi lúc dừng và lúc thoát; không để lại tệp tạm."""
        save = T / "Trò chơi.srm"
        save.write_bytes(bytes([7]) + bytes(63))
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        v.gui("I", struct.pack("<HBhh", 1 << 8, 1, 0, 0))
        time.sleep(0.3)
        v.gui("P", b"\x01")
        time.sleep(0.2)
        giua = save.read_bytes()
        self.assertEqual(64, len(giua))
        self.assertGreater(giua[0], 7)
        v.gui("P", b"\x00")
        time.sleep(0.2)
        v.thoat()
        self.assertGreater(save.read_bytes()[0], giua[0])
        self.assertEqual([], list(T.glob("*.tam")))

    def giu_a(self, v: Van, giu: bool) -> None:
        v.gui("I", struct.pack("<HBhh", (1 << 8) if giu else 0, 1, 0, 0))

    def cho_toi(self, dieu, giay: float, loi: str) -> None:
        het = time.time() + giay
        while not dieu():
            self.assertLess(time.time(), het, loi)
            time.sleep(0.05)

    def test_luu_xong_mat_dien_ngay_van_con_save(self) -> None:
        """Lưu trong game rồi 3 giây sau máy tắt ngang: save phải đã nằm trên đĩa, trọn vẹn."""
        save = T / "mat-dien.srm"
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        self.giu_a(v, True)
        time.sleep(0.4)
        self.giu_a(v, False)
        time.sleep(3)
        v.p.kill()
        v.p.wait()
        self.assertTrue(save.is_file(), "chưa ghi gì xuống đĩa")
        self.assertGreater(save.read_bytes()[0], 10)
        self.assertEqual(64, save.stat().st_size)

    def test_game_dang_ghi_do_thi_chua_cham_vao_save_cu(self) -> None:
        """Vùng save còn đang đổi từng khung hình là game chưa ghi xong: lúc đó save tốt trên đĩa phải còn nguyên."""
        save = T / "ghi-do.srm"
        cu = bytes([7]) + bytes(63)
        save.write_bytes(cu)
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        self.giu_a(v, True)
        het = time.time() + 3.5
        while time.time() < het:
            self.assertEqual(cu, save.read_bytes())
            time.sleep(0.02)
        v.thoat()
        self.assertNotEqual(cu, save.read_bytes())

    def khoa(self, save: Path) -> object:
        """Làm cho tệp có đó mà không đọc được, như lúc bị trình khác giữ. Trả về việc cần làm để mở khoá."""
        if WIN:
            import ctypes
            ctypes.windll.kernel32.CreateFileW.restype = ctypes.c_void_p
            tay = ctypes.windll.kernel32.CreateFileW(str(save), 0x80000000, 0, None, 3, 0, None)
            return lambda: ctypes.windll.kernel32.CloseHandle(ctypes.c_void_p(tay))
        cat = save.with_suffix(".that")
        save.rename(cat)
        save.mkdir()  # thư mục trùng tên: có đó mà không mở đọc được, không đè lên được
        def mo() -> None:
            save.rmdir()
            cat.rename(save)
        return mo

    def test_save_khong_doc_duoc_thi_khong_mo_game(self) -> None:
        """Save đang bị trình khác giữ: không mở game với save trống, báo mã 7 để Monika nói rõ. Save còn nguyên."""
        save = T / "bi-giu.srm"
        cu = bytes([9]) * 64
        save.write_bytes(cu)
        mo = self.khoa(save)
        v = Van("240 160 16 60 dong", them=f"save={save}")
        self.giu_a(v, True)
        try:
            ma = v.p.wait(5)
        except subprocess.TimeoutExpired:  # bản cũ mở game luôn, rồi đè lên save cũ ngay khi tệp được nhả ra
            mo()
            v.thoat()
            self.assertEqual(cu, save.read_bytes(), "save cũ bị đè mất")
            raise
        mo()
        self.assertEqual(7, ma)
        self.assertEqual(cu, save.read_bytes())
        self.assertEqual([save.name], [f.name for f in T.glob("bi-giu*")])

    def test_save_bi_khoa_mot_lat_thi_cho(self) -> None:
        """Trình diệt virus giữ tệp vài trăm mili giây lúc mở game: chờ nó xong chứ không chơi với save trống."""
        save = T / "mot-lat.srm"
        save.write_bytes(bytes([9]) * 64)
        mo = self.khoa(save)
        v = Van("240 160 16 60 dong", them=f"save={save}")
        time.sleep(0.3)
        mo()
        v.cho("R")
        self.giu_a(v, True)
        time.sleep(0.3)
        v.thoat()
        self.assertEqual(bytes([9]) * 63, save.read_bytes()[1:])
        self.assertFalse(Path(f"{save}.giu-lai").exists())

    def test_ban_chua_ghi_duoc_lan_truoc_thi_lay_lai(self) -> None:
        """Lần trước thoát mà tệp save đang bị khóa: bản mới nằm ở `.chua-ghi`, lần mở sau phải dùng nó và giữ bản cũ."""
        save = T / "lay-lai.srm"
        save.write_bytes(bytes([1]) * 64)
        Path(f"{save}.chua-ghi").write_bytes(bytes([2]) * 64)
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        v.thoat()
        self.assertEqual(bytes([2]) * 64, save.read_bytes())
        self.assertEqual(bytes([1]) * 64, Path(f"{save}.giu-lai").read_bytes())
        self.assertFalse(Path(f"{save}.chua-ghi").exists())

    def test_save_bi_giu_luc_thoat_thi_de_ban_moi_ben_canh(self) -> None:
        save = T / "giu-luc-thoat.srm"
        save.write_bytes(bytes([1]) * 64)
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        mo = self.khoa(save)
        self.giu_a(v, True)
        time.sleep(0.3)
        v.gui("q")
        het = time.time() + 10
        while v.cho("E").decode() != "save-de-rieng":
            self.assertLess(time.time(), het)
        v.p.wait(5)
        mo()
        self.assertEqual(bytes([1]) * 64, save.read_bytes())
        self.assertEqual(bytes([1]) * 63, Path(f"{save}.chua-ghi").read_bytes()[1:])
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        v.thoat()
        self.assertGreater(save.read_bytes()[0], 1, "lần mở sau phải nhận bản mới")

    def test_save_dai_hon_vung_nho_thi_giu_ban_goc(self) -> None:
        """Tệp của trình khác có phần đuôi: lõi chỉ nhận phần đầu, ghi lại là mất đuôi nên phải giữ bản gốc."""
        save = T / "dai-hon.srm"
        cu = bytes([5]) * 80
        save.write_bytes(cu)
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        self.giu_a(v, True)
        time.sleep(0.3)
        self.giu_a(v, False)
        v.thoat()
        self.assertEqual(cu, Path(f"{save}.giu-lai").read_bytes())
        self.assertEqual(bytes([5]) * 63, save.read_bytes()[1:])

    @unittest.skipIf(WIN, "cần ổ đĩa nhỏ cố ý đầy, chỉ dựng được trên Linux")
    def test_o_dia_day(self) -> None:
        """Hết chỗ: báo đúng một lần, save cũ còn nguyên; dọn chỗ xong thì tự ghi lại và báo đã ghi được."""
        o = T / "o-nho"
        o.mkdir()
        if subprocess.run(["mount", "-t", "tmpfs", "-o", "size=64k", "tmpfs", o], capture_output=True).returncode:
            self.skipTest("không được phép gắn ổ thử")
        try:
            save = o / "day.srm"
            cu = bytes([7]) + bytes(63)
            save.write_bytes(cu)
            rac = o / "rac"
            with open(rac, "wb", buffering=0) as f:
                try:
                    while f.write(bytes(4096)):
                        pass
                except OSError:
                    pass
            v = Van("240 160 16 60 dong", them=f"save={save}", moi_truong={"MONIKA_CHO_GHI_LAI": "1"})
            v.cho("R")
            self.giu_a(v, True)
            time.sleep(0.3)
            self.giu_a(v, False)
            self.assertEqual("hong-save", v.cho("E").decode())
            self.assertEqual(cu, save.read_bytes())
            self.assertEqual(0, v.dem("E", 2.5), "không nhắc đi nhắc lại")
            rac.unlink()
            self.assertEqual("lai-ghi-duoc-save", v.cho("E").decode())
            self.assertNotEqual(cu, save.read_bytes())
            v.thoat()
            self.assertEqual(["day.srm"], [f.name for f in o.iterdir()])
        finally:
            subprocess.run(["umount", o], check=True)

    def test_thoat_ma_khong_ghi_duoc_thi_noi_ro(self) -> None:
        """Ghi không được tới lúc thoát: báo riêng để Monika nói cho người chơi, không lặng lẽ mất."""
        save = T / "khong-co-thu-muc" / "x.srm"
        v = Van("240 160 16 60 dong", them=f"save={save}")
        v.cho("R")
        self.giu_a(v, True)
        time.sleep(0.2)
        v.gui("q")
        het = time.time() + 8
        while v.cho("E").decode() != "mat-save":
            self.assertLess(time.time(), het)
        v.p.wait(8)

    def test_o_luu_hong_thi_choi_tiep_cho_cu(self) -> None:
        v = Van("240 160 16 60 dong")
        v.cho("R")
        v.gui("P", b"\x01")
        v.gui("s")
        luu = v.cho("S")
        for o, dat in ((b"\xff" * 12, b"da-tai 0"), (b"\x01", b"da-tai 0"), (b"\x05" + b"\0" * 11, b"da-tai 1")):
            v.gui("l", o)
            self.assertEqual(dat, v.cho("E"))
            v.gui("s")
            self.assertEqual(luu if dat.endswith(b"0") else o, v.cho("S"), "ô lưu hỏng thì phải trả về chỗ đang chơi")
        v.thoat()

    def test_tuy_chon_loi_va_ma_cheat(self) -> None:
        do, lam, trang = b"\0\0\xff", b"\xff\0\0", b"\xff\xff\xff"
        v = Van("240 160 16 60 dong", them="opt.do_mau=lam")
        self.assertEqual("do_mau\x1dMàu ô giữa\x1dlam\x1dđỏ\x1fđỏ\x1elam\x1flam\x1c", v.cho("O").decode())
        c = Chung(v.cho("M"))
        self.mau_giua(v, c, lam)
        v.gui("n", "do_mau=tím".encode())  # lõi không có giá trị này
        v.gui("n", b"khong-co=1")
        self.mau_giua(v, c, lam)
        v.gui("n", "do_mau=đỏ".encode())
        self.mau_giua(v, c, do)
        v.gui("c", b"KHAC\n\nTRANG")
        self.mau_giua(v, c, trang)
        v.gui("c")
        self.mau_giua(v, c, do)
        v.thoat()
        c.nho.close()

    def test_doi_dia_va_chay_lai(self) -> None:
        v = Van("240 160 16 60 dong")
        san = v.cho("R").decode()
        self.assertIn("disks=2\ndisk=0\nstate=1", san)
        v.gui("d", b"\x01")
        self.assertEqual(b"dia 1 1", v.cho("E"))
        v.gui("d", b"\x05")  # không có đĩa này
        v.gui("d")
        v.gui("r")
        self.assertEqual("tin đã chạy lại", v.cho("E").decode())
        v.thoat()

    def test_phim_dien_thoai(self) -> None:
        v = Van("240 160 16 60 dong")
        for goi, ma in ((b"\x07\x01", "phím 13 1"), (b"\x0d\x00", "phím 35 0")):  # OK, #
            v.gui("K", goi)
            self.assertEqual("tin " + ma, v.cho("E").decode())
        v.gui("K", b"\x63\x01")  # không có phím này
        v.gui("K")
        v.thoat()

    @unittest.skipUnless(WIN, "rào là luật của Windows")
    def test_hang_rao(self) -> None:
        """Lõi bị game chiếm vẫn chỉ ghi được vào thư mục save của game; không rào thì mọi cách đều lọt, để biết bài thử là thật."""
        ngoai, save = T / "ngoai", T / "save của game"
        for rao, can in ((False, "tạo 1, sửa 1, xóa 1, mở chương trình 1"), (True, "phá: trong 1, tạo 0, sửa 0, xóa 0, mở chương trình 0")):
            for d in (ngoai, save):
                d.mkdir(exist_ok=True)
            (ngoai / "co-san.txt").write_text("x")
            (save / "trong.txt").write_text("cũ")  # tệp save có từ trước khi có rào cũng phải ghi tiếp được
            v = Van("240 160 16 60 pha", moi_truong={"MONIKA_PHA": str(ngoai)}, them=f"rao={save}" if rao else "")
            self.assertIn(can, v.cho("E").decode())
            v.cho("R")
            c = Chung(v.cho("M"))
            v.cho("H")
            self.assertIsNotNone(c.doc(), "trong rào vẫn phải đưa được hình")
            v.thoat()
            c.nho.close()
            self.assertEqual("x" if rao else None, (ngoai / "co-san.txt").read_text() if (ngoai / "co-san.txt").exists() else None)
            for f in ngoai.iterdir():
                f.unlink()

    def _bam(self, kieu: str, them: str = "") -> tuple[list[int], str]:
        """Bấm và nhả A nhiều lần; mỗi lần sau bao nhiêu hình thì ô giữa đổi màu. Hình nền phải đi đều từng lượt, kể cả lúc khung quay lại."""
        v = Van(f"240 160 16 60 {kieu}", chung=False, them=them)
        truoc, lech = None, 0

        def hinh() -> bool:
            nonlocal truoc, lech
            f = v.cho("F")[12:]
            lech += truoc is not None and f[:960] != truoc
            truoc = f[960:1920]  # dòng thứ hai của hình này là dòng đầu của hình sau
            return self.giua((240, 160, f), 4) == b"\x00\xff\x00\xff"

        for _ in range(50):
            hinh()
        ra = []
        for lan in range(12):
            bam = lan % 2 == 0
            v.gui("I", struct.pack("<HBhh", bam << 8, 1, 0, 0))
            n = 1
            while hinh() != bam:
                n += 1
                self.assertLess(n, 20)
            ra.append(n)
            for _ in range(5 + lan % 3):
                hinh()
        chu = v.thoat()
        self.assertEqual(0, lech, chu)
        return ra, chu

    def test_chay_truoc_bot_dung_do_tre_cua_game(self) -> None:
        for tre in (0, 1, 2, 3, 4):
            thuong, _ = self._bam(f"tre{tre}", "truoc=0")
            nhanh, chu = self._bam(f"tre{tre}")
            self.assertIn(f"mỗi lần bớt {float(tre)} lượt", chu) if tre else self.assertIn("chạy trước: 0 lần bấm", chu)
            self.assertAlmostEqual(tre, sum(thuong[2:]) / 10 - sum(nhanh[2:]) / 10, delta=0.5, msg=f"{thuong} {nhanh} {chu}")

    def test_chay_truoc_khong_dung_vao_save(self) -> None:
        """Lượt chạy thử và chạy lại không được để dấu vết trong save: bộ đếm trong save phải đúng bằng số lượt người chơi thấy."""
        save = T / "dem.srm"
        v = Van("240 160 16 60 tre3", them=f"save={save}")
        v.cho("R")
        time.sleep(0.8)
        for i in range(6):
            self.giu_a(v, i % 2 == 0)
            time.sleep(0.15)
        chu = v.thoat()
        self.assertIn("mỗi lần bớt 3.0 lượt", chu)
        self.assertIn(f"sau {struct.unpack_from('<I', save.read_bytes(), 4)[0]} khung hình", chu)

    def test_loi_khong_quay_lai_duoc_thi_khong_chay_truoc(self) -> None:
        v = Van("240 160 16 60 ngau")
        v.cho("R")
        time.sleep(1)
        self.assertIn("không chạy trước: không quay lại được y như cũ", v.thoat())

    def test_bam_roi_nha_ngay_van_tinh(self) -> None:
        v = Van("240 160 16 60 dong", chung=False)
        for _ in range(10):
            v.cho("F")
        for k in (1 << 8, 0):
            v.gui("I", struct.pack("<HBhh", k, 1, 0, 0))
        self.assertTrue(any(self.giua((240, 160, v.cho("F")[12:]), 4) == b"\x00\xff\x00\xff" for _ in range(8)))
        v.thoat()

    def test_choi_nhanh(self) -> None:
        v = Van("240 160 16 60 dong")
        v.gui("S", b"\x04")
        v.gui("S", b"\x63")  # ngoài khoảng cho phép thì bỏ qua
        v.gui("S")
        v.cho("R")
        v.gui("V", b"\x32")
        v.gui("s")
        dau = struct.unpack_from("<I", v.cho("S"))[0]
        time.sleep(1)
        v.gui("s")
        self.assertAlmostEqual(240, struct.unpack_from("<I", v.cho("S"))[0] - dau, delta=40)
        v.thoat()

    @unittest.skipIf(WIN, "đọc RAM của tiến trình qua /proc")
    def test_ruot_tep_game_khong_nam_lai_trong_ram(self) -> None:
        v = Van("240 160 16 60 dong" + "\n" * (64 << 20))
        v.cho("R")
        v.cho("M")
        ram = {d.split(":")[0]: int(d.split()[1]) for d in Path(f"/proc/{v.p.pid}/status").read_text().splitlines() if d.startswith(("RssAnon", "RssFile", "VmHWM"))}
        self.assertLess(ram["RssAnon"] + ram["RssFile"], 30_000, ram)
        v.thoat()

    def test_mo_khong_duoc_thi_bao_ma_thoat(self) -> None:
        """Lõi hỏng ra mã 3, game hỏng ra mã 4, thiếu lời dặn ra mã 64: Monika dựa vào đó để báo đúng chuyện."""
        rom = T / "hong.gba"
        rom.write_text("khong phai game")
        for dan, ma in ((f"core={T / 'khong-co.dll'}\nrom={rom}", 3), (f"core={T / 'loi.dll'}\nrom={rom}", 4), (f"core={T / 'loi.dll'}\nrom={T / 'khong-co.gba'}", 4), ("rom=x", 64)):
            o = dan.encode()
            p = subprocess.run([T / "khung.exe"], input=b"O" + struct.pack("<I", len(o)) + o, capture_output=True, timeout=10)
            self.assertEqual(ma, p.returncode, dan)

    @unittest.skipIf(WIN, "màn hình giả chỉ có trên Linux")
    def test_chay_dung_nhip_man(self) -> None:
        for hz, khop in (("60", True), ("59.94", True), ("120", True), ("144", False), ("50", False)):
            v = Van("240 160 16 59.7275 dong", moi_truong={"MONIKA_MAN_GIA": hz})
            time.sleep(1)
            self.assertEqual(khop, "khớp nhịp màn" in v.thoat(), f"màn {hz} Hz")


if __name__ == "__main__":
    dung()
    unittest.main(verbosity=2)
