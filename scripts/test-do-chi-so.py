#!/usr/bin/env python3
"""Test offline cho scripts/do-chi-so.py: dữ liệu giả, không gọi mạng, không cần SDK."""
import datetime as dt
import json
import importlib.util
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
spec = importlib.util.spec_from_file_location('do_chi_so', ROOT / 'scripts' / 'do-chi-so.py')
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)

NOW = dt.datetime(2026, 12, 22, 12, 0, tzinfo=dt.timezone.utc)


def issue(number, title, days_ago, body='', pr=False):
    created = (NOW - dt.timedelta(days=days_ago)).strftime('%Y-%m-%dT%H:%M:%SZ')
    item = {'number': number, 'title': title, 'created_at': created, 'body': body}
    if pr:
        item['pull_request'] = {}
    return item


class FakeGh:
    def __init__(self, all_issues, open_issues):
        self.all, self.open, self.calls = all_issues, open_issues, []

    def __call__(self, path):
        self.calls.append(path)
        source = self.open if 'state=open' in path else self.all
        page = int(path.rsplit('page=', 1)[1])
        return source[(page - 1) * 100:page * 100]


class CrashTest(unittest.TestCase):
    def test_counts_and_filters(self):
        all_issues = [
            issue(10, '[Crash] mgba / SIGSEGV / aaa', 1),
            issue(11, '[Crash] app / op-fail / bbb', 2),        # bỏ op-fail
            issue(12, '3DS: văng lúc nạp', 3),                  # không phải tiêu đề bot
            issue(13, '[Crash] ppsspp / SIGABRT / ccc', 29),
            issue(14, '[Crash] PR nhầm', 1, pr=True),           # bỏ pull request
            issue(15, '[Crash] cũ / x / ddd', 31),              # quá 30 ngày
        ]
        open_issues = [
            issue(20, '[Crash] a', 1, body='Lõi: `app`\nBước cuối: `x`'),
            issue(21, '[Crash] b', 1, body='Loại: `initfail`'),
            issue(22, '[Crash] c', 1, body='Lõi: `mgba`'),
            issue(23, '[Crash] d', 1, body=None),
        ]
        r = m.crash_metrics(FakeGh(all_issues, open_issues), now=NOW)
        self.assertEqual(r['new'], [13, 10])
        self.assertEqual(r['startup'], [20, 21])
        self.assertIn('#20 #21', m.crash_table(r))

    def test_manual_pagination_stops(self):
        many = [issue(1000 - i, f'[Crash] x / y / {i}', i * 0.1) for i in range(250)]
        gh = FakeGh(many, [])
        r = m.crash_metrics(gh, now=NOW)
        self.assertEqual(len(r['new']), 250)
        recent_calls = [c for c in gh.calls if 'state=all' in c]
        self.assertEqual(len(recent_calls), 3)
        self.assertTrue(all('per_page=100&page=' in c for c in gh.calls))

    def test_pagination_stops_at_cutoff(self):
        many = [issue(1000 - i, f'[Crash] x / y / {i}', i * 0.5) for i in range(300)]
        gh = FakeGh(many, [])
        m.crash_metrics(gh, now=NOW)
        self.assertEqual(len([c for c in gh.calls if 'state=all' in c]), 1)


CATALOG = {
    'systems': [
        {'id': 'gba', 'runner': 'libretro', 'core': 'mgba'},
        {'id': 'nds', 'runner': 'libretro', 'core': 'melondsds', 'altCores': ['melondsds', 'desmume']},
        {'id': 'psp', 'runner': 'libretro', 'core': 'ppsspp'},
        {'id': 'ps1', 'runner': 'libretro', 'core': 'pcsx_rearmed'},
        {'id': 'java', 'runner': 'j2me'},
        {'id': 'rpgmv', 'runner': 'web', 'webPlayer': 'html5'},
        {'id': 'tyrano', 'runner': 'web', 'webPlayer': 'html5'},
        {'id': 'flash', 'runner': 'web', 'webPlayer': 'ruffle'},
        {'id': 'onscripter', 'runner': 'web', 'webPlayer': 'onsyuri', 'engine': 'onsyuri'},
        {'id': 'renpy', 'runner': 'external'},
    ],
    'webPlayers': {},
}


