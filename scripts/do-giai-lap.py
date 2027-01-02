#!/usr/bin/env python3
"""Đo giả lập trên máy ảo Android đang bật, so hai bản APK trong cùng một lượt (workflow do-giai-lap.yml).

    do-giai-lap.py --goc goc.apk --moi moi.apk --rom <thư mục từ choi-thu-rom.py> --out <thư mục> --he gba,nds --vong 3

Mỗi vòng đo cả hai bản, đổi thứ tự sau mỗi vòng để máy nóng hay nghẽn không thiên vị bên nào; bảng ghi trung vị.
Máy ảo x86_64 chạy lõi ARM qua lớp dịch: số ở đây CHỈ để so trước và sau, không phải tốc độ trên điện thoại.

Số đo: thời gian mở (từ lệnh mở tới khung hình đầu), khung/giây và khoảng cách giữa hai khung (SurfaceFlinger), CPU của tiến trình game
theo luồng (/proc), RAM (dumpsys meminfo, VmHWM), và dòng "perf" của LibretroDroid (perfstats.h).
Thêm: tua nhanh 4x, ROM NDS 256 MB (--rom-to), game nặng ép mức "máy yếu" (--nang, ROM từ do-giai-lap-rom.py), và --quay: ra vào, xoay, tắt bật màn hình nhiều lần để tìm chỗ văng, treo.
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import re
import statistics
import sys
import time
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]
_spec = importlib.util.spec_from_file_location("choi_thu", GOC / "scripts/choi-thu-android.py")
may = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(may)
sh, adb, PKG, DATA = may.sh, may.adb, may.PKG, may.DATA

COT = [  # khóa, tên cột, đơn vị, True = càng lớn càng tốt
    ("mo", "Mở game", "ms", False), ("chay", "Tốc độ game: khung lõi/giây, đủ là 60", "", True), ("fps", "Khung lên màn/giây", "", True), ("giat", "Khung trễ", "%", False),
    ("phim", "Bấm phím tới lúc hình lên màn", "ms", False), ("hinh", "Đọc phím tới lúc hình lên màn", "ms", False),
    ("cpu", "CPU tiến trình game", "ms/giây", False), ("cpu_gl", "CPU luồng vẽ", "ms/giây", False),
    ("cpu_ui", "CPU luồng giao diện", "ms/giây", False), ("luot", "Một lượt lõi", "µs", False), ("dinh", "Lượt lâu nhất", "µs", False),
    ("rè", "Mẫu âm thanh hụt", "/giây", False), ("pss", "RAM", "MB", False), ("hwm", "RAM đỉnh", "MB", False),
    ("tua", "Tua 4x: khung lõi/giây", "", True), ("tua_cpu", "Tua 4x: CPU", "ms/giây", False),
]


# ---- Đọc số: hàm thuần, có test ở test-do-giai-lap.py ----

def doc_stat(text: str) -> dict[int, tuple[str, int]]:
    """Các dòng /proc/<pid>/task/*/stat → {tid: (tên luồng, tick CPU)}. Tên luồng có thể chứa dấu cách và ngoặc."""
    ra = {}
    for dong in text.splitlines():
        m = re.match(r"(\d+) \((.*)\) \S (.*)", dong)
        if m:
            o = m[3].split()
            if len(o) > 11:
                ra[int(m[1])] = (m[2], int(o[10]) + int(o[11]))
    return ra


def cpu(truoc: dict, sau: dict, pid: int, giay: float, tick: int = 100) -> dict[str, float]:
    """ms CPU mỗi giây: cả tiến trình, luồng vẽ (GLThread), luồng giao diện (tid = pid)."""
    tong = gl = ui = 0
    for tid, (ten, t) in sau.items():
        them = t - truoc.get(tid, (ten, 0))[1]
        tong += them
        if ten.startswith("GLThread"):
            gl += them
        if tid == pid:
            ui += them
    return {k: round(v * 1000 / tick / giay, 1) for k, v in (("cpu", tong), ("cpu_gl", gl), ("cpu_ui", ui))}


def nhip(text: str) -> list[float]:
    """Kết quả `dumpsys SurfaceFlinger --latency` → khoảng cách giữa các khung hình thật sự lên màn (ms)."""
    moc = []
    for dong in text.splitlines()[1:]:
        o = dong.split()
        if len(o) == 3 and o[1].isdigit() and 0 < int(o[1]) < 1 << 62:
            moc.append(int(o[1]))
    return [(b - a) / 1e6 for a, b in zip(moc, moc[1:]) if b > a]


def tom_nhip(khoang: list[float], khung_ms: float) -> dict[str, float]:
    if not khoang:
        return {}
    return {"fps": round(1000 * len(khoang) / sum(khoang), 1), "giat": round(100 * sum(k > khung_ms * 1.5 for k in khoang) / len(khoang), 1)}


def doc_perf(text: str) -> list[dict[str, float]]:
    return [{k: float(v) for k, v in re.findall(r"(\w+)=([\d.]+)", d.split(" perf ", 1)[1])} for d in text.splitlines() if "libretrodroid" in d and " perf secs=" in d]


def do_tre(perf: list[dict[str, float]]) -> dict[str, float]:
    """Độ trễ (ms) từ các dòng perf: key_us tính theo số phím, show_us tính theo từng dòng; 0 là chưa đo được."""
    phim = [(p["key_us"], p["keys"]) for p in perf if p.get("keys") and p.get("key_us")]
    hinh = [p["show_us"] for p in perf if p.get("show_us")]
    kq = {"phim": round(sum(u * n for u, n in phim) / sum(n for _, n in phim) / 1000, 1)} if phim else {}
    return kq | ({"hinh": round(statistics.median(hinh) / 1000, 1)} if hinh else {})


def trung_vi(mau: list[dict]) -> dict[str, float]:
    khoa = {k for m in mau for k in m}
    return {k: round(statistics.median([m[k] for m in mau if k in m]), 1) for k in khoa}


def dong_bang(he: str, goc: dict, moi: dict, cot: list | None = None) -> list[str]:
    ra = []
    for k, ten, dv, lon_tot in cot or COT:
        if k not in moi and k not in goc:
            continue
        a, b = goc.get(k), moi.get(k)
        doi = "" if a in (None, 0) or b is None else f"{(b - a) / a * 100:+.0f}%"
        ra.append(f"| {he} | {ten}{f' ({dv})' if dv else ''} | {'–' if a is None else f'{a:g}'} | {'–' if b is None else f'{b:g}'} | {doi} |")
    return ra


# ---- Máy ảo ----

def pid_game() -> int:
    p = sh(f"pidof {PKG}:game").split()
    if not p:
        raise may.Hong("tiến trình game không còn")
    return int(p[0])


def chup_cpu(pid: int) -> tuple[float, dict]:
    t = float(sh("cat /proc/uptime").split()[0])
    return t, doc_stat(sh(f"cat /proc/{pid}/task/*/stat 2>/dev/null"))


