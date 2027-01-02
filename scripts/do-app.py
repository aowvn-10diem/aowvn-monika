#!/usr/bin/env python3
"""Đo phần app ngoài game trên máy ảo Android đang bật: mở app, Trang chủ, Thư viện, và tổng RAM lúc đang chơi (workflow do-giai-lap.yml).

    do-app.py --goc goc.apk --moi moi.apk --rom <thư mục từ choi-thu-rom.py> --out <thư mục> --vong 3

Hai bản APK đo xen kẽ trên cùng máy ảo, bảng ghi trung vị. RAM tách theo phần (dumpsys meminfo) và theo tệp, vùng nhớ (/proc/<pid>/smaps).
"Đang chơi" ở đây đi như người chơi: mở Thư viện trước rồi mới vào game, nên tính cả tiến trình app nằm dưới game.
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import re
import sys
import time
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]
_spec = importlib.util.spec_from_file_location("do_giai_lap", GOC / "scripts/do-giai-lap.py")
do = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(do)
may, sh, adb, PKG, DATA = do.may, do.sh, do.adb, do.PKG, do.DATA

MAN = f"{PKG}/vn.aow.monika.ui.MainActivity"
PHAN = {"Java Heap": "java", "Native Heap": "native", "Code": "code", "Stack": "stack", "Graphics": "do_hoa", "Private Other": "khac", "System": "he_thong", "TOTAL PSS": "pss"}
COT = [
    ("mo", "Mở app tới khung hình đầu", "ms", False), ("cpu_mo", "CPU 10 giây đầu", "ms", False),
    ("pss", "RAM", "MB", False), ("java", "RAM: Java", "MB", False), ("native", "RAM: native", "MB", False), ("code", "RAM: mã", "MB", False),
    ("do_hoa", "RAM: đồ họa", "MB", False), ("khac", "RAM: khác", "MB", False), ("he_thong", "RAM: dùng chung hệ thống", "MB", False),
    ("hwm", "RAM đỉnh", "MB", False), ("pss_app", "RAM của app nằm dưới game", "MB", False), ("pss_tong", "RAM app + game", "MB", False),
]


# ---- Đọc số: hàm thuần, có test ở test-do-giai-lap.py ----

def doc_phan(text: str) -> dict[str, float]:
    """Mục "App Summary" của `dumpsys meminfo <pid>` → MB từng phần."""
    ra = {}
    tom = text.split("App Summary", 1)[-1]
    for ten, khoa in PHAN.items():
        if m := re.search(rf"^\s*{ten}:\s+(\d+)", tom, re.M):
            ra[khoa] = round(int(m[1]) / 1024, 1)
    return ra


def doc_smaps(text: str) -> dict[str, tuple[float, float]]:
    """/proc/<pid>/smaps → {tên vùng: (PSS MB, riêng và đã ghi MB)}; vùng không tên gộp vào "[vô danh]"."""
    ra: dict[str, list[int]] = {}
    ten = ""
    for d in text.splitlines():
        if m := re.match(r"[0-9a-f]+-[0-9a-f]+ \S+ \S+ \S+ \S+\s*(.*)", d):
            ten = m[1].strip() or "[vô danh]"
            ten = re.sub(r"^/data/app/.*/(?=[^/]+$)|^/data/(data|user/0)/[^/]+/", "app:", ten)
            ra.setdefault(ten, [0, 0])
        elif d.startswith("Pss:"):
            ra[ten][0] += int(d.split()[1])
        elif d.startswith("Private_Dirty:"):
            ra[ten][1] += int(d.split()[1])
    return {k: (round(a / 1024, 1), round(b / 1024, 1)) for k, (a, b) in ra.items()}


# ---- Máy ảo ----

def pid(ten: str) -> int:
    p = sh(f"pidof {ten}").split()
    if not p:
        raise may.Hong(f"tiến trình {ten} không còn")
    return int(p[0])


def ram(p: int, nhan: str, in_vung: bool) -> dict[str, float]:
    kq = doc_phan(sh(f"dumpsys meminfo {p}"))
    if m := re.search(r"VmHWM:\s+(\d+)", sh(f"cat /proc/{p}/status")):
        kq["hwm"] = round(int(m[1]) / 1024, 1)
    if in_vung:
        vung = doc_smaps(sh(f"cat /proc/{p}/smaps"))
        for ten, (pss, ghi) in sorted(vung.items(), key=lambda x: -x[1][0])[:28]:
            print(f"VUNG {nhan} {pss:g} MB (đã ghi {ghi:g}) {ten}", flush=True)
    return kq


def mo_app(thu_vien: bool) -> dict[str, float]:
    sh(f"am force-stop {PKG}")
    sh("sync; echo 3 > /proc/sys/vm/drop_caches")
    time.sleep(2)
    ra = sh(f"am start -W -n {MAN} {'--ez open_library true' if thu_vien else ''}")
    m = re.search(r"TotalTime: (\d+)", ra)
    if not m:
        raise may.Hong("không mở được app: " + ra[-200:])
    p = pid(PKG)
    time.sleep(10)
    c = do.cpu({}, do.doc_stat(sh(f"cat /proc/{p}/task/*/stat 2>/dev/null")), p, 1)
    if s := may.sap(do.doc_log()):
        raise may.Hong("sập: " + s)
    return {"mo": float(m[1]), "cpu_mo": c["cpu"]}


def thu_vien_gia(so: int) -> None:
    """Thư viện cỡ lớn: mỗi game một thư mục như app tự tạo, vài thư mục có nhiều tệp."""
    # Thư mục riêng của app: Android 14 không cho app đọc tệp người khác đặt vào Download.
    kho = f"/data/media/0/Android/data/{PKG}"
    goc = f"{kho}/files/AowVN Monika/Game"
    duoi = ["gba", "nes", "sfc", "nds", "md", "gbc", "jar", "swf"]
    f = Path("tao-thu-vien.sh")
    dong = [f"mkdir -p '{goc}'", f"cd '{goc}'"]
    for i in range(so):
        d = duoi[i % len(duoi)]
        dong.append(f"mkdir -p 'Game thu {i}' && head -c 4096 /dev/urandom > 'Game thu {i}/game{i}.{d}'")
        if i % 20 == 0:
            dong.append(f"for k in $(seq 1 40); do echo x > 'Game thu {i}/tep'$k.dat; done")
    f.write_text("\n".join(dong) + "\n", encoding="utf-8")
    adb("push", str(f), "/data/local/tmp/tv.sh", check=True)
    sh("sh /data/local/tmp/tv.sh", timeout=300)
    uid = sh(f"stat -c %u {DATA}").strip()
    sh(f"chown -R {uid}:ext_data_rw {kho}; chmod -R ug+rwX {kho}")
    print(f"Thư viện giả: {so} game ở {goc}", flush=True)


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--goc", required=True)
    p.add_argument("--moi", required=True)
    p.add_argument("--rom", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--vong", type=int, default=3)
    p.add_argument("--game", type=int, default=300, help="số game trong thư viện giả")
    a = p.parse_args()
    a.out.mkdir(parents=True, exist_ok=True)
    may.CONFIG = json.loads((GOC / "config/monika-config.json").read_text(encoding="utf-8"))
    may.IN_ANH = False
    may.chuan_bi(a.goc)
    mo_app(True)
    thu_vien_gia(a.game)
    he = may.MotHe("gba", a.rom, a.out)
    game = he.dat_game("do")
    mau: dict = {}
    loi: list[str] = []
    for vong in range(-1, a.vong):
        for nhan in ("goc", "moi") if vong % 2 == 0 else ("moi", "goc"):
            adb("install", "-r", "-g", getattr(a, nhan), check=True, timeout=300)
            sh(f"cmd package compile -m speed-profile -f {PKG}", timeout=300)
            do.muc_may("auto")
            for bai in ("Trang chủ", "Thư viện", "Đang chơi GBA"):
                try:
                    chi_tiet = vong == a.vong - 1
                    k = mo_app(bai != "Trang chủ")
                    if bai == "Đang chơi GBA":
                        app = pid(PKG)
                        k = {"mo_game": do.mo(he, game)}
                        time.sleep(6)
                        k |= ram(do.pid_game(), f"{nhan} game", chi_tiet)
                        k["pss_app"] = ram(app, f"{nhan} dưới game", chi_tiet).get("pss", 0) if sh(f"pidof {PKG}").split() else 0
                        k["pss_tong"] = round(k["pss"] + k["pss_app"], 1)
                    else:
                        k |= ram(pid(PKG), f"{nhan} {bai}", chi_tiet)
                    print(f"DO {nhan} vòng {vong} {bai} {json.dumps(k, ensure_ascii=False)}", flush=True)
                    if vong >= 0:
                        mau.setdefault(bai, {}).setdefault(nhan, []).append(k)
                except may.Hong as e:
                    print(f"LỖI {nhan} vòng {vong} {bai}: {e}", flush=True)
                    loi.append(f"{nhan} · {bai}: {e}")
            sh(f"am force-stop {PKG}")
    (a.out / "so-do-app.json").write_text(json.dumps({"mau": mau, "loi": loi}, ensure_ascii=False, indent=1), encoding="utf-8")
    may.ui.note("### Đo phần app (máy ảo, chỉ để so trước và sau)\n")
    may.ui.note("| Màn | Số đo | Trước | Sau | Đổi |\n|---|---|---|---|---|")
    for bai, b in mau.items():
        for d in do.dong_bang(bai, do.trung_vi(b.get("goc", [])), do.trung_vi(b.get("moi", [])), COT):
            may.ui.note(d)
    for d in loi:
        may.ui.note(f"- LỖI {d}")
    return 1 if any(d.startswith("moi") for d in loi) else 0


if __name__ == "__main__":
    sys.exit(main())
