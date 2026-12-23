#!/usr/bin/env python3
"""V150: kiểm artifact Play trước R8, không dựa vào việc ẩn nút hoặc loại mã chết."""
import argparse
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import sys
import zipfile

FORBIDDEN_CLASSES = (
    b'Lvn/aow/monika/official/', b'Lvn/aow/monika/config/OfficialSource',
    b'Lvn/aow/monika/donate/', b'Lvn/aow/monika/download/', b'Lvn/aow/monika/apkinstall/',
    b'Lvn/aow/monika/browser/InAppBrowserActivity', b'Lvn/aow/monika/ui/screens/SupportStrip',
    b'Lvn/aow/monika/config/Donate',
    b'Lvn/aow/monika/ui/ForceUpdateScreenKt',
    # [A65] Thẻ tài khoản chỉ thuộc bản GitHub; bản Play không đóng gói.
    b'Lvn/aow/monika/ui/screens/AccountCardKt',
)
# [A95] Anti-steering: bản Play không có câu mời trả tiền ngoài cửa hàng (chữ có dấu, tên khoá và tiếng Anh).
# Thêm chuỗi mới thì thêm vào đây — test offline tự quét lại từng mục.
FORBIDDEN_TEXT = (
    'img.vietqr.io', 'vote-game.html', 'Tải bản mới', 'monika-loader.dex',
    'ủng hộ', 'Ủng hộ', 'chuyển khoản', 'Chuyển khoản',
    'vietqr', 'VietQR', 'donate', 'Donate', 'DONATE',
)
# PM 22/12 (Thư viện là trung tâm, [A65] [A68] [A95]): bản Play chỉ mời thêm game người chơi ĐÃ CÓ trong máy.
# Cụm chữ mời tải game hay sang web aow.vn chưa từng có trong mã dùng chung → chặn thẳng ở DEX, tài nguyên và catalog.
# (Không chặn "Tải game"/"aow.vn" trần ở mức APK: mã chung còn tên kênh thông báo và địa chỉ cấu hình mà bản Play
#  không hiện ra; phần chữ hiện ra được chặn ở mức nguồn bên dưới.)
DOWNLOAD_INVITE_TEXT = (
    'Tải thêm game', 'tải thêm game', 'Tải game về', 'tải game về', 'Tải game tại', 'tải game tại',
    'Tải game trên', 'tải game trên', 'Tải game miễn phí', 'tải game miễn phí', 'Link tải game', 'link tải game',
    'Vào aow.vn', 'vào aow.vn', 'trên web aow', 'Trang web aow', 'trang web aow', 'Tìm game trên aow', 'tìm game trên aow',
)
FORBIDDEN_TEXT = FORBIDDEN_TEXT + DOWNLOAD_INVITE_TEXT
FORBIDDEN_PERMISSIONS = (
    'REQUEST_INSTALL_PACKAGES', 'MANAGE_EXTERNAL_STORAGE', 'QUERY_ALL_PACKAGES',
    # [A65] :j2me kéo micro, vị trí, Bluetooth và shortcut vào manifest chung — bản Play gỡ hết.
    'RECORD_AUDIO', 'ACCESS_FINE_LOCATION', 'ACCESS_COARSE_LOCATION', 'BLUETOOTH', 'INSTALL_SHORTCUT',
)
# V212: lớp/chuỗi chỉ có ở mã tải-nạp từ mạng của bản GitHub. Bản Play dùng lớp cùng tên nhưng không tải,
# nên chặn theo lớp riêng của GitHub và câu báo lỗi tải chỉ bản tải mới có.
NETWORK_CODE_CLASSES = (
    b'Lvn/aow/monika/pack/PackWorker', b'Lvn/aow/monika/pack/PackChoiceReceiver',
)
NETWORK_CODE_TEXT = (
    'Tải lõi thất bại', 'Tải engine thất bại', 'Đang tải engine 3DS',
)
# Catalog Play không được trỏ tới nơi tải mã thực thi (buildbot, GitHub Releases, CDN script) ở các mục chứa
# lõi, engine, trình chạy và hệ máy. Mục dữ liệu không phải mã (vd. danh sách chặn quảng cáo) do bộ lọc khác xử lý.
CATALOG_NETWORK_TEXT = ('buildbot.libretro.com', 'releases/download', 'cdn.jsdelivr.net', 'unpkg.com')
CATALOG_CODE_SECTIONS = ('app', 'cores', 'modules', 'webPlayers', 'systems', 'externalApps', 'downloadHosts')
# V212 PR 2b: thư viện Play Feature Delivery (chỉ bản Play) có thể khai <queries> để thấy Cửa hàng Google Play trên
# Android 11+. Chỉ cho đúng gói Play Store và intent gắn với dịch vụ Play Core; mọi truy vấn khác vẫn bị chặn.
ALLOWED_QUERY_PACKAGES = frozenset({'com.android.vending'})
ALLOWED_QUERY_ACTION_PREFIX = 'com.google.android.play.core.'
REQUIRED_ASSETS = (
    'assets/licenses/j2me-loader.txt', 'assets/licenses/fluent-system-icons.txt',
    'assets/rgss/monika-win32api.rb', 'assets/rgss/monika-ruby18.rb',
)


