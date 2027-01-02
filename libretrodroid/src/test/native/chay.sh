#!/usr/bin/env bash
# Chạy test native của libretrodroid trên máy tính (Linux, g++ hoặc clang, gói libgles-dev libegl-dev).
# Mỗi ca chạy hai lần: bản bắt lỗi bộ nhớ (ASan, UBSan) và bản bắt tranh chấp luồng (TSan). Lọc ca: chay.sh <tên ca>...
set -uo pipefail
day=$(cd "$(dirname "$0")" && pwd)
cpp="$day/../../main/cpp"
ra=${MONIKA_NATIVE_OUT:-$(mktemp -d)}
mkdir -p "$ra"
nguon=(
  "$day"/thu.cpp "$day"/gia.cpp "$day"/vsyncgate.cpp
  "$cpp"/{libretrodroid,core,audio,video,environment,fpssync,input,rumble,rumblestate,shadermanager,immersivemode,videolayout,diag,presenttracker}.cpp
  "$cpp"/renderers/renderer.cpp "$cpp"/renderers/es3/{es3utils,framebufferrenderer,imagerendereres3}.cpp "$cpp"/renderers/es2/imagerendereres2.cpp
  "$cpp"/resamplers/linearresampler.cpp "$cpp"/utils/{utils,rect,libretrodroidexception}.cpp "$cpp"/errorcodes.cpp "$cpp"/vfs/{vfsfile,fdwrapper}.cpp
  "$cpp"/oboe/src/fifo/{FifoBuffer,FifoController,FifoControllerBase,FifoControllerIndirect}.cpp "$cpp"/oboe/src/common/{AudioStream,Utilities}.cpp
)
co=(-std=c++17 -g -O1 -w -fno-access-control -include "$day/gia/libcxx.h"
  -I"$day/gia" -I"$day" -I"$cpp" -I"$cpp/oboe/include" -I"$cpp/oboe/src" -I"$cpp/libretro/libretro-common/include" -I"$cpp/rcheevos/include" -I"$cpp/rcheevos/src")
jni=$(dirname "$(find "${JAVA_HOME:-/usr/lib/jvm}"/ -name jni.h 2>/dev/null | head -1)")
co+=(-I"$jni" -I"$jni/linux")
CXX=${CXX:-g++}
dung() { # tên, cờ
  local b="$ra/$1" o; shift
  mkdir -p "$b"
  for f in "${nguon[@]}"; do
    o="$b/$(basename "$f").o"
    # MONIKA_NATIVE_OUT cố định: tệp không đổi thì khỏi biên dịch lại.
    [ -f "$o" ] && [ -z "$(find "$f" "$cpp" "$day" -maxdepth 4 \( -name '*.h' -o -path "$f" \) -newer "$o" -print -quit)" ] && continue
    echo "$CXX ${co[*]} $* -c '$f' -o '$o'"
  done | xargs -P "$(nproc)" -I{} sh -c '{}' || return 1
  $CXX "$@" -rdynamic "$b"/*.o -o "$b/thu" -ldl -lpthread || return 1
  $CXX "${co[@]}" "$@" -shared -fPIC "$day/loi-gia.cpp" -o "$b/loi-gia.so"
}
if [ "${1:-}" = loi ]; then # chay.sh loi <tham số của chay-loi.cpp>: chạy lõi thật
  nguon[0]="$day/chay-loi.cpp"; co=("${co[@]/-O1/-O2}")
  [ -x "$ra/loi/thu" ] && [ -z "${DUNG_LAI:-}" ] || dung loi || exit 1
  shift; exec "$ra/loi/thu" "$@"
fi
dung asan -fsanitize=address,undefined -fno-sanitize-recover=undefined & a=$!
dung tsan -fsanitize=thread & b=$!
wait $a && wait $b || { echo "HỎNG: không biên dịch được"; exit 1; }
mot_ca() {
  local b=$1 c=$2
  if ASAN_OPTIONS=detect_leaks=0 TSAN_OPTIONS="halt_on_error=1" timeout 60 "$ra/$b/thu" "$ra/$b/loi-gia.so" "$c" 2> "$ra/$b-$c.txt"; then
    echo "ĐẠT  $b $c"
  else
    echo "HỎNG $b $c"$'\n'"$(grep -m3 -E "HỎNG|ERROR: |WARNING: Thread|runtime error|SUMMARY" "$ra/$b-$c.txt" | cut -c1-260 | sed 's/^/       /')"
    return 1
  fi
}
export -f mot_ca; export ra
[ $# -gt 0 ] || mapfile -t ca < <("$ra/asan/thu")
for c in "${@:-${ca[@]}}"; do
  echo "asan $c"
  [[ $c == nap_rom* ]] || echo "tsan $c" # TSan tự tốn RAM gấp nhiều lần, số đo RAM vô nghĩa
done | xargs -P 2 -L 1 bash -c 'mot_ca "$1" "$2"' _
