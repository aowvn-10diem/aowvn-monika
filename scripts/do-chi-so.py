#!/usr/bin/env python3
"""Đo lại chỉ số đợt Duet (đặc tả V212 mục 2). Chạy lặp lại được, in bảng Markdown.

Cách gọi:
  python3 scripts/do-chi-so.py --crash
  python3 scripts/play-config.py config/monika-config.json /tmp/play.json
  python3 scripts/do-chi-so.py --play-systems /tmp/play.json [--play-cores engines/play-cores.lock.json]
  python3 scripts/do-chi-so.py --error-texts app/src

--crash đọc issue GitHub bằng `gh api` (REST, phân trang tay per_page=100&page=N), không gọi Worker.
Các phần khác chỉ đọc tệp tại chỗ.
"""
import argparse
import datetime as dt
import json
import re
import subprocess
import sys
from pathlib import Path

REPO = 'aowvn-10diem/aowvn-monika'
CRASH_LABEL = 'crash-moi'
CRASH_DAYS = 30
# Dấu hiệu crash lúc mở app trong body issue do bot crash tạo.
STARTUP_MARKERS = ('Lõi: `app`', 'app:MonikaApp', 'Bước cuối: `app-start`', 'Loại: `initfail`')
# Bộ hệ máy bắt buộc sếp chốt 22/12 (V212 mục 2): tên hiển thị -> id hệ trong catalog.
REQUIRED = (
    ('PSP', ('psp',)),
    ('NDS', ('nds',)),
    ('GBA', ('gba',)),
    ('Java', ('java',)),
    ('HTML5 (RPG Maker MV/MZ, TyranoScript)', ('rpgmv', 'tyrano')),
    ('Flash', ('flash',)),
    ('PS1', ('ps1',)),
)
BUILTIN_WEB_PLAYERS = ('html5',)  # chạy bằng WebView có sẵn, không cần tải gì


# ---------- Crash ----------

def gh_json(path):
    out = subprocess.run(['gh', 'api', path], check=True, capture_output=True, text=True).stdout
    return json.loads(out or '[]')


def fetch_issues(query, fetch=gh_json, stop_before=None, max_pages=50):
    """Phân trang tay. Dừng khi trang rỗng/thiếu, hoặc (nếu có stop_before) issue cũ nhất trang đã quá mốc."""
    items = []
    for page in range(1, max_pages + 1):
        batch = fetch(f'repos/{REPO}/issues?{query}&per_page=100&page={page}')
        items.extend(i for i in batch if 'pull_request' not in i)
        if len(batch) < 100:
            break
        if stop_before and parse_time(batch[-1]['created_at']) < stop_before:
            break
    return items


def parse_time(text):
    return dt.datetime.strptime(text, '%Y-%m-%dT%H:%M:%SZ').replace(tzinfo=dt.timezone.utc)


def crash_metrics(fetch=gh_json, now=None):
    now = now or dt.datetime.now(dt.timezone.utc)
    cutoff = now - dt.timedelta(days=CRASH_DAYS)
    recent = fetch_issues(f'labels={CRASH_LABEL}&state=all&sort=created&direction=desc', fetch, stop_before=cutoff)
    new_sigs = sorted(
        (i['number'] for i in recent
         if parse_time(i['created_at']) >= cutoff
         and i['title'].startswith('[Crash]')
         and '/ op-fail /' not in i['title']),
        reverse=True,
    )
    opened = fetch_issues(f'labels={CRASH_LABEL}&state=open', fetch)
    startup = sorted(i['number'] for i in opened if any(m in (i.get('body') or '') for m in STARTUP_MARKERS))
    return {'cutoff': cutoff, 'new': new_sigs, 'startup': startup}


def crash_table(m):
    refs = ' '.join(f'#{n}' for n in m['startup']) or 'không có'
    return '\n'.join([
        f"### Crash (đọc issue nhãn `{CRASH_LABEL}`, từ {m['cutoff']:%d/%m/%Y} UTC)",
        '| Chỉ số | Số | Ghi chú |',
        '|---|---|---|',
        f"| 4a. Chữ ký crash mới trong {CRASH_DAYS} ngày (tiêu đề `[Crash]`, bỏ `op-fail`) | {len(m['new'])} | mục tiêu ≤ 18 |",
        f"| 4b. Crash lúc mở app còn mở | {len(m['startup'])} | {refs}; mục tiêu ≤ 1 |",
    ])


