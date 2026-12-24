#!/usr/bin/env python3
"""Chạy với máy ảo Android đang bật (workflow giao-dien-may-ao.yml), không cần game thật.

  nguoi-moi nhãn=apk ...   Đi luồng người mới: mở app lần đầu → tìm game → chơi. Bốn cách: dọc, ngang, chữ 200%, chỉ tay cầm.
                           Đếm số chạm tới lúc game GBA mẫu lên hình và chụp từng màn.
  do nhãn=apk ... [--profile apk]   Mở nguội nhiều lần, thư viện 500 game mẫu: thời gian mở, RAM (PSS), CPU đã dùng; nêu trung vị.

Bằng chứng in thẳng ra log để đọc được khi không tải được artifact: dòng "D2-…", và ảnh thu nhỏ dạng base64 (dòng "ANH <tên> <phần>").
Ghép lại ảnh từ log: python3 scripts/ci-giao-dien.py ghep-anh <log> <thư mục>
"""
import argparse
import base64
import collections
import io
import json
import os
import re
import statistics
import struct
import subprocess
import sys
import time
import xml.etree.ElementTree as ET
from pathlib import Path

PKG = 'com.aow.monika'
MAIN = f'{PKG}/vn.aow.monika.ui.MainActivity'
GAMES = '/sdcard/Download/AowVN Monika/Game'
MAX_TAPS = 4  # V212 chỉ số 1


def adb(*args, check=False, binary=False, timeout=120):
    r = subprocess.run(['adb', *args], capture_output=True, timeout=timeout)
    if check and r.returncode:
        raise RuntimeError(f'adb {args[0]} hỏng: {r.stderr.decode(errors="replace")[-400:]}')
    return r.stdout if binary else r.stdout.decode(errors='replace').replace('\r', '')


def sh(command, **kw):
    return adb('shell', command, **kw)


def note(text):
    print(text, flush=True)
    summary = os.environ.get('GITHUB_STEP_SUMMARY')
    if summary:
        with open(summary, 'a') as f:
            f.write(text + '\n\n' if not text.startswith('|') else text + '\n')


# ---------- Game mẫu ----------

def gba_rom(name='MAU D2'):
    """ROM GBA tự viết: tô kín màn một màu rồi đứng yên."""
    code = [0xE3A00301,              # mov r0,#0x04000000
            0xE3A01B01, 0xE2811003,  # r1 = 0x403 (chế độ 3, bật BG2)
            0xE1C010B0,              # strh r1,[r0]
            0xE3A00406,              # mov r0,#0x06000000
            0xE3A0101F,              # màu đỏ
            0xE3A02C96,              # r2 = 0x9600 = 240*160
            0xE0C010B2, 0xE2522001, 0x1AFFFFFC,  # strh r1,[r0],#2 / subs / bne
            0xEAFFFFFE]
    rom = bytearray(32 * 1024)
    rom[0:4] = struct.pack('<I', 0xEA00002E)
    title = name.encode('ascii')[:12]
    rom[0xA0:0xA0 + len(title)] = title
    rom[0xAC:0xB0] = b'MD2G'
    rom[0xB2] = 0x96
    rom[0xBD] = (-(0x19 + sum(rom[0xA0:0xBD]))) & 255
    body = struct.pack('<%dI' % len(code), *code)
    rom[0xC0:0xC0 + len(body)] = body
    return bytes(rom)


# ---------- Màn hình ----------

class Node:
    def __init__(self, element, parent):
        self.parent = parent
        self.a = element.attrib
        self.children = [Node(c, self) for c in element]
        x0, y0, x1, y1 = map(int, re.findall(r'-?\d+', self.a.get('bounds', '[0,0][0,0]')))
        self.box = (x0, y0, x1, y1)

    def walk(self):
        yield self
        for c in self.children:
            yield from c.walk()

    @property
    def label(self):
        return self.a.get('text') or self.a.get('content-desc') or ''

    @property
    def words(self):
        return ' '.join(n.label for n in self.walk() if n.label)

    @property
    def center(self):
        x0, y0, x1, y1 = self.box
        return (x0 + x1) // 2, (y0 + y1) // 2