def lop() -> str:
    ten = [d.strip() for d in sh("dumpsys SurfaceFlinger --list").splitlines() if "SurfaceView" in d and "RetroActivity" in d]
    # Android 14 có thêm lớp nền và lớp cha; khung hình nằm ở lớp BLAST.
    blast = [d for d in ten if "BLAST" in d]
    return (blast or [d for d in ten if "Background" not in d] or [""])[0]


def thay_loi(thu_muc: Path, nhan: str) -> None:
    """Đổi tệp lõi trong app: bản mới dùng lõi tự dựng, bản gốc dùng lại lõi app đã tải. Lõi chưa tải (vòng làm nóng) thì bỏ qua."""
    for tep in sorted(thu_muc.glob("*_libretro_android.so")):
        loi = tep.name.removesuffix("_libretro_android.so")
        trong_app, goc = f"{DATA}/files/cores/{loi}/{tep.name}", f"/data/local/tmp/goc-{tep.name}"
        if "co" not in sh(f"[ -s {trong_app} ] && echo co"):
            continue
        sh(f"[ -s {goc} ] || cp {trong_app} {goc}")
        if nhan == "moi":
            adb("push", str(tep), f"/data/local/tmp/moi-{tep.name}", check=True, timeout=120)
        sh(f"am force-stop {PKG}; cp /data/local/tmp/{nhan}-{tep.name} {trong_app}")
        may.chu(f"{DATA}/files/cores/{loi}")
        print(f"LÕI {nhan} {loi}:", sh(f"sha256sum {trong_app}")[:16], flush=True)


