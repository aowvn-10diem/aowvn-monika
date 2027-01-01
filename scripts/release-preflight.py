"""V66 read-only release gate. No signing fields, tag writes, or release requests."""
import json
import os
import re
import subprocess


def validate(sha, on_main, tag_exists, create, runs, analyze):
    if not re.fullmatch(r'[0-9a-f]{40}', sha):
        raise ValueError('SHA must be full40hex')
    if not on_main:
        raise ValueError('SHA outside main')
    if create and tag_exists:
        raise ValueError('Tag already exists; never overwrite/delete')
    for name in ('Build', 'Coverage', 'CodeQL (V41)'):
        candidates = [r for r in runs if r.get('name') == name and r.get('head_sha') == sha]
        if not candidates or max(candidates, key=lambda r: r['id']).get('conclusion') != 'success':
            raise ValueError(name + ' not SUCCESS on exact SHA')
    languages = ('java-kotlin', 'javascript-typescript')
    if (any(not any(j.get('name') == 'analyze (' + lang + ')' for j in analyze) for lang in languages)
            or any(j.get('conclusion') != 'success' for j in analyze)):
        raise ValueError('CodeQL/analyze not all SUCCESS')


def parse_gradle(source):
    """(versionName, versionCode) trong app/build.gradle.kts."""
    name = re.search(r'versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"', source)
    code = re.search(r'versionCode\s*=\s*([0-9]+)', source)
    if not name or not code:
        raise ValueError('app versionName/versionCode not recognized')
    return name[1], int(code[1])


def changelog_items(text, version):
    """Các gạch đầu dòng của mục `## [vX.Y.Z]`; None nếu không có mục."""
    found = re.search(r'^## \[v' + re.escape(version) + r'\].*?$(.*?)(?=^## |\Z)', text, re.M | re.S)
    if not found:
        return None
    return [line for line in found[1].splitlines() if re.match(r'\s*[-*]\s+\S', line)]


def apk_name(tag):
    return 'AowVN-Monika-' + tag + '.apk'


def official_release(release, gradle_source):
    """Bản chính thức mới nhất: tag, phiên bản (đọc từ mã tại tag) và link APK đang công khai."""
    tag = release.get('tag_name', '')
    if release.get('draft') or release.get('prerelease') or not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag):
        raise ValueError('latest release is not an official vX.Y.Z release: ' + repr(tag))
    urls = [a.get('browser_download_url') for a in release.get('assets', []) if a.get('name') == apk_name(tag)]
    if not urls:
        raise ValueError('official release ' + tag + ' has no ' + apk_name(tag))
    name, code = parse_gradle(gradle_source)
    if 'v' + name != tag:
        raise ValueError('versionName at ' + tag + ' is ' + name)
    return dict(tag=tag, name=name, code=code, apk_url=urls[0])


def app_block_problems(app, official):
    """Khối `app` của config phải trỏ đúng [official]; trả danh sách chỗ lệch."""
    wanted = dict(latestVersionCode=official['code'], latestVersionName=official['name'], apkUrl=official['apk_url'])
    return [key + ' = ' + repr(app.get(key)) + ', cần ' + repr(value)
            for key, value in wanted.items() if app.get(key) != value]


def validate_version(name, code, changelog, app, official):
    """[A110] Ra bản liên tục: ràng buộc thay cho việc chờ 24 giờ / đếm lượt tải."""
    if code <= official['code']:
        raise ValueError('versionCode ' + str(code) + ' not greater than official ' + official['tag']
                         + ' (' + str(official['code']) + ')')
    items = changelog_items(changelog, name)
    if items is None:
        raise ValueError('CHANGELOG has no section for v' + name)
    if not items:
        raise ValueError('CHANGELOG section v' + name + ' is empty')
    problems = app_block_problems(app, official)
    if problems:
        raise ValueError('config app block does not match official ' + official['tag'] + ': ' + '; '.join(problems))


def git(*args):
    return subprocess.check_output(['git', *args], text=True).strip()


def gh(path):
    return json.loads(subprocess.run(['gh', 'api', path], check=True, capture_output=True, text=True).stdout)


def main():
    event, ref = os.environ['EVENT'], os.environ['REF']
    requested = os.environ.get('REQUESTED_SHA', '')
    create = bool(requested)
    if event == 'workflow_dispatch' and ref != 'refs/heads/main':
        raise SystemExit('BLOCKED: dispatch only main')
    if create and not re.fullmatch(r'[0-9a-f]{40}', requested):
        raise SystemExit('BLOCKED: SHA must be full40hex')
    tag = os.environ.get('REQUESTED_TAG', '') or (ref.removeprefix('refs/tags/') if event == 'push' else '')
    if create:
        sha = requested
        source = git('show', sha + ':app/build.gradle.kts')
        found = re.search(r'versionName\s*=\s*"([0-9]+\.[0-9]+\.[0-9]+)"', source)
        if not found:
            raise SystemExit('BLOCKED: app versionName not recognized')
        derived = 'v' + found[1]
        if tag and tag != derived:
            raise SystemExit('BLOCKED: tag must match selected app version')
        tag = derived
    else:
        if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+([.-][0-9A-Za-z.-]+)?', tag):
            raise SystemExit('BLOCKED: invalid existing tag')
        sha = git('rev-parse', 'refs/tags/' + tag + '^{commit}')
    on_main = subprocess.run(['git', 'merge-base', '--is-ancestor', sha, 'origin/main'], capture_output=True).returncode == 0
    tag_exists = subprocess.run(['git', 'show-ref', '--verify', '--quiet', 'refs/tags/' + tag]).returncode == 0
    if not create and not tag_exists:
        raise SystemExit('BLOCKED: existing-tag mode needs a real tag')
    repo = 'repos/' + os.environ['GITHUB_REPOSITORY']
    runs = gh(repo + '/actions/runs?head_sha=' + sha + '&per_page=100')['workflow_runs']
    codeql = [r for r in runs if r['name'] == 'CodeQL (V41)' and r['head_sha'] == sha]
    latest = max(codeql, key=lambda r: r['id']) if codeql else None
    jobs = gh(repo + '/actions/runs/' + str(latest['id']) + '/jobs?per_page=100')['jobs'] if latest else []
    analyze = [j for j in jobs if 'analyze' in j['name'].lower()]
    try:
        validate(sha, on_main, tag_exists, create, runs, analyze)
        latest_release = gh(repo + '/releases/latest')
        official = official_release(latest_release, git('show', latest_release.get('tag_name', '') + ':app/build.gradle.kts'))
        name, code = parse_gradle(git('show', sha + ':app/build.gradle.kts'))
        if 'v' + name != tag:
            raise ValueError('tag ' + tag + ' does not match versionName ' + name)
        validate_version(name, code, git('show', sha + ':docs/CHANGELOG.md'),
                         json.loads(git('show', sha + ':config/monika-config.json'))['app'], official)
    except ValueError as error:
        raise SystemExit('BLOCKED: ' + str(error))
    with open(os.environ['GITHUB_OUTPUT'], 'a') as output:
        for key, value in dict(sha=sha, tag=tag, create=str(create).lower(), previous_tag=official['tag']).items():
            output.write(key + '=' + value + '\n')
    print('Exact main SHA + Build/Coverage/all CodeQL-analyze SUCCESS; tag, version, CHANGELOG, app block PASS. No mutation performed.')


if __name__ == '__main__':
    main()
