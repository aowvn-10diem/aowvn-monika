#!/usr/bin/env python3
"""Sinh catalog Play từ nguồn config duy nhất, bỏ dữ liệu tải ngoài và ủng hộ."""
import argparse
import copy
import json
from pathlib import Path


def for_play(source):
    cfg = copy.deepcopy(source)
    for key in list(cfg):
        if key.startswith('_'):
            cfg.pop(key)
    cfg['app'] = {}
    cfg.pop('official', None)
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
    # Web players tải mã từ ngoài cũng dành cho V151 thay bằng phân phối qua Play.
    cfg['webPlayers'] = {}
    # [A78] V154: bản Play ký bằng Play App Signing nên chứng thư KHÁC bản GitHub — không dùng chung
    # giá trị trong catalog gốc. Để trống = bản Play bỏ qua tự kiểm cho tới khi điền SHA-256 chứng thư
    # Play App Signing vào đây.
    cfg['security'] = {'officialCertSha256': ''}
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
