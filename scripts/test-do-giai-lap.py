#!/usr/bin/env python3
"""Kiểm phần đọc số của do-giai-lap.py bằng dữ liệu mẫu (offline)."""
import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("do", Path(__file__).with_name("do-giai-lap.py"))
do = importlib.util.module_from_spec(spec)
spec.loader.exec_module(do)


def stat(tid, ten, u, s):
    return f"{tid} ({ten}) S 1 1 0 0 -1 4194624 10 0 0 0 {u} {s} 0 0 20 0 30 0 100 1 1 0"


class DocSo(unittest.TestCase):
    def test_cpu_theo_luong(self):
        truoc = do.doc_stat("\n".join([stat(10, "ow.monika:game", 100, 10), stat(20, "GLThread 77", 50, 0)]))
        sau = do.doc_stat("\n".join([stat(10, "ow.monika:game", 110, 20), stat(20, "GLThread 77", 150, 0), stat(30, "ten (la) 2", 5, 5)]))
        self.assertEqual({"cpu": 130.0, "cpu_gl": 100.0, "cpu_ui": 20.0}, do.cpu(truoc, sau, 10, 10))

    def test_nhip_khung_hinh(self):
        ms = 1_000_000
        moc = [0, 16, 32, 64, 80]
        text = "16666666\n" + "\n".join(f"{1} {(100 + m) * ms} {1}" for m in moc) + f"\n1 {2**63 - 1} 1\n0 0 0\n"
        khoang = do.nhip(text)
        self.assertEqual([16, 16, 32, 16], khoang)
        self.assertEqual({"fps": 50.0, "giat": 25.0}, do.tom_nhip(khoang, 1000 / 60))
        self.assertEqual({}, do.tom_nhip([], 16))

    def test_dong_perf(self):
        d = "1767.1 1 2 I libretrodroid: perf secs=5.0 drawn=300 run=1200 avg_us=2100 max_us=9800 slow=1 audio_missing=50\nkhac"
        self.assertEqual([{"secs": 5.0, "drawn": 300, "run": 1200, "avg_us": 2100, "max_us": 9800, "slow": 1, "audio_missing": 50}], do.doc_perf(d))

    def test_gio_bo_qua_log_cu(self):
        log = "  100.5 I ActivityTaskManager: START u0 RetroActivity\n  200.25 I ActivityTaskManager: START u0 RetroActivity"
        self.assertEqual(200.25, do.lay_gio(log, "START u0", "RetroActivity", 150))
        self.assertEqual(0, do.lay_gio(log, "MonikaGame", "loading-dismissed", 0))

    def test_bang(self):
        self.assertEqual({"mo": 200}, do.trung_vi([{"mo": 100}, {"mo": 200}, {"mo": 900}]))
        self.assertEqual(["| gba | Mở game (ms) | 200 | 150 | -25% |"], do.dong_bang("gba", {"mo": 200}, {"mo": 150}))
        self.assertEqual(["| gba | Một lượt lõi (µs) | – | 150 |  |"], do.dong_bang("gba", {}, {"luot": 150}))


if __name__ == "__main__":
    unittest.main()
