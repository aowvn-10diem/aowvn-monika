#!/usr/bin/env python3
"""V209 / [A110]: thăng cấp một release ĐÃ CÓ từ prerelease thành bản chính thức.

Chỉ đổi đúng hai cờ: prerelease=false và make_latest=true. KHÔNG build lại, KHÔNG tạo/xoá tag, KHÔNG thêm/xoá
asset. Cổng nào sai → dừng, không sửa gì. Dùng chung cho promote-release.yml (tay) và release.yml (tự động).
"""
import hashlib
import json
import os
import re
import subprocess
import sys
import tempfile


def fail(message):
    print('::error::' + message)
    sys.exit(1)


def api(path):
    run = subprocess.run(['gh', 'api', path], text=True, capture_output=True)
    return run.returncode, run.stdout, run.stderr


def actor_allowed(actor, owner, allowed_raw):
    allowed = [name.strip().lstrip('@').lower() for name in re.split(r'[,\s]+', allowed_raw or '') if name.strip()]
    return actor == owner or actor.lower() in allowed


def release_problem(release, tag):
    """Lý do không được thăng cấp; None nếu đạt."""
    if release.get('tag_name') != tag:
        return 'release trả về tag khác: ' + str(release.get('tag_name'))
    if release.get('draft'):
        return 'release đang là draft; chỉ thăng cấp bản đã công khai'
    if release.get('prerelease') is not True:
        return 'release không ở trạng thái prerelease; không có gì để thăng cấp'
    names = [asset.get('name', '') for asset in release.get('assets', [])]
    if not [name for name in names if name.lower().endswith('.apk')]:
        return 'release thiếu asset APK'
    if not [name for name in names if name.lower().endswith('.sha256') or 'SHA256' in name.upper()]:
        return 'release thiếu asset SHA-256'
    return None


def downgrade_problem(tag, latest_tag):
    """Chỉ thăng cấp bản mới hơn bản chính thức hiện tại: chạy lại job của bản cũ không được kéo latest lùi."""
    versions = [re.fullmatch(r'v([0-9]+)\.([0-9]+)\.([0-9]+)', name or '') for name in (tag, latest_tag)]
    if not all(versions):
        return 'không so được phiên bản ' + str(tag) + ' với bản chính thức ' + str(latest_tag)
    new, current = (tuple(int(part) for part in match.groups()) for match in versions)
    if new <= current:
        return 'bản chính thức đang là ' + latest_tag + ', không kéo latest lùi về ' + tag
    return None


def check_apk_hash(tag, repo_name, expected):
    """APK trên release phải vẫn đúng tệp vừa được kiểm trên máy ảo."""
    with tempfile.TemporaryDirectory() as folder:
        name = 'AowVN-Monika-' + tag + '.apk'
        run = subprocess.run(['gh', 'release', 'download', tag, '--repo', repo_name, '--pattern', name, '--dir', folder],
                             text=True, capture_output=True)
        if run.returncode != 0:
            fail('không tải lại được APK: ' + run.stderr.strip())
        digest = hashlib.sha256()
        with open(os.path.join(folder, name), 'rb') as apk:
            for chunk in iter(lambda: apk.read(1 << 20), b''):
                digest.update(chunk)
        if digest.hexdigest() != expected:
            fail('APK trên release đã khác tệp được kiểm: ' + digest.hexdigest())


def main():
    tag = os.environ['TAG']
    actor = os.environ['ACTOR']
    if not actor_allowed(actor, os.environ['REPO_OWNER'], os.environ.get('ALLOWED_PROMOTERS')):
        fail('chỉ người trong vars.RELEASE_PROMOTERS hoặc chủ repo được thăng cấp: ' + actor)
    if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag):
        fail('tag phải dạng vX.Y.Z: ' + tag)

    repo = 'repos/' + os.environ['REPO']
    code, out, err = api(repo + '/releases/tags/' + tag)
    if code != 0:
        fail('không thấy release cho tag ' + tag + ' (' + err.strip() + ')')
    release = json.loads(out)
    problem = release_problem(release, tag)
    if problem:
        fail(problem)

    # compare/main...<tag> trả status "behind"/"identical" khi commit của tag nằm trong main.
    code, out, err = api(repo + '/compare/main...' + tag)
    if code != 0:
        fail('không so được tag với main (' + err.strip() + ')')
    status = json.loads(out).get('status')
    if status not in ('behind', 'identical'):
        fail('tag ' + tag + ' không thuộc lịch sử main (status=' + str(status) + ')')

    if os.environ.get('EXPECTED_SHA256'):
        check_apk_hash(tag, os.environ['REPO'], os.environ['EXPECTED_SHA256'])

    print('Tiền kiểm PASS: ' + tag + ' là prerelease, tag thuộc main, đủ APK + SHA-256')
    code, out, err = api(repo + '/releases/latest')
    if code != 0:
        fail('không đọc được release latest: ' + err.strip())
    problem = downgrade_problem(tag, json.loads(out).get('tag_name'))
    if problem:
        fail(problem)
    payload = json.dumps({'prerelease': False, 'make_latest': 'true'})
    subprocess.run(['gh', 'api', '--method', 'PATCH', repo + '/releases/' + str(release['id']), '--input', '-'],
                   input=payload, text=True, check=True, stdout=subprocess.DEVNULL)
    print('Đã PATCH ' + tag + ': prerelease=false, make_latest=true')

    # Đọc lại xác nhận cờ (không sửa gì thêm).
    code, out, err = api(repo + '/releases/tags/' + tag)
    if code != 0:
        fail('không đọc lại được release: ' + err.strip())
    release = json.loads(out)
    if release.get('prerelease') is not False:
        fail('release vẫn còn cờ prerelease')
    # REST API không trả trường make_latest trong object release (luôn null),
    # nên xác nhận "latest" bằng chính endpoint /releases/latest rồi so id.
    code, out, err = api(repo + '/releases/latest')
    if code != 0:
        fail('không đọc được release latest: ' + err.strip())
    latest_id = json.loads(out).get('id')
    if latest_id != release.get('id'):
        fail('release chưa được đánh dấu latest (latest id=' + str(latest_id) + ', release id=' + str(release.get('id')) + ')')
    print('Xong: ' + tag + ' là bản chính thức — ' + str(release.get('html_url')))


if __name__ == '__main__':
    main()