def decoded_manifest(apk, raw):
    if raw.lstrip().startswith(b'<'):
        return raw.decode('utf-8')
    sdk = os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    candidates = sorted(Path(sdk, 'build-tools').glob('*/aapt2')) if sdk else []
    aapt = str(candidates[-1]) if candidates else shutil.which('aapt2')
    if not aapt:
        raise ValueError('Cần aapt2 để kiểm manifest nhị phân')
    return subprocess.check_output([aapt, 'dump', 'xmltree', str(apk), '--file', 'AndroidManifest.xml'], text=True)


def query_problems(manifest):
    """Mọi khối <queries> trong manifest (XML hoặc bản `aapt2 dump xmltree`), trả danh sách mục không được phép."""
    import re
    import xml.etree.ElementTree as ET
    problems, blocks = [], 0
    if manifest.lstrip().startswith('<'):
        android = '{http://schemas.android.com/apk/res/android}name'
        try:
            root = ET.fromstring(manifest)
        except ET.ParseError:
            return ['manifest không đọc được'] if '<queries' in manifest else []
        for queries in root.iter('queries'):
            blocks += 1
            if not len(queries):
                problems.append('queries rỗng')
            for child in queries:
                if child.tag == 'package' and child.get(android) in ALLOWED_QUERY_PACKAGES:
                    continue
                if child.tag == 'intent' and len(child) and all(
                        e.tag == 'action' and (e.get(android) or '').startswith(ALLOWED_QUERY_ACTION_PREFIX) for e in child):
                    continue
                problems.append('queries/' + child.tag + ' ' + str(child.get(android)))
        return problems
    lines = manifest.splitlines()
    for index, line in enumerate(lines):
        if line.strip().split(' (')[0] != 'E: queries':
            continue
        blocks += 1
        depth = len(line) - len(line.lstrip())
        body = []
        for inner in lines[index + 1:]:
            if len(inner) - len(inner.lstrip()) <= depth:
                break
            body.append(inner.strip())
        elements = [b.split(' (')[0][3:] for b in body if b.startswith('E: ')]
        names = re.findall(r':name\(0x01010003\)="([^"]*)"', '\n'.join(body))
        if not elements:
            problems.append('queries rỗng')
        for element in elements:
            if element not in ('package', 'intent', 'action'):
                problems.append('queries/' + element)
        for value in names:
            if value not in ALLOWED_QUERY_PACKAGES and not value.startswith(ALLOWED_QUERY_ACTION_PREFIX):
                problems.append('queries ' + value)
        if elements.count('intent') > elements.count('action'):
            problems.append('queries/intent không có action')
    if blocks == 0 and ('<queries' in manifest or 'E: queries ' in manifest):
        problems.append('queries')
    return problems


