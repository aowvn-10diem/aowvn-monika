#!/usr/bin/env python3
"""Kiểm phần đọc số của do-giai-lap.py bằng dữ liệu mẫu (offline)."""
import importlib.util
import unittest
from pathlib import Path

spec = importlib.util.spec_from_file_location("do", Path(__file__).with_name("do-giai-lap.py"))
do = importlib.util.module_from_spec(spec)
spec.loader.exec_module(do)
spec_app = importlib.util.spec_from_file_location("do_app", Path(__file__).with_name("do-app.py"))
app = importlib.util.module_from_spec(spec_app)
spec_app.loader.exec_module(app)


def stat(tid, ten, u, s):
    return f"{tid} ({ten}) S 1 1 0 0 -1 4194624 10 0 0 0 {u} {s} 0 0 20 0 30 0 100 1 1 0"
spec_mo = importlib.util.spec_from_file_location("do_mo", Path(__file__).with_name("do-mo-game.py"))
mo_game = importlib.util.module_from_spec(spec_mo)
spec_mo.loader.exec_module(mo_game)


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

    def test_ram_tung_phan(self):
        mem = ("  Native Heap   999999\n App Summary\n                       Pss(KB)   Rss(KB)\n"
               "           Java Heap:    10240     20480\n         Native Heap:     5120      6000\n"
               "            Graphics:        0         0\n           TOTAL PSS:    51200            TOTAL RSS:   90000\n")
        self.assertEqual({"java": 10.0, "native": 5.0, "do_hoa": 0.0, "pss": 50.0}, app.doc_phan(mem))

    def test_chang_mo_game(self):
        d = "1.0 1 2 I MonikaGame: startup process=210ms activity=85ms core-check=3ms core-load-game=120ms done=0ms (hiện tại) total=900ms"
        self.assertEqual({"process": 210, "activity": 85, "core-check": 3, "core-load-game": 120, "done": 0, "total": 900}, mo_game.doc_chang("khác\n" + d))
        self.assertEqual({}, mo_game.doc_chang(""))

    def test_hinh_dau_khong_tinh_luong_giao_dien(self):
        d = ("10.000 1 2 I ActivityTaskManager: START u0 {cmp=x/RetroActivity}\n"
             "10.800 1 2 I MonikaGame: picture-visible\n"
             "{cho}11.200 1 2 I MonikaGame: startup process=0ms activity=30ms core-init=50ms picture=400ms done=0ms (hiện tại) total=1100ms\n"
             "11.300 1 2 I MonikaGame: pad-ready")
        self.assertEqual((800, 1300), tuple(mo_game.moc_libretro(d.replace("{cho}", ""), 1200, 10.0)[k] for k in ("mo", "phim")))
        # Màn chờ đã hiện thì nó che hình game tới lúc được gỡ.
        cho = "10.700 1 2 I MonikaGame: loading-shown\n"
        self.assertEqual(1200, mo_game.moc_libretro(d.replace("{cho}", cho), 1200, 10.0)["mo"])
        # Bản cũ không có mốc hình đầu và mốc phím.
        self.assertEqual({"mo": 1200, "total": 900}, mo_game.moc_libretro("1.0 1 2 I MonikaGame: startup total=900ms", 1200, 10.0))

    def test_khung_dau_len_man(self):
        cho = 2**63 - 1
        self.assertEqual(7_000, mo_game.khung_dau(f"16666666\n0 0 0\n1 7000 1\n2 9000 2\n3 {cho} 3\n"))
        self.assertEqual(0, mo_game.khung_dau("16666666\n" + "1 5 1\n" * 127))  # khung đầu đã trôi khỏi sổ
        self.assertEqual(0, mo_game.khung_dau(""))

    def test_moc_game_java(self):
        d = ("9.000 1 2 I x: loadMIDletList main: cũ\n10.400 1 2 I y: loadMIDletList main: Thu from dex:/a\n"
             f"10.900 1 2 I ActivityTaskManager: Displayed {mo_game.PKG}/javax.microedition.shell.MicroActivity for user 0: +900ms")
        self.assertEqual({"java-chay": 400, "man-hien": 900}, mo_game.moc_he_thong(d, 10.0))

    def test_do_thuan_khac_mau_giao_dien(self):
        class Anh:
            def __init__(self, p): self.p = p
            def resize(self, *_): return self
            def getdata(self): return [self.p] * 10
        self.assertEqual(1, mo_game.do_thuan(Anh((255, 0, 0))))
        self.assertEqual(0, mo_game.do_thuan(Anh((232, 64, 88))))

    def test_game_java_da_san(self):
        xml = '<map>\n    <string name="/data/do/java.jar">17:40&#10;/data/j2me/converted/Thu_1&#10;Thu</string>\n</map>'
        self.assertEqual("/data/j2me/converted/Thu_1", mo_game.java_da_san(xml, "/data/do/java.jar"))
        self.assertEqual("/data/j2me/converted/Thu_1", mo_game.java_da_san(xml.replace("&#10;", "\n"), "/data/do/java.jar"))
        self.assertIsNone(mo_game.java_da_san("", "/data/do/java.jar"))

    def test_ram_theo_vung(self):
        v = ("7f00-7f10 r-xp 00000000 fe:00 12   /data/app/~~a==/com.aow.monika-b==/lib/arm64/libx.so\nPss:   2048 kB\nPrivate_Dirty:   1024 kB\n"
             "7f10-7f20 rw-p 00000000 00:00 0 \nPss:   512 kB\nPrivate_Dirty:   512 kB\n7f20-7f30 rw-p 00000000 00:00 0\nPss:   512 kB\nPrivate_Dirty:   0 kB\n")
        self.assertEqual({"app:libx.so": (2.0, 1.0), "[vô danh]": (1.0, 0.5)}, app.doc_smaps(v))

    def test_do_tre_bo_dong_chua_do_duoc(self):
        perf = do.doc_perf("I libretrodroid: perf secs=5.0 drawn=300 show_us=30000 key_us=40000 keys=3\nI libretrodroid: perf secs=5.0 drawn=300 show_us=50000 key_us=80000 keys=1\n"
                           "I libretrodroid: perf secs=5.0 drawn=300 show_us=0 key_us=0 keys=0")
        self.assertEqual({"phim": 50.0, "hinh": 40.0}, do.do_tre(perf))
        self.assertEqual({}, do.do_tre(perf[2:]))


if __name__ == "__main__":
    unittest.main()
