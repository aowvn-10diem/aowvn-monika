#!/usr/bin/env python3
"""Test offline cho scripts/play-bundle.py (V212): ma trận lõi Play, Ruffle ghim, kiểm và đổ lõi vào AAB."""
import base64
import copy
import hashlib
import importlib.util
import io
import json
import struct
import tarfile
import tempfile
import unittest
import zipfile
from pathlib import Path

SPEC = importlib.util.spec_from_file_location("playbundle", Path(__file__).with_name("play-bundle.py"))
pb = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(pb)
SOURCES = json.loads(pb.SOURCES_LOCK.read_text(encoding="utf-8"))


def elf(abi, align):
    """ELF động tối thiểu đúng ABI, một PT_LOAD với p_align cho trước."""
    cls, machine = pb.ABI_MACHINE[abi]
    if cls == 2:
        header = bytearray(64)
        header[:6] = b"\x7fELF\x02\x01"
        struct.pack_into("<HH", header, 16, 3, machine)
        struct.pack_into("<Q", header, 32, 64)
        struct.pack_into("<HH", header, 54, 56, 1)
        ph = struct.pack("<IIQQQQQQ", 1, 5, 0, 0, 0, 0, 0, align)
    else:
        header = bytearray(52)
        header[:6] = b"\x7fELF\x01\x01"
        struct.pack_into("<HH", header, 16, 3, machine)
        struct.pack_into("<I", header, 28, 52)
        struct.pack_into("<HH", header, 42, 32, 1)
        ph = struct.pack("<IIIIIIII", 1, 0, 0, 0, 0, 0, 5, align)
    return bytes(header) + ph


def tgz(entries):
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w:gz") as archive:
        for name, content in entries.items():
            info = tarfile.TarInfo(name)
            info.size = len(content)
            archive.addfile(info, io.BytesIO(content))
    return buffer.getvalue()


def sha(data):
    return hashlib.sha256(data).hexdigest()


class PlayLockTest(unittest.TestCase):
    def setUp(self):
        self.real = json.loads(pb.PLAY_LOCK.read_text(encoding="utf-8"))
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.path = Path(self.temp.name) / "lock.json"

    def load(self, data):
        self.path.write_text(json.dumps(data), encoding="utf-8")
        return pb.load_play_lock(self.path)

    def test_real_lock_plans_required_cores_from_v198_recipes(self):
        matrix, cmake = pb.plan(pb.load_play_lock())
        pairs = [(i["core"], i["abi"]) for i in matrix["include"]]
        self.assertEqual(pairs, [("fceumm", "arm64-v8a"), ("fceumm", "armeabi-v7a"),
                                 ("gambatte", "arm64-v8a"), ("gambatte", "armeabi-v7a"),
                                 ("melondsds", "arm64-v8a"), ("mgba", "arm64-v8a"), ("mgba", "armeabi-v7a"),
                                 ("pcsx_rearmed", "arm64-v8a"), ("pcsx_rearmed", "armeabi-v7a"),
                                 ("ppsspp", "arm64-v8a"), ("ppsspp", "armeabi-v7a")])
        for item in matrix["include"]:
            self.assertEqual(item["commit"], SOURCES["cores"][item["core"]]["commit"])
            self.assertRegex(item["ndk"], r"^[0-9.]+$")
        self.assertEqual(cmake, SOURCES["toolchain"]["cmake"])

    def test_non_commercial_and_unpinned_sources_are_rejected(self):
        bad = copy.deepcopy(self.real)
        bad["cores"]["snes9x"] = {**bad["cores"]["mgba"], "source": "engines/sources.lock.json#cores.snes9x"}
        with self.assertRaisesRegex(ValueError, "Non-commercial"):
            self.load(bad)
        bad = copy.deepcopy(self.real)
        bad["cores"]["mgba"]["source"] = "engines/sources.lock.json#cores.ppsspp"
        with self.assertRaisesRegex(ValueError, "công thức"):
            self.load(bad)

    def test_bad_abi_sha_or_system_files_are_rejected(self):
        for change, pattern in [(lambda d: d["cores"]["mgba"].update(abis=["x86"]), "ABI"),
                                (lambda d: d["cores"]["mgba"].update(abis=[]), "ABI"),
                                (lambda d: d["cores"]["mgba"].update(sha256={"arm64-v8a": "abc"}), "sha256"),
                                (lambda d: d["cores"]["melondsds"].update(sha256={"armeabi-v7a": "a" * 64}), "sha256"),
                                (lambda d: d["cores"]["mgba"].update(systemFiles="mgba-bios"), "hệ thống"),
                                (lambda d: d.update(jniName="{core}.so"), "jniName")]:
            data = copy.deepcopy(self.real)
            change(data)
            with self.subTest(pattern=pattern), self.assertRaisesRegex(ValueError, pattern):
                self.load(data)

    def test_play_abi_without_v198_build_is_rejected(self):
        data = copy.deepcopy(self.real)
        data["cores"]["melondsds"]["abis"] = ["arm64-v8a", "armeabi-v7a"]
        with self.assertRaisesRegex(ValueError, "chưa dựng melondsds/armeabi-v7a"):
            pb.plan(self.load(data))
        data = copy.deepcopy(self.real)
        data["cores"]["mgba"]["license"] = "GPL-2.0-only"
        with self.assertRaisesRegex(ValueError, "Giấy phép"):
            pb.plan(self.load(data))

    def test_ruffle_url_only_from_npm_registry(self):
        self.assertEqual(pb.ruffle_url(self.real), "https://registry.npmjs.org/@ruffle-rs/ruffle/-/ruffle-0.8.0.tgz")
        for url in ["https://cdn.jsdelivr.net/npm/@ruffle-rs/ruffle@0.8.0/ruffle.tgz",
                    "http://registry.npmjs.org/@ruffle-rs/ruffle/-/ruffle-0.8.0.tgz",
                    "https://registry.npmjs.org/@ruffle-rs/ruffle/-/ruffle-0.9.0.tgz"]:
            data = copy.deepcopy(self.real)
            data["ruffle"]["tarball"] = url
            with self.subTest(url=url), self.assertRaisesRegex(ValueError, "registry"):
                pb.ruffle_url(data)


class RuffleTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.files = {"ruffle.js": b"window.RufflePlayer={}", "core.wasm": b"\0asm"}
        self.lock = {"ruffle": {"package": "@ruffle-rs/ruffle", "version": "0.8.0",
                                "tarball": "https://registry.npmjs.org/@ruffle-rs/ruffle/-/ruffle-0.8.0.tgz",
                                "assetDir": "ruffle", "files": {k: sha(v) for k, v in self.files.items()}}}

    def pack(self, entries):
        data = tgz(entries)
        self.lock["ruffle"]["integrity"] = "sha512-" + base64.b64encode(hashlib.sha512(data).digest()).decode()
        self.lock["ruffle"]["tarballSha256"] = sha(data)
        path = self.root / "ruffle.tgz"
        path.write_bytes(data)
        return path

    def test_only_listed_files_are_copied_flat(self):
        path = self.pack({**{"package/" + k: v for k, v in self.files.items()},
                          "package/ruffle.js.map": b"{}", "package/../../evil.js": b"x"})
        names = pb.stage_ruffle(self.lock, path, self.root / "out")
        self.assertEqual(names, ["core.wasm", "ruffle.js"])
        self.assertEqual(sorted(p.name for p in (self.root / "out/ruffle").iterdir()), ["core.wasm", "ruffle.js"])
        self.assertFalse((self.root / "evil.js").exists())

    def test_tampered_tarball_or_file_is_rejected(self):
        path = self.pack({"package/" + k: v for k, v in self.files.items()})
        path.write_bytes(path.read_bytes() + b"\0")
        with self.assertRaisesRegex(ValueError, "integrity"):
            pb.stage_ruffle(self.lock, path, self.root / "out")
        path = self.pack({"package/ruffle.js": b"khac", "package/core.wasm": self.files["core.wasm"]})
        with self.assertRaisesRegex(ValueError, "ruffle.js"):
            pb.stage_ruffle(self.lock, path, self.root / "out2")
        path = self.pack({"package/ruffle.js": self.files["ruffle.js"]})
        with self.assertRaisesRegex(ValueError, "thiếu tệp core.wasm"):
            pb.stage_ruffle(self.lock, path, self.root / "out3")


class StageTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.lock = {"schemaVersion": 1, "jniName": "lib{core}_libretro_android.so", "cores": {
            "mgba": {"systems": ["gba"], "abis": ["arm64-v8a", "armeabi-v7a"], "license": "MPL-2.0",
                     "source": "engines/sources.lock.json#cores.mgba", "sha256": {}},
            "ppsspp": {"systems": ["psp"], "abis": ["arm64-v8a"], "license": "GPL-2.0-or-later",
                       "source": "engines/sources.lock.json#cores.ppsspp", "systemFiles": "ppsspp-system",
                       "sha256": {}}}}
        self.artifacts = self.root / "loi"
        for core, abis in (("mgba", ["arm64-v8a", "armeabi-v7a"]), ("ppsspp", ["arm64-v8a"])):
            for abi in abis:
                self.make(core, abi)

    def make(self, core, abi, align=16384, manifest=None, so=None):
        recipe = SOURCES["cores"][core]
        data = so if so is not None else elf(abi, align)
        name = core + "_libretro_android.so"
        meta = {"core": core, "abi": abi, "repository": recipe["repository"], "commit": recipe["commit"],
                "license": recipe["license"], "buildId": "ab12", "files": {name: {"sha256": sha(data)}}}
        meta.update(manifest or {})
        where = self.artifacts / f"play-core-{core}-{abi}"
        where.mkdir(parents=True, exist_ok=True)
        pack = where / f"{core}-{abi}.zip"
        with zipfile.ZipFile(pack, "w") as archive:
            archive.writestr(name, data)
            archive.writestr("manifest.json", json.dumps(meta))
            archive.writestr("SOURCE.txt", recipe["repository"])
            archive.writestr("LICENSES/LICENSE", "license text")
        files = {pack.name: pack.read_bytes()}
        if core == "ppsspp":
            source = where / f"ppsspp-{recipe['commit']}-source.tar.gz"
            source.write_bytes(tgz({"ppsspp/assets/flash0/font/ltn0.pgf": b"font",
                                    "ppsspp/assets/ppge_atlas.zim": b"atlas", "ppsspp/Core/Core.cpp": b"code"}))
            files[source.name] = source.read_bytes()
        (where / "SHA256SUMS").write_text("".join(f"{sha(v)}  {k}\n" for k, v in sorted(files.items())))
        return data

    def run_stage(self):
        return pb.stage(self.lock, self.artifacts, self.root / "jni", self.root / "assets", self.root / "bao-cao")

    def test_good_cores_are_staged_with_licenses_and_system_files(self):
        rows = self.run_stage()
        self.assertEqual(sorted(p.relative_to(self.root / "jni").as_posix() for p in (self.root / "jni").rglob("*.so")),
                         ["arm64-v8a/libmgba_libretro_android.so", "arm64-v8a/libppsspp_libretro_android.so",
                          "armeabi-v7a/libmgba_libretro_android.so"])
        with zipfile.ZipFile(self.root / "assets/play-cores/system/ppsspp.zip") as archive:
            self.assertEqual(sorted(archive.namelist()), ["PPSSPP/flash0/font/ltn0.pgf", "PPSSPP/ppge_atlas.zim"])
        self.assertTrue((self.root / "bao-cao/giay-phep/mgba-arm64-v8a/LICENSES/LICENSE").is_file())
        self.assertIn("MPL-2.0", (self.root / "bao-cao/LOI-VA-GIAY-PHEP.md").read_text(encoding="utf-8"))
        filled = json.loads((self.root / "bao-cao/play-cores.lock.da-dien.json").read_text(encoding="utf-8"))
        self.assertEqual(set(filled["cores"]["mgba"]["sha256"]), {"arm64-v8a", "armeabi-v7a"})
        self.assertEqual({r["lockSha256"] for r in rows if r["abi"] != "(tệp hệ thống)"}, {"chưa ghim"})

    def test_arm64_core_not_16k_aligned_is_rejected_but_armv7_is_not_required(self):
        self.make("mgba", "armeabi-v7a", align=4096)
        self.make("ppsspp", "arm64-v8a", align=4096)
        with self.assertRaisesRegex(ValueError, "ppsspp/arm64-v8a: chưa căn trang 16 KB") as caught:
            self.run_stage()
        self.assertNotIn("mgba/armeabi-v7a", str(caught.exception))

    def test_tampered_pack_wrong_commit_wrong_abi_and_pinned_mismatch_are_rejected(self):
        cases = [
            (lambda: (self.artifacts / "play-core-mgba-arm64-v8a/mgba-arm64-v8a.zip").write_bytes(b"PK\x05\x06" + b"\0" * 18),
             "SHA256SUMS"),
            (lambda: self.make("mgba", "arm64-v8a", manifest={"commit": "b" * 40}), "manifest.commit"),
            (lambda: self.make("mgba", "arm64-v8a", so=elf("armeabi-v7a", 16384)), "ELF sai ABI"),
            (lambda: self.make("mgba", "arm64-v8a", manifest={"files": {}}), "manifest"),
            (lambda: self.lock["cores"]["mgba"].update(sha256={"arm64-v8a": "c" * 64}), "khác tệp khóa"),
            (lambda: (self.artifacts / "play-core-ppsspp-arm64-v8a/SHA256SUMS").unlink(), "thiếu SHA256SUMS"),
        ]
        for change, pattern in cases:
            with self.subTest(pattern=pattern):
                self.setUp()
                change()
                with self.assertRaisesRegex(ValueError, pattern):
                    self.run_stage()

    def test_pinned_sha_match_is_reported(self):
        data = self.make("mgba", "arm64-v8a")
        self.lock["cores"]["mgba"]["sha256"] = {"arm64-v8a": sha(data)}
        rows = self.run_stage()
        self.assertEqual([r["lockSha256"] for r in rows if (r["core"], r["abi"]) == ("mgba", "arm64-v8a")], ["khớp"])

    def test_existing_output_is_not_overwritten(self):
        (self.root / "jni/arm64-v8a").mkdir(parents=True)
        (self.root / "jni/arm64-v8a/libla.so").write_bytes(b"x")
        with self.assertRaisesRegex(ValueError, "không ghi đè"):
            self.run_stage()

    def test_missing_system_source_is_rejected(self):
        recipe = SOURCES["cores"]["ppsspp"]
        (self.artifacts / f"play-core-ppsspp-arm64-v8a/ppsspp-{recipe['commit']}-source.tar.gz").unlink()
        with self.assertRaisesRegex(ValueError, "ppsspp/tệp hệ thống: thiếu mã nguồn"):
            self.run_stage()