# ---------- Hệ máy chơi được ở bản Play ----------

def lock_names(lock):
    """Tên lõi/trình chơi có trong tệp khóa Play. Nhận nhiều dạng để không gãy khi tệp đổi khuôn:
    {"cores": [{"core": "mgba", "abi": ..., "sha256": ...}]}, {"cores": {"mgba": {...}}}, danh sách trần,
    tùy chọn "webPlayers": ["ruffle"] cho trình chơi web đóng sẵn, và khóa riêng của trình chơi đóng vào assets
    (vd. "ruffle": {"version": ..., "assetDir": ...} trong engines/play-cores.lock.json)."""
    if lock is None:
        return set()
    names = set()
    entries = lock if isinstance(lock, list) else lock.get('cores', [])
    if isinstance(entries, dict):
        names.update(k for k, v in entries.items() if v)
    else:
        for e in entries:
            if isinstance(e, str):
                names.add(e)
            elif isinstance(e, dict) and (e.get('core') or e.get('name')):
                names.add(e.get('core') or e.get('name'))
    if isinstance(lock, dict):
        web = lock.get('webPlayers', [])
        names.update(web if isinstance(web, list) else [k for k, v in web.items() if v])
        names.update(k for k, v in lock.items() if isinstance(v, dict) and v.get('assetDir'))
    return names


def system_status(system, catalog, bundled):
    runner = system.get('runner')
    if runner == 'j2me':
        return True, 'J2ME Loader có sẵn trong app'
    if runner == 'web':
        player = system.get('webPlayer') or 'html5'
        if system.get('engine'):
            return False, f"cần gói `{system['engine']}` tải về (bản Play không tải)"
        if player in BUILTIN_WEB_PLAYERS:
            return True, 'WebView có sẵn'
        if player in bundled:
            return True, f'`{player}` đóng sẵn trong AAB'
        if (catalog.get('webPlayers') or {}).get(player, {}).get('script'):
            return False, f'`{player}` lấy mã từ mạng (Play cấm)'
        return False, f'thiếu trình chơi `{player}`'
    if runner == 'libretro':
        cores = [system.get('core')] + list(system.get('altCores') or [])
        have = [c for c in cores if c and c in bundled]
        if have:
            return True, f'lõi `{have[0]}` đóng sẵn'
        return False, f"chưa có lõi đóng sẵn (`{system.get('core')}`)"
    return False, f'runner `{runner}` không chạy trong bản Play'


def play_systems(catalog, lock=None):
    bundled = lock_names(lock)
    rows = []
    for s in catalog.get('systems', []):
        ok, why = system_status(s, catalog, bundled)
        rows.append({'id': s['id'], 'name': s.get('name', s['id']), 'ok': ok, 'why': why})
    by_id = {r['id']: r for r in rows}
    required = []
    for label, ids in REQUIRED:
        found = [by_id[i] for i in ids if i in by_id]
        ok = bool(found) and len(found) == len(ids) and all(r['ok'] for r in found)
        why = '; '.join(f"{r['id']}: {r['why']}" for r in found) or 'không có trong catalog'
        required.append({'label': label, 'ok': ok, 'why': why})
    return {'rows': rows, 'required': required, 'lock_found': lock is not None}


def systems_table(m):
    ok_rows = [r for r in m['rows'] if r['ok']]
    lines = [
        '### Hệ máy chơi được ở bản Play',
        f"Tệp khóa lõi Play: {'có' if m['lock_found'] else 'chưa có (đếm như không có lõi đóng sẵn)'}.",
        '',
        f"**2. Số hệ chơi được: {len(ok_rows)}** / {len(m['rows'])} hệ trong catalog Play (mục tiêu ≥ 10): "
        + (', '.join(r['id'] for r in ok_rows) or 'không có'),
        '',
        '| Bộ bắt buộc | Đạt? | Lý do |',
        '|---|---|---|',
    ]
    lines += [f"| {r['label']} | {'Đạt' if r['ok'] else 'Chưa'} | {r['why']} |" for r in m['required']]
    passed = sum(r['ok'] for r in m['required'])
    lines.append(f"\nBộ bắt buộc: {passed}/{len(m['required'])} đạt.")
    return '\n'.join(lines)


