#!/usr/bin/env python3
"""Test không cần mạng cho phat-hanh.py."""
import importlib.util
import tempfile
import unittest
import zipfile
from pathlib import Path

HERE = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("phat_hanh", HERE / "phat-hanh.py")
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.app = Path(temp.name, "MonikaPC")
        self.put("MonikaPC.exe")
        for f in ("MonikaGame.exe", "bin/jawt.dll", "app/lop-game.txt", "runtime/bin/server/classes.jsa", "app/resources/chao/chao.png", "khung/monika-khung.exe", "khung/monika-giai-nen.exe", "nano/nano_j2me_libretro.dll"):
            self.put(f)
        self.put("app/MonikaPC.cfg", "[JavaOptions]\njava-options=-Dmonika.maPhienBan=2\njava-options=-Dmonika.chinhChu=true\n")
        self.put("app/MonikaGame.cfg", "[JavaOptions]\njava-options=-Djava.security.manager=allow\n")
        for f in ("retroarch/retroarch.exe", "retroarch/cores/mgba_libretro.dll", "giay-phep/DOC-TRUOC.txt", "giay-phep/AowVN-Monika-GPLv3.txt",
                  "java/freej2me.jar", "giay-phep/freej2me/SUA-DOI.txt"):
            self.put(f"app/resources/{f}")

    def put(self, name, text="x"):
        path = self.app / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8")

    def test_version_comes_from_the_real_gradle_file(self):
        name, code = m.version((HERE.parent / "build.gradle.kts").read_text(encoding="utf-8"))
        self.assertRegex(name, r"^\d+\.\d+\.\d+$")
        self.assertGreaterEqual(code, 1)
        for bad in ("", 'val tenPhienBan = "0.2"\nval maPhienBan = 2', 'val tenPhienBan = "0.2.0"\nval maPhienBan = 0'):
            with self.assertRaises(ValueError):
                m.version(bad)

    def test_version_code_must_go_up(self):
        m.check_newer(1, {})
        m.check_newer(3, {"pcApp": {"latestVersionCode": 2}})
        with self.assertRaises(ValueError):
            m.check_newer(2, {"pcApp": {"latestVersionCode": 2}})

    def test_every_release_says_what_is_new(self):
        text = (HERE / "co-gi-moi.md").read_text(encoding="utf-8")
        name, _ = m.version((HERE.parent / "build.gradle.kts").read_text(encoding="utf-8"))
        self.assertTrue(m.changes(text, name).startswith("- "))
        self.assertEqual(m.changes("## 0.2.0\n- a\n\n## 0.1.0\n- b\n", "0.2.0"), "- a")
        for bad in ("9.9.9", "0.1"):
            with self.assertRaises(ValueError):
                m.changes(text, bad)

    def test_good_app_is_zipped_under_one_folder(self):
        files = m.check_app(self.app, 2, ("mgba",))
        out = self.app.parent / "x.zip"
        m.write_zip(out, self.app, files)
        with zipfile.ZipFile(out) as z:
            self.assertIn("MonikaPC/MonikaPC.exe", z.namelist())
            self.assertEqual({n.split("/")[0] for n in z.namelist()}, {"MonikaPC"})

    def test_wrong_app_is_refused(self):
        with self.assertRaisesRegex(ValueError, "maPhienBan=3"):
            m.check_app(self.app, 3, ("mgba",))
        with self.assertRaisesRegex(ValueError, "thiếu lõi flycast"):
            m.check_app(self.app, 2, ("mgba", "flycast"))
        self.put("app/MonikaPC.cfg", "java-options=-Dmonika.maPhienBan=2\n")
        with self.assertRaisesRegex(ValueError, "chinhChu"):
            m.check_app(self.app, 2, ("mgba",))

    def test_java_runner_needs_its_fence_and_its_license(self):
        self.put("app/MonikaGame.cfg", "[JavaOptions]\n")
        (self.app / "app/resources/giay-phep/freej2me/SUA-DOI.txt").unlink()
        with self.assertRaisesRegex(ValueError, "thiếu SUA-DOI.txt.*java.security.manager"):
            m.check_app(self.app, 2, ("mgba",))

    def test_games_and_missing_licenses_are_refused(self):
        self.put("app/resources/thu.GBA")
        (self.app / "app/resources/giay-phep/DOC-TRUOC.txt").unlink()
        with self.assertRaisesRegex(ValueError, "thiếu DOC-TRUOC.txt.*có tệp game"):
            m.check_app(self.app, 2, ("mgba",))

    def test_class_lists_ship_but_archives_of_the_build_machine_do_not(self):
        (self.app / "app/lop-game.txt").unlink()
        self.put("app/monika.jsa")
        with self.assertRaisesRegex(ValueError, "thiếu lop-game.txt.*kho lớp không được đóng gói app.monika.jsa"):
            m.check_app(self.app, 2, ("mgba",))

    def test_notes_carry_hash_source_and_config_sample(self):
        text = m.notes("0.2.0", 2, {"MonikaPC-0.2.0.zip": "ab" * 32, m.setup_name("0.2.0"): "de" * 32}, "c" * 40, "- Dòng một.\n- Dòng hai.")
        for part in ("ab" * 32, "de" * 32, "MonikaPC-0.2.0-cai-dat.exe", "c" * 40, '"latestVersionCode": 2', "releases/tag/pc-v0.2.0", "- Dòng hai.", '"changelog": "Dòng một.\\nDòng hai."'):
            self.assertIn(part, text)


if __name__ == "__main__":
    unittest.main()