class ModuleStageTest(StageTest):
    """V212 PR 2b: --modules đổ mỗi lõi vào thư mục module Play riêng; gói chính không còn lõi nào."""

    def run_stage(self):
        return pb.stage(self.lock, self.artifacts, self.root / "jni", self.root / "assets", self.root / "bao-cao",
                        modules=self.root / "modules")

    def test_good_cores_are_staged_with_licenses_and_system_files(self):
        rows = self.run_stage()
        modules = self.root / "modules"
        self.assertEqual(sorted(p.relative_to(modules).as_posix() for p in modules.rglob("*") if p.is_file()),
                         ["mgba/jni/arm64-v8a/libmgba_libretro_android.so",
                          "mgba/jni/armeabi-v7a/libmgba_libretro_android.so",
                          "ppsspp/assets/play-cores/system/ppsspp.zip",
                          "ppsspp/jni/arm64-v8a/libppsspp_libretro_android.so",
                          "ppsspp/jni/armeabi-v7a/libppsspp_abi_placeholder.so"])
        self.assertFalse((self.root / "jni").exists(), "gói chính không được có lõi khi dùng module")
        self.assertFalse((self.root / "assets/play-cores").exists())
        self.assertEqual({r["module"] for r in rows}, {"playcore_mgba", "playcore_ppsspp"})
        self.assertIn("| playcore_ppsspp |", (self.root / "bao-cao/LOI-VA-GIAY-PHEP.md").read_text(encoding="utf-8"))

    def test_every_module_gets_the_same_abis_as_the_base(self):
        self.run_stage()
        for core in self.lock["cores"]:
            abis = {p.name for p in (self.root / "modules" / core / "jni").iterdir()}
            self.assertEqual(abis, set(pb.ABI_MACHINE), core)
        for abi in pb.ABI_MACHINE:
            data = pb.empty_library(abi)
            self.assertEqual(pb.check_elf(data, abi), pb.PAGE_ALIGN)

    def test_existing_output_is_not_overwritten(self):
        (self.root / "modules/mgba").mkdir(parents=True)
        with self.assertRaisesRegex(ValueError, "không ghi đè"):
            self.run_stage()