def dump():
    for _ in range(6):
        sh('rm -f /sdcard/d2-ui.xml; uiautomator dump /sdcard/d2-ui.xml')
        text = sh('cat /sdcard/d2-ui.xml 2>/dev/null')
        if '<hierarchy' in text:
            try:
                return Node(ET.fromstring(text[text.index('<hierarchy'):]), None)
            except ET.ParseError:
                pass
        time.sleep(1)
    return Node(ET.fromstring('<hierarchy/>'), None)


def find(root, pattern):
    hits = [n for n in root.walk() if n.label and re.search(pattern, n.label, re.I)]
    return min(hits, key=lambda n: len(n.label)) if hits else None


def wait(pattern, seconds=40):
    end = time.time() + seconds
    while time.time() < end:
        node = find(dump(), pattern)
        if node:
            return node
        time.sleep(1)
    return None


def shot(name):
    from PIL import Image
    try:
        image = Image.open(io.BytesIO(adb('exec-out', 'screencap', '-p', binary=True))).convert('RGB')
    except Exception as e:  # ảnh hỏng không được làm hỏng bài đo
        print(f'không chụp được {name}: {e}', flush=True)
        return
    image.thumbnail((720, 720))
    out = io.BytesIO()
    image.save(out, 'WEBP', quality=60, method=6)
    text = base64.b64encode(out.getvalue()).decode()
    for i in range(0, len(text), 6000):
        print(f'ANH {name} {i // 6000} {text[i:i + 6000]}')
    print(f'ANH-HET {name} {(len(text) + 5999) // 6000}', flush=True)


def join_images(log, folder):
    parts, ends = collections.defaultdict(dict), {}
    for line in Path(log).read_text(errors='replace').splitlines():
        m = re.search(r'ANH (\S+) (\d+) (\S+)$', line)
        if m:
            parts[m[1]][int(m[2])] = m[3]
        m = re.search(r'ANH-HET (\S+) (\d+)$', line)
        if m:
            ends[m[1]] = int(m[2])
    Path(folder).mkdir(parents=True, exist_ok=True)
    for name, count in ends.items():
        if len(parts[name]) != count or not re.fullmatch(r'[\w-]+', name):
            print('thiếu phần:', name)
            continue
        data = base64.b64decode(''.join(parts[name][i] for i in range(count)))
        (Path(folder) / f'{name}.webp').write_bytes(data)
        print(name, len(data))


# ---------- Tay cầm ảo (cắm thật vào máy ảo qua uinput) ----------

class Pad:
    A, B, UP, DOWN, LEFT, RIGHT = 'A', 'B', 'UP', 'DOWN', 'LEFT', 'RIGHT'
    KEYS = {'A': 304, 'B': 305}
    HAT = {'UP': (17, -1), 'DOWN': (17, 1), 'LEFT': (16, -1), 'RIGHT': (16, 1)}

    def __init__(self):
        self.p = subprocess.Popen(['adb', 'shell', 'uinput', '-'], stdin=subprocess.PIPE, text=True)
        axis = lambda code: {'code': code, 'info': {'value': 0, 'minimum': -1, 'maximum': 1, 'fuzz': 0, 'flat': 0, 'resolution': 0}}
        self.send({'id': 1, 'command': 'register', 'name': 'Tay cam mau D2', 'vid': 0x045e, 'pid': 0x028e, 'bus': 'usb',
                   'configuration': [
                       {'type': 100, 'data': [1, 3]},
                       {'type': 101, 'data': [304, 305, 307, 308, 310, 311, 314, 315]},
                       {'type': 103, 'data': [0, 1, 16, 17]}],
                   'abs_info': [axis(0), axis(1), axis(16), axis(17)]})
        time.sleep(3)

    def send(self, message):
        self.p.stdin.write(json.dumps(message) + '\n')
        self.p.stdin.flush()

    def press(self, key):
        kind, code, on = (1, self.KEYS[key], 1) if key in self.KEYS else (3, *self.HAT[key])
        self.send({'id': 1, 'command': 'inject', 'events': [kind, code, on, 0, 0, 0]})
        time.sleep(0.12)
        self.send({'id': 1, 'command': 'inject', 'events': [kind, code, 0, 0, 0, 0]})
        time.sleep(0.5)

    def close(self):
        self.p.stdin.close()
        self.p.terminate()


# ---------- Luồng người mới ----------

class Stuck(Exception):
    pass


