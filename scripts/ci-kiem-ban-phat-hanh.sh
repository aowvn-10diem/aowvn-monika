#!/usr/bin/env bash
# [A110] Chạy trong máy ảo: cài bản chính thức trước đó, mở; cài đè bản mới, mở lại, đi qua các mục chính.
# Dùng: ci-kiem-ban-phat-hanh.sh <cũ.apk> <mới.apk> <tag-mới> <thư-mục-kết-quả>
set -euo pipefail
old_apk="$1" new_apk="$2" tag="$3" out="$4"
mkdir -p "$out"

adb install "$old_apk"
maestro test maestro-phat-hanh/ban-cu.yaml --test-output-dir "$out/ban-cu"

# Chỉ tính crash từ lúc cài bản mới.
adb logcat -b all -c
adb install -r "$new_apk"
status=0
maestro test maestro-phat-hanh/ban-moi.yaml --test-output-dir "$out/ban-moi" || status=1

adb logcat -b main,system,crash -d > "$out/logcat.txt"
python3 scripts/ci-logcat-crash.py "$out/logcat.txt" || status=1
installed=$(adb shell dumpsys package com.aow.monika | tr -d '\r' | sed -n 's/^ *versionName=//p' | head -1)
if [ "v$installed" != "$tag" ]; then echo "::error::Máy ảo đang cài $installed, không phải $tag"; status=1; fi
exit "$status"
