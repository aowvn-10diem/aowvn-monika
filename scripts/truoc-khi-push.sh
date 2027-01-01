#!/usr/bin/env bash
# Kiểm đủ hai flavor trước khi đẩy; giữ mã lỗi của bước không đạt.
set -euo pipefail

task_stage="chuẩn bị"
task_finish() {
    task_exit=$?
    trap - EXIT
    if [ "$task_exit" -eq 0 ]; then
        printf 'ĐẠT: test GitHub/Play, build debug/Play và quét APK Play.\n'
    else
        printf 'LỖI: %s (mã %s).\n' "$task_stage" "$task_exit" >&2
    fi
    exit "$task_exit"
}
trap task_finish EXIT

task_root="$(cd -- "$(dirname -- "$0")/.." && pwd)"
cd -- "$task_root"

for task_stage in testDebugUnitTest assembleDebug assemblePlayDebug; do
    ./gradlew "$task_stage" --console=plain
done
task_stage="quét APK Play"
# V212: mọi .so 64-bit bản Play phải căn trang 16 KB (:j2me NDK r27, oboe 1.9.3, ffmpeg chỉ ở bản GitHub) → chặn.
python3 -X utf8 scripts/check-play-apk.py \
    app/build/outputs/apk/play/debug/app-play-universal-debug.apk --page-align block
