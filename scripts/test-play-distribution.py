#!/usr/bin/env python3
"""Test offline cho ranh giới phân phối và bộ kiểm artifact, không cần SDK."""
import copy
import importlib.util
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
import zipfile

ROOT = Path(__file__).resolve().parent.parent


def module(name):
    spec = importlib.util.spec_from_file_location(name, ROOT / 'scripts' / (name + '.py'))
    result = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(result)
    return result


policy = module('play-config')
scanner = module('check-play-apk')


class PlayDistributionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name, 'play.apk')
        self.source = json.loads((ROOT / 'config/monika-config.json').read_text(encoding='utf-8'))
        self.original = copy.deepcopy(self.source)
        self.cfg = policy.for_play(self.source)

    def fixture(self, dex=b'dex fixture', extra=None, manifest=None, cfg=None, omit=None):
        contents = {
            'AndroidManifest.xml': manifest or b'<manifest package="com.aow.monika.play"/>',
            'classes.dex': dex,
            'assets/monika-config.json': json.dumps(self.cfg if cfg is None else cfg).encode(),
            **{name: b'nonempty asset fixture' for name in scanner.REQUIRED_ASSETS},
            **(extra or {}),
        }
        if omit: contents.pop(omit)
        with zipfile.ZipFile(self.apk, 'w') as archive:
            for name, data in contents.items(): archive.writestr(name, data)

    def test_source_is_unchanged_and_play_has_no_external_distribution(self):
        self.fixture()
        scanner.check(self.apk)
        self.assertEqual(self.original, self.source)
        self.assertTrue(self.source['app']['apkUrl'])
        self.assertTrue(self.source['account']['donate'])
        self.assertTrue(all(not s.get('allowExternalApp') for s in self.cfg['systems']))

    def test_missing_or_empty_attribution_and_rgss_assets_are_rejected(self):
        for name in scanner.REQUIRED_ASSETS:
            with self.subTest(asset=name):
                self.fixture(omit=name)
                with self.assertRaises(ValueError): scanner.check(self.apk)
                self.fixture(extra={name: b''})
                with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_cli_preserves_vietnamese_with_non_utf8_default_encoding(self):
        source = Path(self.temp.name, 'source.json')
        output = Path(self.temp.name, 'play.json')
        source.write_text(json.dumps(self.source, ensure_ascii=False), encoding='utf-8')
        result = subprocess.run(
            [sys.executable, '-X', 'utf8=0', str(ROOT / 'scripts/play-config.py'), str(source), str(output)],
            env={**os.environ, 'LC_ALL': 'C', 'PYTHONUTF8': '0', 'PYTHONCOERCECLOCALE': '0'},
            capture_output=True,
        )
        self.assertEqual(0, result.returncode, result.stderr.decode('utf-8', errors='replace'))
        self.assertEqual(self.cfg, json.loads(output.read_text(encoding='utf-8')))

    def test_every_forbidden_class_is_rejected_even_without_r8(self):
        for marker in scanner.FORBIDDEN_CLASSES:
            with self.subTest(marker=marker):
                self.fixture(dex=b'dex fixture' + marker)
                with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_official_apk_sources_are_removed_and_cannot_be_restored(self):
        self.assertNotIn('official', self.cfg)
        # Rỗng (chưa có chứng thư Play App Signing) hoặc đúng giá trị riêng bản Play trong play-config.py.
        self.assertEqual(policy.PLAY_OFFICIAL_CERT_SHA256, self.cfg['security']['officialCertSha256'])
        injected = copy.deepcopy(self.cfg)
        injected['official'] = self.source['official']
        self.fixture(cfg=injected)
        with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_bundled_donation_qr_is_rejected_even_without_donation_classes(self):
        self.fixture(extra={'res/drawable-nodpi-v4/donate_qr.webp': b'QR fixture'})
        with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_forbidden_strings_are_rejected_in_both_resource_encodings(self):
        for text in scanner.FORBIDDEN_TEXT:
            for encoding in ('utf-8', 'utf-16le'):
                with self.subTest(text=text, encoding=encoding):
                    self.fixture(extra={'resources.arsc': text.encode(encoding)})
                    with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_restricted_permissions_and_queries_are_rejected(self):
        for value in scanner.FORBIDDEN_PERMISSIONS + ('<queries/>',):
            self.fixture(manifest=('<manifest package="com.aow.monika.play">' + value + '</manifest>').encode())
            with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_only_play_store_queries_from_play_core_are_allowed(self):
        """V212 PR 2b: Play Feature Delivery được thấy Cửa hàng Google Play; truy vấn khác vẫn bị chặn."""
        ns = 'xmlns:android="http://schemas.android.com/apk/res/android"'
        ok = ['<queries><package android:name="com.android.vending"/></queries>',
              '<queries><intent><action android:name="com.google.android.play.core.install.BIND_INSTALL_SERVICE"/>'
              '</intent></queries>']
        bad = ['<queries/>', '<queries><package android:name="com.example.game"/></queries>',
               '<queries><intent><action android:name="android.intent.action.MAIN"/></intent></queries>',
               '<queries><intent><action android:name="com.google.android.play.core.x"/>'
               '<data android:scheme="https"/></intent></queries>',
               '<queries><provider android:authorities="x"/></queries>', '<queries><intent/></queries>']
        for value in ok + bad:
            with self.subTest(value=value):
                self.fixture(manifest=f'<manifest {ns} package="com.aow.monika.play">{value}</manifest>'.encode())
                if value in ok:
                    scanner.check(self.apk)
                else:
                    with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_queries_in_aapt_dump_are_checked_the_same_way(self):
        name = 'A: http://schemas.android.com/apk/res/android:name(0x01010003)="{}" (Raw: "{}")'
        def dump(*children):
            return '\n'.join(['N: android=http://schemas.android.com/apk/res/android (line=2)',
                              '  E: manifest (line=2)', '    E: queries (line=10)', *children,
                              '    E: application (line=20)', '      E: activity (line=21)'])
        good = dump('      E: package (line=11)', '        ' + name.format('com.android.vending', 'com.android.vending'))
        self.assertEqual(scanner.query_problems(good), [])
        for text in (dump(), dump('      E: package (line=11)', '        ' + name.format('com.other', 'com.other')),
                     dump('      E: intent (line=11)', '        E: data (line=12)')):
            with self.subTest(text=text):
                self.assertTrue(scanner.query_problems(text))
        self.assertEqual(scanner.query_problems('  E: manifest (line=2)\n    E: application (line=3)'), [])

    def test_catalog_turns_off_account_feed_forum_and_auto_send(self):
        self.fixture()
        scanner.check(self.apk)
        self.assertFalse(self.cfg['account']['enabled'])
        self.assertEqual('', self.cfg['account']['loginUrl'])
        self.assertEqual('', self.cfg['feed']['url'])
        self.assertFalse(self.cfg['feed']['enabled'])
        self.assertEqual('', self.cfg['forum']['baseUrl'])
        self.assertFalse(self.cfg['forum']['enabled'])
        self.assertFalse(self.cfg['crash']['autoSend'])

    def test_github_home_block_stays_out_of_the_play_catalog(self):
        self.assertIn('home', self.source)
        self.assertNotIn('home', self.cfg)
        self.assertNotIn('trên aow.vn', json.dumps(self.cfg.get('home', {}), ensure_ascii=False))

    def test_restored_account_feed_forum_or_auto_send_is_rejected(self):
        patches = (
            {'account': {**self.cfg['account'], 'enabled': True}},
            {'account': {**self.cfg['account'], 'loginUrl': 'https://www.aow.vn/p/device-login.html'}},
            {'feed': {**self.cfg['feed'], 'url': 'https://www.aow.vn/feeds/posts/default'}},
            {'forum': {**self.cfg['forum'], 'baseUrl': 'https://forum.aowvn.org'}},
            {'crash': {**self.cfg['crash'], 'autoSend': True}},
        )
        for patch in patches:
            with self.subTest(patch=tuple(patch)):
                cfg = copy.deepcopy(self.cfg)
                cfg.update(patch)
                self.fixture(cfg=cfg)
                with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_restored_external_config_is_rejected(self):
        self.fixture(cfg=self.source)
        with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_github_identity_and_injected_loader_are_rejected(self):
        self.fixture(manifest=b'<manifest package="com.aow.monika"/>')
        with self.assertRaises(ValueError): scanner.check(self.apk)
        self.fixture(extra={'assets/monika-loader.dex': b'loader fixture'})
        with self.assertRaises(ValueError): scanner.check(self.apk)


