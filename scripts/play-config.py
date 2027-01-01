#!/usr/bin/env python3
"""Sinh catalog Play từ nguồn config duy nhất, bỏ dữ liệu tải ngoài và ủng hộ."""
import argparse
import copy
import json
from pathlib import Path

# V212: lõi libretro đóng sẵn trong AAB khai ở tệp khóa này; catalog Play chỉ giữ hệ có lõi ở đây.
PLAY_CORES = Path(__file__).resolve().parents[1] / 'engines' / 'play-cores.lock.json'
# Nhãn Non-commercial: không bao giờ vào bản Play, kể cả khi ai đó lỡ thêm vào tệp khóa.
NON_COMMERCIAL_CORES = frozenset({'snes9x', 'genesis_plus_gx'})
# Hệ web chạy bằng WebView/Ruffle đóng sẵn; ONScripter cần gói wasm tải thêm nên không giữ.
PLAY_WEB_SYSTEMS = frozenset({'flash', 'rpgmv', 'tyrano'})
PLAY_OTHER_RUNNERS = frozenset({'j2me'})
# [A78] SHA-256 (hex thường, 64 ký tự) chứng thư ký ứng dụng của bản Play, lấy ở Play Console → App signing
# sau lần tải AAB đầu tiên. RIÊNG bản Play, không dùng chung với bản GitHub (Play App Signing ký bằng khóa khác).
# Để trống = bản Play chưa kết luận: không cảnh báo "không chính thức", cũng không nhận là "chính thức".
# Gradle đọc đúng dòng này vào BuildConfig.PLAY_OFFICIAL_CERT_SHA256 (nằm trong DEX đã ký, không sửa được qua JSON).
PLAY_OFFICIAL_CERT_SHA256 = ''


def bundled_cores(path=PLAY_CORES):
    """Tập lõi đóng sẵn trong bản Play, đọc từ `engines/play-cores.lock.json`."""
    lock = json.loads(Path(path).read_text(encoding='utf-8'))
    return frozenset(lock.get('cores', {})) - NON_COMMERCIAL_CORES


def keep_playable_systems(cfg, cores):
    """V212: chỉ giữ hệ máy chơi được trong bản Play; lõi/altCores/prefetch chỉ còn lõi đóng sẵn."""
    kept = []
    for system in cfg.get('systems', []):
        runner = system.get('runner')
        if runner == 'libretro':
            usable = [c for c in [system.get('core'), *system.get('altCores', [])] if c in cores]
            if not usable:
                continue
            system['core'] = usable[0]
            if 'altCores' in system:
                alternatives = list(dict.fromkeys(c for c in system['altCores'] if c in cores))
                system['altCores'] = alternatives if len(alternatives) > 1 else []
        elif runner == 'web':
            if system.get('id') not in PLAY_WEB_SYSTEMS:
                continue
        elif runner not in PLAY_OTHER_RUNNERS:
            continue  # external, apk, onscripter… cần app ngoài hoặc gói tải thêm
        kept.append(system)
    cfg['systems'] = kept
    cfg['cores'] = {k: v for k, v in cfg.get('cores', {}).items() if k in cores}
    if 'prefetchCores' in cfg:
        cfg['prefetchCores'] = [c for c in cfg['prefetchCores'] if c in cores]
    return cfg


def play_official_cert(value=None):
    """Chứng thư chính thức của bản Play: rỗng hoặc đúng 64 ký tự hex thường; sai dạng là dừng dựng."""
    value = PLAY_OFFICIAL_CERT_SHA256 if value is None else value
    if value and (len(value) != 64 or any(ch not in '0123456789abcdef' for ch in value)):
        raise ValueError('PLAY_OFFICIAL_CERT_SHA256 phải rỗng hoặc 64 ký tự hex thường')
    return value