def doc_log() -> str:
    return adb("logcat", "-d", "-v", "epoch", "-b", "main,system,crash")


def mo(he, game: str, giay: int = 180) -> float:
    """Mở màn chơi, trả ms từ lúc hệ thống nhận lệnh mở tới khung hình đầu (giờ của chính máy ảo, không dính độ trễ adb)."""
    adb("logcat", "-c")
    time.sleep(0.5)
    bat_dau = float(sh("date +%s.%N").strip()[:17])
    pad = f"--es pad {he.sys['pad']}" if he.sys.get("pad") else ""
    sh(f"am start -n {PKG}/vn.aow.monika.runner.RetroActivity --es core {he.sys['core']} --es game '{game}' --es system '{he.sys['name']}' "
       f"--es system_id {he.ma} --es title Do-{he.ma} {pad}")
    het = time.time() + giay
    while time.time() < het:
        time.sleep(1)
        text = doc_log()
        if s := may.sap(text):
            raise may.Hong("sập: " + s)
        start = lay_gio(text, "START u0", "RetroActivity", bat_dau - 1)
        xong = lay_gio(text, "MonikaGame", "loading-dismissed", bat_dau - 1)
        if start and xong:
            return round((xong - start) * 1000)
        if "MonikaGame: error" in text or "no-first-frame" in text:
            raise may.Hong("game không lên hình")
    raise may.Hong(f"quá {giay} giây chưa vào game")


def lay_gio(text: str, a: str, b: str, tu: float) -> float:
    """Giờ (epoch) của dòng log đầu tiên từ mốc `tu` có cả hai chuỗi; 0 khi chưa có."""
    for d in text.splitlines():
        if a in d and b in d:
            try:
                if (g := float(d.split()[0])) >= tu:
                    return g
            except ValueError:
                pass
    return 0


def do_choi(giay: float, bam: bool = True) -> dict[str, float]:
    pid = pid_game()
    ten = lop()
    khoang: list[float] = []
    adb("logcat", "-c")
    t0, c0 = chup_cpu(pid)
    while True:
        if ten:
            sh(f"dumpsys SurfaceFlinger --latency-clear '{ten}'")
        t_bam = time.time()
        if bam:  # nút A của tay cầm, lệch nhịp nhau để rơi vào nhiều chỗ khác nhau trong một khung hình
            sh("for i in 1 2 3 4 5; do input keyevent 96; sleep 0.13; done")
        time.sleep(max(0.0, 1.9 - (time.time() - t_bam)))
        if ten:
            khoang += nhip(sh(f"dumpsys SurfaceFlinger --latency '{ten}'"))
        t1, c1 = chup_cpu(pid)
        if t1 - t0 >= giay:
            break
    kq = cpu(c0, c1, pid, t1 - t0) | tom_nhip(khoang, 1000 / 60)
    if perf := doc_perf(doc_log()):
        p = trung_vi(perf)
        kq |= {"luot": p["avg_us"], "dinh": max(x["max_us"] for x in perf), "rè": round(p["audio_missing"] / p["secs"], 1), "chay": round(p["run"] / p["secs"], 1)} | do_tre(perf)
    return kq


def ram(pid: int) -> dict[str, float]:
    mem = sh(f"dumpsys meminfo {pid}")
    pss = re.search(r"TOTAL(?: PSS)?:\s+(\d+)", mem) or re.search(r"^\s+TOTAL\s+(\d+)", mem, re.M)
    hwm = re.search(r"VmHWM:\s+(\d+)", sh(f"cat /proc/{pid}/status"))
    return {k: round(int(m[1]) / 1024, 1) for k, m in (("pss", pss), ("hwm", hwm)) if m}


def tua() -> dict[str, float]:
    sh("input keyevent 4")
    for lan in range(3):
        n = may.nut(f"Tốc độ {lan + 1}x", 20, keo=True)
        if not n:
            raise may.Hong("không thấy mục Tốc độ trong menu")
        may.cham(*n.center)
        time.sleep(1)
    sh("input keyevent 4")
    time.sleep(1)
    k = do_choi(12, bam=False)
    return {"tua": k["chay"], "tua_cpu": k["cpu"]} if "chay" in k else {"tua_cpu": k["cpu"]}


