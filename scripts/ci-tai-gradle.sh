#!/usr/bin/env bash
# Tải bản Gradle của wrapper trước bước dựng, thử lại tối đa 3 lần (PM 23/12: lượt 51217547013 đỏ oan vì
# services.gradle.org trả chậm, `Read timed out`). Không đổi phiên bản hay checksum: wrapper vẫn đối chiếu
# distributionSha256Sum trong gradle/wrapper/gradle-wrapper.properties.
set -euo pipefail
cd "$(dirname "$0")/.."
for lan in 1 2 3; do
  if ./gradlew --version --console=plain > /dev/null; then
    echo "Đã có Gradle (lần $lan)."
    exit 0
  fi
  [ "$lan" -lt 3 ] && { echo "::warning::Tải Gradle lỗi lần $lan, thử lại sau $((lan * 15)) giây"; sleep $((lan * 15)); }
done
echo "::error::Tải Gradle lỗi 3 lần liền"
exit 1
