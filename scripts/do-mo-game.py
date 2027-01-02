#!/usr/bin/env python3
"""Đo thời gian mở game của mọi hệ máy trên máy ảo Android đang bật, so hai bản APK (workflow do-giai-lap.yml).

    do-mo-game.py --goc goc.apk --moi moi.apk --rom <thư mục từ choi-thu-rom.py> --out <thư mục> --he tat-ca --vong 2

Tính từ lúc hệ thống nhận lệnh mở màn chơi (như bấm Chơi) tới hình đầu tiên CỦA GAME, không phải màn chờ:
- hệ chạy lõi libretro: dòng log "picture-visible" (luồng giao diện đã vẽ lại sau khung hình đầu, lúc đó Android mới cho thấy khung game);
  nếu màn chờ đã hiện thì tính tới lúc nó được gỡ ("loading-dismissed"). Cột phím: lúc phím ảo đã lên màn ("pad-ready").
  Số "sf" trong dòng MO là lúc khung hình đầu lên màn theo SurfaceFlinger, để đối chiếu;
- Java: lúc hệ thống đưa khung hình đầu của game lên màn (SurfaceFlinger), không chụp màn hình vì chụp liên tục làm máy ảo chậm đi gần gấp đôi;
- Flash, game web: ảnh màn hình đầu tiên có màu đỏ thuần của game thử. Chụp liên tục nên số này cao hơn thật.
Hai kiểu: "đầu" = app đang mở ở Thư viện nhưng chưa chơi game nào; "lại" = vừa thoát game đó rồi mở lại.
Lõi và trình chạy đã tải sẵn từ vòng làm nóng; không tính thời gian tải từ mạng.
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import re
import subprocess
import sys
import threading
import time
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]
_spec = importlib.util.spec_from_file_location("do_app", GOC / "scripts/do-app.py")
app = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(app)
do, may, sh, adb, PKG = app.do, app.may, app.sh, app.adb, app.PKG


def doc_chang(text: str) -> dict[str, float]:
    """Dòng "startup process=120ms activity=80ms …" của app → {chặng: ms}."""
    ra = {}
    for d in text.splitlines():
        if "MonikaGame" in d and " startup " in d:
            ra = {k: float(v) for k, v in re.findall(r"([\w-]+)=(\d+)ms", d)}
    return ra


def moc_libretro(text: str, mo: float, bat: float) -> dict[str, float]:
    """Từ lúc mở màn chơi: {"mo": ms thấy hình game, "phim": ms bấm được phím}. Bản cũ chưa có mốc thì giữ giờ gỡ màn chờ."""
    chang = doc_chang(text)
    thay = do.lay_gio(text, "MonikaGame", "picture-visible", bat)
    if thay and "loading-shown" not in text:
        mo = round((thay - bat) * 1000)
    phim = do.lay_gio(text, "MonikaGame", "pad-ready", bat)
    if m := re.search(r"overlay-warmup=(.*)", text):
        print(f"SẴN PHÍM {m[1].strip()}", flush=True)
    return {"mo": mo} | ({"phim": round((phim - bat) * 1000)} if phim else {}) | chang


def khung_dau(text: str) -> int:
    """`dumpsys SurfaceFlinger --latency`: lúc khung hình đầu lên màn (ns, đồng hồ máy). 0 khi chưa có, hoặc sổ 128 khung đã trôi mất khung đầu."""
    gio = [int(c[1]) for d in text.splitlines()[1:] if len(c := d.split()) == 3 and c[1].isdigit() and 0 < int(c[1]) < 2**62]
    return gio[0] if gio and len(gio) < 120 else 0


def len_man(man: str) -> float:
    """Giờ (epoch) khung hình đầu của lớp SurfaceView thuộc màn [man]; 0 khi không đọc được."""
    lop = [d.strip() for d in sh("dumpsys SurfaceFlinger --list").splitlines() if "SurfaceView" in d and man in d and "Background" not in d]
    lop = [d for d in lop if "BLAST" in d] or lop
    if not lop or not (ns := khung_dau(sh(f"dumpsys SurfaceFlinger --latency '{lop[0]}'"))):
        return 0
    chay, gio = sh("cut -d' ' -f1 /proc/uptime; date +%s.%N").split()
    return float(gio[:17]) - float(chay) + ns / 1e9


def moc_he_thong(text: str, bat: float) -> dict[str, float]:
    """Java và web: lúc game Java bắt đầu chạy mã của nó và lúc Android báo màn chơi đã hiện, tính từ lúc mở."""
    ra = {}
    for ten, dau in (("java-chay", "loadMIDletList main"), ("man-hien", "Displayed " + PKG)):
        if gio := do.lay_gio(text, dau, "", bat):
            ra[ten] = round((gio - bat) * 1000)
    return ra


def do_thuan(anh) -> float:
    """Phần màn hình đỏ thuần như nền game thử. Giao diện app cũng có màu đỏ hồng nên không dùng được cách nhận màu rộng của bài chơi thử."""
    diem = list(anh.resize((90, 200), 0).getdata())
    return sum(r > 190 and g < 50 and b < 50 for r, g, b in diem) / len(diem)


def java_da_san(xml: str, game: str) -> str | None:
    """Thư mục game Java đã chuyển đổi mà app nhớ cho file [game] (MonikaReady.java); None khi bản này chưa có phần đó."""
    m = re.search(r'name="' + re.escape(game) + r'">[^&<\n]*(?:&#10;|\n)([^&<\n]+)', xml)
    return m[1] if m else None


class Quay(threading.Thread):
    """Chụp màn liên tục; giữ giờ máy ảo và tỉ lệ màu của từng ảnh."""
    def __init__(self):
        super().__init__(daemon=True)
        self.thay, self.dung, self.so = 0.0, False, 0
        self.tt = subprocess.Popen(["adb", "exec-out", "while true; do date +%s.%N; screencap; done"], stdout=subprocess.PIPE)

    def _doc(self, n: int) -> bytes:
        b = b""
        while len(b) < n:
            them = self.tt.stdout.read(n - len(b))
            if not them:
                raise EOFError
            b += them
        return b

    def run(self):
        from PIL import Image
        try:
            while not self.dung:
                gio = float(self.tt.stdout.readline()[:17])
                dau = self._doc(16)  # rộng, cao, định dạng, không gian màu
                rong, cao = (int.from_bytes(dau[i:i + 4], "little") for i in (0, 4))
                anh = Image.frombytes("RGBA", (rong, cao), self._doc(rong * cao * 4)).convert("RGB")
                self.so += 1
                if do_thuan(anh) >= 0.12:
                    self.thay = gio
                    return
        except (EOFError, ValueError):
            pass
        finally:
            self.tt.kill()


def mo(he, game: str) -> dict[str, float]:
    """Trả {"mo": ms tới hình đầu, các chặng}."""
    adb("logcat", "-c")
    time.sleep(0.5)
    tu = float(sh("date +%s.%N").strip()[:17]) - 1
    if he.kieu == "libretro":
        sh(f"atrace --async_start -c -b 32768 -a {PKG} gfx view wm am sched")
        ms = do.mo(he, game, 120)
        time.sleep(3)
        soi_vet(sh("atrace --async_stop"), he.ma)
        text = do.doc_log()
        for d in text.splitlines():
            if "SoiChinh" in d:
                print("SOI", he.ma, d.split("SoiChinh", 1)[1][:200], flush=True)
        bat = do.lay_gio(text, "START u0", "RetroActivity", tu)
        thay = len_man("RetroActivity")
        return moc_libretro(text, ms, bat) | ({"sf": round((thay - bat) * 1000)} if thay else {})
    return mo_java(game, tu) if he.kieu == "java" else mo_chup(he, game, tu)


def soi_vet(text: str, ma: str) -> None:
    """TẠM: các đoạn từ 40 ms trở lên, theo luồng."""
    chong: dict = {}
    ra = []
    for d in text.splitlines():
        m = re.match(r"\s*(.+?)-(\d+)\s+\(\s*([\d-]+)\).*?\s(\d+\.\d+): tracing_mark_write: (.*)", d)
        if not m:
            continue
        ten, tid, pid, gio, noi = m.groups()
        if noi.startswith("B|"):
            chong.setdefault(tid, []).append((float(gio), noi.split("|", 2)[2]))
        elif noi.startswith("E") and chong.get(tid):
            bat, nhan = chong[tid].pop()
            if float(gio) - bat >= 0.04:
                ra.append((bat, float(gio) - bat, f"{ten}-{tid}", len(chong[tid]), nhan))
    print(f"VET {ma} {len(text)} byte, {len(ra)} đoạn", flush=True)
    for bat, dai, luong, sau, nhan in sorted(ra)[:140]:
        print(f"VET {bat:.3f} {dai * 1000:5.0f}ms {luong:24} {'  ' * sau}{nhan[:110]}", flush=True)


def mo_java(game: str, tu: float) -> dict[str, float]:
    chay_java(game)
    het = time.time() + 60
    while time.time() < het:
        time.sleep(3)
        text = do.doc_log()
        if s := may.sap(text):
            raise may.Hong("sập: " + s)
        bat = do.lay_gio(text, "START u0", PKG, tu)
        if bat and (thay := len_man("MicroActivity")):
            return {"mo": round((thay - bat) * 1000)} | moc_he_thong(text, bat)
    raise may.Hong("60 giây chưa thấy hình game")


def chay_java(game: str) -> None:
    if den := java_da_san(sh(f"cat {may.DATA}/shared_prefs/monika_j2me_ready.xml 2>/dev/null"), game):
        # Như GameLauncher: game Java đã chuẩn bị xong thì vào thẳng màn chơi.
        sh(f"am start -n {PKG}/javax.microedition.shell.MicroActivity -a android.intent.action.DEFAULT -d '{den}' --es midletName Do")
    else:
        sh(f"am start -n {PKG}/ru.woesss.j2me.installer.MonikaLaunchActivity -a android.intent.action.VIEW -d 'file://{game}' -t application/java-archive --es monika_source '{game}'")


def mo_chup(he, game: str, tu: float) -> dict[str, float]:
    """Đo bằng ảnh màn hình chụp liên tục."""
    q = Quay()
    q.start()
    time.sleep(0.6)
    sh(f"am start -n {PKG}/vn.aow.monika.runner.WebGameActivity --es entry '{game}' --es player {he.cf['player']} --es title Do")
    q.join(60)
    q.dung = True
    q.tt.kill()
    text = do.doc_log()
    if s := may.sap(text):
        raise may.Hong("sập: " + s)
    bat = do.lay_gio(text, "START u0", PKG, tu)
    if q.so == 1 or q.thay and q.thay < bat:
        raise may.Hong("màn hình đã đỏ từ trước khi mở game, số đo không dùng được")
    if not q.thay or not bat:
        raise may.Hong(f"60 giây chưa thấy hình game ({q.so} ảnh)")
    thay = round((q.thay - bat) * 1000)
    return {"mo": thay} | moc_he_thong(text, bat) | doc_chang(text)


def main() -> int:
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--goc", required=True)
    p.add_argument("--moi", required=True)
    p.add_argument("--rom", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--he", default="tat-ca")
    p.add_argument("--vong", type=int, default=2)
    p.add_argument("--loi-moi", type=Path, help="như do-giai-lap.py: lõi tự dựng, chỉ thay vào bản mới")
    a = p.parse_args()
    a.out.mkdir(parents=True, exist_ok=True)
    may.CONFIG = json.loads((GOC / "config/monika-config.json").read_text(encoding="utf-8"))
    may.IN_ANH = False
    api = int(sh("getprop ro.build.version.sdk").strip())
    may.chuan_bi(a.goc)
    viec = []
    for ma in may.HE if a.he == "tat-ca" else a.he.replace(" ", "").split(","):
        if api in may.HE[ma].get("bo", {}):
            print(f"== bỏ {ma}: {may.HE[ma]['bo'][api]}")
            continue
        if not (a.rom / may.HE[ma]["tep"]).exists():
            print(f"== bỏ {ma}: chưa có game thử {may.HE[ma]['tep']}")
            continue
        he = may.MotHe(ma, a.rom, a.out)
        viec.append((ma, he, he.dat_game("do")))
    mau: dict = {}
    loi: list[str] = []
    # Dreamcast đo riêng ở cuối: bộ vẽ swiftshader của máy ảo Android 14 thường sập theo lõi này, mất luôn số đo của các hệ còn lại.
    nhe, nang = [v for v in viec if v[0] != "dc"], [v for v in viec if v[0] == "dc"]
    try:
        for dot in (nhe, nang):
            do_dot(a, dot, mau, loi)
    except subprocess.TimeoutExpired as e:
        loi.append(f"máy ảo không trả lời nữa: {' '.join(map(str, e.cmd))[:80]}")
    (a.out / "so-do-mo.json").write_text(json.dumps({"api": api, "mau": mau, "loi": loi}, ensure_ascii=False, indent=1), encoding="utf-8")
    note = may.ui.note
    note(f"### Thời gian mở game tới hình đầu, Android API {api} (ms, máy ảo)\n")
    note("| Hệ | Lần đầu: trước | sau | Mở lại: trước | sau | Mở lại, tới lúc bấm được phím | Chặng lâu nhất (bản sau, mở lại) |\n|---|---|---|---|---|---|---|")
    for ma, b in mau.items():
        v = {k: do.trung_vi(x) for k, x in b.items()}
        o = [f"{v[k]['mo']:g}" if k in v else "–" for k in ("goc đầu", "moi đầu", "goc lại", "moi lại")]
        sau = v.get("moi lại", {})
        chang = sorted(((x, k) for k, x in sau.items() if k not in ("mo", "total", "phim", "sf", "man-hien")), reverse=True)[:4]
        note(f"| {ma} | " + " | ".join(o) + f" | {sau.get('phim', '–')} | " + ", ".join(f"{k} {x:g}" for x, k in chang) + " |")
    for d in loi:
        note(f"- LỖI {d}")
    return 1 if any(d.startswith("moi") for d in loi) else 0


def do_dot(a, viec: list, mau: dict, loi: list[str]) -> None:
    """Một vòng làm nóng (tải lõi, không tính) rồi [a.vong] vòng đo; hai bản thay phiên đi trước."""
    if not viec:
        return
    for vong in range(-1, a.vong):
        for nhan in ("goc", "moi") if vong % 2 == 0 else ("moi", "goc"):
            adb("install", "-r", "-g", getattr(a, nhan), check=True, timeout=300)
            sh(f"cmd package compile -m speed-profile -f {PKG}", timeout=300)
            if a.loi_moi:
                do.thay_loi(a.loi_moi, nhan)
            for ma, he, game in viec:
                try:
                    sh(f"am force-stop {PKG}")
                    sh(f"am start -W -n {app.MAN} --ez open_library true")
                    time.sleep(5)
                    dau = mo(he, game)
                    time.sleep(2)
                    sh(f"am start -W -f 0x04000000 -n {app.MAN} --ez open_library true")  # về Thư viện: màn chơi phía trên bị đóng
                    time.sleep(5)
                    lai = mo(he, game)
                    print(f"MO {nhan} vòng {vong} {ma} đầu={json.dumps(dau)} lại={json.dumps(lai)}", flush=True)
                    if vong >= 0:
                        for kieu, k in (("đầu", dau), ("lại", lai)):
                            mau.setdefault(ma, {}).setdefault(f"{nhan} {kieu}", []).append(k)
                except may.Hong as e:
                    print(f"LỖI {nhan} vòng {vong} {ma}: {e}", flush=True)
                    if vong >= 0:
                        loi.append(f"{nhan} · {ma}: {e}")
            sh(f"am force-stop {PKG}")


if __name__ == "__main__":
    sys.exit(main())