def for_play(source, cores=None):
    cfg = copy.deepcopy(source)
    for key in list(cfg):
        if key.startswith('_'):
            cfg.pop(key)
    cfg['app'] = {}
    cfg.pop('official', None)
    # Bản Windows và link tải của nó không liên quan tới app trên Play ([A131]).
    cfg.pop('pcApp', None)
    # Trang chủ nhiều kệ chỉ có ở bản GitHub (khối này còn chứa ghi chú nhắc aow.vn).
    cfg.pop('home', None)
    # [A65] Bản Play không đăng nhập: không mở Custom Tab sang aow.vn (bỏ nghĩa vụ trang xoá tài khoản),
    # cũng không giữ khoá/database của web.
    cfg['account'] = {'enabled': False, 'apiKey': '', 'databaseUrl': '', 'loginUrl': ''}
    # [A65] Bản Play không đọc bài viết hay diễn đàn ngoài; báo lỗi chỉ gửi khi người dùng chủ động.
    cfg['feed'] = {**cfg.get('feed', {}), 'enabled': False, 'url': ''}
    cfg['forum'] = {**cfg.get('forum', {}), 'enabled': False, 'baseUrl': ''}
    cfg.setdefault('crash', {})['autoSend'] = False
    cfg['downloadHosts'] = []
    cfg['externalApps'] = []
    for core in cfg.get('cores', {}).values():
        core['url'] = ''
        core['artifacts'] = {}
        core['systemFiles'] = None
    for module in cfg.get('modules', {}).values():
        module['url'] = ''
    for system in cfg.get('systems', []):
        system['allowExternalApp'] = False
        system.pop('externalApp', None)
    cfg['systems'] = [s for s in cfg.get('systems', []) if s.get('runner') != 'apk']
    keep_playable_systems(cfg, bundled_cores() if cores is None else cores)
    # Web players tải mã từ ngoài cũng dành cho V151 thay bằng phân phối qua Play.
    cfg['webPlayers'] = {}
    # [A78] V154: bản Play ký bằng Play App Signing nên chứng thư KHÁC bản GitHub — không dùng chung
    # giá trị trong catalog gốc. Để trống = bản Play bỏ qua tự kiểm cho tới khi điền SHA-256 chứng thư
    # Play App Signing vào đây.
    cfg['security'] = {'officialCertSha256': play_official_cert()}
    strip_play_extras(cfg)
    return cfg


# --- V212: bỏ phần catalog Play có thể bị coi là hỗ trợ lấy game trái phép (khối riêng) --------------
# Mật khẩu giải nén của trang chia sẻ, bộ chặn quảng cáo (trình duyệt trong app không có ở bản Play),
# tải trước lõi/gói từ mạng, kênh diễn đàn và mọi câu "xin game" ở mục cộng đồng.
FORBIDDEN_COMMUNITY_WORDS = ('xin game',)
FORBIDDEN_COMMUNITY_HOSTS = ('forum.aowvn.org',)


def _community_text_ok(text):
    return not any(word in (text or '').casefold() for word in FORBIDDEN_COMMUNITY_WORDS)


def _clean_subtitle(text):
    # "Hỏi đáp, xin game" -> "Hỏi đáp": bỏ từng vế có chữ cấm, giữ phần còn lại.
    parts = [part.strip() for part in (text or '').split(',')]
    return ', '.join(part for part in parts if part and _community_text_ok(part))


def strip_play_extras(cfg):
    cfg['archivePasswords'] = []
    cfg['adblock'] = {**cfg.get('adblock', {}), 'enabled': False, 'lists': [], 'allow': []}
    cfg['prefetchCores'] = []
    cfg['prefetchByExtension'] = {}
    community = cfg.get('community')
    if isinstance(community, dict):
        channels = []
        for channel in community.get('channels', []):
            url = channel.get('url', '')
            if channel.get('id') == 'forum' or any(host in url for host in FORBIDDEN_COMMUNITY_HOSTS):
                continue
            channel = {**channel, 'subtitle': _clean_subtitle(channel.get('subtitle', ''))}
            if not _community_text_ok(channel.get('name', '')):
                continue
            channels.append(channel)
        community['channels'] = channels
        if not channels:
            # CommunityConfig.shown() tự dựng kênh Facebook "Hỏi đáp, xin game" khi danh sách trống:
            # xoá luôn link gốc để không còn kênh nào hiện ở bản Play.
            community['facebookGroup'] = ''
            community['discord'] = ''
    return cfg


if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('source', type=Path)
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(
        json.dumps(for_play(json.loads(args.source.read_text(encoding='utf-8'))), ensure_ascii=False, indent=2) + '\n',
        encoding='utf-8',
    )