def check_no_network_code(archive, dex_files, catalog_raw):
    """V212: bản Play không còn mã tải/nạp lõi, module, engine từ mạng; catalog không còn nơi tải mã."""
    for name in dex_files:
        data = archive.read(name)
        if any(marker in data for marker in NETWORK_CODE_CLASSES):
            raise ValueError('DEX Play còn lớp tải gói engine từ mạng')
        if any(text.encode(enc) in data for text in NETWORK_CODE_TEXT for enc in ('utf-8', 'utf-16le')):
            raise ValueError('DEX Play còn mã tải lõi/engine từ mạng')
    cfg = json.loads(catalog_raw)
    code = json.dumps({key: cfg.get(key) for key in CATALOG_CODE_SECTIONS}, ensure_ascii=False)
    if any(text in code for text in CATALOG_NETWORK_TEXT):
        raise ValueError('Catalog Play còn nơi tải mã thực thi')
    if any((player or {}).get('script') or (player or {}).get('module') for player in cfg.get('webPlayers', {}).values()):
        raise ValueError('Catalog Play còn trình chạy web lấy mã từ ngoài')


# --- V212: căn trang 16 KB cho thư viện native (khối riêng, không trộn với check()) -------------------
# Play bắt buộc mọi .so 64-bit của app targetSdk 35+ có PT_LOAD căn ≥ 16 KB (máy Android 15+ trang 16 KB).
# Đọc ELF program header bằng struct, không cần readelf/llvm-objdump. Chỉ ABI 64-bit bị yêu cầu.
PAGE_ALIGN_BYTES = 16384
PAGE_ALIGN_ABIS = ('arm64-v8a', 'x86_64')
PT_LOAD = 1


def elf_load_alignments(data):
    """Trả về danh sách p_align của mọi PT_LOAD; ValueError nếu không phải ELF đọc được."""
    if len(data) < 52 or data[:4] != b'\x7fELF':
        raise ValueError('không phải ELF')
    elf_class, encoding = data[4], data[5]
    if elf_class not in (1, 2) or encoding not in (1, 2):
        raise ValueError('ELF lạ (class/endian)')
    end = '<' if encoding == 1 else '>'
    if elf_class == 2:  # ELF64
        if len(data) < 64:
            raise ValueError('ELF64 cụt')
        phoff, = struct.unpack_from(end + 'Q', data, 32)
        phentsize, phnum = struct.unpack_from(end + 'HH', data, 54)
        layout, align_index, need = end + 'IIQQQQQQ', 7, 56
    else:  # ELF32
        phoff, = struct.unpack_from(end + 'I', data, 28)
        phentsize, phnum = struct.unpack_from(end + 'HH', data, 42)
        layout, align_index, need = end + 'IIIIIIII', 7, 32
    if phentsize < need or phoff + phnum * phentsize > len(data):
        raise ValueError('ELF có bảng program header hỏng')
    result = []
    for i in range(phnum):
        fields = struct.unpack_from(layout, data, phoff + i * phentsize)
        if fields[0] == PT_LOAD:
            result.append(fields[align_index])
    return result


def zip_data_offset(apk, info):
    """Vị trí byte đầu dữ liệu của một mục zip (sau local file header)."""
    with open(apk, 'rb') as raw:
        raw.seek(info.header_offset)
        local = raw.read(30)
    if len(local) < 30 or local[:4] != b'PK\x03\x04':
        raise ValueError('local header zip hỏng: ' + info.filename)
    name_len, extra_len = struct.unpack_from('<HH', local, 26)
    return info.header_offset + 30 + name_len + extra_len