class ModuleManifestTest(unittest.TestCase):
    """V212 PR 2b: mỗi lõi trong tệp khóa có module tải khi cần, gộp vào APK chung, không mã, có tên hiện."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.lock = pb.load_play_lock()
        self.dir = self.root / "playcores"
        for core in self.lock["cores"]:
            target = self.dir / core / "src/main/AndroidManifest.xml"
            target.parent.mkdir(parents=True)
            target.write_bytes((pb.MODULES_DIR / core / "src/main/AndroidManifest.xml").read_bytes())
        self.titles = self.root / "playcores.xml"
        self.titles.write_bytes(pb.MODULE_TITLES.read_bytes())

    def check(self):
        return pb.check_modules(self.lock, self.dir, self.titles)

    def test_real_modules_match_lock(self):
        self.assertEqual(pb.check_modules(self.lock), ["playcore_" + c for c in sorted(self.lock["cores"])])
        self.assertEqual(self.check(), pb.check_modules(self.lock))

    def edit(self, core, old, new):
        path = self.dir / core / "src/main/AndroidManifest.xml"
        text = path.read_text(encoding="utf-8")
        self.assertIn(old, text)
        path.write_text(text.replace(old, new), encoding="utf-8")

    def test_bad_modules_are_rejected(self):
        cases = [
            (lambda: self.edit("mgba", "<dist:on-demand />", "<dist:install-time />"), "on-demand"),
            (lambda: self.edit("mgba", 'dist:include="true"', 'dist:include="false"'), "fusing"),
            (lambda: self.edit("mgba", 'android:hasCode="false" />',
                               'android:hasCode="true"><service android:name="x" /></application>'), "không được có mã"),
            (lambda: self.edit("mgba", "<application", '<uses-permission android:name="a" />\n    <application'),
             "chỉ được có"),
            (lambda: self.edit("ppsspp", "playcore_title_ppsspp", "playcore_title_mgba"), "dist:title"),
            (lambda: (self.dir / "snes9x").mkdir(), "module thừa"),
            (lambda: (self.dir / "melondsds/src/main/AndroidManifest.xml").unlink(), "manifest hỏng"),
            (lambda: self.titles.write_text("<resources/>", encoding="utf-8"), "thiếu tên module"),
        ]
        for change, pattern in cases:
            with self.subTest(pattern=pattern):
                self.setUp()
                change()
                with self.assertRaisesRegex(ValueError, pattern):
                    self.check()
        lock = copy.deepcopy(self.lock)
        lock["cores"]["vba_next"] = lock["cores"]["mgba"]
        with self.assertRaisesRegex(ValueError, "thiếu module playcores/vba_next"):
            pb.check_modules(lock, self.dir, self.titles)

    def test_gradle_reads_the_same_lock_and_module_name(self):
        root = pb.ROOT
        settings = (root / "settings.gradle.kts").read_text(encoding="utf-8")
        app = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
        common = (root / "build.gradle.kts").read_text(encoding="utf-8")
        for text in (settings, app):
            self.assertIn('providers.gradleProperty("monika.playModules").orNull == "true"', text)
            self.assertIn("engines/play-cores.lock.json", text)
        self.assertIn('":playcore_$core"', settings)
        self.assertIn('":playcore_$it"', app)
        self.assertIn('startsWith("playcore_")', common)
        self.assertIn("com.android.dynamic-feature", common)
        core_modules = (root / "app/src/play/java/vn/aow/monika/runner/CoreModules.kt").read_text(encoding="utf-8")
        self.assertIn('const val PREFIX = "playcore_"', core_modules)
        self.assertEqual(pb.MODULE_PREFIX, "playcore_")
        # Thư viện Play chỉ vào bản Play; bản GitHub không kéo.
        self.assertIn('"playImplementation"(libs.play.feature.delivery)', app)
        self.assertNotIn("implementation(libs.play.feature.delivery)", app.replace('"playImplementation"(libs.play.feature.delivery)', ""))
        for source in ("github", "main"):
            self.assertFalse(any("com.google.android.play.core" in p.read_text(encoding="utf-8")
                                 for p in (root / "app/src" / source).rglob("*.kt")), source)


class AabLayoutTest(unittest.TestCase):
    """V212 PR 2b: lõi trong AAB nằm đúng module của nó (hoặc base khi tắt module)."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.lock = pb.load_play_lock()

    def names(self, modules):
        out = ["base/manifest/AndroidManifest.xml", "base/lib/arm64-v8a/libretrodroid.so"]
        for core, item in self.lock["cores"].items():
            home = "playcore_" + core if modules else "base"
            if modules:
                out.append(f"{home}/manifest/AndroidManifest.xml")
            out += [f"{home}/lib/{abi}/lib{core}_libretro_android.so" for abi in item["abis"]]
            if item.get("systemFiles"):
                out.append(f"{home}/assets/play-cores/system/{core}.zip")
        return out

    def aab(self, names):
        path = Path(self.temp.name) / "app.aab"
        with zipfile.ZipFile(path, "w") as archive:
            for name in names:
                archive.writestr(name, b"x")
        return path

    def test_cores_in_their_modules_or_in_base(self):
        table = pb.aab_layout(self.lock, self.aab(self.names(True)), modules=True)
        self.assertIn("| ppsspp | playcore_ppsspp |", table)
        table = pb.aab_layout(self.lock, self.aab(self.names(False)), modules=False)
        self.assertIn("| ppsspp | base |", table)

    def test_misplaced_missing_or_unknown_module_fails(self):
        good = self.names(True)
        cases = [
            ([n for n in good if n != "playcore_mgba/lib/armeabi-v7a/libmgba_libretro_android.so"], "thiếu playcore_mgba"),
            (good + ["base/lib/arm64-v8a/libmgba_libretro_android.so"], "mgba còn nằm ở base"),
            ([n for n in good if not n.startswith("playcore_ppsspp/assets/")], "thiếu playcore_ppsspp/assets"),
            (good + ["base/assets/play-cores/system/ppsspp.zip"], "tệp hệ thống ppsspp còn nằm ở base"),
            ([n for n in good if n != "playcore_melondsds/manifest/AndroidManifest.xml"], "thiếu module playcore_melondsds"),
            (good + ["playcore_snes9x/manifest/AndroidManifest.xml"], "module lạ playcore_snes9x"),
        ]
        for names, pattern in cases:
            with self.subTest(pattern=pattern), self.assertRaisesRegex(ValueError, pattern):
                pb.aab_layout(self.lock, self.aab(names), modules=True)
        with self.assertRaisesRegex(ValueError, "mgba còn nằm ở playcore_mgba"):
            pb.aab_layout(self.lock, self.aab(self.names(False) + ["playcore_mgba/lib/arm64-v8a/libmgba_libretro_android.so"]),
                          modules=False)

    def test_cli_requires_choosing_modules_or_base(self):
        path = self.aab(self.names(True))
        self.assertEqual(pb.main(["aab", "--aab", str(path), "--modules"]), 0)
        with self.assertRaises(SystemExit):
            pb.main(["aab", "--aab", str(path)])


class ApkTableTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.lock = pb.load_play_lock()
        self.names = [f"lib/{abi}/lib{core}_libretro_android.so"
                      for core, item in self.lock["cores"].items() for abi in item["abis"]]
        self.names += ["assets/play-cores/system/ppsspp.zip"]
        self.names += ["assets/ruffle/" + f for f in self.lock["ruffle"]["files"]]

    def apk(self, names):
        path = Path(self.temp.name) / "u.apk"
        with zipfile.ZipFile(path, "w") as archive:
            for name in names:
                archive.writestr(name, b"x")
        return path

    def test_complete_apk_prints_table(self):
        table = pb.apk_table(self.lock, self.apk(self.names))
        self.assertIn("| nds | melondsds | có | — |", table)
        self.assertIn("| psp | ppsspp | có | có |", table)
        self.assertIn("ruffle 0.8.0", table)

    def test_missing_core_system_file_or_ruffle_fails(self):
        for drop in ["lib/armeabi-v7a/libmgba_libretro_android.so", "assets/play-cores/system/ppsspp.zip",
                     "assets/ruffle/ruffle.js"]:
            with self.subTest(drop=drop), self.assertRaisesRegex(ValueError, "thiếu"):
                pb.apk_table(self.lock, self.apk([n for n in self.names if n != drop]))



class LicenseTextTest(unittest.TestCase):
    def test_real_lock_has_full_text_for_every_license(self):
        found = pb.check_license_texts(pb.load_play_lock())
        self.assertTrue({"GPL-2.0", "GPL-3.0", "MPL-2.0", "MIT", "Apache-2.0"} <= set(found))

    def test_spdx_expressions(self):
        self.assertEqual(pb.spdx_ids("MIT OR Apache-2.0"), ["MIT", "Apache-2.0"])
        self.assertEqual(pb.spdx_ids("GPL-2.0-or-later"), ["GPL-2.0"])
        self.assertEqual(pb.spdx_ids("GPL-2.0-only"), ["GPL-2.0"])

    def test_missing_text_stops_the_build(self):
        lock = copy.deepcopy(pb.load_play_lock())
        lock["cores"]["mgba"]["license"] = "BSD-3-Clause"
        with self.assertRaisesRegex(ValueError, "mgba: BSD-3-Clause"):
            pb.check_license_texts(lock)
        with tempfile.TemporaryDirectory() as empty:
            with self.assertRaisesRegex(ValueError, "thiếu toàn văn"):
                pb.check_license_texts(pb.load_play_lock(), empty)

if __name__ == "__main__":
    unittest.main()
