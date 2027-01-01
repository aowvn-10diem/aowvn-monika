#!/usr/bin/env bash
# Chạy TRONG máy ảo (workflow luong-chinh-may-ao.yml): nhập game từ tệp nén, và chơi → lưu → xuất → gỡ → nhập → cài đè.
# Dùng: scripts/ci-luong-chinh.sh <apk> <apk-test> <apk-bản-mới> <thư-mục-mẫu> <số-vòng>
# Bằng chứng in thẳng ra log (dòng "D2 …"), không cần tải artifact.
set -uo pipefail
APK="$1"; TEST_APK="$2"; NEW_APK="$3"; SAMPLES="$4"; ROUNDS="${5:-3}"
PKG=com.aow.monika
RUNNER="$PKG.test/vn.aow.monika.testlab.LuongChinhRunner"
fail=0
note() { echo "$*"; [ -z "${GITHUB_STEP_SUMMARY:-}" ] || echo "- $*" >> "$GITHUB_STEP_SUMMARY"; }

he_thong() { adb shell pidof system_server | tr -d '\r'; }

# run <nhóm>: như run_mot, nhưng khi chính Android của máy ảo sập giữa chừng (ca làm đầy bộ nhớ đôi lúc làm sập AppSearch của
# Google) thì chờ nó dậy rồi thử lại từ app trắng. App hay ca thử hỏng thì không thử lại.
run() {
  local lan truoc
  for lan in 1 2 3; do
    truoc=$(he_thong)
    run_mot "$1" && return 0
    [ "$(he_thong)" != "$truoc" ] || return 1
    note "Android của máy ảo tự sập khi chạy $1 (lần $lan)"
    for _ in $(seq 1 60); do adb shell pm path "$PKG" 2>/dev/null | grep -q package: && break; sleep 3; done
    sleep 20
    [ "$1" != giai-nen ] || adb shell pm clear "$PKG" >/dev/null
    access "$QUYEN"; sleep 10
  done
  return 1
}

# run_mot <nhóm>: đạt khi có dòng tổng và mọi ca đều DAT (tiến trình chết giữa chừng thì không có dòng tổng).
run_mot() {
  adb logcat -c
  adb shell am instrument -w -e nhom "$1" -e mau /data/local/tmp/d2 "$RUNNER" | tr -d '\r' > run.txt 2>&1
  grep -E '^(INSTRUMENTATION_STATUS: stream=)?(D2|D2-[A-Z]+) |^\s|INSTRUMENTATION_(RESULT|FAILED|CODE)|Process crashed' run.txt | cut -c1-1200
  # Dấu vết MediaStore gỡ chủ sở hữu tệp của app (chạy trễ sau `pm clear`).
  adb logcat -d -v time | grep -E 'Orphaned [0-9]+ items' | cut -c1-200
  local total; total=$(grep -oE "D2-TONG $1 [0-9]+/[0-9]+" run.txt | tail -1 | awk '{print $3}')
  if [ -n "$total" ] && [ "${total%/*}" = "${total#*/}" ]; then return 0; fi
  echo "--- logcat (lọc) ---"
  adb logcat -d | grep -E "AndroidRuntime|MonikaGame|Diagnostics|Fatal signal|DEBUG  *:" | tail -60 | cut -c1-240
  return 1
}

access() { # access allow|deny: quyền "Truy cập mọi tệp"
  QUYEN="$1"
  adb shell appops set --uid "$PKG" MANAGE_EXTERNAL_STORAGE "$1" >/dev/null 2>&1 || adb shell appops set "$PKG" MANAGE_EXTERNAL_STORAGE "$1"
}

adb wait-for-device
adb root >/dev/null 2>&1; sleep 2; adb wait-for-device   # mở thẳng màn chơi (không công khai ra ngoài app) cần quyền root của máy ảo
adb shell rm -rf /data/local/tmp/d2
adb push "$SAMPLES" /data/local/tmp/d2 >/dev/null
adb shell chmod -R a+rX /data/local/tmp/d2
adb install -r -g "$APK" >/dev/null && adb install -r -g "$TEST_APK" >/dev/null || { echo "::error::không cài được APK"; exit 1; }
note "Android $(adb shell getprop ro.build.version.release | tr -d '\r') · ABI app: $(adb shell dumpsys package $PKG | grep -m1 primaryCpuAbi | tr -d '\r ')"

for i in $(seq 1 "$ROUNDS"); do
  # Vòng 1 vừa cài mới nên không xoá: `pm clear` làm MediaStore xếp việc gỡ chủ sở hữu tệp của app, chạy trễ trúng
  # giữa ca thì tệp mẫu mất chủ và app (vòng này chưa có quyền mọi tệp) nhận SecurityException.
  [ "$i" = 1 ] || adb shell pm clear "$PKG" >/dev/null
  # Vòng 1: người mới chưa cấp quyền tệp. Các vòng sau: đã cấp.
  if [ "$i" = 1 ]; then access deny; else access allow; fi
  if run giai-nen; then note "giải nén vòng $i: $(grep -oE 'D2-TONG giai-nen [0-9/]+' run.txt) ĐẠT"
  else note "giải nén vòng $i: HỎNG $(grep -oE 'D2 [a-z0-9-]+ HONG' run.txt | tr '\n' ' ')"; fail=1; fi
done

for i in $(seq 1 "$ROUNDS"); do
  adb install -r -d -g "$APK" >/dev/null
  adb shell pm clear "$PKG" >/dev/null; access allow
  # Chơi thật: lõi mGBA chạy game mẫu, game ghi save, về màn hình chính thì app lưu .srm.
  run chuan-bi; GAME=$(grep -oE 'D2-GAME .*' run.txt | head -1 | cut -c9-)
  adb logcat -c
  adb shell "am start -W -n $PKG/vn.aow.monika.ui.MainActivity" >/dev/null 2>&1
  sleep 3
  adb shell "am start -W -n $PKG/vn.aow.monika.runner.RetroActivity --es core mgba --es game '$GAME' --es system GBA --es system_id gba --es title Mau" >/dev/null
  played=
  for t in $(seq 1 60); do
    sleep 3
    if adb logcat -d | grep -q "MonikaGame: loading-dismissed"; then played=1; break; fi
    if adb logcat -d | grep -qE "FATAL EXCEPTION|Fatal signal|MonikaGame: error"; then break; fi
  done
  [ -n "$played" ] || note "save vòng $i: game GBA mẫu không lên hình"
  # Chờ đủ hai nhịp ghi SRAM định kỳ, rồi in số đo thời gian chụp trên GLThread ([A141], lõi mGBA).
  sleep 12; adb shell input keyevent KEYCODE_HOME; sleep 4
  adb logcat -d | grep 'sram-capture' | head -5 | cut -c1-200
  adb shell am force-stop "$PKG"
  if run save-tao; then
    adb install -r -g "$NEW_APK" >/dev/null || { note "không cài đè được"; fail=1; }
    code=$(adb shell dumpsys package "$PKG" | grep -m1 -oE 'versionCode=[0-9]+')
    if run save-kiem; then note "save vòng $i: 5 hệ ĐẠT, sau cài đè ($code) SHA-256 còn nguyên"; else note "save vòng $i: HỎNG sau cài đè"; fail=1; fi
  else note "save vòng $i: HỎNG $(grep -oE 'D2 [a-z0-9-]+ HONG' run.txt | tr '\n' ' ')"; fail=1; fi
done
exit $fail