class PlayBundledCoresTest(unittest.TestCase):
    """V212: catalog Play chỉ giữ hệ có lõi đóng sẵn; quét artifact chặn mã tải-nạp từ mạng."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name, 'play.apk')
        self.source = json.loads((ROOT / 'config/monika-config.json').read_text(encoding='utf-8'))
        self.lock = json.loads((ROOT / 'engines/play-cores.lock.json').read_text(encoding='utf-8'))
        self.cfg = policy.for_play(copy.deepcopy(self.source))

    def fixture(self, dex=b'dex fixture', cfg=None):
        contents = {
            'AndroidManifest.xml': b'<manifest package="com.aow.monika.play"/>',
            'classes.dex': dex,
            'assets/monika-config.json': json.dumps(self.cfg if cfg is None else cfg).encode(),
            **{name: b'nonempty asset fixture' for name in scanner.REQUIRED_ASSETS},
        }
        with zipfile.ZipFile(self.apk, 'w') as archive:
            for name, data in contents.items(): archive.writestr(name, data)

    def test_required_systems_have_bundled_cores(self):
        # Sếp chốt: PSP, NDS, GBA, PS1 (lõi đóng sẵn) + Flash, Java, HTML5 (WebView/Ruffle/J2ME) chơi được trước.
        systems = {s['id']: s for s in self.cfg['systems']}
        for sid, core in (('psp', 'ppsspp'), ('nds', 'melondsds'), ('gba', 'mgba'), ('ps1', 'pcsx_rearmed')):
            with self.subTest(system=sid):
                self.assertIn(core, self.lock['cores'])
                self.assertEqual(core, systems[sid]['core'])
                self.assertIn(core, self.cfg['cores'])
        self.assertEqual('web', systems['flash']['runner'])
        self.assertEqual('j2me', systems['java']['runner'])
        self.assertTrue({'rpgmv', 'tyrano'} <= set(systems))

    def test_game_boy_and_nes_use_bundled_gpl_cores(self):
        # Chỉ số 2 (≥ 10 hệ): thêm Game Boy/Game Boy Color (Gambatte) và NES (FCEUmm), cùng là GPL, không kèm BIOS.
        systems = {s['id']: s for s in self.cfg['systems']}
        for sid, core in (('gbc', 'gambatte'), ('nes', 'fceumm')):
            with self.subTest(system=sid):
                self.assertEqual(core, systems[sid]['core'])
                self.assertEqual([sid], self.lock['cores'][core]['systems'])
                self.assertTrue(self.lock['cores'][core]['license'].startswith('GPL-2.0'))
        self.assertEqual([], systems['nes'].get('altCores', []))
        self.assertGreaterEqual(len(systems), 10)

    def test_windows_app_info_is_removed(self):
        cfg = policy.for_play({**self.source, 'pcApp': {'latestVersionCode': 2, 'url': 'https://github.com/x/y/releases'}})
        self.assertNotIn('pcApp', cfg)

    def test_play_official_certificate_is_separate_from_github(self):
        # PM 23/12: chứng thư bản Play là dòng riêng trong play-config.py; rỗng hoặc 64 hex thường, khác bản GitHub.
        self.assertEqual(policy.PLAY_OFFICIAL_CERT_SHA256, self.cfg['security']['officialCertSha256'])
        self.assertNotEqual(self.source['security']['officialCertSha256'], policy.PLAY_OFFICIAL_CERT_SHA256)
        self.assertEqual('', policy.play_official_cert(''))
        self.assertEqual('a' * 64, policy.play_official_cert('a' * 64))
        for bad in ('A' * 64, 'a' * 63, 'g' * 64, 'c4:69'):
            with self.subTest(value=bad), self.assertRaises(ValueError):
                policy.play_official_cert(bad)

    def test_only_bundled_libretro_cores_and_no_non_commercial_cores(self):
        bundled = set(self.lock['cores'])
        self.assertEqual(set(self.cfg['cores']), bundled & set(self.source['cores']))
        for system in self.cfg['systems']:
            if system['runner'] == 'libretro':
                self.assertIn(system['core'], bundled)
                self.assertTrue(set(system.get('altCores', [])) <= bundled)
        self.assertTrue(set(self.cfg['prefetchCores']) <= bundled)
        for core in ('snes9x', 'genesis_plus_gx'):
            self.assertNotIn(core, self.cfg['cores'])
        self.assertFalse({'snes', 'genesis', 'sms', 'gg'} & {s['id'] for s in self.cfg['systems']})

    def test_non_commercial_core_is_dropped_even_if_added_to_lock(self):
        lock = Path(self.temp.name, 'lock.json')
        lock.write_text(json.dumps({'cores': {'snes9x': {}, 'genesis_plus_gx': {}, 'mgba': {}}}), encoding='utf-8')
        self.assertEqual({'mgba'}, set(policy.bundled_cores(lock)))
        cfg = policy.for_play(copy.deepcopy(self.source), policy.bundled_cores(lock))
        self.assertEqual(['gba'], [s['id'] for s in cfg['systems'] if s['runner'] == 'libretro'])

    def test_external_apk_and_download_pack_systems_are_removed(self):
        ids = {s['id'] for s in self.cfg['systems']}
        runners = {s['runner'] for s in self.cfg['systems']}
        self.assertFalse({'apk', 'kirikiri', 'renpy', 'rgss', 'onscripter', 'symbian', '3ds'} & ids)
        self.assertTrue(runners <= {'libretro', 'web', 'j2me'})

    def test_nds_alternatives_keep_only_bundled_cores(self):
        nds = next(s for s in self.cfg['systems'] if s['id'] == 'nds')
        self.assertEqual('melondsds', nds['core'])
        self.assertEqual([], nds['altCores'])  # desmume/melonds chưa đóng sẵn → không hiện lựa chọn lõi

    def test_play_cores_lock_is_well_formed(self):
        self.assertEqual(1, self.lock['schemaVersion'])
        self.assertEqual('lib{core}_libretro_android.so', self.lock['jniName'])
        sources = json.loads((ROOT / 'engines/sources.lock.json').read_text(encoding='utf-8'))
        for core, entry in self.lock['cores'].items():
            with self.subTest(core=core):
                self.assertEqual('engines/sources.lock.json#cores.' + core, entry['source'])
                self.assertIn(core, sources['cores'], 'Lõi Play phải có công thức dựng từ nguồn ghim (V198)')
                self.assertTrue(set(entry['abis']) <= set(sources['cores'][core]['abis']))
                self.assertEqual(sources['cores'][core]['license'], entry['license'])
        ruffle = self.lock['ruffle']
        self.assertEqual('@ruffle-rs/ruffle', ruffle['package'])
        self.assertRegex(ruffle['version'], r'^[0-9]+\.[0-9]+\.[0-9]+$')
        self.assertTrue(ruffle['integrity'].startswith('sha512-'))
        self.assertIn('ruffle.js', ruffle['files'])
        self.assertTrue(all(len(h) == 64 for h in ruffle['files'].values()))

    def test_current_catalog_passes_network_code_scan(self):
        self.fixture()
        scanner.check(self.apk)

    def test_github_only_network_classes_are_rejected(self):
        for marker in scanner.NETWORK_CODE_CLASSES:
            with self.subTest(marker=marker):
                self.fixture(dex=b'dex fixture' + marker)
                with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_network_download_messages_are_rejected_in_dex(self):
        for text in scanner.NETWORK_CODE_TEXT:
            for encoding in ('utf-8', 'utf-16le'):
                with self.subTest(text=text, encoding=encoding):
                    self.fixture(dex=b'dex fixture' + text.encode(encoding))
                    with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_shared_class_names_are_not_rejected(self):
        # Bản Play có lớp cùng tên (CoreManager, SimpleModule, AzaharModule, PackManager) nhưng không tải.
        shared = (b'Lvn/aow/monika/runner/CoreManager;Lvn/aow/monika/pack/SimpleModule;'
                  b'Lvn/aow/monika/azahar/AzaharModule;Lvn/aow/monika/pack/PackManager;')
        self.fixture(dex=b'dex fixture' + shared)
        scanner.check(self.apk)

    def test_catalog_pointing_to_code_downloads_is_rejected(self):
        for section, value in (
                ('cores', {'mgba': {'version': '1', 'url': '', 'note': 'https://buildbot.libretro.com/nightly/'}}),
                ('modules', {'x': {'url': '', 'note': 'https://github.com/a/b/releases/download/v1/x.zip'}}),
                ('webPlayers', {'ruffle': {'script': 'https://cdn.jsdelivr.net/npm/@ruffle-rs/ruffle/ruffle.js'}}),
                ('webPlayers', {'onsyuri': {'script': '', 'module': 'onsyuri'}}),
                ('systems', [{'id': 'x', 'runner': 'web', 'player': 'https://unpkg.com/x.js'}])):
            with self.subTest(section=section, value=value):
                cfg = copy.deepcopy(self.cfg)
                cfg[section] = value
                self.fixture(cfg=cfg)
                with self.assertRaises(ValueError): scanner.check(self.apk)

    def test_non_code_catalog_data_is_not_rejected_by_network_scan(self):
        # Danh sách chặn quảng cáo không phải mã thực thi; bộ lọc riêng của Play xử lý mục đó.
        cfg = copy.deepcopy(self.cfg)
        cfg['adblockFixture'] = {'lists': ['https://cdn.jsdelivr.net/gh/x/y@master/list.txt']}
        self.fixture(cfg=cfg)
        scanner.check(self.apk)


def fake_elf(align, elf64=True, loads=2, big_endian=False):
    """ELF tối giản: header + `loads` PT_LOAD cùng p_align, đủ cho bộ đọc program header."""
    import struct
    end = '>' if big_endian else '<'
    ident = b'\x7fELF' + bytes([2 if elf64 else 1, 2 if big_endian else 1, 1]) + bytes(9)
    if elf64:
        phoff, phentsize = 64, 56
        header = ident + struct.pack(end + 'HHIQQQIHHHHHH', 3, 183, 1, 0, phoff, 0, 0, 64, phentsize, loads, 0, 0, 0)
        phdrs = b''.join(struct.pack(end + 'IIQQQQQQ', 1, 5, 0, 0, 0, 0x100, 0x100, align) for _ in range(loads))
    else:
        phoff, phentsize = 52, 32
        header = ident + struct.pack(end + 'HHIIIIIHHHHHH', 3, 40, 1, 0, phoff, 0, 0, 52, phentsize, loads, 0, 0, 0)
        phdrs = b''.join(struct.pack(end + 'IIIIIIII', 1, 0, 0, 0, 0x100, 0x100, 5, align) for _ in range(loads))
    return header + phdrs + bytes(64)


class PageAlignmentTest(unittest.TestCase):
    """V212: .so 64-bit trong APK Play phải căn trang 16 KB (PT_LOAD p_align và vị trí trong zip)."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name, 'play.apk')

    def write(self, libs, stored=False):
        with zipfile.ZipFile(self.apk, 'w') as archive:
            archive.writestr('classes.dex', b'dex fixture')
            for name, data in libs.items():
                info = zipfile.ZipInfo(name)
                info.compress_type = zipfile.ZIP_STORED if stored else zipfile.ZIP_DEFLATED
                archive.writestr(info, data)

    def test_reads_alignment_of_elf64_elf32_and_big_endian(self):
        self.assertEqual([16384, 16384], scanner.elf_load_alignments(fake_elf(16384)))
        self.assertEqual([4096], scanner.elf_load_alignments(fake_elf(4096, elf64=False, loads=1)))
        self.assertEqual([65536, 65536], scanner.elf_load_alignments(fake_elf(65536, big_endian=True)))
        for junk in (b'', b'not an elf at all' * 4, fake_elf(16384)[:60]):
            with self.assertRaises(ValueError): scanner.elf_load_alignments(junk)

    def test_aligned_arm64_libs_pass_and_32bit_abi_is_not_required(self):
        self.write({
            'lib/arm64-v8a/libgood.so': fake_elf(16384),
            'lib/arm64-v8a/libbig.so': fake_elf(65536),
            'lib/armeabi-v7a/libold.so': fake_elf(4096, elf64=False),
            'assets/lib/arm64-v8a/libignored.so': fake_elf(4096),
        })
        self.assertEqual([], scanner.misaligned_native_libs(self.apk))
        self.assertEqual([], scanner.enforce_page_alignment(self.apk, 'block'))

    def test_4k_arm64_lib_is_blocked_by_default_and_named(self):
        self.write({'lib/arm64-v8a/libgood.so': fake_elf(16384), 'lib/arm64-v8a/libc++_shared.so': fake_elf(4096)})
        with self.assertRaises(ValueError) as caught: scanner.enforce_page_alignment(self.apk)
        self.assertIn('lib/arm64-v8a/libc++_shared.so', str(caught.exception))
        self.assertNotIn('libgood.so', str(caught.exception))

    def test_warn_mode_reports_without_failing_and_off_skips(self):
        self.write({'lib/arm64-v8a/libbad.so': fake_elf(4096)})
        self.assertEqual(1, len(scanner.enforce_page_alignment(self.apk, 'warn')))
        self.assertEqual([], scanner.enforce_page_alignment(self.apk, 'off'))

    def test_unreadable_or_load_less_so_is_reported(self):
        self.write({'lib/arm64-v8a/libjunk.so': b'junk', 'lib/arm64-v8a/libempty.so': fake_elf(16384, loads=0)})
        bad = scanner.misaligned_native_libs(self.apk)
        self.assertEqual(2, len(bad))

    def test_stored_so_must_start_on_16k_boundary_in_zip(self):
        self.write({'lib/arm64-v8a/libgood.so': fake_elf(16384)}, stored=True)
        bad = scanner.misaligned_native_libs(self.apk)
        self.assertEqual(1, len(bad))
        self.assertIn('zip', bad[0])
        # Như zipalign -P 16: trường extra đệm cho dữ liệu bắt đầu đúng biên 16 KB thì đạt.
        import struct
        name = 'lib/arm64-v8a/libgood.so'
        pad = 16384 - 30 - len(name) - 4
        info = zipfile.ZipInfo(name)
        info.compress_type = zipfile.ZIP_STORED
        info.extra = struct.pack('<HH', 0xD935, pad) + bytes(pad)
        with zipfile.ZipFile(self.apk, 'w') as archive:
            archive.writestr(info, fake_elf(16384))
        with zipfile.ZipFile(self.apk) as archive: first = archive.infolist()[0]
        self.assertEqual(16384, scanner.zip_data_offset(self.apk, first))
        self.assertEqual([], scanner.misaligned_native_libs(self.apk))

    def test_cli_blocks_by_default_and_warn_flag_passes(self):
        self.write({'lib/arm64-v8a/libbad.so': fake_elf(4096)})
        code = (
            'import importlib.util,sys\n'
            'spec=importlib.util.spec_from_file_location("s", sys.argv[1]);m=importlib.util.module_from_spec(spec)\n'
            'spec.loader.exec_module(m)\n'
            'm.enforce_page_alignment(sys.argv[2], sys.argv[3])\n'
        )
        script = str(ROOT / 'scripts/check-play-apk.py')
        blocked = subprocess.run([sys.executable, '-c', code, script, str(self.apk), 'block'], capture_output=True)
        self.assertNotEqual(0, blocked.returncode)
        warned = subprocess.run([sys.executable, '-c', code, script, str(self.apk), 'warn'], capture_output=True)
        self.assertEqual(0, warned.returncode)
        self.assertIn('libbad.so', warned.stderr.decode('utf-8'))

    def test_native_build_scripts_request_16k_pages(self):
        """Nguồn dựng .so tự build (NDK 22) phải có cả max-page-size và common-page-size 16 KB."""
        application_mk = (ROOT / 'j2me/src/main/cpp/Application.mk').read_text(encoding='utf-8')
        cmake = (ROOT / 'libretrodroid/src/main/cpp/CMakeLists.txt').read_text(encoding='utf-8')
        for text in (application_mk, cmake):
            self.assertIn('max-page-size=16384', text)
            self.assertIn('common-page-size=16384', text)
        self.assertIn('APP_LDFLAGS', application_mk)
        for mk in (ROOT / 'j2me/src/main/cpp').rglob('Android.mk'):
            body = mk.read_text(encoding='utf-8')
            # Cờ riêng của từng module không được ghi đè APP_LDFLAGS bằng page-size nhỏ hơn.
            self.assertNotIn('max-page-size=4096', body, mk)



