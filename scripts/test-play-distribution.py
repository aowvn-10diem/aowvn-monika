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
        self.assertEqual('', self.cfg['security']['officialCertSha256'])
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


if __name__ == '__main__': unittest.main()