class Hand:
    """Bấm bằng ngón tay hoặc tay cầm, đếm số lần bấm chọn (không đếm cuộn hay di khung chọn, có ghi riêng)."""

    def __init__(self, pad=None):
        self.pad, self.taps, self.moves = pad, 0, 0
        self.steps = []
        self.touched = ''

    def press(self, pattern, what, seconds=30):
        node = wait(pattern, seconds)
        if self.pad:
            self._pad_to(pattern, what)
        else:
            for _ in range(8):
                if node:
                    break
                w, h = screen_size()
                sh(f'input swipe {w // 2} {h * 3 // 4} {w // 2} {h // 3} 300')
                self.moves += 1
                time.sleep(1)
                node = find(dump(), pattern)
            if not node:
                raise Stuck(f'không thấy "{what}"')
            sh('input tap %d %d' % node.center)
        self.taps += 1
        self.steps.append(what)
        time.sleep(1.5)

    def press_system(self, pattern, what):
        """Trang của Android, app không sửa được: tay cầm không tới thì ghi rõ, chạm màn hình rồi đi tiếp để còn soi phần của app."""
        try:
            self.press(pattern, what)
        except Stuck:
            if not self.pad:
                raise
            print('--- trang của Android, tay cầm không tới được ---\n' + '\n'.join(
                f'{n.box} focusable={n.a.get("focusable")} clickable={n.a.get("clickable")} focused={n.a.get("focused")} {n.a.get("class")} {n.label}'
                for n in dump().walk() if n.label or n.a.get('focusable') == 'true'))
            for key in ('DPAD_DOWN', 'TAB', 'TAB', 'DPAD_DOWN'):  # bàn phím thật có tới được không: phân biệt lỗi tay cầm ảo với giới hạn của trang
                sh(f'input keyevent KEYCODE_{key}')
                time.sleep(0.5)
                print(key, [n.words for n in dump().walk() if n.a.get('focused') == 'true'])
            node = find(dump(), pattern)
            if not node:
                raise
            sh('input tap %d %d' % node.center)
            self.touched = what
            self.taps += 1
            self.steps.append(f'{what} (chạm màn hình)')
            time.sleep(1.5)

    def _pad_to(self, pattern, what):
        order = [Pad.DOWN] * 12 + [Pad.RIGHT] * 2 + [Pad.DOWN] * 6 + [Pad.UP] * 12
        for key in [None] + order:
            if key:
                self.pad.press(key)
                self.moves += 1
            focused = [n for n in dump().walk() if n.a.get('focused') == 'true']
            if any(re.search(pattern, n.words, re.I) for n in focused):
                self.pad.press(Pad.A)
                return
        raise Stuck(f'tay cầm không tới được "{what}"')

    def back(self, what):
        if self.pad:
            self.pad.press(Pad.B)
        else:
            sh('input keyevent KEYCODE_BACK')
        self.taps += 1
        self.steps.append(what)
        time.sleep(1.5)


def screen_size():
    w, h = map(int, re.findall(r'cur=(\d+)x(\d+)', sh('dumpsys window displays'))[0])
    return w, h


def lock_rotation(landscape):
    sh('settings put system accelerometer_rotation 0; settings put system user_rotation %d; wm user-rotation lock %d' % (landscape, landscape))
    if not landscape:
        sh('wm size reset')


def make_landscape():
    """App đang mở: đưa màn hình về ngang. Máy ảo có thể bỏ qua lệnh khóa chiều, khi đó nghiêng cảm biến, rồi đổi cỡ màn."""
    def tilt():
        sh('wm user-rotation free; settings put system accelerometer_rotation 1')
        adb('emu', 'sensor', 'set', 'acceleration', '9.8:0:0')

    def resize():
        lock_rotation(False)
        adb('emu', 'sensor', 'set', 'acceleration', '0:9.8:0.8')
        sh('wm size 2400x1080')

    for how, act in (('khóa chiều', lambda: lock_rotation(True)), ('nghiêng cảm biến', tilt), ('đổi cỡ màn', resize)):
        act()
        time.sleep(4)
        w, h = screen_size()
        if w > h:
            print(f'xoay ngang bằng cách: {how}, màn {w}x{h}')
            return
        print(f'cách "{how}" không xoay, màn {w}x{h}\n' + sh('dumpsys window displays | grep -iE "rotation|orientation" | head -15'))
    raise Stuck(f'máy ảo không xoay ngang, màn {w}x{h}')