class PlayCatalogExtrasTest(unittest.TestCase):
    """V212: mật khẩu giải nén, chặn quảng cáo, tải trước, diễn đàn, "xin game" và đăng nhập chết."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.apk = Path(self.temp.name, 'play.apk')
        self.source = json.loads((ROOT / 'config/monika-config.json').read_text(encoding='utf-8'))
        self.original = copy.deepcopy(self.source)
        self.cfg = policy.for_play(self.source)

    def apk_with(self, cfg, manifest=b'<manifest package="com.aow.monika.play"/>'):
        with zipfile.ZipFile(self.apk, 'w') as archive:
            archive.writestr('AndroidManifest.xml', manifest)
            archive.writestr('assets/monika-config.json', json.dumps(cfg, ensure_ascii=False).encode())

    def test_play_catalog_drops_extras_and_source_keeps_them(self):
        self.assertEqual([], self.cfg['archivePasswords'])
        self.assertFalse(self.cfg['adblock']['enabled'])
        self.assertEqual([], self.cfg['adblock']['lists'])
        self.assertEqual([], self.cfg['prefetchCores'])
        self.assertEqual({}, self.cfg['prefetchByExtension'])
        channels = self.cfg['community']['channels']
        self.assertTrue(channels, 'Bản Play vẫn giữ kênh cộng đồng không phải diễn đàn')
        self.assertNotIn('forum', [c['id'] for c in channels])
        self.assertNotIn('xin game', json.dumps(self.cfg['community'], ensure_ascii=False).casefold())
        self.assertIn('Hỏi đáp', [c['subtitle'] for c in channels])
        self.assertEqual(self.original, self.source)
        self.assertTrue(self.source['archivePasswords'])
        scanner.check_catalog_extras(self.cfg)

    def test_empty_channels_also_blank_fallback_links(self):
        source = copy.deepcopy(self.source)
        source['community']['channels'] = [{'id': 'forum', 'name': 'Forum', 'url': 'https://forum.aowvn.org'}]
        cfg = policy.for_play(source)
        self.assertEqual([], cfg['community']['channels'])
        self.assertEqual('', cfg['community']['facebookGroup'])
        self.assertEqual('', cfg['community']['discord'])
        scanner.check_catalog_extras(cfg)

    def test_channel_named_for_asking_games_is_dropped(self):
        source = copy.deepcopy(self.source)
        source['community']['channels'].append({'id': 'x', 'name': 'Nhóm Xin Game', 'url': 'https://example.org'})
        names = [c['name'] for c in policy.for_play(source)['community']['channels']]
        self.assertNotIn('Nhóm Xin Game', names)

    def test_scanner_rejects_each_restored_extra(self):
        community = copy.deepcopy(self.cfg['community'])
        restored = (
            {'archivePasswords': ['1']},
            {'adblock': {'enabled': True}},
            {'adblock': {'enabled': False, 'lists': ['https://easylist.to/easylist/easylist.txt']}},
            {'adblock': {}},
            {'prefetchCores': ['mgba']},
            {'prefetchByExtension': {'7z': ['sevenzip']}},
            {'community': {**community, 'channels': community['channels'] + [
                {'id': 'forum', 'name': 'Forum', 'url': 'https://forum.aowvn.org'}]}},
            {'community': {**community, 'channels': [{**community['channels'][0], 'subtitle': 'Hỏi đáp, Xin game'}]}},
            {'community': {'facebookGroup': 'https://www.facebook.com/groups/aowvn', 'channels': []}},
        )
        for patch in restored:
            with self.subTest(patch=json.dumps(patch, ensure_ascii=False)[:80]):
                cfg = copy.deepcopy(self.cfg)
                cfg.update(patch)
                with self.assertRaises(ValueError): scanner.check_catalog_extras(cfg)
                self.apk_with(cfg)
                with self.assertRaises(ValueError): scanner.check_v212(self.apk)

    def test_login_callback_in_manifest_is_rejected(self):
        self.apk_with(self.cfg)
        scanner.check_v212(self.apk)
        for marker in (b'<activity android:name=".account.AuthCallbackActivity"/>', b'<data android:scheme="aowmonika"/>'):
            with self.subTest(marker=marker):
                self.apk_with(self.cfg, b'<manifest package="com.aow.monika.play">' + marker + b'</manifest>')
                with self.assertRaises(ValueError): scanner.check_v212(self.apk)

    def test_play_manifest_source_has_no_login_callback(self):
        import re
        manifest = (ROOT / 'app/src/play/AndroidManifest.xml').read_text(encoding='utf-8')
        manifest = re.sub(r'<!--.*?-->', '', manifest, flags=re.S)
        scanner.check_login_removed(manifest)
        github = (ROOT / 'app/src/github/AndroidManifest.xml').read_text(encoding='utf-8')
        self.assertIn('AuthCallbackActivity', github, 'Bản GitHub vẫn giữ đăng nhập')



class PlayNoDataSyncTest(unittest.TestCase):
    """V212: bản Play gỡ FGS dataSync; chặn việc nối lại worker cần nó mà quên khai lại quyền."""
    ENTRY_POINTS = ('ImportWorker.enqueue', 'CorePrefetchWorker.enqueue', 'Prefetch.onDownloadStart',
                    'PackManager.request', 'PackManager.prefetch')

    def test_play_manifest_declares_no_data_sync(self):
        import re
        manifest = (ROOT / 'app/src/play/AndroidManifest.xml').read_text(encoding='utf-8')
        body = re.sub(r'<!--.*?-->', '', manifest, flags=re.S)
        scanner.check_no_data_sync(body)
        self.assertNotIn('dataSync', body)
        github = (ROOT / 'app/src/github/AndroidManifest.xml').read_text(encoding='utf-8')
        self.assertIn('FOREGROUND_SERVICE_DATA_SYNC', github, 'Bản GitHub giữ nguyên dịch vụ nền')

    def test_scanner_rejects_data_sync_permission(self):
        with self.assertRaises(ValueError):
            scanner.check_no_data_sync('<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC"/>')

    def test_play_code_never_enqueues_data_sync_workers(self):
        hits = []
        for path in (ROOT / 'app/src/play').rglob('*.kt'):
            text = path.read_text(encoding='utf-8')
            hits += ['%s: %s' % (path.relative_to(ROOT), e) for e in self.ENTRY_POINTS if e in text]
        self.assertEqual([], hits, 'Nối worker dataSync vào bản Play thì khai lại quyền + foregroundServiceType')

    def test_play_catalog_has_no_pack_link_so_pack_worker_never_runs(self):
        cfg = policy.for_play(json.loads((ROOT / 'config/monika-config.json').read_text(encoding='utf-8')))
        self.assertEqual([], [k for k, m in cfg.get('modules', {}).items() if m.get('url')])
        for source_set in ('main', 'play'):
            self.assertFalse((ROOT / 'app/src' / source_set / 'assets/engines').exists(), 'Gói engine đóng sẵn làm PackWorker chạy')



class PlayLibraryDownloadWordingTest(unittest.TestCase):
    """PM 22/12: Thư viện Play chỉ mời thêm game người chơi đã có; không chữ nào về tải game hay web aow.vn."""

    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)

    def ui_file(self, body, name='X.kt'):
        path = self.root / scanner.PLAY_UI_SOURCE_DIRS[0] / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(body, encoding='utf-8')
        return path

    def test_current_play_ui_has_no_download_wording(self):
        self.assertEqual([], scanner.play_ui_download_hits(ROOT))
        scanner.check_play_ui_sources(ROOT)

    def test_each_banned_phrase_in_play_ui_is_blocked(self):
        for word in scanner.PLAY_UI_BANNED:
            with self.subTest(word=word):
                self.ui_file('@Composable fun A() { Text("Mời bạn %s ngay") }\n' % word.upper())
                hits = scanner.play_ui_download_hits(self.root, shared=())
                self.assertTrue(any(word in h for h in hits), hits)
                with self.assertRaises(ValueError): scanner.check_play_ui_sources(self.root, shared=())

    def test_raw_strings_and_xml_resources_are_scanned(self):
        self.ui_file('val a = """Tải game ở đây"""\n')
        self.assertTrue(scanner.play_ui_download_hits(self.root, shared=()))
        self.ui_file('', 'X.kt')
        res = self.root / scanner.PLAY_UI_SOURCE_DIRS[1] / 'values/strings.xml'
        res.parent.mkdir(parents=True)
        res.write_text('<resources><string name="a">Xem trên aow.vn</string></resources>', encoding='utf-8')
        self.assertTrue(scanner.play_ui_download_hits(self.root, shared=()))

    def test_comments_folder_name_and_plain_words_are_allowed(self):
        self.ui_file(
            '// Không có tải game, không link tải ngoài (aow.vn).\n'
            '/* "Tải game" chỉ ở bản GitHub */\n'
            'val a = "Chọn tệp, ví dụ trong thư mục Tải xuống."\n'
            'val b = "Tải lại danh sách"; val c = "Đã gửi báo lỗi cho AowVN."\n'
            'val d = "Game, file nén, tài liệu — app tự phân loại, không tải từ mạng."\n'
            'val e = \'"\'; val f = "Thêm game"\n'
        )
        self.assertEqual([], scanner.play_ui_download_hits(self.root, shared=()))

    def test_settings_password_and_preload_wording_cannot_come_back(self):
        """Ba chỗ lượt duyệt #833 bắt được: Cài đặt dung lượng, câu lỗi mật khẩu/ROM, nhãn tải trước."""
        main = 'app/src/main/java/vn/aow/monika/'
        cases = {
            main + 'ui/screens/StorageSettings.kt': 'Game tải từ aow.vn',
            main + 'library/ZipExtractor.kt': 'Hãy nhập mật khẩu (thường ghi cuối bài viết).',
            main + 'library/SevenZipExtractor.kt': 'Hãy nhập đúng mật khẩu (thường ghi trong bài viết).',
            main + 'library/SevenZipNative.kt': 'Hãy nhập mật khẩu (thường ghi cuối bài viết).',
            main + 'patch/RomPatcher.kt': 'Hãy dùng đúng ROM gốc (thường ghi trong bài viết).',
        }
        for relative, text in cases.items():
            with self.subTest(file=relative):
                self.assertIn(relative, scanner.SHARED_PLAY_UI_SOURCES)
                path = self.root / relative
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text('val a = "%s"\n' % text, encoding='utf-8')
                self.assertTrue(scanner.play_ui_download_hits(self.root, shared=(relative,)))
        self.ui_file('val a = "Tải trước game: Bật"\n')
        self.assertTrue(scanner.play_ui_download_hits(self.root, shared=()))

    def test_missing_shared_screen_is_reported(self):
        with self.assertRaises(ValueError):
            scanner.play_ui_download_hits(self.root, shared=('app/src/main/java/vn/aow/monika/ui/screens/KhongCo.kt',))

    def test_apk_level_invite_phrases_are_absent_from_compiled_sources(self):
        """Cụm chặn ở mức APK không được có sẵn trong chuỗi mã chung/Play, không thì CI đỏ oan."""
        hits = []
        for source_set in ('main', 'play'):
            for path in (ROOT / 'app/src' / source_set).rglob('*.kt'):
                for value in scanner.kotlin_string_literals(path.read_text(encoding='utf-8')):
                    hits += ['%s: %s' % (path.name, t) for t in scanner.DOWNLOAD_INVITE_TEXT if t in value]
        self.assertEqual([], hits)
        self.assertTrue(set(scanner.DOWNLOAD_INVITE_TEXT) <= set(scanner.FORBIDDEN_TEXT))

    def test_play_creates_no_download_or_article_notification_channel(self):
        play = (ROOT / 'app/src/play/java/vn/aow/monika/MonikaApp.kt').read_text(encoding='utf-8')
        self.assertIn('createChannels(this, webChannels = false)', play)
        github = (ROOT / 'app/src/github/java/vn/aow/monika/MonikaApp.kt').read_text(encoding='utf-8')
        self.assertNotIn('webChannels = false', github, 'Bản GitHub giữ kênh Tải game và Bài viết')


