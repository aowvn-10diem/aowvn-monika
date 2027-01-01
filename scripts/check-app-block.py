#!/usr/bin/env python3
"""[A110] Kiểm trên PR: khối `app` trong config chỉ được trỏ tới bản ĐÃ là bản chính thức.

Trỏ sớm (bản thử, bản đỏ cổng phát hành) thì app sẽ mời người dùng tải một bản chưa được kiểm.
"""
import importlib.util
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
_spec = importlib.util.spec_from_file_location('preflight', ROOT / 'scripts/release-preflight.py')
preflight = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(preflight)


def check(app, fetch_release, read_gradle):
    """Trả danh sách lỗi (rỗng = đạt). [fetch_release](tag) và [read_gradle](tag) được thay trong test."""
    tag = 'v' + str(app.get('latestVersionName', ''))
    if not re.fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag):
        return ['latestVersionName không hợp lệ: ' + repr(app.get('latestVersionName'))]
    release = fetch_release(tag)
    if release is None:
        return ['chưa có release ' + tag]
    try:
        official = preflight.official_release(release, read_gradle(tag))
    except ValueError as error:
        return [str(error)]
    return preflight.app_block_problems(app, official)


def fetch_release(tag):
    run = subprocess.run(['gh', 'api', 'repos/' + os.environ['GITHUB_REPOSITORY'] + '/releases/tags/' + tag],
                         capture_output=True, text=True)
    if run.returncode == 0:
        return json.loads(run.stdout)
    if 'HTTP 404' in run.stderr:
        return None
    raise SystemExit('Không đọc được release ' + tag + ': ' + run.stderr.strip())


def read_gradle(tag):
    return subprocess.check_output(['git', 'show', 'refs/tags/' + tag + ':app/build.gradle.kts'], text=True, cwd=ROOT)


def main():
    app = json.loads((ROOT / 'config/monika-config.json').read_text(encoding='utf-8'))['app']
    problems = check(app, fetch_release, read_gradle)
    for problem in problems:
        print('::error file=config/monika-config.json::Khối app: ' + problem)
    if problems:
        sys.exit(1)
    print('Khối app trỏ đúng bản chính thức v' + app['latestVersionName'])


if __name__ == '__main__':
    main()
