#!/usr/bin/env bash
# Chạy khi máy ảo đang bật (workflow choi-thu.yml): chơi thử một nhóm hệ máy; nhóm "con-lai" kèm vá Việt hóa và RPG Maker XP/VX/Ace.
# Biến: NHOM (uu-tien | con-lai | 3d), HE (tùy chọn, danh sách hệ). Gói đầu vào ở goi/, kết quả ở out/.
set -uo pipefail
mkdir -p out
fail=0
python3 scripts/choi-thu-android.py --apk goi/app.apk --rom goi/rom --out out --nhom "$NHOM" --he "${HE:-}" --in-anh
ma=$?
[ $ma = 2 ] && exit 1  # máy ảo chết: thử tiếp chỉ treo cho tới hết giờ
[ $ma = 0 ] || fail=1
if [ "$NHOM" = con-lai ] && [ -z "${HE:-}" ]; then
  # Hai bài dưới viết cho máy ảo vừa bật: trả cỡ màn về mặc định, tắt app (app chỉ lập báo cáo sập ở lần khởi động kế tiếp).
  adb shell "wm size reset; wm density reset; am force-stop com.aow.monika"
  # RPG Maker XP/VX/Ace: gói trong config, game tối thiểu tự sinh; gồm cả bài "game sập thì app lập được báo cáo" (K10).
  CHI_RGSS=1 RGSS_PACK_ZIP=goi/rgss.zip bash scripts/ci-emulator-games.sh out || fail=1
  python3 scripts/ci-emulator-pack.py run --apk goi/app-pack.apk --out out/pack > out/va.txt 2>&1 || echo "LỖI" >> out/va.txt
  cat out/va.txt
  if tail -1 out/va.txt | grep -q LỖI; then
    fail=1
    python3 - <<'PY'
import importlib.util
spec = importlib.util.spec_from_file_location("ui", "scripts/ci-giao-dien.py")
ui = importlib.util.module_from_spec(spec)
spec.loader.exec_module(ui)
ui.shot("va-viet-hoa-LOI")
print("Chữ trên màn:", " | ".join(n.label for n in ui.dump().walk() if n.label)[:1500])
PY
  fi
  python3 - <<'PY'
import json
from pathlib import Path
tep = Path("out/ket-qua.json")
kq = json.loads(tep.read_text(encoding="utf-8"))
dong = Path("out/games/summary.txt").read_text(encoding="utf-8").splitlines() if Path("out/games/summary.txt").is_file() else []
co = lambda dau: next((d for d in dong if d.startswith(dau)), "")
vao, phim, bao = co("OK rgss"), co("KEY_OK rgss"), co("K10 OK")
buoc = {"Vào game": {"dat": bool(vao), "ghi": "" if vao else (co("") or "không chạy")}}
if vao:
    buoc["Bấm phím"] = {"dat": bool(phim), "ghi": "" if phim else "phím không tới game"}
    buoc["Không sập"] = {"dat": bool(bao), "ghi": "game cố tình sập: app lập đúng báo cáo" if bao else "game cố tình sập mà app không lập được báo cáo"}
kq["he"]["rgss"] = {"ten": "RPG Maker XP/VX/Ace", "loi": "rgss", "buoc": buoc}
va = Path("out/va.txt").read_text(encoding="utf-8").splitlines()
dat = va[-1] != "LỖI"
kq["va_viet_hoa"] = {"dat": dat, "ghi": "cài Monika Pack, chọn ROM, ghép, mở lại" if dat else (va[-2] if len(va) > 1 else "không chạy")[:200]}
tep.write_text(json.dumps(kq, ensure_ascii=False, indent=1), encoding="utf-8")
PY
fi
exit $fail