class PlaySystemsTest(unittest.TestCase):
    def required(self, r):
        return {x['label'].split()[0]: x['ok'] for x in r['required']}

    def test_without_lock(self):
        r = m.play_systems(CATALOG, None)
        self.assertEqual([x['id'] for x in r['rows'] if x['ok']], ['java', 'rpgmv', 'tyrano'])
        self.assertEqual(self.required(r), {'PSP': False, 'NDS': False, 'GBA': False, 'Java': True,
                                            'HTML5': True, 'Flash': False, 'PS1': False})
        self.assertIn('chưa có', m.systems_table(r))

    def test_lock_list_form_and_alt_core(self):
        lock = {'cores': [{'core': 'mgba', 'abi': 'arm64-v8a', 'sha256': 'x'},
                          {'core': 'desmume', 'abi': 'armeabi-v7a', 'sha256': 'y'},
                          {'core': 'ppsspp'}, {'core': 'pcsx_rearmed'}],
                'webPlayers': ['ruffle']}
        r = m.play_systems(CATALOG, lock)
        self.assertTrue(all(self.required(r).values()))
        self.assertIn('Bộ bắt buộc: 7/7 đạt', m.systems_table(r))
        ok = {x['id'] for x in r['rows'] if x['ok']}
        self.assertNotIn('onscripter', ok)
        self.assertNotIn('renpy', ok)

    def test_lock_dict_form(self):
        self.assertEqual(m.lock_names({'cores': {'mgba': {'abis': ['arm64-v8a']}, 'x': None}}), {'mgba'})
        self.assertEqual(m.lock_names(['mgba', {'name': 'ppsspp'}]), {'mgba', 'ppsspp'})

    def test_real_play_lock_counts_bundled_ruffle(self):
        # Khuôn thật của engines/play-cores.lock.json: lõi là danh sách tên, Ruffle là khóa riêng có assetDir.
        root = Path(__file__).resolve().parent.parent
        lock = json.loads((root / 'engines/play-cores.lock.json').read_text(encoding='utf-8'))
        self.assertIn('ruffle', m.lock_names(lock))
        self.assertTrue({'mgba', 'ppsspp', 'pcsx_rearmed', 'melondsds'} <= m.lock_names(lock))
        self.assertEqual(m.lock_names({'cores': [], 'ruffle': {'version': '0.8.0'}}), set())

    def test_remote_web_player_is_not_counted(self):
        cat = dict(CATALOG, webPlayers={'ruffle': {'script': 'https://cdn.example/ruffle.js'}})
        flash = next(x for x in m.play_systems(cat)['rows'] if x['id'] == 'flash')
        self.assertFalse(flash['ok'])
        self.assertIn('mạng', flash['why'])


class ErrorTextsTest(unittest.TestCase):
    def test_heuristic(self):
        with tempfile.TemporaryDirectory() as tmp:
            src = Path(tmp)
            (src / 'main' / 'ui').mkdir(parents=True)
            (src / 'test' / 'ui').mkdir(parents=True)
            (src / 'main' / 'ui' / 'A.kt').write_text('\n'.join([
                'fun a() {',
                '  Toast.makeText(c, "Lỗi: ${it.message}", 1).show()',       # hiện
                '  Toast.makeText(',
                '    c,',
                '    "Không lưu được: ${e.message}", 1)',                   # hiện (2 dòng trước có Toast)
                '  return Result.Failed("Chép lỗi: ${e.message}")',         # gián tiếp
                '  Diagnostics.crumb(c, "x", "${e.message}")',              # chỉ ghi log
                '  title = "Lỗi $component: $what"',                        # tiêu đề báo lỗi nội bộ
                '  Text("Bình thường")',
                '}',
            ]), encoding='utf-8')
            (src / 'test' / 'ui' / 'B.kt').write_text('Toast.makeText(c, "${e.message}")', encoding='utf-8')
            found = m.error_texts(src)
        kinds = [(f['where'].rsplit(':', 1)[1], f['kind']) for f in found]
        self.assertEqual(kinds, [('2', 'shown'), ('5', 'shown'), ('6', 'indirect')])
        table = m.errors_table(found)
        self.assertIn('Hiện thẳng cho người chơi: 2', table)


class CliTest(unittest.TestCase):
    def test_requires_a_mode(self):
        with self.assertRaises(SystemExit):
            m.main([])


if __name__ == '__main__':
    unittest.main()