class NativeLicenseTest(unittest.TestCase):
    """Mỗi .so trong APK bản Play phải có dòng ở Cài đặt → Giấy phép (chuỗi PLAY_LICENSES trong DEX)."""

    def apk(self, libs, dex=b''):
        path = Path(tempfile.mkdtemp(), 'p.apk')
        self.addCleanup(lambda: path.unlink(missing_ok=True))
        with zipfile.ZipFile(path, 'w') as archive:
            archive.writestr('classes.dex', dex)
            for name in libs:
                archive.writestr(name, b'\x7fELF')
        return path

    def test_known_libraries_and_cores_need_their_row_in_dex(self):
        dex = b'oboe|Apache-2.0|x|1|-;mgba|MPL-2.0|x|y|-;libc++ (LLVM)|Apache-2.0 WITH LLVM-exception|x|y|z'
        libs = ['lib/arm64-v8a/liboboe.so', 'lib/armeabi-v7a/libmgba_libretro_android.so', 'lib/arm64-v8a/libc++_shared.so',
                'lib/armeabi-v7a/libmelondsds_abi_placeholder.so']
        self.assertEqual(['libc++ (LLVM)', 'mgba', 'oboe'], scanner.check_native_licenses(self.apk(libs, dex)))

    def test_unknown_library_or_missing_row_fails(self):
        with self.assertRaisesRegex(ValueError, 'libla.so'):
            scanner.check_native_licenses(self.apk(['lib/arm64-v8a/libla.so']))
        with self.assertRaisesRegex(ValueError, 'Màn Giấy phép thiếu dòng cho: oboe'):
            scanner.check_native_licenses(self.apk(['lib/arm64-v8a/liboboe.so'], b'mgba|MPL-2.0'))

    def test_every_owner_has_a_row_in_gradle(self):
        gradle = (ROOT / 'app/build.gradle.kts').read_text(encoding='utf-8')
        for owner in set(scanner.NATIVE_LICENSE_OWNERS.values()):
            with self.subTest(owner=owner):
                self.assertIn(f'listOf("{owner}", ', gradle)


if __name__ == '__main__': unittest.main()