def in_game(seconds=180):
    end = time.time() + seconds
    while time.time() < end:
        log = adb('logcat', '-d')
        if 'MonikaGame: loading-dismissed' in log:
            return True
        if re.search(r'FATAL EXCEPTION|Fatal signal|MonikaGame: error', log):
            print('\n'.join(l for l in log.splitlines() if re.search('AndroidRuntime|MonikaGame|Fatal signal', l))[-3000:])
            return False
        time.sleep(3)
    return False


WAYS = {'doc': 'Dọc', 'ngang': 'Ngang', 'chu200': 'Chữ 200%', 'taycam': 'Chỉ tay cầm'}


def newcomer(label, way):
    adb('logcat', '-c')
    sh(f'am force-stop {PKG}; pm clear {PKG}; appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE default')
    sh('rm -rf "/sdcard/Download/AowVN Monika" /sdcard/Download/*.gba')
    rom = Path('mau-d2.gba')
    rom.write_bytes(gba_rom())
    adb('push', str(rom), '/sdcard/Download/Game mau D2.gba', check=True)
    sh('settings put system font_scale %s' % ('2.0' if way == 'chu200' else '1.0'))
    lock_rotation(False)
    time.sleep(3)
    pad = Pad() if way == 'taycam' else None
    hand = Hand(pad)
    name = f'{label}-{way}'
    problem = ''
    try:
        sh(f'am start -W -n {MAIN}')
        if not wait('Tìm game trong máy|Chào bạn', 60):
            raise Stuck('không thấy màn chào')
        time.sleep(1)
        if way == 'ngang':
            make_landscape()
        shot(f'{name}-1-chao')
        hand.press('^Tìm game trong máy$', 'Tìm game trong máy')
        shot(f'{name}-2-quyen')
        hand.press_system('Allow access|Cho phép', 'bật công tắc cho phép')
        hand.back('quay lại')
        if not wait('game sẵn sàng', 60):
            raise Stuck('không thấy danh sách game sau khi quét')
        shot(f'{name}-3-thay-game')
        hand.press('^Chơi$', 'Chơi')
        if not in_game():
            shot(f'{name}-4-khong-len-hinh')
            raise Stuck('game không lên hình')
        time.sleep(3)
        shot(f'{name}-4-trong-game')
    except Stuck as e:
        problem = str(e)
        shot(f'{name}-ket')
        print('--- chữ trên màn lúc kẹt ---\n' + '\n'.join(
            f'{n.box} {"*" if n.a.get("focused") == "true" else " "} {n.label}' for n in dump().walk() if n.label or n.a.get('focused') == 'true'))
    # Chụp thêm các màn hay dùng để soi chữ tràn, nút khuất; không tính vào số chạm.
    sh(f'am force-stop com.android.settings; am force-stop {PKG}')
    sh(f'am start -W -n {MAIN} --ez open_library true')
    time.sleep(6)
    shot(f'{name}-5-thu-vien')
    sh(f'am force-stop {PKG}')
    sh(f'am start -W -n {MAIN}')
    time.sleep(8)
    shot(f'{name}-6-trang-chu')
    if pad:
        pad.close()
    ok = not problem and hand.taps <= MAX_TAPS
    note(f'| {label} | {WAYS[way]} | {hand.taps if not problem else "-"} | {hand.moves} | {("Đạt" + (", riêng trang quyền của Android phải chạm màn hình" if hand.touched else "")) if ok else "HỎNG: " + (problem or "quá số chạm")} | {" → ".join(hand.steps)} |')
    return ok


def run_newcomer(apks):
    note('| Bản | Cách dùng | Số chạm tới game đầu tiên | Lần cuộn / di khung chọn | Kết quả | Các bước |')
    note('|---|---|---|---|---|---|')
    good = True
    for label, apk in apks:
        sh(f'pm uninstall {PKG}')
        adb('install', '-r', apk, check=True, timeout=400)
        for way in WAYS:
            ok = newcomer(label, way)
            good = good and (ok or label == 'truoc')
    sh('settings put system font_scale 1.0')
    lock_rotation(False)
    return good


# ---------- Đo mở app và RAM ----------