def misaligned_native_libs(apk, abis=PAGE_ALIGN_ABIS):
    """Tên các lib/<abi>/*.so trong APK không căn trang 16 KB (kèm lý do ngắn)."""
    bad = []
    with zipfile.ZipFile(apk) as archive:
        for info in archive.infolist():
            parts = info.filename.split('/')
            if len(parts) != 3 or parts[0] != 'lib' or parts[1] not in abis or not parts[2].endswith('.so'):
                continue
            try:
                aligns = elf_load_alignments(archive.read(info))
            except (ValueError, struct.error) as error:
                bad.append('%s (%s)' % (info.filename, error))
                continue
            if not aligns:
                bad.append(info.filename + ' (không có PT_LOAD)')
            elif min(aligns) < PAGE_ALIGN_BYTES:
                bad.append('%s (p_align %d)' % (info.filename, min(aligns)))
            # .so để nguyên (không nén) phải bắt đầu ở vị trí chia hết 16 KB trong zip để nạp thẳng từ APK.
            if info.compress_type == zipfile.ZIP_STORED:
                offset = zip_data_offset(apk, info)
                if offset % PAGE_ALIGN_BYTES:
                    bad.append('%s (zip lệch %d)' % (info.filename, offset % PAGE_ALIGN_BYTES))
    return bad


def enforce_page_alignment(apk, mode='block', abis=PAGE_ALIGN_ABIS):
    """mode: block = ValueError khi có lib lệch; warn = chỉ in cảnh báo; off = bỏ qua. Trả về danh sách lệch."""
    if mode == 'off':
        return []
    bad = misaligned_native_libs(apk, abis)
    if bad:
        message = 'Thư viện native chưa căn trang 16 KB (Play từ chối): ' + ', '.join(bad)
        if mode == 'block':
            raise ValueError(message)
        print('CẢNH BÁO: ' + message, file=sys.stderr)
    return bad



# --- V212: catalog và manifest bản Play không còn phần dễ bị từ chối (khối riêng) ----------------------
LOGIN_MARKERS = ('AuthCallbackActivity', 'aowmonika')


def check_catalog_extras(cfg):
    """Catalog Play: không mật khẩu giải nén, không chặn quảng cáo, không tải trước, không diễn đàn/"xin game"."""
    if cfg.get('archivePasswords'):
        raise ValueError('Catalog Play còn mật khẩu giải nén của trang chia sẻ')
    adblock = cfg.get('adblock') or {}
    if adblock.get('enabled', True) or adblock.get('lists'):
        raise ValueError('Catalog Play còn bộ chặn quảng cáo')
    if cfg.get('prefetchCores') or cfg.get('prefetchByExtension'):
        raise ValueError('Catalog Play còn tải trước lõi/gói từ mạng')
    community = cfg.get('community') or {}
    channels = community.get('channels') or []
    if not channels and (community.get('facebookGroup') or community.get('discord')):
        raise ValueError('Catalog Play để trống kênh nên app tự dựng lại kênh "xin game"')
    for channel in channels:
        if channel.get('id') == 'forum' or 'forum.aowvn.org' in (channel.get('url') or ''):
            raise ValueError('Catalog Play còn kênh diễn đàn')
    if 'xin game' in json.dumps(community, ensure_ascii=False).casefold():
        raise ValueError('Catalog Play còn chữ "xin game"')


def check_login_removed(manifest):
    """Đăng nhập tắt ở bản Play: không còn activity nhận scheme đăng nhập web."""
    if any(marker in manifest for marker in LOGIN_MARKERS):
        raise ValueError('Manifest Play còn AuthCallbackActivity / scheme đăng nhập')


def check_no_data_sync(manifest):
    """Bản Play không chạy dịch vụ nền dataSync (khỏi khai báo FGS trên Play Console)."""
    if 'FOREGROUND_SERVICE_DATA_SYNC' in manifest:
        raise ValueError('Manifest Play còn quyền FOREGROUND_SERVICE_DATA_SYNC')


def check_v212(apk):
    with zipfile.ZipFile(apk) as archive:
        check_catalog_extras(json.loads(archive.read('assets/monika-config.json')))
        manifest = decoded_manifest(apk, archive.read('AndroidManifest.xml'))
    check_login_removed(manifest)
    check_no_data_sync(manifest)