def do_mot(he, game: str, co_tua: bool) -> dict[str, float]:
    sh(f"am force-stop {PKG}")
    time.sleep(1.5)
    kq = {"mo": mo(he, game)}
    time.sleep(4)
    kq |= do_choi(15)
    kq |= ram(pid_game())
    if co_tua:
        kq |= tua()
    if s := may.sap(doc_log()):
        raise may.Hong("sập: " + s)
    return kq


def muc_may(muc: str) -> None:
    """Ép mức hiệu năng như mục trong Cài đặt: auto, lite (máy yếu), full. Tiến trình game đọc lại lúc mở."""
    sh(f"am force-stop {PKG}")
    f = f"{DATA}/shared_prefs/monika.xml"
    sh(f"sed -i -e 's#<string name=\"emu_perf\">[a-z]*</string>##' "
       f"-e 's#</map>#<string name=\"emu_perf\">{muc}</string></map>#' {f}")
    if f'name="emu_perf">{muc}<' not in sh(f"cat {f}"):
        raise may.Hong(f"không đặt được mức {muc}")


def quay(he, game: str, lan: int) -> str:
    """Ra vào game như người chơi bị gián đoạn: Home, xoay, tắt bật màn hình. Tiến trình phải còn nguyên và hình phải còn vẽ."""
    sh(f"am force-stop {PKG}")
    mo(he, game)
    time.sleep(3)
    pid = pid_game()
    sh("settings put system accelerometer_rotation 0; settings put secure lockscreen.disabled 1; locksettings set-disabled true")
    for i in range(lan):
        viec = ["home", "xoay", "man"][i % 3]
        if viec == "home":
            sh("input keyevent 3"); time.sleep(0.3 + (i % 4) * 0.4)
            sh(f"am start -f 0x30000000 -n {PKG}/vn.aow.monika.runner.RetroActivity")
        elif viec == "xoay":
            sh("settings put system user_rotation 1"); time.sleep(0.3 + (i % 4) * 0.3)
            sh("settings put system user_rotation 0")
        else:
            sh("input keyevent 223"); time.sleep(0.5)
            sh("input keyevent 224; wm dismiss-keyguard")
        time.sleep(1.2)
        text = doc_log()
        if s := may.sap(text):
            raise may.Hong(f"lần {i + 1} ({viec}): sập: {s}")
        if "ANR in " + PKG in text:
            raise may.Hong(f"lần {i + 1} ({viec}): treo (ANR)")
        if sh(f"pidof {PKG}:game").split()[:1] != [str(pid)]:
            raise may.Hong(f"lần {i + 1} ({viec}): tiến trình game đã chết hoặc mở lại")
    time.sleep(3)
    adb("logcat", "-c")
    time.sleep(11)
    if not doc_perf(doc_log()):
        raise may.Hong(f"sau {lan} lần gián đoạn game không còn chạy")
    return f"{lan} lần gián đoạn, game còn chạy, RAM {ram(pid).get('pss', 0):g} MB"


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--goc", required=True)
    p.add_argument("--moi", required=True)
    p.add_argument("--rom", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--he", default="gba,nds,ps1,psp")
    p.add_argument("--vong", type=int, default=3)
    p.add_argument("--quay", type=int, default=0)
    p.add_argument("--rom-to", action="store_true", help="thêm bài ROM NDS 256 MB (cần --nang)")
    p.add_argument("--nang", type=Path, help="thư mục ROM nặng từ do-giai-lap-rom.py: đo thêm NDS 3D và PS1 ở mức máy yếu")
    p.add_argument("--loi-moi", type=Path, help="thư mục có <lõi>_libretro_android.so tự dựng: chỉ thay vào bản mới, để so lõi với lõi")
    a = p.parse_args()
    a.out.mkdir(parents=True, exist_ok=True)
    may.CONFIG = json.loads((GOC / "config/monika-config.json").read_text(encoding="utf-8"))
    may.IN_ANH = False
    api = int(sh("getprop ro.build.version.sdk").strip())
    ban = {"goc": a.goc, "moi": a.moi}
    may.chuan_bi(a.goc)
    # Bật dữ liệu thời gian khung hình và giữ màn 60 Hz.
    viec = []
    for ma in [x for x in a.he.replace(" ", "").split(",") if x]:
        if api in may.HE[ma].get("bo", {}) or may.HE[ma].get("kieu", "libretro") != "libretro":
            print(f"== bỏ {ma}: không đo được trên máy ảo này")
            continue
        he = may.MotHe(ma, a.rom, a.out)
        viec.append((ma, he, he.dat_game("do"), ma in ("gba", "nds", "ps1", "psp", "snes")))
    if a.rom_to and a.nang and any(v[0] == "nds" for v in viec):
        he = may.MotHe("nds", a.rom, a.out)
        game = f"{may.KHO}/do/nds-to.nds"
        adb("push", str(a.nang / "to/nds-to.nds"), "/data/local/tmp/nds-to.nds", check=True, timeout=120)
        sh(f"cp /data/local/tmp/nds-to.nds {game}; dd if=/dev/urandom bs=1M count=255 >> {game} 2>/dev/null; truncate -s 268435456 {game}")
        may.chu(f"{DATA}/files")
        viec.append(("nds 256 MB", he, game, False))
    for ma, tep in (("nds", "nds-3d.nds"), ("ps1", "ps1-nang/game.cue")) if a.nang else ():
        if any(v[0] == ma for v in viec):
            kho = f"{may.KHO}/do/nang-{ma}"
            sh(f"rm -rf /data/local/tmp/nang; mkdir -p /data/local/tmp/nang {kho}")
            adb("push", *(str(f) for f in sorted((a.nang / tep).parent.glob(f"{ma}*" if ma == "nds" else "*"))), "/data/local/tmp/nang/", check=True, timeout=120)
            sh(f"cp /data/local/tmp/nang/* {kho}/")
            may.chu(f"{DATA}/files")
            viec.append((f"{ma} nặng, máy yếu", may.MotHe(ma, a.rom, a.out), f"{kho}/{Path(tep).name}", False))
    mau: dict = {}
    loi: list[str] = []
    for vong in range(-1, a.vong):  # vòng -1 để tải lõi và làm nóng, không tính
        for nhan in ("goc", "moi") if vong % 2 == 0 else ("moi", "goc"):
            adb("install", "-r", "-g", ban[nhan], check=True, timeout=300)
            sh(f"cmd package compile -m speed -f {PKG}", timeout=300)
            if a.loi_moi:
                thay_loi(a.loi_moi, nhan)
            for ma, he, game, co_tua in viec:
                try:
                    muc_may("lite" if "máy yếu" in ma else "auto")
                    k = do_mot(he, game, co_tua and vong >= 0)
                    print(f"DO {nhan} vòng {vong} {ma} {json.dumps(k, ensure_ascii=False)}", flush=True)
                    if vong >= 0:
                        mau.setdefault(ma, {}).setdefault(nhan, []).append(k)
                except may.Hong as e:
                    print(f"LỖI {nhan} vòng {vong} {ma}: {e}", flush=True)
                    loi.append(f"{nhan} · {ma}: {e}")
            if vong == a.vong - 1:
                for ma, he, game, _ in viec[: len(viec) if a.quay else 0]:
                    if " " in ma:  # bài thêm của cùng hệ
                        continue
                    try:
                        print(f"QUAY {nhan} {ma} {quay(he, game, a.quay)}", flush=True)
                    except may.Hong as e:
                        print(f"LỖI QUAY {nhan} {ma}: {e}", flush=True)
                        loi.append(f"{nhan} · {ma}: {e}")
            sh(f"am force-stop {PKG}")
    (a.out / "so-do.json").write_text(json.dumps({"api": api, "mau": mau, "loi": loi}, ensure_ascii=False, indent=1), encoding="utf-8")
    bang = ["| Hệ | Số đo | Trước | Sau | Đổi |", "|---|---|---|---|---|"]
    for ma, b in mau.items():
        bang += dong_bang(ma, trung_vi(b.get("goc", [])), trung_vi(b.get("moi", [])))
    may.ui.note(f"### Đo giả lập, Android API {api} (máy ảo, chỉ để so trước và sau)\n")
    for d in bang:
        may.ui.note(d)
    for d in loi:
        may.ui.note(f"- LỖI {d}")
    return 1 if any(d.startswith("moi") for d in loi) else 0


if __name__ == "__main__":
    sys.exit(main())