def make_library(count):
    """500 thư mục game mẫu, chia đều các hệ hay gặp; nội dung là byte tự sinh."""
    import tarfile
    kinds = ['gba', 'nds', 'gb', 'nes', 'sfc', 'iso', 'jar', 'gbc']
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode='w') as tar:
        for i in range(count):
            kind = kinds[i % len(kinds)]
            data = gba_rom(f'MAU {i}') if kind == 'gba' else bytes((i + j) & 255 for j in range(4096))
            info = tarfile.TarInfo(f'Game mau {i:03d}/Game mau {i:03d}.{kind}')
            info.size = len(data)
            info.mtime = 1_700_000_000 + i
            tar.addfile(info, io.BytesIO(data))
    Path('500.tar').write_bytes(buffer.getvalue())
    adb('push', '500.tar', '/data/local/tmp/500.tar', check=True)
    sh(f'mkdir -p "{GAMES}" && cd "{GAMES}" && tar xf /data/local/tmp/500.tar', timeout=300)
    print('thư mục game:', sh(f'ls "{GAMES}" | wc -l').strip())


def prepare(apk):
    sh(f'pm uninstall {PKG}')
    adb('install', '-r', '-g', apk, check=True, timeout=400)
    sh(f'appops set --uid {PKG} MANAGE_EXTERNAL_STORAGE allow')
    # Lần mở đầu tải feed, ảnh, cấu hình; để yên cho xong rồi mới đo.
    sh(f'am start -W -n {MAIN}')
    time.sleep(40)


def cold(extra):
    sh(f'am force-stop {PKG}')
    time.sleep(3)
    out = sh(f'am start -W -n {MAIN} {extra}')
    m = re.search(r'TotalTime: (\d+)', out)
    time.sleep(12)
    pid = sh(f'pidof {PKG}').split()
    if not m or not pid:
        print('lượt hỏng:', out[-300:])
        return None
    fields = sh(f'cat /proc/{pid[0]}/stat').rsplit(')', 1)[1].split()
    mem = sh(f'dumpsys meminfo {pid[0]}')
    pick = lambda name: int((re.search(name + r':?\s+(\d+)', mem) or [0, 0])[1]) // 1024
    return {'mo': int(m[1]), 'cpu': (int(fields[11]) + int(fields[12])) * 10, 'pss': pick('TOTAL PSS') or pick('TOTAL'),
            'java': pick('Java Heap'), 'native': pick('Native Heap'), 'hinh': pick('Graphics')}


SCREENS = (('trang-chu', 'Trang chủ', ''), ('thu-vien', 'Thư viện 500 game', '--ez open_library true'))
FIELDS = (('mo', 'Mở app, ms'), ('cpu', 'CPU đã dùng sau 12 giây, ms'), ('pss', 'RAM (PSS), MB'), ('java', 'Java heap, MB'),
          ('native', 'Native heap, MB'), ('hinh', 'Graphics, MB'))


def run_measure(apks, rounds, profile):
    sh('settings put system font_scale 1.0')
    lock_rotation(False)
    make_library(500)
    data = collections.defaultdict(list)
    for turn in range(2):  # hai lượt xen kẽ để máy ảo nóng/nguội không nghiêng về một bản
        for label, apk in apks:
            prepare(apk)
            for key, _, extra in SCREENS:
                for _ in range(rounds):
                    r = cold(extra)
                    if r:
                        data[label, key].append(r)
                        print('D2-DO', label, key, json.dumps(r), flush=True)
                if turn == 0:
                    shot(f'do-{label}-{key}')
    note('| Bản | Màn | Số lượt | ' + ' | '.join(t for _, t in FIELDS) + ' |')
    note('|---' * (len(FIELDS) + 3) + '|')
    for label, _ in apks:
        for key, title, _ in SCREENS:
            rows = data[label, key]
            cells = [f'{statistics.median(r[f] for r in rows):.0f} ({min(r[f] for r in rows)}–{max(r[f] for r in rows)})' if rows else '-' for f, _ in FIELDS]
            note(f'| {label} | {title} | {len(rows)} | ' + ' | '.join(cells) + ' |')
    if profile:
        prepare(profile)
        for key, title, extra in SCREENS:
            sh(f'am force-stop {PKG}; rm -f /data/local/tmp/d2.trace')
            time.sleep(2)
            sh(f'am start -W -n {MAIN} --start-profiler /data/local/tmp/d2.trace --sampling 1000 {extra}')
            time.sleep(12)
            sh(f'am profile stop {PKG}')
            time.sleep(4)
            raw = adb('exec-out', 'cat', '/data/local/tmp/d2.trace', binary=True)
            print(f'=== mẫu CPU: {title} ({len(raw)} byte)')
            try:
                hot(raw)
            except Exception as e:  # phần soi thêm, không quyết định đạt hay hỏng
                print('không đọc được mẫu:', repr(e))
    return all(len(data[label, key]) >= 5 for label, _ in apks for key, _, _ in SCREENS)


