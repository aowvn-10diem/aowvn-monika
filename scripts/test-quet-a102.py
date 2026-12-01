#!/usr/bin/env python3
"""Test offline cho scripts/quet-a102.py — không gọi gh thật, không đụng issue thật."""
import importlib.util
import io
import json
import pathlib
import unittest
from unittest import mock

DUONG_DAN = pathlib.Path(__file__).with_name("quet-a102.py")
spec = importlib.util.spec_from_file_location("quet_a102", DUONG_DAN)
quet = importlib.util.module_from_spec(spec)
spec.loader.exec_module(quet)

NHAN = [{"name": "crash-moi"}]
KHOI = "<!-- aow-crash-v100:{\"signature\":\"abc\"} -->\n"
KHET = "\n<!-- /aow-crash-v100 -->\n"


def than(loai, chinh_thuc="có", co_khoi=True):
    """Dựng thân issue giống hệt crash-issue-bot sinh ra."""
    dong = [
        "Lõi: \x60desmume\x60 · Loại: \x60%s\x60 · Chữ ký: \x60abc\x60" % loai,
        "Bản app: \x600.8.15 (60)\x60",
    ]
    if chinh_thuc is not None:
        dong.append("Chứng thư: \x60c46902e97029/…\x60 · Chính thức: %s" % chinh_thuc)
    if co_khoi:
        return KHOI + "\n".join(dong) + KHET
    return "\n".join(dong)


def issue(so, loai="anr", chinh_thuc="có", co_khoi=True, nhan=None):
    return {
        "number": so,
        "title": "crash %d" % so,
        "labels": nhan if nhan is not None else NHAN,
        "body": than(loai, chinh_thuc, co_khoi),
    }


class Gia:
    """Thay gh: trả danh sách issue cố định, ghi lại mọi lời gọi."""

    def __init__(self, issues):
        self.issues = issues
        self.goi = []

    def __call__(self, args):
        self.goi.append(list(args))
        if "list" in args:
            return json.dumps(self.issues, ensure_ascii=False)
        if "close" in args:
            return ""
        raise AssertionError("lời gọi gh lạ: %r" % (args,))

    @property
    def close(self):
        return [g for g in self.goi if "close" in g]


def chay(argv, env=None):
    out = io.StringIO()
    ma = quet.main(argv, env=env or {}, out=out)
    return ma, out.getvalue()


class PhanLoai(unittest.TestCase):
    def test_1_bon_nhom(self):
        self.assertEqual(quet.phan_loai(than("native", "không")), quet.NHOM_KHONG_CHINH_THUC)
        self.assertEqual(quet.phan_loai(than("killed", "có")), quet.NHOM_KILLED)
        self.assertEqual(quet.phan_loai(than("noexit", "có")), quet.NHOM_NOEXIT)
        self.assertEqual(quet.phan_loai(than("anr", "có")), quet.NHOM_GIU_MO)
        self.assertEqual(quet.phan_loai(than("core-error", None)), quet.NHOM_GIU_MO)


class ChotAnToan(unittest.TestCase):
    def test_2_bo_qua_549(self):
        gia = Gia([issue(549, "killed"), issue(714, "killed")])
        with mock.patch.object(quet, "chay_gh", gia):
            ma, out = chay(["--apply"], {"CONFIRM_A102": "1"})
        self.assertEqual(ma, 0)
        self.assertEqual([g[2] for g in gia.close], ["714"])
        self.assertIn("#549", out)
        self.assertIn("bỏ qua (issue theo dõi)", out)

    def test_3_bo_qua_thieu_khoi_chu_ky(self):
        gia = Gia([issue(385, "killed", co_khoi=False), issue(714, "killed")])
        with mock.patch.object(quet, "chay_gh", gia):
            ma, out = chay(["--apply"], {"CONFIRM_A102": "1"})
        self.assertEqual([g[2] for g in gia.close], ["714"])
        self.assertIn("bỏ qua (thiếu khối chữ ký)", out)
        self.assertEqual(ma, 0)

    def test_4_dry_run_khong_dong(self):
        gia = Gia([issue(714, "anr"), issue(709, "killed"), issue(385, "native", "không")])
        with mock.patch.object(quet, "chay_gh", gia):
            ma, out = chay([], {})
        self.assertEqual(ma, 0)
        self.assertEqual(gia.close, [])
        self.assertIn("DRY-RUN", out)
        self.assertIn("Sẽ đóng 2 issue", out)

    def test_5_apply_thieu_confirm_thi_tu_choi(self):
        gia = Gia([issue(714, "killed")])
        with mock.patch.object(quet, "chay_gh", gia):
            ma, out = chay(["--apply"], {})
        self.assertEqual(ma, 2)
        self.assertEqual(gia.goi, [])
        self.assertIn("TỪ CHỐI", out)

    def test_6_apply_du_confirm_dong_dung_3_nhom(self):
        gia = Gia([
            issue(714, "anr", "có"),
            issue(709, "killed", "có"),
            issue(705, "noexit", "có"),
            issue(385, "native", "không"),
            issue(549, "killed", "có"),
        ])
        with mock.patch.object(quet, "chay_gh", gia):
            ma, out = chay(["--apply"], {"CONFIRM_A102": "1"})
        self.assertEqual(ma, 0)
        da_dong = {g[2]: g for g in gia.close}
        self.assertEqual(sorted(da_dong), ["385", "705", "709"])
        for g in gia.close:
            self.assertIn("--reason", g)
            self.assertEqual(g[g.index("--reason") + 1], "not planned")
            self.assertIn("Điều kiện mở lại", g[g.index("--comment") + 1])
        soan = {g[2]: g[g.index("--comment") + 1] for g in gia.close}
        self.assertEqual(soan["385"], quet.COMMENT[quet.NHOM_KHONG_CHINH_THUC])
        self.assertEqual(soan["709"], quet.COMMENT[quet.NHOM_KILLED])
        self.assertEqual(soan["705"], quet.COMMENT[quet.NHOM_NOEXIT])
        self.assertIn("#549", soan["709"])
        self.assertNotIn("ĐÃ ĐÓNG #714", out)  # giữ mở, không đóng
        self.assertIn("ĐÃ ĐÓNG #709", out)
        self.assertIn("đóng 3 issue", out)


if __name__ == "__main__":
    unittest.main(verbosity=2)
