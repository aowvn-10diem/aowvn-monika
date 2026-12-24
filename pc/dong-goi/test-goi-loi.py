#!/usr/bin/env python3
"""Test không cần mạng cho goi-loi.py."""
import hashlib
import importlib.util
import json
import subprocess
import tempfile
import unittest
from unittest import mock
from pathlib import Path

spec = importlib.util.spec_from_file_location("goi", Path(__file__).with_name("goi-loi.py"))
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

SHA = "d9d6cd0" + "a" * 33


def fake(commits=(), tree=(), text=""):
    def ask(path, *_):
        if "/commits/" in path:
            for sha in commits:
                if sha.startswith(path.rsplit("/", 1)[-1]):
                    return json.dumps({"sha": sha}).encode()
            raise subprocess.CalledProcessError(1, "gh", stderr=b"gh: No commit found (HTTP 422)")
        if "/git/trees/" in path:
            return json.dumps({"tree": [{"type": "blob", "path": p} for p in tree]}).encode()
        return text.encode()
    return ask


class PackTest(unittest.TestCase):
    def test_commit_comes_from_the_core_not_from_head(self):
        data = b"\0v0.5.0 d9d6cd0\0khac 1234567\0khong deadbeefcafe1234\0"
        self.assertEqual(m.commit_marks(data), ["1234567", "d9d6cd0"])
        self.assertEqual(m.source_commit("a/b", m.commit_marks(data), fake([SHA])), SHA)
        with self.assertRaises(ValueError):
            m.source_commit("a/b", [], fake([SHA]))
        with self.assertRaises(ValueError):
            m.source_commit("a/b", ["1234567", "d9d6cd0"], fake([SHA, "1234567" + "b" * 33]))

    def test_network_error_is_not_read_as_missing_commit(self):
        def broken(*_):
            raise subprocess.CalledProcessError(1, "gh", stderr=b"HTTP 502")
        with self.assertRaises(subprocess.CalledProcessError):
            m.source_commit("a/b", ["d9d6cd0"], broken)

    def test_license_must_be_present_and_of_the_right_kind(self):
        gpl = "GNU GENERAL PUBLIC LICENSE\n   Version 2, June 1991"
        self.assertEqual(list(m.licenses("a/b", SHA, "GPL-2.0", fake(tree=["src/a.c", "COPYING"], text=gpl))), ["COPYING"])
        for tree, text in ((["src/a.c"], gpl), (["COPYING"], "chữ khác"), (["LICENSE"], "GNU GENERAL PUBLIC LICENSE\nVersion 3, 29 June 2007")):
            with self.assertRaises(ValueError):
                m.licenses("a/b", SHA, "GPL-2.0", fake(tree=tree, text=text))

    def test_gpl_notice_without_full_text_gets_the_full_text(self):
        notice = "distributed under the terms of the GNU General Public License as published by\nthe FSF; version 2 of the License."
        files = m.licenses("a/b", SHA, "GPL-2.0", fake(tree=["stella/license.txt"], text=notice))
        self.assertEqual(sorted(files), ["GPL-2.0.txt", "stella/license.txt"])
        self.assertRegex(files["GPL-2.0.txt"], m.LICENSE_TEXT["GPL-2.0"])
        with self.assertRaises(ValueError):
            m.licenses("a/b", SHA, "GPL-2.0", fake(tree=["license.txt"], text="GNU General Public License, version 3"))

    def test_only_windows_64_bit_and_system_libraries(self):
        dll = bytearray(256)
        dll[:2], dll[0x3C], dll[128:132], dll[132:134] = b"MZ", 128, b"PE\0\0", b"\x64\x86"
        m.check_dll(bytes(dll))
        dll[132:134] = b"\x4c\x01"
        for bad in (bytes(dll), b"\x7fELF" + bytes(300)):
            with self.assertRaises(ValueError):
                m.check_dll(bad)
        self.assertEqual(m.missing_dlls("DLL Name: KERNEL32.dll\nDLL Name: libstdc++-6.dll"), ["libstdc++-6.dll"])
        with self.assertRaises(ValueError):
            m.missing_dlls("")

    def test_bundled_core_must_match_its_source_note(self):
        dll = bytearray(256)
        dll[:2], dll[0x3C], dll[128:132], dll[132:134] = b"MZ", 128, b"PE\0\0", b"\x64\x86"
        run = mock.patch.object(m.subprocess, "run", return_value=mock.Mock(stdout="DLL Name: KERNEL32.dll"))
        with tempfile.TemporaryDirectory() as d, run:
            core, note = Path(d, "x.dll"), Path(d, "NGUON.txt")
            core.write_bytes(dll + b"v1 d9d6cd0\0")
            note.write_text(f"X\nGiấy phép: GPL-2.0\nMã nguồn: https://github.com/a/b/tree/{SHA}\n", encoding="utf-8")
            m.check_bundled(core, Path(d))
            self.assertTrue(Path(d, "GPL-2.0.txt").is_file())
            for bad in (note.read_text("utf-8").replace(SHA, "b" * 40), note.read_text("utf-8").replace("GPL-2.0", "Zlib"), "X"):
                note.write_text(bad, encoding="utf-8")
                with self.assertRaises(ValueError):
                    m.check_bundled(core, Path(d))

    def test_same_content_gives_the_same_hash(self):
        with tempfile.TemporaryDirectory() as d:
            a, b = Path(d, "a.zip"), Path(d, "b.zip")
            m.write_zip(a, {"x": b"1", "y": b"2"})
            m.write_zip(b, {"y": b"2", "x": b"1"})
            self.assertEqual(hashlib.sha256(a.read_bytes()).digest(), hashlib.sha256(b.read_bytes()).digest())

    def test_tag_family_and_non_commercial_cores(self):
        for tag in ("main", "cores-windows-0", "cores-windows-1;echo", "cores-gb-gba-nes-1"):
            with self.assertRaises(ValueError):
                m.prepare(Path("khong-dung"), tag, Path("khong-dung"))
        self.assertFalse({"snes9x", "genesis_plus_gx"} & set(m.CORES), "chờ sếp quyết giấy phép")


if __name__ == "__main__":
    unittest.main()
