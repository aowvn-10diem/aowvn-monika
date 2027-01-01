#!/usr/bin/env python3
"""Kiểm phần không cần máy ảo của bài chơi thử trước khi ra bản: game thử, cách đọc màu, bảng kết quả."""
import contextlib
import importlib.util
import io
import json
import os
import struct
import sys
import tempfile
import unittest
import unittest.mock
from pathlib import Path
from unittest import mock

ROOT = Path(__file__).resolve().parents[1]


def load(name):
    spec = importlib.util.spec_from_file_location(name.replace("-", "_"), ROOT / f"scripts/{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


rom, may, bang = load("choi-thu-rom"), load("choi-thu-android"), load("choi-thu-bang")


class GameThu(unittest.TestCase):
    def test_every_system_has_a_game_and_is_in_config(self):
        ids = {s["id"] for s in json.loads((ROOT / "config/monika-config.json").read_text(encoding="utf-8"))["systems"]}
        self.assertEqual(set(), set(may.HE) - ids)
        with tempfile.TemporaryDirectory() as out, mock.patch.object(rom, "java", lambda: b"jar"):
            rom.tao(Path(out))
            for he, cf in may.HE.items():
                if he != "rpg2k":  # game mẫu của EasyRPG, tải lúc chạy
                    self.assertTrue((Path(out) / cf["tep"]).stat().st_size, he)

    def test_branches_land_on_their_labels(self):
        a = rom.Arm()
        a.o("dau")
        a.mov(0, 1)
        a.b("dau", a.NE)
        a.li(1, 0x12345678)
        self.assertEqual((0xE3A00001, 0x1AFFFFFD, 0xE51F1004, 0x12345678), struct.unpack("<4I", a.xong()))
        m = rom.Mips()
        m.o("dau")
        m.beq(0, 0, "dau")
        m.la(4, "dau")
        self.assertEqual((0x1000FFFF, 0, 0x3C048001, 0x34840000), struct.unpack("<4I", m.xong(0x80010000)))

    def test_psp_disc_has_the_boot_file_where_the_console_looks(self):
        dia = rom.psp()
        self.assertEqual(b"\x01CD001", dia[16 * 2048:16 * 2048 + 6])
        o = dia.index(b"\x7fELF")
        self.assertEqual(0, o % 2048)
        dau_tep = struct.pack("<I", o // 2048)
        self.assertIn(dau_tep, dia[20 * 2048:o])
        self.assertIn(b"EBOOT.BIN", dia[20 * 2048:o])


class DocMau(unittest.TestCase):
    def test_pure_and_washed_out_colours(self):
        for diem, ten in (((248, 0, 0), "đỏ"), ((230, 97, 115), "đỏ"), ((0, 252, 0), "xanh lá"), ((0, 0, 255), "xanh dương"),
                          ((248, 248, 0), "vàng"), ((248, 0, 248), "tím"), ((0, 248, 248), "xanh lơ"),
                          ((255, 255, 255), None), ((20, 0, 0), None), ((90, 90, 90), None)):
            self.assertEqual(ten, may.loai(diem), diem)

    def test_cheat_file_name_uses_the_same_hash_as_the_app(self):
        self.assertEqual(99162322, may.java_hash("hello"))
        self.assertEqual(-641911555, may.java_hash("/data/data/com.aow.monika/files/choi-thu/cheat/psp/psp.iso"))


class BangKetQua(unittest.TestCase):
    def chay(self, sua=lambda kq: None, needs=None, bo=()):
        with tempfile.TemporaryDirectory() as goc:
            for api, nen in bang.MAY.items():
                for nhom in bang.NHOM:
                    if (api, nhom) in bo:
                        continue
                    kq = {"nen": nen, "bao_cao": [], "he": {nhom: {"ten": f"Hệ {nhom}", "loi": "x", "buoc": {"Vào game": {"dat": True, "ghi": "3 giây"}}}}}
                    if nhom == "con-lai":
                        kq["va_viet_hoa"] = {"dat": True, "ghi": ""}
                    if api == "34":
                        sua(kq)
                    tep = Path(goc) / f"choi-thu-android-{api}-{nhom}" / "ket-qua.json"
                    tep.parent.mkdir()
                    tep.write_text(json.dumps(kq), encoding="utf-8")
            needs = {k: {"result": "success"} for k in ("chuan-bi", "android", "nhap-game")} | {"windows": {"result": "skipped"}} | (needs or {})
            ra = io.StringIO()
            env = {"NEEDS": json.dumps(needs), "GITHUB_STEP_SUMMARY": "", "HE": "", "TAG": "v1.2.3"}
            with mock.patch.dict(os.environ, env), contextlib.redirect_stdout(ra):
                return bang.main(Path(goc)), ra.getvalue()

    def test_all_green(self):
        ma, text = self.chay()
        self.assertEqual(0, ma, text)
        self.assertIn("ĐẠT", text.splitlines()[0])
        self.assertIn("| Hệ uu-tien | x | ✅✅ |", text)

    def test_system_one_emulator_cannot_run_is_explained_not_red(self):
        def nghi(kq):
            if he := kq["he"].get("uu-tien"):
                he.update(bo="lớp dịch ARM quá cũ", buoc={})
        ma, text = self.chay(nghi)
        self.assertEqual(0, ma, text)
        self.assertIn("| Hệ uu-tien | x | ✅– |", text)
        self.assertIn("Hệ uu-tien không thử trên Android 14: lớp dịch ARM quá cũ", text)
        for ma_he, cf in may.HE.items():
            self.assertLess(len(cf.get("bo", {})), len(bang.MAY), f"{ma_he}: phải còn ít nhất một máy ảo thử")

    def test_system_that_needed_a_second_try_is_green_but_said_out_loud(self):
        def lan_hai(kq):
            if he := kq["he"].get("uu-tien"):
                he["lan_dau"] = "Ô lưu: menu không có mục"
        ma, text = self.chay(lan_hai)
        self.assertEqual(0, ma, text)
        self.assertIn("Hệ uu-tien trên Android 14 đạt ở lần thử thứ hai. Lần đầu hỏng ở Ô lưu: menu không có mục.", text)

    def test_a_crash_is_never_retried(self):
        for sap, so_lan in ((False, 1), (True, 2)):
            lan = []
            class Gia:
                def __init__(self, *_): pass
                def chay(self):
                    lan.append(1)
                    return {"ten": "x", "buoc": {"Ô lưu": {"dat": len(lan) > 1, "ghi": "hỏng"}, "Không sập": {"dat": sap, "ghi": ""}}}
            with unittest.mock.patch.multiple(may, MotHe=Gia, may_ao_song=lambda: True, bao_cao_app=lambda: [], chuan_bi=lambda _: None, sh=lambda *_: ""):
                he = may.thu_mot_he("gba", unittest.mock.Mock(), {"bao_cao": []})
            self.assertEqual(so_lan, len(lan))
            self.assertEqual(sap, "lan_dau" in he)

    def test_any_failure_or_missing_machine_is_red(self):
        def hong(kq): kq["he"].get("uu-tien", {"buoc": {}})["buoc"]["Cheat"] = {"dat": False, "ghi": "cần màn vàng"}
        def bao(kq): kq["bao_cao"] = ["engine:libretro: native"]
        def va(kq): kq["va_viet_hoa"] = {"dat": False, "ghi": "không thấy nút"}
        for ten, tham_so, chu in (
            ("một bước lỗi", {"sua": hong}, "Android 14 · Hệ uu-tien · Cheat: cần màn vàng"),
            ("app tự ghi báo cáo", {"sua": bao}, "báo cáo lỗi"),
            ("vá Việt hóa lỗi", {"sua": va}, "không thấy nút"),
            ("thiếu một máy ảo", {"bo": [("30", "uu-tien")]}, "máy ảo không trả kết quả"),
            ("nhập game lỗi", {"needs": {"nhap-game": {"result": "failure"}}}, "nhập game"),
            ("không dựng được", {"needs": {"chuan-bi": {"result": "failure"}}}, "không chuẩn bị được"),
            ("Windows lỗi", {"needs": {"windows": {"result": "failure"}}}, "Windows"),
        ):
            with self.subTest(ten):
                ma, text = self.chay(**tham_so)
                self.assertEqual(1, ma, text)
                self.assertIn(chu, text)


if __name__ == "__main__":
    sys.exit(unittest.main())
