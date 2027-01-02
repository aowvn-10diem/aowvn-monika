#!/usr/bin/env python3
"""Test offline cho build-pack.py: không mạng, không khóa ký, dữ liệu giả."""
import hashlib
import importlib.util
import json
import re
import shutil
import tempfile
import unittest
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
spec = importlib.util.spec_from_file_location("build_pack", ROOT / "scripts/build-pack.py")
bp = importlib.util.module_from_spec(spec)
spec.loader.exec_module(bp)

PATCH = b"PATCHEOF"
URL = "https://github.com/aowvn-10diem/aowvn-monika-packs/releases/download/p/a.ips"
CONFIG = {"systems": [{"id": "gba"}], "patches": []}


def entry(**over):
    value = {"id": "a-vi", "title": "Game A", "system": "gba", "romCrc32": "11223344", "romSize": 16,
             "patchUrl": URL, "patchSha256": hashlib.sha256(PATCH).hexdigest(), "version": "1.0"}
    value.update(over)
    return value


def text(*entries):
    return json.dumps({"formatVersion": 1, "patches": list(entries)}, ensure_ascii=False)


def fake(url, limit, sink):
    sink(PATCH)


def pc_app(app: Path, code=4, without=()):
    """Thư mục MonikaPC giả, đủ thành phần của bản mang mã [code]."""
    names = {"MonikaPC.exe", "app/resources/java/freej2me.jar", "app/resources/retroarch/retroarch.exe"}
    names |= {f"app/resources/retroarch/cores/{c}_libretro.dll" for c in ("melondsds", "mgba", "pcsx_rearmed")}
    if code >= 5:
        names |= {"MonikaGame.exe", "app/MonikaGame.cfg", "app/resources/chao/chao.png", "app/resources/khung/monika-khung.exe"}
    for name in names:
        if name.rsplit("/", 1)[-1] not in without:
            (app / name).parent.mkdir(parents=True, exist_ok=True)
            (app / name).write_bytes(b"x")
    (app / "app").mkdir(parents=True, exist_ok=True)
    (app / "app/MonikaPC.cfg").write_text(f"[JavaOptions]\njava-options=-Dmonika.maPhienBan={code}\n", encoding="utf-8")