# ---------- Chuỗi lỗi hiện cho người chơi ----------

RAW_ERROR = re.compile(r'\$\{\s*\w+\.(?:message|localizedMessage)\b|"Lỗi[^"]*: \$')
LOG_ONLY = re.compile(r'title = "Lỗi|Diagnostics\.|Breadcrumbs\.|\bcrumb\(|\bLog\.[deiwv]\(|\.stage\(|val key =')
SHOWN = re.compile(r'Toast|Snackbar|showSnackbar|\bText\(|\bstatus\s*=|[Ee]rror\s*=|messages\s*\+=|startupText|Notifier\.|AlertDialog')


def error_texts(root):
    """Heuristic: dòng ghép thẳng thông báo ngoại lệ vào chữ. 'shown' = cùng dòng hoặc 2 dòng trước có
    Toast/Text/Snackbar/biến trạng thái giao diện; còn lại 'indirect' (trả về lớp trên, có thể hiện ra)."""
    root = Path(root)
    found = []
    for path in sorted(root.rglob('*.kt')):
        source_set = path.relative_to(root).parts[0]
        if source_set.startswith(('test', 'androidTest')):
            continue
        lines = path.read_text(encoding='utf-8', errors='replace').splitlines()
        for n, line in enumerate(lines, 1):
            if not RAW_ERROR.search(line) or LOG_ONLY.search(line):
                continue
            window = '\n'.join(lines[max(0, n - 3):n])
            kind = 'shown' if SHOWN.search(window) else 'indirect'
            found.append({'where': f'{path.as_posix()}:{n}', 'kind': kind, 'text': line.strip()[:140]})
    return found


def errors_table(found):
    shown = [f for f in found if f['kind'] == 'shown']
    lines = [
        '### Chỗ báo lỗi chưa có hướng xử lý (heuristic)',
        f'**4c. Hiện thẳng cho người chơi: {len(shown)}**; gián tiếp (trả lên lớp trên): {len(found) - len(shown)}. Mục tiêu 0.',
        '',
        '| Loại | Tệp:dòng | Đoạn mã |',
        '|---|---|---|',
    ]
    for f in sorted(found, key=lambda f: (f['kind'] != 'shown', f['where'])):
        text = f['text'].replace('|', '\\|')
        lines.append(f"| {'hiện' if f['kind'] == 'shown' else 'gián tiếp'} | `{f['where']}` | `{text}` |")
    return '\n'.join(lines)


def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument('--crash', action='store_true', help='đếm crash từ issue GitHub (cần gh đăng nhập)')
    p.add_argument('--play-systems', type=Path, metavar='CATALOG', help='catalog Play do play-config.py sinh')
    p.add_argument('--play-cores', type=Path, default=Path('engines/play-cores.lock.json'), help='tệp khóa lõi Play (có thể chưa có)')
    p.add_argument('--error-texts', type=Path, metavar='SRC', help='thư mục mã nguồn, ví dụ app/src')
    args = p.parse_args(argv)
    if not (args.crash or args.play_systems or args.error_texts):
        p.error('chọn ít nhất một: --crash, --play-systems, --error-texts')
    parts = [f"## Chỉ số Duet — đo {dt.datetime.now(dt.timezone.utc):%d/%m/%Y %H:%M} UTC"]
    if args.crash:
        try:
            parts.append(crash_table(crash_metrics()))
        except (subprocess.CalledProcessError, FileNotFoundError) as e:
            print(f'LỖI: không đọc được issue qua gh api ({e}).', file=sys.stderr)
            return 1
    if args.play_systems:
        catalog = json.loads(args.play_systems.read_text(encoding='utf-8'))
        lock = None
        if args.play_cores and args.play_cores.is_file():
            lock = json.loads(args.play_cores.read_text(encoding='utf-8'))
        parts.append(systems_table(play_systems(catalog, lock)))
    if args.error_texts:
        parts.append(errors_table(error_texts(args.error_texts)))
    print('\n\n'.join(parts))
    return 0


if __name__ == '__main__':
    sys.exit(main())
