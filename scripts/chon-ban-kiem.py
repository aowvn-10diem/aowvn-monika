#!/usr/bin/env python3
"""[A110] Chọn cặp bản để kiểm trên máy ảo: bản mới và bản CHÍNH THỨC ngay trước nó.

Để trống TAG = bản chính thức mới nhất (chạy thử trên PR, không đổi release nào).
"""
import json
import os
import re
import subprocess
import sys


def version(tag):
    return tuple(int(part) for part in tag[1:].split('.'))


def pick(releases, tag='', previous=''):
    official = sorted((r['tag_name'] for r in releases
                       if not r.get('draft') and not r.get('prerelease')
                       and re.fullmatch(r'v\d+\.\d+\.\d+', r.get('tag_name', ''))), key=version)
    tag = tag or (official[-1] if official else '')
    if not re.fullmatch(r'v\d+\.\d+\.\d+', tag):
        raise ValueError('tag không hợp lệ: ' + repr(tag))
    older = [t for t in official if version(t) < version(tag)]
    previous = previous or (older[-1] if older else '')
    if previous not in older:
        raise ValueError('bản so sánh phải là bản chính thức cũ hơn ' + tag + ': ' + repr(previous))
    return tag, previous


def main():
    releases = json.loads(subprocess.check_output(
        ['gh', 'api', 'repos/' + os.environ['GITHUB_REPOSITORY'] + '/releases?per_page=50'], text=True))
    try:
        tag, previous = pick(releases, os.environ.get('TAG', ''), os.environ.get('PREVIOUS_TAG', ''))
    except ValueError as error:
        sys.exit('::error::' + str(error))
    with open(os.environ['GITHUB_OUTPUT'], 'a', encoding='utf-8') as output:
        output.write('tag=' + tag + '\nprevious_tag=' + previous + '\n')
    print('Kiểm ' + tag + ' cài đè lên ' + previous)


if __name__ == '__main__':
    main()