class BuildPackTest(unittest.TestCase):
    def test_pc_app_missing_a_part_is_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            pack, patches = tmp / "p.json", tmp / "va"
            pack.write_bytes(bp.prepare(text(entry()), CONFIG, patch_fetcher=fake, patches=patches))
            for n, (code, without) in enumerate(((4, "freej2me.jar"), (4, "retroarch.exe"), (5, "freej2me.jar"),
                                                 (5, "monika-khung.exe"), (5, "MonikaGame.exe"), (5, "chao.png"))):
                app = tmp / f"app{n}"
                pc_app(app, code, (without,))
                with self.assertRaisesRegex(bp.PackError, "thiếu: " + without, msg=(code, without)):
                    bp.add_to_pc(pack, patches, app)
                self.assertFalse((app / "monika-pack.json").exists())
            for code in (4, 5):
                pc_app(tmp / f"du{code}", code)
                bp.add_to_pc(pack, patches, tmp / f"du{code}")

    def test_pc_pack_uses_the_newest_published_app(self):
        self.assertEqual(bp.newest_pc("v0.8.37\npc-v0.1.3\npc-v0.1.10\npc-v0.1.9\nengine-1\n"), "pc-v0.1.10")
        for none in ("", "v0.8.37\npc-v0.2\npc-v0.2.0-thu"):
            with self.assertRaises(bp.PackError):
                bp.newest_pc(none)
        workflow = (ROOT / ".github/workflows/build-pack.yml").read_text(encoding="utf-8")
        job = workflow[workflow.index("\n  pc:"):]
        self.assertIn("scripts/lay-monika-pc.sh", job)
        fetch = (ROOT / "scripts/lay-monika-pc.sh").read_text(encoding="utf-8")
        self.assertIn("select(.draft | not)", fetch)  # bản nháp là bản chưa được duyệt
        self.assertIn("sha256sum --check --strict", fetch)
        self.assertNotIn("gradlew", job)  # dựng lại từ main là đưa bản chưa phát hành tới người chơi

    def test_pack_with_several_roms(self):
        europe = b"PATCHEUROPE"
        multi = entry(outputSha1="c" * 40, outputSize=16,
                      otherRoms=[{"romCrc32": "55667788", "romSize": 16, "romRegion": "Europe",
                                  "patchUrl": URL + "2", "patchSha256": hashlib.sha256(europe).hexdigest()}])
        value = json.dumps({"formatVersion": 2, "patches": [multi]})

        def two(url, limit, sink):
            sink(europe if url.endswith("2") else PATCH)

        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            data = bp.prepare(value, CONFIG, two, patch_fetcher=two, patches=tmp / "va")
            self.assertEqual(json.loads(data)["formatVersion"], 2)
            self.assertEqual(len(list((tmp / "va").iterdir())), 2)
            (tmp / "p.json").write_bytes(data)
            app = tmp / "app"
            pc_app(app)
            bp.add_to_pc(tmp / "p.json", tmp / "va", app)
            written = json.loads((app / "monika-pack.json").read_text(encoding="utf-8"))
            self.assertEqual(written["formatVersion"], 2)
            self.assertNotIn("patchUrl", json.dumps(written))
            self.assertEqual(len(list((app / "monika-patch").iterdir())), 2)
            # APK chỉ đọc gói dạng 1 thì không dựng.
            apk = tmp / "cu.apk"
            with zipfile.ZipFile(apk, "w") as z:
                z.writestr(bp.MARKER, "x")
            with self.assertRaisesRegex(bp.PackError, "dạng 2"):
                bp.inject(apk, tmp / "p.json", tmp / "ra.apk", tmp / "va")
            if shutil.which("zip"):
                with zipfile.ZipFile(apk, "a") as z:
                    z.writestr(bp.MARKER_V2, "x")
                bp.inject(apk, tmp / "p.json", tmp / "ra.apk", tmp / "va")
                with zipfile.ZipFile(tmp / "ra.apk") as z:
                    self.assertEqual(sum(n.startswith(bp.PATCH_DIR) for n in z.namelist()), 4)

        self.fails(text(multi), "trường lạ")
        self.fails(value.replace("c" * 40, "c"), "outputSha1", fetcher=two)
        self.fails(value, "không khớp patchSha256")

    def test_refuses_suspiciously_large_patch(self):
        big = b"PATCH" + bytes(bp.MAX_PLAIN_PATCH)

        def large(url, limit, sink):
            sink(big)

        self.fails(text(entry(patchSha256=hashlib.sha256(big).hexdigest())), "lớn bất thường", fetcher=large)

    def fails(self, value, message, config=CONFIG, fetcher=fake):
        with self.assertRaisesRegex(bp.PackError, message):
            bp.prepare(value, config, fetcher, patch_fetcher=fetcher)

    def test_json_id_and_url_inputs(self):
        for value, config, fetcher in (
            (text(entry()), CONFIG, fake),
            ("a-vi", {**CONFIG, "patches": [entry()]}, fake),
            ("https://aow.vn/monika-pack.json", CONFIG,
             lambda url, limit, sink: sink(text(entry()).encode() if url.endswith("json") else PATCH)),
        ):
            data = bp.prepare(value, config, fetcher, patch_fetcher=fetcher)
            self.assertEqual(json.loads(data)["patches"][0]["id"], "a-vi")

    def test_rejects_bad_entries(self):
        self.fails(text(entry(system="xyz")), "hệ máy")
        self.fails(text(entry(romCrc32="12")), "romCrc32")
        self.fails(text(entry(romSize=True)), "romSize")
        self.fails(text(entry(patchSha256="")), "patchSha256")
        self.fails(text(entry(id="../x")), "id")
        self.fails(text(entry(romUrl="x")), "trường lạ")
        self.fails(text(entry(), entry()), "trùng")
        self.fails(text(), "từ 1 đến")
        self.fails(text(entry(patchSha256="0" * 64)), "không khớp patchSha256")
        self.fails("khong-co", "không có mục")
        self.fails("{khong phai json", "JSON")

    def test_url_rule(self):
        for good in (URL, "https://aow.vn/tep/a.bps", "https://cdn.jsdelivr.net/npm/@ruffle-rs/ruffle@1/a.js"):
            self.assertIsNone(bp.url_problem(good), good)
        for bad in ("http://aow.vn/a", "https://aow.vn:443/a", "https://u@aow.vn/a", "https://pixeldrain.com/api/file/x",
                    "https://github.com/ai-do/x/a", "https://github.com/aowvn-10diem/../ai-do/a",
                    "https://github.com/aowvn-10diem/%2e%2e/ai-do/a", "https://aow.vn/Game [T-Vi].bps", "https://aow.vn/a%zz",
                    "https://release-assets.githubusercontent.com/a"):
            self.assertIsNotNone(bp.url_problem(bad), bad)

    def test_private_link_is_downloaded_but_never_kept(self):
        seen, masked = [], []

        def take(url, limit, sink):
            seen.append(url)
            sink(PATCH)

        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            link = "https://pixeldrain.com/u/AbC123"
            data = bp.prepare(text(entry(patchUrl=link)), CONFIG, patch_fetcher=take, patches=tmp, mask=masked.append)
            self.assertEqual(seen, ["https://pixeldrain.com/api/file/AbC123"])
            self.assertNotIn(b"pixeldrain", data)
            self.assertIn(link, masked)
            self.assertEqual((tmp / hashlib.sha256(PATCH).hexdigest()).read_bytes(), PATCH)
        self.assertIn(URL.encode(), bp.prepare(text(entry()), CONFIG, patch_fetcher=fake))

    def test_patch_can_come_from_the_pack_already_checked(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)

            def pack(*names, data=PATCH):
                with zipfile.ZipFile(tmp / "g.monikapatch", "w", zipfile.ZIP_DEFLATED) as z:
                    for name in ("manifest.json", *names):
                        z.writestr(name, b"{}" if name == "manifest.json" else data)
                return bp.fetch_from_pack(tmp / "g.monikapatch")

            bp.prepare(text(entry()), CONFIG, patch_fetcher=pack("patch.ips"), patches=tmp / "va")
            self.assertEqual((tmp / "va" / hashlib.sha256(PATCH).hexdigest()).read_bytes(), PATCH)
            for names, data, message in ((("patch.ips",), b"PATCHkhac", "không khớp patchSha256"), (("a", "b"), PATCH, "đúng một tệp vá")):
                with self.assertRaisesRegex(bp.PackError, message):
                    bp.prepare(text(entry()), CONFIG, patch_fetcher=pack(*names, data=data))

    def test_only_https_patch_files(self):
        self.fails(text(entry(patchUrl="http://aow.vn/a.ips")), "https")
        self.fails(text(entry(patchUrl="https://u@aow.vn/a.ips")), "https")
        rom = b"\x00NINTENDO DS ROM"
        self.fails(text(entry(patchSha256=hashlib.sha256(rom).hexdigest())), "không phải bản vá",
                   fetcher=lambda url, limit, sink: sink(rom))
        with self.assertRaises(bp.PackError):
            bp._HttpsRedirect().redirect_request(None, None, 302, "", {}, "http://aow.vn/a")

    @unittest.skipUnless(shutil.which("zip"), "cần lệnh zip")
    def test_inject_embeds_patch_only_when_the_app_can_read_it(self):
        sha = hashlib.sha256(PATCH).hexdigest()
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            patches = tmp / "va"
            pack = tmp / "p.json"
            pack.write_bytes(bp.prepare(text(entry(patchUrl="https://pixeldrain.com/u/x1")), CONFIG,
                                        patch_fetcher=fake, patches=patches))
            old, new = tmp / "cu.apk", tmp / "moi.apk"
            for apk, extra in ((old, []), (new, [bp.MARKER])):
                with zipfile.ZipFile(apk, "w") as z:
                    for name in ["classes.dex", *extra]:
                        z.writestr(name, b"d")
            with self.assertRaisesRegex(bp.PackError, "chưa đọc được"):
                bp.inject(old, pack, tmp / "a.apk", patches)
            written = bp.inject(new, pack, tmp / "b.apk", patches)
            with zipfile.ZipFile(tmp / "b.apk") as z:
                self.assertEqual(z.read(bp.PATCH_DIR + sha), PATCH)
                self.assertEqual(z.read("assets/monika-pack.json"), written)
            self.assertNotIn(b"patchUrl", written)
            (patches / sha).write_bytes(b"PATCH-doi")
            with self.assertRaisesRegex(bp.PackError, "bị đổi"):
                bp.inject(new, pack, tmp / "c.apk", patches)

    def test_pc_app_gets_pack_and_patch_without_links(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            app, patches, pack = tmp / "MonikaPC", tmp / "va", tmp / "p.json"
            pc_app(app)
            pack.write_bytes(bp.prepare(text(entry()), CONFIG, patch_fetcher=fake, patches=patches))
            bp.add_to_pc(pack, patches, app)
            written = (app / "monika-pack.json").read_bytes()
            self.assertNotIn(b"patchUrl", written)
            self.assertEqual((app / "monika-patch" / hashlib.sha256(PATCH).hexdigest()).read_bytes(), PATCH)

    def test_redirect_outside_allowlist_is_refused(self):
        handler = bp._SafeRedirect()
        with self.assertRaises(bp.PackError):
            handler.redirect_request(None, None, 302, "", {}, "https://evil.example/a")

    def test_allowlist_matches_app(self):
        kotlin = (ROOT / "app/src/main/java/vn/aow/monika/config/MonikaConfig.kt").read_text(encoding="utf-8")

        def block(name, opener):
            body = kotlin[kotlin.index(f"val {name}"):]
            body = body[body.index(opener):]
            return re.sub(r"//.*", "", body[:body.index("\n)")])

        self.assertEqual(set(re.findall(r'"([^"]+)"', block("ALLOWED_DOWNLOAD_HOSTS", "setOf("))), bp.ALLOWED_HOSTS)
        self.assertEqual(set(re.findall(r'"([^"]+)"', block("REDIRECT_ONLY_DOWNLOAD_HOSTS", "setOf("))), bp.REDIRECT_ONLY_HOSTS)
        self.assertEqual(dict(re.findall(r'"([^"]+)" to "([^"]+)"', block("REQUIRED_DOWNLOAD_PATH_PREFIXES", "mapOf("))),
                         bp.PATH_PREFIXES)

    @unittest.skipUnless(shutil.which("zip"), "cần lệnh zip")
    def test_inject_adds_only_the_pack(self):
        with tempfile.TemporaryDirectory() as tmp:
            tmp = Path(tmp)
            apk, pack, out = tmp / "goc.apk", tmp / "p.json", tmp / "moi.apk"
            with zipfile.ZipFile(apk, "w") as z:
                z.writestr("classes.dex", b"d" * 100, compress_type=zipfile.ZIP_DEFLATED)
                z.writestr("lib/arm64-v8a/a.so", b"s" * 100, compress_type=zipfile.ZIP_STORED)
            pack.write_bytes(text(entry()).encode())
            bp.inject(apk, pack, out)
            with zipfile.ZipFile(out) as z:
                self.assertEqual(sorted(z.namelist()), ["assets/monika-pack.json", "classes.dex", "lib/arm64-v8a/a.so"])
                self.assertEqual(z.getinfo("lib/arm64-v8a/a.so").compress_type, zipfile.ZIP_STORED)
                self.assertEqual(z.read("assets/monika-pack.json"), pack.read_bytes())
            with self.assertRaises(bp.PackError):
                bp.inject(out, pack, tmp / "lan2.apk")


if __name__ == "__main__":
    unittest.main()