# --- PM 22/12: chữ trên giao diện bản Play không mời tải game, không dẫn sang web (quét nguồn, khối riêng) -----
# Quét CHUỖI trong mã (bỏ chú thích) của giao diện bản Play và các màn dùng chung mà Thư viện Play vẽ.
# So khớp không phân biệt hoa thường. "thư mục Tải xuống" là tên thư mục của Android nên được phép.
PLAY_UI_SOURCE_DIRS = ('app/src/play/java/vn/aow/monika/ui', 'app/src/play/res')
SHARED_PLAY_UI_SOURCES = tuple('app/src/main/java/vn/aow/monika/ui/' + name for name in (
    'screens/LibraryPlayPage.kt', 'screens/LibraryTopBar.kt', 'screens/LibrarySections.kt', 'screens/LibraryFiles.kt',
    'screens/LibraryTasks.kt', 'screens/LibraryFilter.kt', 'screens/LibraryFolderLabel.kt', 'screens/LibraryGamepad.kt',
    'screens/GameDetailScreen.kt', 'screens/onboarding', 'ghep', 'screens/StorageSettings.kt',
)) + tuple('app/src/main/java/vn/aow/monika/' + name for name in (
    # Câu báo lỗi hiện nguyên văn trên màn Thư viện / Vá Việt hóa.
    'library/ZipExtractor.kt', 'library/SevenZipExtractor.kt', 'library/SevenZipNative.kt', 'patch/RomPatcher.kt',
))
PLAY_UI_BANNED = (
    'tải game', 'tải về', 'tải thêm game', 'tải miễn phí', 'link tải', 'liên kết tải', 'trang tải', 'nơi tải',
    'tải từ web', 'tải từ trang', 'tải xuống', 'aow.vn', 'aowvn.org', 'trang web', 'web aow', 'xin game',
    'tải trước game', 'bài viết',
)
PLAY_UI_ALLOWED = ('thư mục tải xuống',)


def kotlin_string_literals(text):
    """Chuỗi trong mã Kotlin (thường và \"\"\"thô\"\"\"), bỏ qua chú thích // và /* */."""
    out, i, n = [], 0, len(text)
    while i < n:
        if text.startswith('//', i):
            end = text.find('\n', i)
            i = n if end < 0 else end
        elif text.startswith('/*', i):
            end = text.find('*/', i + 2)
            i = n if end < 0 else end + 2
        elif text.startswith('"""', i):
            end = text.find('"""', i + 3)
            end = n if end < 0 else end
            out.append(text[i + 3:end])
            i = end + 3
        elif text[i] == '"':
            j, buf = i + 1, []
            while j < n and text[j] not in '"\n':
                buf.append(text[j:j + 2] if text[j] == '\\' else text[j])
                j += 2 if text[j] == '\\' else 1
            out.append(''.join(buf))
            i = j + 1
        elif text[i] == "'" and i + 2 < n:
            # Ký tự đơn ('"', '\'') không mở chuỗi.
            j = text.find("'", i + 2 if text[i + 1] == '\\' else i + 1)
            i = i + 1 if j < 0 or j - i > 8 else j + 1
        else:
            i += 1
    return out


def _xml_text(text):
    import re
    return [re.sub(r'<!--.*?-->', '', text, flags=re.S)]


def download_wording(strings):
    """Các cụm bị cấm trong danh sách chuỗi (đã bỏ cụm được phép)."""
    hits = []
    for value in strings:
        low = value.casefold()
        for allowed in PLAY_UI_ALLOWED:
            low = low.replace(allowed, '')
        hits += [(word, value) for word in PLAY_UI_BANNED if word in low]
    return hits


def play_ui_download_hits(root, shared=SHARED_PLAY_UI_SOURCES):
    """'tệp: cụm | chuỗi' cho mọi chuỗi giao diện bản Play có chữ mời tải game / sang web."""
    root = Path(root)
    files = []
    for relative in PLAY_UI_SOURCE_DIRS + tuple(shared):
        path = root / relative
        if path.is_file():
            files.append(path)
        elif path.is_dir():
            files += sorted(p for p in path.rglob('*') if p.suffix in ('.kt', '.xml'))
        elif relative in shared:
            raise ValueError('Danh sách màn dùng chung của Thư viện Play trỏ tới tệp không còn: ' + relative)
    hits = []
    for path in files:
        text = path.read_text(encoding='utf-8')
        strings = kotlin_string_literals(text) if path.suffix == '.kt' else _xml_text(text)
        hits += ['%s: %s | %s' % (path.relative_to(root).as_posix(), word, value[:80]) for word, value in download_wording(strings)]
    return hits


