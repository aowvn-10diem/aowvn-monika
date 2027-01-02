#!/usr/bin/env python3
"""Test offline cho tao-trang-ghep.py: gói giả, không mạng."""
import hashlib
import importlib.util
import json
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("tao_trang", ROOT / "scripts/tao-trang-ghep.py")
tool = importlib.util.module_from_spec(spec)
spec.loader.exec_module(tool)
tool.time.sleep = lambda _: None

COMMIT = "a" * 40
PATCH = b"BPS1" + bytes(40)
SHA = hashlib.sha256(PATCH).hexdigest()
CONFIG = {"systems": [{"id": "nds", "name": "Nintendo DS"}]}
BASE = f"{tool.RAW}/{COMMIT}/ghep/va/tro-thu/"


class Case(unittest.TestCase):
    def setUp(self):
        self.dir = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.web, self.out = self.dir / "web", self.dir / "out"
        self.entry = {"id": "tro-thu-vi-0011aabb", "title": "Trò Thử", "system": "nds", "romCrc32": "0011aabb", "romSha1": "",
                      "romSize": 1000, "patchUrl": BASE + "patch.bps", "patchSha256": SHA, "version": "1.0", "romRegion": "USA"}
        self.manifest = {"formatVersion": 1, "id": self.entry["id"], "game": "Trò Thử", "system": "nds", "patchFormat": "BPS",
                         "patchFile": "patch.bps", "patchSha256": SHA, "version": "1.0",
                         "sources": [{"crc32": "0011aabb", "size": 1000, "nameHint": "Tro Thu (USA).nds"}]}
        self.inputs = {"thu_muc": "tro-thu", "commit": COMMIT, "ghi_de": "false"}
        self.urls = []

    def run_check(self):
        def fetch(url, limit, sink):
            self.urls.append(url)
            path = self.dir / "goi.zip"
            with zipfile.ZipFile(path, "w") as z:
                z.writestr("manifest.json", json.dumps(self.manifest))
                z.writestr("patch.bps", PATCH)
            sink(path.read_bytes())

        self.inputs["goi"] = json.dumps({"formatVersion": 1, "patches": [self.entry]})
        return tool.check({"inputs": self.inputs}, CONFIG, self.web, self.out, fetch)

    def test_page_data_has_what_the_page_reads(self):
        page = self.run_check()
        self.assertEqual(self.urls, [BASE + "ban-va.monikapatch"])
        self.assertEqual(page, {"title": "Trò Thử", "system": "Nintendo DS", "version": "1.0", "romName": "Tro Thu (USA).nds",
                                "region": "Mỹ (USA)", "pack": "ban-va.monikapatch"})
        self.assertTrue((self.out / "ban-va.monikapatch").is_file())
        done = tool.add_links(self.out, "https://pixeldrain.com/u/Ab1", "https://pixeldrain.com/u/Cd2", "0.8.34", "77")
        self.assertEqual(json.loads((self.out / "goi.json").read_text("utf-8")), done)
        self.assertEqual((done["apk"], done["pc"], done["apkVersion"], done["luot"]),
                         ("https://pixeldrain.com/u/Ab1", "https://pixeldrain.com/u/Cd2", "0.8.34", 77))

    def test_existing_page_needs_explicit_replace(self):
        (self.web / "ghep/va/tro-thu").mkdir(parents=True)
        with self.assertRaisesRegex(tool.PackError, "đã có"):
            self.run_check()
        self.inputs["ghi_de"] = "true"
        self.run_check()

    def test_bad_inputs_are_rejected(self):
        for key, value in (("thu_muc", "../x"), ("thu_muc", ""), ("thu_muc", "Tro"), ("commit", "main"), ("commit", COMMIT + "\n")):
            with self.subTest(key=key, value=value):
                saved, self.inputs[key] = self.inputs[key], value
                self.assertRaises(tool.PackError, self.run_check)
                self.inputs[key] = saved

    def test_patch_must_come_from_the_sent_commit(self):
        self.entry["patchUrl"] = "https://example.com/patch.bps"
        self.assertRaisesRegex(tool.PackError, "commit", self.run_check)

    def test_pack_and_page_must_describe_the_same_game(self):
        for change in ({"game": "Khác"}, {"system": "gba"}, {"version": "2"}, {"sources": [{"crc32": "00000000", "size": 1000}]}):
            with self.subTest(change=change):
                saved, self.manifest = self.manifest, {**self.manifest, **change}
                self.assertRaisesRegex(tool.PackError, "không khớp", self.run_check)
                self.manifest = saved

    def test_large_pack_is_joined_from_parts(self):
        path = self.dir / "goi.zip"
        with zipfile.ZipFile(path, "w") as z:
            z.writestr("manifest.json", json.dumps(self.manifest))
            z.writestr("patch.bps", PATCH)
        whole = path.read_bytes()
        files = {f"{BASE}ban-va.monikapatch.{n + 1:03d}": whole[n * 200:(n + 1) * 200] for n in range(-(-len(whole) // 200))}
        fail = [f"{BASE}ban-va.monikapatch.002"]

        def fetch(url, limit, sink):
            if url in fail:  # rớt giữa chừng: phần dở phải bị bỏ đi trước khi tải lại
                fail.remove(url)
                sink(b"do dang")
                raise tool.PackError("rớt mạng")
            sink(files[url])

        self.entry["patchUrl"] = BASE + "ban-va.monikapatch"
        self.inputs |= {"so_phan": str(len(files)), "goi": json.dumps({"formatVersion": 1, "patches": [self.entry]})}
        self.assertGreater(len(files), 2)
        tool.check({"inputs": self.inputs}, CONFIG, self.web, self.out, fetch)
        self.assertEqual((self.out / "ban-va.monikapatch").read_bytes(), whole)
        for bad in ("0", "99", "-1", "2; ls", "1\n"):
            self.inputs["so_phan"] = bad
            with self.subTest(bad=bad), self.assertRaisesRegex(tool.PackError, "số phần"):
                tool.check({"inputs": self.inputs}, CONFIG, self.web, self.out, fetch)

    def test_large_pack_link_replaces_the_page_file(self):
        self.run_check()
        pix = "https://pixeldrain.com/u/"
        self.assertEqual(tool.add_links(self.out, pix + "a", pix + "b", "0.8.34", "1", pix + "c")["pack"], pix + "c")
        self.assertRaises(tool.PackError, tool.add_links, self.out, pix + "a", pix + "b", "0.8.34", "1", "https://example.com/c")

    def test_links_must_be_pixeldrain(self):
        self.run_check()
        for apk in ("", "https://example.com/u/a", "https://pixeldrain.com/u/a b"):
            self.assertRaises(tool.PackError, tool.add_links, self.out, apk, "https://pixeldrain.com/u/a", "0.8.34", "1")


if __name__ == "__main__":
    unittest.main()
