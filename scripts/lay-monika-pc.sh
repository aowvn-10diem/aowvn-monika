#!/usr/bin/env bash
# Lấy bản Monika PC ĐÃ PHÁT HÀNH mới nhất, kiểm SHA-256 rồi giải nén ra <thư mục>/MonikaPC.
#   lay-monika-pc.sh <thư mục trống>
# Không lấy bản nháp: nháp là bản sếp chưa duyệt. Cần GH_TOKEN (chỉ đọc) và GITHUB_REPOSITORY. In tag ở dòng cuối.
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
py=$(command -v python3 || command -v python)
mkdir -p "$1"
cd "$1"
tag=$(gh api --paginate "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '.[] | select(.draft | not) | .tag_name' | "$py" "$here/build-pack.py" ban-pc | tr -d '\r')
zip="MonikaPC-${tag#pc-v}.zip"
gh release download "$tag" --repo "$GITHUB_REPOSITORY" --pattern "$zip" --pattern "SHA256SUMS-$tag.txt"
grep -F "  $zip" "SHA256SUMS-$tag.txt" | sha256sum --check --strict
"$py" -m zipfile -e "$zip" .  # máy Windows của CI không có lệnh unzip
rm "$zip" "SHA256SUMS-$tag.txt"
echo "$tag"
