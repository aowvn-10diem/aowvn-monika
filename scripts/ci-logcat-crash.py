#!/usr/bin/env python3
"""[A110] Lọc logcat: chỉ crash/ANR của chính app (com.aow.monika và tiến trình con :game, :midlet)."""
import re
import sys

APP = r'com\.aow\.monika(?![.\w])'
PATTERNS = (
    re.compile(r'AndroidRuntime.*Process: ' + APP),  # Java: FATAL EXCEPTION
    re.compile(r'>>> ' + APP + r'(:\w+)? <<<'),      # native: tombstone
    re.compile(r'ANR in ' + APP),
)


def crashes(lines):
    return [line.rstrip('\n') for line in lines if any(p.search(line) for p in PATTERNS)]


def main(paths):
    found = []
    for path in paths:
        with open(path, encoding='utf-8', errors='replace') as log:
            found += crashes(log)
    for line in found[:20]:
        print('::error::' + line)
    return 1 if found else 0


if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