def check_play_ui_sources(root, shared=SHARED_PLAY_UI_SOURCES):
    hits = play_ui_download_hits(root, shared)
    if hits:
        raise ValueError('Giao diện bản Play còn chữ mời tải game hoặc dẫn sang web:\n' + '\n'.join(hits))


def check(apk):
    with zipfile.ZipFile(apk) as archive:
        if any(name.endswith('/donate_qr.webp') for name in archive.namelist()):
            raise ValueError('Play còn ảnh QR ủng hộ')
        for name in REQUIRED_ASSETS:
            if name not in archive.namelist() or not archive.read(name).strip():
                raise ValueError('Play thiếu ghi công hoặc script tương thích: ' + name)
        manifest = decoded_manifest(apk, archive.read('AndroidManifest.xml'))
        if 'com.aow.monika.play' not in manifest:
            raise ValueError('Sai applicationId bản Play')
        if any(p in manifest for p in FORBIDDEN_PERMISSIONS) or query_problems(manifest):
            raise ValueError('Manifest Play còn quyền hoặc queries bị cấm')
        dex_files = [n for n in archive.namelist() if n.startswith('classes') and n.endswith('.dex')]
        if not dex_files:
            raise ValueError('APK không có DEX')
        for name in dex_files:
            data = archive.read(name)
            if any(marker in data for marker in FORBIDDEN_CLASSES):
                raise ValueError('DEX Play còn lớp phân phối ngoài hoặc ủng hộ')
        for name in archive.namelist():
            if name.endswith('monika-loader.dex'):
                raise ValueError('Play còn bộ nạp APK game')
            if name.endswith('.dex') or name.startswith(('assets/', 'res/')) or name == 'resources.arsc':
                data = archive.read(name)
                if any(value.encode(enc) in data for value in FORBIDDEN_TEXT for enc in ('utf-8', 'utf-16le')):
                    raise ValueError('Artifact Play còn chuỗi phân phối ngoài hoặc ủng hộ')
        check_no_network_code(archive, dex_files, archive.read('assets/monika-config.json'))
        cfg = json.loads(archive.read('assets/monika-config.json'))
        if cfg.get('official'):
            raise ValueError('Catalog Play còn nơi tải APK ngoài và dữ liệu xác nhận ủng hộ')
        if cfg.get('app', {}).get('apkUrl') or cfg.get('externalApps') or cfg.get('downloadHosts'):
            raise ValueError('Catalog Play còn đường phân phối ngoài')
        if any(k in cfg.get('account', {}) for k in ('donate', 'donateUrl', 'voteUrl')):
            raise ValueError('Catalog Play còn dữ liệu ủng hộ')
        account = cfg.get('account', {})
        if account.get('enabled') or any(account.get(k) for k in ('apiKey', 'databaseUrl', 'loginUrl')):
            raise ValueError('Catalog Play còn bật đăng nhập hoặc URL aow.vn')
        if (cfg.get('feed') or {}).get('url') or (cfg.get('feed') or {}).get('enabled'):
            raise ValueError('Catalog Play còn nguồn bài viết ngoài')
        if (cfg.get('forum') or {}).get('baseUrl') or (cfg.get('forum') or {}).get('enabled'):
            raise ValueError('Catalog Play còn diễn đàn ngoài')
        if (cfg.get('crash') or {}).get('autoSend'):
            raise ValueError('Catalog Play còn tự gửi báo lỗi mặc định')
        if any(c.get('url') or c.get('artifacts') or c.get('systemFiles') for c in cfg.get('cores', {}).values()):
            raise ValueError('Catalog Play còn link lõi ngoài Play')
        if any(m.get('url') for m in cfg.get('modules', {}).values()):
            raise ValueError('Catalog Play còn link engine ngoài Play')


