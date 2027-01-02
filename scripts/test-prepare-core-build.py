#!/usr/bin/env python3
"""Test offline các cổng nguồn/ABI/phụ thuộc và chuẩn bị artifact V198."""
import contextlib
import copy
import importlib.util
import io
import json
import os
import subprocess
import tempfile
import unittest
import zipfile
from pathlib import Path
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("corebuild", Path(__file__).with_name("prepare-core-build.py"))
corebuild = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(corebuild)


class CoreBuildTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        self.lock_path = self.root / "lock.json"
        self.config = corebuild.ROOT / "config/monika-config.json"
        self.raw = json.loads((corebuild.ROOT / "engines/sources.lock.json").read_text())
        self.write(self.raw)

    def write(self, data):
        self.lock_path.write_text(json.dumps(data))

    def load(self):
        return corebuild.load_lock(self.lock_path, self.config)

    def test_plan_builds_only_implemented_abis(self):
        lock = self.load()
        items = corebuild.plan(lock)["include"]
        self.assertEqual([(i["core"], i["abi"]) for i in items], [
            ("citra", "arm64-v8a"),
            ("fceumm", "arm64-v8a"), ("fceumm", "armeabi-v7a"),
            ("gambatte", "arm64-v8a"), ("gambatte", "armeabi-v7a"),
            ("melondsds", "arm64-v8a"),
            ("mgba", "arm64-v8a"), ("mgba", "armeabi-v7a"),
            ("pcsx_rearmed", "arm64-v8a"), ("pcsx_rearmed", "armeabi-v7a"),
            ("ppsspp", "arm64-v8a"), ("ppsspp", "armeabi-v7a")])
        self.assertEqual((items[0]["ndk"], items[0]["timeout"]), ("29.0.14206865", 120))
        self.assertEqual((items[1]["ndk"], items[1]["timeout"]), ("22.1.7171670", 25))
        self.assertEqual(len(lock["inventory"]["cores"]), 22)
        self.assertEqual(len(set(lock["inventory"]["cores"]) - set(lock["cores"])), 15)

    def test_repository_recipe_and_license_are_bound_to_each_core(self):
        for name, wrong in [('fceumm', 'gambatte'), ('gambatte', 'fceumm'), ('mgba', 'fceumm'), ('ppsspp', 'mgba'), ('citra', 'mgba'),
                            ('pcsx_rearmed', 'fceumm'), ('melondsds', 'mgba')]:
            for key in ['repository', 'recipe', 'license', 'licenseFiles']:
                data = copy.deepcopy(self.raw)
                data['cores'][name][key] = data['cores'][wrong][key]
                self.write(data)
                with self.subTest(core=name, key=key), self.assertRaisesRegex(ValueError, 'recipe'):
                    self.load()

    def test_reject_mutable_or_short_commits(self):
        for sha in ["HEAD", "master", "7a542dab", "a" * 39, "a" * 40 + "\n"]:
            with self.subTest(sha=sha):
                data = copy.deepcopy(self.raw)
                data["cores"]["fceumm"]["commit"] = sha
                self.write(data)
                with self.assertRaisesRegex(ValueError, "SHA"):
                    self.load()

    def test_inventory_drift_and_duplicate_fail(self):
        for key in ["cores", "modules", "additional"]:
            for change in ["missing", "duplicate"]:
                data = copy.deepcopy(self.raw)
                if change == "missing":
                    data["inventory"][key].pop()
                else:
                    data["inventory"][key].append(data["inventory"][key][0])
                self.write(data)
                with self.subTest(key=key, change=change), self.assertRaises(ValueError):
                    self.load()

    def test_reject_unreviewed_recipe_inputs(self):
        cases = [("repository", "https://example.org/malicious.git"),
                 ("recipe", "echo anything"), ("abis", ["x86_64"]), ("abis", []),
                 ("abis", ["arm64-v8a", "arm64-v8a"]), ("submodules", ["HEAD"]),
                 ("patches", ["unhashed.patch"]), ("dependencies", ["latest"]),
                 ("licenseFiles", ["../Copying"])]
        for key, value in cases:
            data = copy.deepcopy(self.raw)
            data["cores"]["fceumm"][key] = value
            self.write(data)
            with self.subTest(key=key, value=value), self.assertRaises(ValueError):
                self.load()

    def test_wrong_toolchain_fails(self):
        for version in ["latest", "22.1.7171670\n"]:
            data = copy.deepcopy(self.raw)
            data["toolchain"]["ndk"] = version
            self.write(data)
            with self.assertRaises(ValueError):
                self.load()
        self.write(self.raw)
        ndk = self.root / "ndk"
        ndk.mkdir()
        (ndk / "source.properties").write_text("Pkg.Revision = 25.2.9519653\n")
        with patch.object(corebuild, "checkout") as fetch:
            with self.assertRaisesRegex(ValueError, "NDK"):
                corebuild.prepare(self.load(), "fceumm", "arm64-v8a", ndk,
                                  self.root / "out", self.lock_path)
            fetch.assert_not_called()

    def test_unknown_core_abi_fails_before_network(self):
        with patch.object(corebuild, "checkout") as fetch:
            for core, abi in [("snes9x", "arm64-v8a"), ("melondsds", "armeabi-v7a"), ("fceumm", "x86")]:
                with self.assertRaisesRegex(ValueError, "chưa có recipe"):
                    corebuild.prepare(self.load(), core, abi, self.root / "ndk",
                                      self.root / "out", self.lock_path)
            fetch.assert_not_called()
        self.assertFalse((self.root / "out").exists())

    def test_mgba_missing_or_wrong_cmake_ninja_fails_before_network(self):
        ndk = self.root / "ndk"; ndk.mkdir()
        (ndk / "source.properties").write_text("Pkg.Revision = 22.1.7171670\n")
        for cmake, versions, message in [
                (None, [], "CMake"),
                (self.root / "cmake", ["cmake version 3.31.6"], "CMake"),
                (self.root / "cmake", ["cmake version 3.22.1-g37088a8", "1.11.1"], "Ninja")]:
            with self.subTest(message=message, versions=versions), \
                    patch.object(corebuild, "checkout") as fetch, \
                    patch.object(corebuild, "run", side_effect=versions):
                with self.assertRaisesRegex(ValueError, message):
                    corebuild.prepare(self.load(), "mgba", "arm64-v8a", ndk,
                                      self.root / "out", self.lock_path, cmake)
                fetch.assert_not_called()
        self.assertFalse((self.root / "out").exists())

    def test_reject_unpinned_cmake_and_ninja_in_lock(self):
        for tool in ("cmake", "cmakeBuild", "ninja"):
            for version in ("latest", "3.22.1\n", None):
                data = copy.deepcopy(self.raw)
                data["toolchain"][tool] = version
                self.write(data)
                with self.subTest(tool=tool, version=version), self.assertRaisesRegex(ValueError, "CMake/Ninja"):
                    self.load()

    def test_psp_submodule_source_path_commit_and_closure_fail_before_fetch(self):
        for key, value in (("path", "../outside"), ("repository", "https://example.org/x.git"),
                           ("commit", "master"), ("commit", "a" * 39)):
            data = copy.deepcopy(self.raw)
            data["cores"]["ppsspp"]["submodules"][0][key] = value
            self.write(data)
            with self.subTest(key=key), self.assertRaisesRegex(ValueError, "Submodule phải ghim"):
                self.load()
        data = copy.deepcopy(self.raw); data["cores"]["ppsspp"]["submodules"].pop()
        self.write(data)
        with self.assertRaisesRegex(ValueError, "Submodule phải ghim"):
            self.load()

    def test_psp_gitlink_sha_url_and_unexpected_module_are_rejected(self):
        source = self.root / "source"; source.mkdir()
        module = self.raw["cores"]["ppsspp"]["submodules"][0]
        path = module["path"]
        (source / ".gitmodules").write_text(
            f'[submodule "fixture"]\npath = {path}\nurl = {module["repository"]}\n')
        modules = {path: module}
        line = f'160000 commit {module["commit"]}\t{path}'
        with patch.object(corebuild, "run", return_value=line):
            self.assertEqual({path}, corebuild.verify_gitlinks(source, "", modules, []))
        for bad in (line.replace(module["commit"], "a" * 40), line.replace(path, "ext/unknown")):
            with patch.object(corebuild, "run", return_value=bad), self.assertRaisesRegex(ValueError, "khớp lock"):
                corebuild.verify_gitlinks(source, "", modules, [])
        (source / ".gitmodules").write_text(f'[submodule "fixture"]\npath = {path}\nurl = https://example.org/changed\n')
        with patch.object(corebuild, "run", return_value=line), self.assertRaisesRegex(ValueError, "khớp lock"):
            corebuild.verify_gitlinks(source, "", modules, [])

    # Kế hoạch dựng cho PR: repo git tạm có lock + config thật, commit gốc làm nhánh đích.
    def git(self, *args):
        env = {**os.environ, "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@example.org",
               "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@example.org"}
        return subprocess.run(["git", "-C", str(self.repo), *args], check=True, capture_output=True,
                              text=True, env=env).stdout.strip()

    def commit(self, files):
        for path, text in files.items():
            (self.repo / path).parent.mkdir(parents=True, exist_ok=True)
            (self.repo / path).write_text(text, encoding="utf-8")
        self.git("add", "-A")
        self.git("-c", "commit.gpgsign=false", "commit", "-qm", "x", "--allow-empty")
        return self.git("rev-parse", "HEAD")

    def pull_request(self, edit=lambda lock, config: None, files=None):
        """Dựng nhánh đích rồi một commit PR; trả về tên các lõi vào ma trận."""
        self.repo = Path(tempfile.mkdtemp(dir=self.root))
        lock = self.load()
        config = json.loads(self.config.read_text(encoding="utf-8"))
        self.git("init", "-q")
        base = self.commit({"engines/sources.lock.json": json.dumps(lock),
                            "config/monika-config.json": json.dumps(config)})
        edit(lock, config)
        self.commit({"engines/sources.lock.json": json.dumps(lock),
                     "config/monika-config.json": json.dumps(config), **(files or {})})
        return self.planned(base, lock, config)

    def planned(self, base, lock, config):
        with contextlib.redirect_stderr(io.StringIO()):
            only = corebuild.changed_cores(self.repo, base, lock, config)
        return [(i["core"], i["abi"]) for i in corebuild.plan(lock, only)["include"]]

    def everything(self):
        return [(i["core"], i["abi"]) for i in corebuild.plan(self.load())["include"]]

    def test_pull_request_that_only_touches_app_or_home_builds_nothing(self):
        def edit(lock, config):
            config["configVersion"] += 1
            config["app"]["changelog"] = "đổi"
        self.assertEqual([], self.pull_request(edit))
        self.assertEqual([], self.pull_request(files={"scripts/test-prepare-core-build.py": "# chỉ đổi test\n"}))

    def test_pull_request_builds_only_the_core_whose_lock_entry_changes(self):
        planned = self.pull_request(lambda lock, config: lock["cores"]["mgba"].update(commit="b" * 40))
        self.assertEqual([("mgba", "arm64-v8a"), ("mgba", "armeabi-v7a")], planned)

    def test_pull_request_builds_only_the_core_whose_config_entry_changes(self):
        planned = self.pull_request(lambda lock, config: config["cores"]["citra"].update(version="khác"))
        self.assertEqual([("citra", "arm64-v8a")], planned)
        # Lõi chưa có công thức dựng đổi trong config: không kéo lõi nào khác.
        self.assertEqual([], self.pull_request(lambda lock, config: config["cores"]["snes9x"].update(version="khác")))

    def test_pull_request_builds_a_core_new_to_the_lock(self):
        self.repo = Path(tempfile.mkdtemp(dir=self.root))
        lock = self.load()
        config = json.loads(self.config.read_text(encoding="utf-8"))
        old = copy.deepcopy(lock)
        del old["cores"]["gambatte"]
        self.git("init", "-q")
        base = self.commit({"engines/sources.lock.json": json.dumps(old),
                            "config/monika-config.json": json.dumps(config)})
        self.commit({"engines/sources.lock.json": json.dumps(lock)})
        self.assertEqual({"gambatte"}, {core for core, _ in self.planned(base, lock, config)})

    def test_pull_request_rebuilds_everything_when_recipe_workflow_or_toolchain_changes(self):
        for path in corebuild.BUILD_FILES:
            with self.subTest(path=path):
                self.assertEqual(self.everything(), self.pull_request(files={path: "# đổi\n"}))
        planned = self.pull_request(lambda lock, config: lock["toolchain"].update(ndk="0.0.1"))
        self.assertEqual([core for core, _ in self.everything()], [core for core, _ in planned])

    def test_changes_made_on_the_base_after_branching_are_not_counted(self):
        self.repo = Path(tempfile.mkdtemp(dir=self.root))
        lock = self.load()
        config = json.loads(self.config.read_text(encoding="utf-8"))
        self.git("init", "-q")
        fork = self.commit({"engines/sources.lock.json": json.dumps(lock),
                            "config/monika-config.json": json.dumps(config)})
        ahead = self.commit({"scripts/prepare-core-build.py": "# nhánh đích đổi công thức\n"})
        self.git("checkout", "-q", "-b", "pr", fork)
        self.commit({"docs/x.md": "x"})
        self.assertEqual([], self.planned(ahead, lock, config))

    def test_unreadable_base_builds_everything(self):
        self.repo = Path(tempfile.mkdtemp(dir=self.root))
        lock = self.load()
        config = json.loads(self.config.read_text(encoding="utf-8"))
        self.git("init", "-q")
        empty = self.commit({"README": "chưa có lock"})
        broken = self.commit({"engines/sources.lock.json": "{hỏng",
                              "config/monika-config.json": json.dumps(config)})
        for base in ("0" * 40, empty, broken):
            with self.subTest(base=base):
                self.assertEqual(self.everything(), self.planned(base, lock, config))

    def test_manual_run_builds_everything_and_empty_plan_skips_the_build_job(self):
        self.assertEqual(self.everything(),
                         [(i["core"], i["abi"]) for i in corebuild.plan(self.load(), None)["include"]])
        self.assertIn("citra", {core for core, _ in self.everything()})
        workflow = (corebuild.ROOT / ".github/workflows/build-cores.yml").read_text(encoding="utf-8")
        self.assertIn("if: needs.plan.outputs.count != '0'", workflow)
        self.assertIn('--base-rev "$BASE_SHA"', workflow)
        self.assertIn("fetch-depth: 0", workflow)

    def test_citra_toolchain_abi_and_submodules_are_bound_to_recipe(self):
        for change, message in (
                (lambda c: c.pop("toolchain"), "Toolchain riêng"),
                (lambda c: c["toolchain"].update(ndk="30.0.0"), "Toolchain riêng"),
                (lambda c: c.update(abis=["arm64-v8a", "armeabi-v7a"]), "ABI"),
                (lambda c: c["submodules"].pop(), "Submodule phải ghim"),
                (lambda c: c["submodules"][0].update(repository="https://example.org/x"), "Submodule phải ghim")):
            data = copy.deepcopy(self.raw)
            change(data["cores"]["citra"])
            self.write(data)
            with self.subTest(message=message), self.assertRaisesRegex(ValueError, message):
                self.load()
        data = copy.deepcopy(self.raw)
        data["cores"]["mgba"]["toolchain"] = {"ndk": "29.0.14206865", "api": 21}
        self.write(data)
        with self.assertRaisesRegex(ValueError, "Toolchain riêng"):
            self.load()

    def test_v212_play_cores_are_pinned_to_real_commits(self):
        lock = self.load()
        pcsx, mds = lock["cores"]["pcsx_rearmed"], lock["cores"]["melondsds"]
        self.assertEqual(pcsx["abis"], ["arm64-v8a", "armeabi-v7a"])
        self.assertEqual(mds["abis"], ["arm64-v8a"])
        self.assertEqual(corebuild.toolchain_of(lock, "melondsds")["ndk"], "29.0.14206865")
        self.assertEqual(corebuild.toolchain_of(lock, "pcsx_rearmed")["ndk"], "22.1.7171670")
        self.assertEqual({m["name"] for m in mds["fetchContent"]}, set(corebuild.MDS_FETCH_REPOS))
        self.assertNotIn("fetchContent", pcsx)

    def test_melondsds_fetch_content_is_bound_to_recipe(self):
        for change in (lambda c: c.pop("fetchContent"),
                       lambda c: c["fetchContent"].pop(),
                       lambda c: c["fetchContent"][0].update(commit="jtg/fix-uninitialized-opengl"),
                       lambda c: c["fetchContent"][0].update(commit="a" * 39),
                       lambda c: c["fetchContent"][1].update(repository="https://example.org/x.git"),
                       lambda c: c["fetchContent"][2].update(name="../outside"),
                       lambda c: c["fetchContent"].append(dict(c["fetchContent"][0]))):
            data = copy.deepcopy(self.raw)
            change(data["cores"]["melondsds"])
            self.write(data)
            with self.assertRaisesRegex(ValueError, "FetchContent"):
                self.load()
        data = copy.deepcopy(self.raw)
        data["cores"]["mgba"]["fetchContent"] = data["cores"]["melondsds"]["fetchContent"]
        self.write(data)
        with self.assertRaisesRegex(ValueError, "FetchContent"):
            self.load()

    def test_pcsx_skips_only_the_frontend_submodule(self):
        source = self.root / "source"; source.mkdir()
        line = "160000 commit " + "a" * 40 + "\tfrontend/libpicofe"
        with patch.object(corebuild, "run", return_value=line):
            self.assertEqual(set(), corebuild.verify_gitlinks(source, "", {}, corebuild.PCSX_UNUSED_SUBMODULES))
        with patch.object(corebuild, "run", return_value=line.replace("libpicofe", "other")), \
                self.assertRaisesRegex(ValueError, "khớp lock"):
            corebuild.verify_gitlinks(source, "", {}, corebuild.PCSX_UNUSED_SUBMODULES)

    def test_pcsx_needs_zlib_but_other_ndk_cores_do_not(self):
        self.assertIn("libz.so", corebuild.NEEDED_BY_CORE["pcsx_rearmed"])
        self.assertNotIn("libz.so", corebuild.NEEDED_BY_CORE.get("fceumm", corebuild.NEEDED))
        self.assertIn("pcsx_rearmed", corebuild.RECIPES)
        self.assertNotIn("pcsx_rearmed", corebuild.CMAKE_CORES)

    def test_patches_are_bound_to_recipe_and_hash(self):
        mds = self.load()["cores"]["melondsds"]
        self.assertEqual([p["file"] for p in mds["patches"]], sorted(corebuild.RECIPES["melondsds"]["patches"]))
        changes = (lambda c: c["patches"].pop(), lambda c: c["patches"][0].update(sha256="0" * 64),
                   lambda c: c["patches"][0].update(file="engines/khac.patch"), lambda c: c["patches"][0].update(target="."))
        for change in changes:
            data = copy.deepcopy(self.raw)
            change(data["cores"]["melondsds"])
            self.write(data)
            with self.assertRaises(ValueError):
                self.load()
        data = copy.deepcopy(self.raw)
        data["cores"]["mgba"]["patches"] = data["cores"]["melondsds"]["patches"]
        self.write(data)
        with self.assertRaisesRegex(ValueError, "Bản vá"):
            self.load()

    def test_patches_become_commits_so_the_source_archive_matches_the_build(self):
        source, dep = self.root / "src", self.root / "src" / corebuild.MDS_DEPS_DIR / "melonds-src"
        for tree in (source, dep):
            tree.mkdir(parents=True)
            subprocess.run(["git", "init", "-q", str(tree)], check=True)
            (tree / "a.txt").write_text("cu\n")
            subprocess.run(["git", "-C", str(tree), "add", "a.txt"], check=True)
            subprocess.run(["git", "-C", str(tree), "-c", "user.name=x", "-c", "user.email=x@x", "commit", "-qm", "goc"], check=True)
        diff = "diff --git a/a.txt b/a.txt\n--- a/a.txt\n+++ b/a.txt\n@@ -1 +1 @@\n-cu\n+moi\n"
        (self.root / "chinh.patch").write_text(diff)
        (self.root / "phu.patch").write_text(diff)
        core = {"patches": [{"file": "chinh.patch"}, {"file": "phu.patch"}]}
        recipe = {"patches": {"chinh.patch": None, "phu.patch": "melonDS"}}
        with patch.object(corebuild, "ROOT", self.root):
            corebuild.apply_patches(core, recipe, source)
        for tree in (source, dep):
            self.assertEqual(corebuild.run(["git", "show", "HEAD:a.txt"], tree), "moi")
            self.assertEqual(corebuild.run(["git", "status", "--porcelain", "--untracked-files=no"], tree), "")

    def test_melondsds_checkout_fetches_each_pinned_dependency_into_fetch_content_dir(self):
        core = copy.deepcopy(self.raw["cores"]["melondsds"])
        source = self.root / "source"
        calls = []
        def fake_fetch(repository, commit, directory):
            calls.append((repository, commit, directory))
        with patch.object(corebuild, "fetch_pinned", side_effect=fake_fetch), \
                self.assertRaisesRegex(ValueError, "giấy phép"):
            corebuild.checkout(core, source)  # chưa có tệp giấy phép thật trong thư mục giả
        self.assertEqual(calls[0][:2], (core["repository"], core["commit"]))
        deps = {d.name: (r, c) for r, c, d in calls[1:]}
        self.assertEqual(set(deps), {n.lower() + "-src" for n in corebuild.MDS_FETCH_REPOS})
        self.assertTrue(all(d.parent == source / corebuild.MDS_DEPS_DIR for _, _, d in calls[1:]))
        melon = next(m for m in core["fetchContent"] if m["name"] == "melonDS")
        self.assertEqual(deps["melonds-src"], (melon["repository"], melon["commit"]))

    def test_melondsds_build_is_offline_and_finds_single_output(self):
        source = self.root / "src" / "source"; source.mkdir(parents=True)
        out = self.root / "src" / "cmake-build" / "src" / "libretro"
        def fake_run(args, cwd=None):
            if "--build" in [str(a) for a in args]:
                out.mkdir(parents=True, exist_ok=True)
                (out / corebuild.MDS_OUTPUT).write_bytes(b"elf")
            return ""
        with patch.object(corebuild, "run", side_effect=fake_run) as run:
            library, symbols = corebuild.build("melondsds", source, "arm64-v8a", Path("/ndk"), "cmake", "ninja")
        configure = [str(a) for a in run.call_args_list[0].args[0]]
        self.assertIn("-DFETCHCONTENT_FULLY_DISCONNECTED=ON", configure)
        self.assertIn("-DFETCHCONTENT_BASE_DIR=" + str(source / corebuild.MDS_DEPS_DIR), configure)
        self.assertIn("-DANDROID_PLATFORM=android-26", configure)
        self.assertEqual(library, out / corebuild.MDS_OUTPUT)
        self.assertEqual(library, symbols)
        (out / corebuild.MDS_OUTPUT).unlink()
        with patch.object(corebuild, "run", return_value=""), self.assertRaisesRegex(ValueError, "Không thấy"):
            corebuild.build("melondsds", source, "arm64-v8a", Path("/ndk"), "cmake", "ninja")

    def test_pcsx_uses_ndk_build_with_its_android_mk(self):
        source = Path("/s/source")
        with patch.object(corebuild, "run", return_value="") as run:
            library, _ = corebuild.build("pcsx_rearmed", source, "armeabi-v7a", Path("/ndk"))
        args = [str(a) for a in run.call_args.args[0]]
        self.assertIn("APP_BUILD_SCRIPT=/s/source/jni/Android.mk", args)
        self.assertIn("APP_ABI=armeabi-v7a", args)
        self.assertEqual(library, source / "libs/armeabi-v7a/libretro.so")

    def test_citra_build_stops_when_lto_is_not_enabled(self):
        def build(configure_output):
            with patch.object(corebuild, "run", side_effect=[configure_output, ""]) as run:
                corebuild.build("citra", Path("/s/source"), "arm64-v8a", Path("/ndk"), "cmake", "ninja")
            return [str(a) for a in run.call_args_list[0].args[0]]
        args = build("-- Configuring\n-- LTO enabled\n-- Done")
        self.assertIn("-DANDROID_USE_LEGACY_TOOLCHAIN_FILE=OFF", args)
        self.assertIn("-DCMAKE_CXX_FLAGS_RELEASE=-O3 -DNDEBUG -g", args)
        for output in ("-- LTO enabled but is unavailable, disabling: gold", "-- LTO disabled", ""):
            with self.assertRaises(ValueError):
                build(output)

    def test_citra_build_needs_its_own_ndk(self):
        ndk = self.root / "ndk"; ndk.mkdir()
        (ndk / "source.properties").write_text("Pkg.Revision = 22.1.7171670\n")
        with patch.object(corebuild, "checkout") as checkout, self.assertRaisesRegex(ValueError, "NDK"):
            corebuild.prepare(self.load(), "citra", "arm64-v8a", ndk,
                              self.root / "out", self.lock_path)
        checkout.assert_not_called()

    def test_unused_nested_module_is_skipped_only_when_listed(self):
        source = self.root / "source"; source.mkdir()
        line = "160000 commit " + "a" * 40 + "\tgoogletest"
        with patch.object(corebuild, "run", return_value=line):
            self.assertEqual(set(), corebuild.verify_gitlinks(
                source, "externals/cubeb", {}, corebuild.CITRA_UNUSED_SUBMODULES))
            with self.assertRaisesRegex(ValueError, "khớp lock"):
                corebuild.verify_gitlinks(source, "externals/other", {}, corebuild.CITRA_UNUSED_SUBMODULES)

    def test_psp_requires_real_debug_info_and_symbol_table(self):
        for sections in ("", ".dynsym", ".symtab", ".debug_info"):
            with patch.object(corebuild, "run", return_value=sections), self.assertRaisesRegex(ValueError, "dynamic-only"):
                corebuild.require_debug_symbols(self.root / "lib.so", "readelf")
        with patch.object(corebuild, "run", return_value=".symtab .debug_info"):
            corebuild.require_debug_symbols(self.root / "lib.so", "readelf")

    def test_checkout_must_match_commit_and_no_submodules(self):
        core = self.raw["cores"]["fceumm"]
        source = self.root / "source"
        source.mkdir()
        with patch.object(corebuild, "run", return_value="b" * 40):
            with self.assertRaisesRegex(ValueError, "Commit"):
                corebuild.checkout(core, source)
        (source / ".gitmodules").write_text("[submodule]\n")
        with patch.object(corebuild, "run", return_value=core["commit"]):
            with self.assertRaisesRegex(ValueError, "submodule"):
                corebuild.checkout(core, source)

    def elf(self):
        data = bytearray(64)
        data[:6] = b"\x7fELF\x02\x01"
        data[16:20] = b"\x03\x00\xb7\x00"
        elf = self.root / "lib.so"
        elf.write_bytes(data)
        return elf

    def inspect(self, elf, dynamic=None, exports=None, notes=None):
        with patch.object(corebuild, "run", side_effect=[
                dynamic if dynamic is not None else "Shared library: [libc.so]",
                exports if exports is not None else "\n".join("T " + s for s in corebuild.EXPORTS),
                notes if notes is not None else "Build ID: abc123"]):
            return corebuild.elf_metadata(elf, "arm64-v8a", "readelf", "nm")

    def test_elf_metadata_and_missing_contract(self):
        self.assertEqual(self.inspect(self.elf()), {"needed": ["libc.so"], "buildId": "abc123"})
        with self.assertRaisesRegex(ValueError, "hợp đồng"):
            self.inspect(self.elf(), exports="T retro_run")
        with self.assertRaisesRegex(ValueError, "BuildId"):
            self.inspect(self.elf(), notes="")
        with self.assertRaisesRegex(ValueError, "Phụ thuộc"):
            self.inspect(self.elf(), dynamic="Shared library: [libsecret.so]")

    def test_psp_system_libraries_do_not_relax_other_core_checks(self):
        with self.assertRaisesRegex(ValueError, "Phụ thuộc"):
            self.inspect(self.elf(), dynamic="Shared library: [libEGL.so]")
        for needed, allowed in (("libEGL.so", True), ("libsecret.so", False)):
            with patch.object(corebuild, "run", side_effect=[
                    f"Shared library: [{needed}]", "\n".join("T " + s for s in corebuild.EXPORTS),
                    "Build ID: abc123"]):
                if allowed:
                    self.assertEqual([needed], corebuild.elf_metadata(
                        self.elf(), "arm64-v8a", "readelf", "nm", corebuild.PSP_NEEDED)["needed"])
                else:
                    with self.assertRaisesRegex(ValueError, "Phụ thuộc"):
                        corebuild.elf_metadata(self.elf(), "arm64-v8a", "readelf", "nm", corebuild.PSP_NEEDED)

    def test_every_build_command_links_with_16k_pages(self):
        """V212: lõi đóng vào bản Play phải căn trang 16 KB; mọi lệnh dựng đều mang cờ."""
        text = (Path(__file__).resolve().parent / "prepare-core-build.py").read_text(encoding="utf-8")
        body = text[text.index("def build(core_id"):]
        body = body[:body.index("\ndef ", 1)]
        self.assertNotIn('"-DCMAKE_SHARED_LINKER_FLAGS=', body)
        self.assertGreaterEqual(body.count("SHARED_LINKER_FLAGS"), 4)
        self.assertIn('"APP_LDFLAGS=" + PAGE_16K', body)
        self.assertIn("max-page-size=16384", text)

    def test_wrong_abi_rejected_before_tools(self):
        elf = self.elf()
        data = bytearray(elf.read_bytes()); data[18] = 40
        elf.write_bytes(data)
        with patch.object(corebuild, "run") as tools:
            with self.assertRaisesRegex(ValueError, "ABI"):
                corebuild.elf_metadata(elf, "arm64-v8a", "readelf", "nm")
            tools.assert_not_called()

    def test_zip_is_stable_and_root_library_kept(self):
        source = self.root / "pack"; source.mkdir()
        (source / "fceumm_libretro_android.so").write_bytes(b"test")
        (source / "LICENSES").mkdir()
        (source / "LICENSES/Copying").write_text("fixture license")
        first = self.root / "a.zip"; second = self.root / "b.zip"
        corebuild.write_zip(source, first)
        corebuild.write_zip(source, second)
        self.assertEqual(corebuild.digest(first), corebuild.digest(second))
        with zipfile.ZipFile(first) as z:
            self.assertEqual(z.namelist(), ["LICENSES/Copying", "fceumm_libretro_android.so"])

    def test_zip_rejects_symlink_to_outside(self):
        source = self.root / "pack"; source.mkdir()
        outside = self.root / "outside"; outside.write_text("private fixture")
        (source / "leak").symlink_to(outside)
        with self.assertRaisesRegex(ValueError, "symlink"):
            corebuild.write_zip(source, self.root / "bad.zip")


if __name__ == "__main__":
    unittest.main()