def hot(raw):
    """Đọc trace của ART: phương thức nào tốn thời gian nhất, theo luồng main và toàn tiến trình."""
    text, body = raw.split(b'*end\n', 1)
    text = text.decode(errors='replace')
    threads = dict(l.split('\t', 1) for l in text.split('*threads\n')[1].split('*methods\n')[0].splitlines() if '\t' in l)
    names = {}
    for line in text.split('*methods\n')[1].splitlines():
        f = line.split('\t')
        if len(f) >= 3:
            names[int(f[0], 16)] = f'{f[1]}.{f[2]}'
    magic, version, offset = struct.unpack_from('<IHH', body)
    size = struct.unpack_from('<H', body, 16)[0] if version >= 3 else (10 if version == 2 else 9)
    dual = size >= 14
    stacks, inclusive, own = collections.defaultdict(list), collections.Counter(), collections.Counter()
    clock, thread_cpu = {}, collections.Counter()
    for at in range(offset, len(body) - size + 1, size):
        tid, value, t = struct.unpack_from('<HII', body, at)
        method, action = value & ~3, value & 3
        name = threads.get(str(tid), str(tid))
        stack = stacks[tid]
        if stack:
            own[name, stack[-1][0]] += t - clock.get(tid, t)
        thread_cpu[name] += t - clock.get(tid, t)
        clock[tid] = t
        if action == 0:
            stack.append((method, t))
        else:
            while stack:
                m, begin = stack.pop()
                if m == method:
                    if all(m != other for other, _ in stack):
                        inclusive[name, m] += t - begin
                    break
    print('đồng hồ:', 'CPU của luồng' if dual else 'thời gian thực')
    print('CPU theo luồng, ms:', ', '.join(f'{n}={t // 1000}' for n, t in thread_cpu.most_common(14)))
    mine = [(k, t) for k, t in inclusive.most_common() if re.match(r'(vn\.aow|coil|okhttp3|kotlinx\.serialization)', names.get(k[1], ''))]
    for title, rows in (('gộp, luồng main', [r for r in mine if r[0][0] == 'main'][:45]), ('gộp, luồng khác', [r for r in mine if r[0][0] != 'main'][:45]),
                        ('tự thân, mọi luồng', own.most_common(40))):
        print('---', title)
        for (thread, m), t in rows:
            print(f'{t / 1000:8.1f} ms  {names.get(m, hex(m))}  [{thread}]')


def main():
    p = argparse.ArgumentParser()
    p.add_argument('viec', choices=['nguoi-moi', 'do', 'ghep-anh'])
    p.add_argument('tep', nargs='+')
    p.add_argument('--vong', type=int, default=4, help='số lần mở mỗi màn trong một lượt (có hai lượt)')
    p.add_argument('--profile')
    a = p.parse_args()
    if a.viec == 'ghep-anh':
        join_images(*a.tep)
        return 0
    apks = [tuple(t.split('=', 1)) for t in a.tep if Path(t.split('=', 1)[1]).is_file()]
    if not apks:
        sys.exit('không có APK nào')
    adb('root')
    time.sleep(3)
    adb('wait-for-device')
    sh('settings put global window_animation_scale 0; settings put global transition_animation_scale 0')
    # Máy ảo chậm: hộp "Pixel Launcher isn't responding" che mất app. Tắt hộp thoại hệ thống; app văng thì vẫn thấy trong logcat.
    sh('settings put global hide_error_dialogs 1')
    print('Android', sh('getprop ro.build.version.release').strip(), '· RAM', sh('grep MemTotal /proc/meminfo').strip())
    ok = run_newcomer(apks) if a.viec == 'nguoi-moi' else run_measure(apks, a.vong, a.profile)
    return 0 if ok else 1


if __name__ == '__main__':
    sys.exit(main())