# Thư viện native trong gói chính bản Play → tên dòng ở Cài đặt → Giấy phép (app/build.gradle.kts, playLicenses).
# Lõi libretro (`lib<lõi>_libretro_android.so`) ứng với dòng mang đúng tên lõi trong engines/play-cores.lock.json.
NATIVE_LICENSE_OWNERS = {
    'libretrodroid': 'libretrodroid',
    '7-Zip-JBinding': '7-Zip-JBinding-4Android',
    'c++_shared': 'libc++ (LLVM)',
    'oboe': 'oboe',
    'javam3g': 'Nokia M3G (JSR 184)',
    'sonivox': 'Sonivox EAS',
    'mmapi_eas': 'Sonivox EAS',
    'mmapi_tsf': 'TinySoundFont',
    'mmapi_common': 'J2ME Loader',
    'gles_utils': 'J2ME Loader',
    'micro3d': 'J2ME Loader',
    'androidx.graphics.path': 'AndroidX',
}


# Tệp rỗng do bước dựng tự sinh để giữ đủ thư mục ABI (vd. libmelondsds_abi_placeholder.so): không chứa mã, không cần giấy phép.
PLACEHOLDER_SUFFIX = '_abi_placeholder'


def native_license_owner(so_name):
    """`lib/arm64-v8a/liboboe.so` → 'oboe'; '' cho tệp giữ chỗ ABI; None nếu chưa có dòng giấy phép."""
    stem = Path(so_name).name
    if stem.startswith('lib'):
        stem = stem[3:]
    stem = stem[:-3] if stem.endswith('.so') else stem
    if stem.endswith(PLACEHOLDER_SUFFIX):
        return ''
    if stem.endswith('_libretro_android'):
        return stem[: -len('_libretro_android')]
    return NATIVE_LICENSE_OWNERS.get(stem)


def check_native_licenses(apk):
    """Mọi .so trong APK phải có dòng giấy phép, và dòng đó phải có trong DEX (chuỗi BuildConfig.PLAY_LICENSES)."""
    with zipfile.ZipFile(apk) as archive:
        names = archive.namelist()
        dex = b''.join(archive.read(n) for n in names if n.startswith('classes') and n.endswith('.dex'))
        libs = sorted({n for n in names if n.startswith('lib/') and n.endswith('.so')})
    unknown = sorted({Path(n).name for n in libs if native_license_owner(n) is None})
    if unknown:
        raise ValueError('Thư viện native chưa có dòng giấy phép (thêm vào playLicenses và NATIVE_LICENSE_OWNERS): '
                         + ', '.join(unknown))
    owners = {native_license_owner(n) for n in libs} - {''}
    missing = sorted(o for o in owners if (o + '|').encode() not in dex)
    if missing:
        raise ValueError('Màn Giấy phép thiếu dòng cho: ' + ', '.join(missing))
    return sorted(owners)


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('apk', type=Path)
    parser.add_argument(
        '--page-align', choices=('block', 'warn', 'off'), default='block',
        help='V212: .so 64-bit lệch trang 16 KB thì chặn (mặc định), chỉ cảnh báo, hoặc bỏ qua',
    )
    args = parser.parse_args()
    check(args.apk)
    check_v212(args.apk)
    enforce_page_alignment(args.apk, args.page_align)
    print('Giấy phép native: ' + (', '.join(check_native_licenses(args.apk)) or 'không có .so'))
    # Chạy từ bản checkout (CI, truoc-khi-push): quét luôn chữ trên giao diện bản Play ở mã nguồn.
    repo = Path(__file__).resolve().parent.parent
    if (repo / 'app/src/play').is_dir():
        check_play_ui_sources(repo)
    print('Play APK: mã, manifest và catalog đạt kiểm tra V150')
