#!/usr/bin/env python3
"""Chơi thử từng hệ máy trên máy ảo Android đang bật (workflow choi-thu.yml), như người chơi: mở game, bấm phím trên màn,
lưu, thoát bằng menu, mở lại, bật cheat. Đọc kết quả bằng màu trên ảnh chụp; ý nghĩa từng màu ở choi-thu-rom.py.

    choi-thu-android.py --apk app.apk --rom <thư mục từ choi-thu-rom.py> --out <thư mục> [--he gba,nds | --nhom uu-tien|con-lai|3d]

Cần quyền root của máy ảo (ảnh google_apis) để đặt game vào kho của app và mở thẳng màn chơi. App chỉ có mã ARM nên máy ảo
x86_64 chạy qua lớp dịch ARM của Android: đúng APK, đúng lõi mà điện thoại tải, chỉ chậm hơn.
Ghi ket-qua.json để choi-thu-bang.py gộp; ảnh in thẳng vào log (dòng "ANH", ghép lại bằng ci-giao-dien.py ghep-anh).
"""
from __future__ import annotations

import argparse
import importlib.util
import json
import subprocess
import sys
import time
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]


def _nap(ten: str, tep: str):
    spec = importlib.util.spec_from_file_location(ten, GOC / "scripts" / tep)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


ui = _nap("ci_giao_dien", "ci-giao-dien.py")
loc = _nap("ci_logcat_crash", "ci-logcat-crash.py")
adb, sh = ui.adb, ui.sh

PKG = "com.aow.monika"
DATA = f"/data/data/{PKG}"
KHO = f"{DATA}/files/choi-thu"
CHE = ["Vào game", "Bấm phím", "Ô lưu", "Mở lại còn save", "Cheat", "Thoát", "Không sập"]

# bo: {api: lý do} khi riêng máy ảo đó không chạy được hệ này, máy còn lại vẫn thử.
# phim: nhãn nút trên tay cầm ảo · tuong_tac: game theo kịch bản màu · cheat: hai mã, mỗi mã ghi một ô nhớ
HE = {
    "gba": dict(nhom="uu-tien", tep="gba.gba", phim="A", o_luu=True, tay_cam=True, cheat=["3200A000 0055", "3200A001 00AA"]),
    "nds": dict(nhom="uu-tien", tep="nds.nds", phim="A", o_luu=True, but=True, cheat=["0200A000 00000055", "0200A004 000000AA"],
                bo={30: "lớp dịch ARM của Android 11 thiếu lệnh fcvtzu mà lõi melonDS DS dùng; điện thoại nào cũng có lệnh này"}),
    "ps1": dict(nhom="uu-tien", tep="ps1/game.cue", phim="×", o_luu=True, cheat=["80100000 0055", "80100002 00AA"]),
    "psp": dict(nhom="uu-tien", tep="psp.iso", phim="×", o_luu=True, cheat=["_L 0x20100000 0x00000055", "_L 0x20100004 0x000000AA"]),
    "java": dict(nhom="uu-tien", tep="java.jar", kieu="java"),
    "flash": dict(nhom="uu-tien", tep="flash.swf", kieu="web", player="ruffle"),
    "rpgmv": dict(nhom="uu-tien", tep="web/index.html", kieu="web", player="html5", ten="Game web (HTML5, RPG Maker MV/MZ)"),
    "onscripter": dict(nhom="uu-tien", tep="onscripter/0.txt", kieu="web", player="onsyuri", save=False, cham=15,
                       bo={30: "WebView 83 của ảnh máy ảo Android 11 quá cũ cho trình chạy ONScripter (cần từ 85)"}),
    "gbc": dict(nhom="con-lai", tep="gbc.gbc"),
    "nes": dict(nhom="con-lai", tep="nes.nes"),
    "snes": dict(nhom="con-lai", tep="snes.sfc"),
    "genesis": dict(nhom="con-lai", tep="genesis.md"),
    "sms": dict(nhom="con-lai", tep="sms.sms"),
    "gg": dict(nhom="con-lai", tep="gg.gg"),
    "pce": dict(nhom="con-lai", tep="pce.pce"),
    "lynx": dict(nhom="con-lai", tep="lynx.lnx"),
    "a2600": dict(nhom="con-lai", tep="a2600.a26"),
    "a7800": dict(nhom="con-lai", tep="a7800.a78"),
    "ws": dict(nhom="con-lai", tep="ws.wsc"),
    "ngp": dict(nhom="con-lai", tep="ngp.ngc"),
    "n64": dict(nhom="3d", tep="n64.z64"),
    "dc": dict(nhom="3d", tep="dc/game.gdi",
               bo={30: "lớp dịch ARM của Android 11 thiếu lệnh fcvtzs mà lõi Flycast dùng; điện thoại nào cũng có lệnh này"}),
    "rpg2k": dict(nhom="con-lai", tep="rpg2k/RPG_RT.ldb", phim="A", hinh=True),
}


class Hong(Exception):
    """Một bước không đạt; câu báo đi thẳng vào bảng."""


# ---- Đọc màn hình ----

def anh():
    from PIL import Image
    tho = adb("exec-out", "screencap", binary=True)
    if len(tho) < 16:
        raise Hong("không chụp được màn hình")
    rong, cao = (int.from_bytes(tho[i:i + 4], "little") for i in (0, 4))
    dau = len(tho) - rong * cao * 4
    return Image.frombytes("RGBA", (rong, cao), tho[dau:]).convert("RGB")


def loai(p) -> str | None:
    """Màu thuần của game thử; lõi Game Boy giả màn thật nên đỏ thuần ra (230, 97, 115), vì vậy chỉ đòi trội gấp rưỡi."""
    r, g, b = p
    cao = max(p)
    if cao < 100:
        return None
    sang = tuple(v * 1.5 > cao for v in p)
    return {(1, 0, 0): "đỏ", (0, 1, 0): "xanh lá", (0, 0, 1): "xanh dương", (1, 1, 0): "vàng", (1, 0, 1): "tím", (0, 1, 1): "xanh lơ"}.get(tuple(map(int, sang)))


def mau(hinh=None) -> dict[str, float]:
    nho = (hinh or anh()).resize((90, 200), 0)
    diem = list(nho.getdata())
    dem: dict[str, float] = {}
    for p in diem:
        k = loai(p)
        if k:
            dem[k] = dem.get(k, 0) + 1 / len(diem)
    return dem


def cho_mau(muon: str, giay: int = 20, it_nhat: float = 0.12) -> None:
    het = time.time() + giay
    while True:
        thay = mau()
        if thay.get(muon, 0) >= it_nhat and max(thay, key=thay.get) == muon:
            return
        if time.time() > het:
            co = ", ".join(f"{k} {v:.0%}" for k, v in sorted(thay.items(), key=lambda x: -x[1])[:3]) or "không có màu nào"
            raise Hong(f"cần màn {muon}, thấy {co}")
        time.sleep(0.7)


def khac_nhau(a, b) -> float:
    x, y = (list(h.resize((90, 200), 0).getdata()) for h in (a, b))
    return sum(1 for p, q in zip(x, y) if max(abs(i - j) for i, j in zip(p, q)) > 40) / len(x)


# ---- Thao tác ----

def nut(nhan: str, giay: int = 12, keo: bool = False):
    """Phần tử có đúng nhãn này trên màn; [keo]: vuốt lên để tìm trong menu dài."""
    het = time.time() + giay
    while time.time() < het:
        for n in ui.dump().walk():
            if n.label in (nhan, f"Nút {nhan}") and n.box[2] > n.box[0]:
                return n
        if keo:
            rong, cao = CO_MAN
            sh(f"input swipe {rong // 2} {cao * 8 // 10} {rong // 2} {cao * 5 // 10} 300")
        time.sleep(0.5)
    return None


def cham(x: int, y: int, mili: int = 0) -> None:
    sh(f"input swipe {x} {y} {x} {y} {mili}" if mili else f"input tap {x} {y}")


def menu(muc: str) -> None:
    sh("input keyevent 4")
    n = nut(muc, 25, keo=True)
    if not n:
        raise Hong(f"menu không có mục “{muc}”")
    cham(*n.center)
    time.sleep(1.5)


MOC = ""  # giờ máy ảo lúc mở game; `logcat -c` hay sót log cũ nên lần sập của hệ trước bị tính cho hệ sau


def log() -> str:
    return adb("logcat", "-d", "-b", "main,system,crash", *(["-T", MOC] if MOC else []))


def sap(text: str) -> str | None:
    dong = loc.crashes(text.splitlines())
    return dong[0].split(": ", 1)[-1][:160] if dong else None


def dang_mo(ten: str) -> bool:
    return any(ten in d for d in sh("dumpsys activity activities | grep -E 'ResumedActivity|topResumed'").splitlines())


def chu(duong: str) -> None:
    sh(f"chown -R {UID}:{UID} {duong}; chmod -R u+rwX {duong}; restorecon -R {duong}")


def java_hash(s: str) -> int:
    h = 0
    for c in s:
        h = (31 * h + ord(c)) & 0xFFFFFFFF
    return h - (1 << 32) if h >> 31 else h


# ---- Một hệ máy ----

class MotHe:
    def __init__(self, ma: str, rom: Path, out: Path):
        self.ma, self.cf, self.rom, self.out = ma, HE[ma], rom, out
        self.sys = next(s for s in CONFIG["systems"] if s["id"] == ma)
        self.kieu = self.cf.get("kieu", "libretro")
        self.tuong_tac = self.kieu != "libretro" or bool(self.cf.get("phim")) and not self.cf.get("hinh")
        self.kq: dict[str, dict] = {}
        self.log = ""
        self.anh_so = 0
        self.man = {"libretro": "RetroActivity", "web": "WebGameActivity", "java": "MicroActivity"}[self.kieu]

    def chup(self, ten: str) -> None:
        self.anh_so += 1
        ten = f"{self.ma}-{self.anh_so}-{ten}"
        try:
            h = anh()
            h.thumbnail((720, 720))
            h.save(self.out / f"{ten}.png")
            if IN_ANH:
                ui.shot(ten)
        except Exception as e:  # ảnh hỏng không được làm hỏng bài thử
            print(f"không chụp được {ten}: {e}")

    def buoc(self, cot: str, viec, ten_anh: str) -> bool:
        bat_dau = time.time()
        try:
            ghi = viec() or ""
            dat = True
        except Hong as e:
            ghi, dat = str(e), False
        except Exception as e:  # lỗi của chính bài thử cũng phải hiện ra, không được coi là đạt
            ghi, dat = f"bài thử lỗi: {type(e).__name__}: {e}"[:200], False
        self.chup(ten_anh + ("" if dat else "-LOI"))
        cu = self.kq.get(cot)
        self.kq[cot] = {"dat": dat and (cu is None or cu["dat"]), "ghi": "; ".join(x for x in (cu["ghi"] if cu else "", ghi) if x)}
        print(f"  {'ĐẠT' if dat else 'LỖI'} {self.ma} · {cot} · {time.time() - bat_dau:.0f}s {ghi}", flush=True)
        return dat

    def dat_game(self, thu_muc: str) -> str:
        nguon = self.rom / self.cf["tep"]
        trong_may = f"{KHO}/{thu_muc}/{self.ma}"
        sh(f"rm -rf /data/local/tmp/ct {trong_may}; mkdir -p {trong_may}")
        adb("push", str(nguon.parent if "/" in self.cf["tep"] else nguon), "/data/local/tmp/ct", check=True)
        sh(f"if [ -d /data/local/tmp/ct ]; then cp -r /data/local/tmp/ct/. {trong_may}/; else cp /data/local/tmp/ct {trong_may}/{nguon.name}; fi")
        chu(f"{DATA}/files")
        return f"{trong_may}/{nguon.name}"

    def mo(self, game: str, giay: int) -> float:
        global MOC
        adb("logcat", "-c")
        MOC = sh("date +'%m-%d %H:%M:%S.000'").strip()
        bat_dau = time.time()
        ten = "Thu-" + self.ma
        if self.kieu == "libretro":
            pad = f"--es pad {self.sys['pad']}" if self.sys.get("pad") else ""
            sh(f"am start -W -n {PKG}/vn.aow.monika.runner.RetroActivity --es core {self.sys['core']} --es game '{game}' "
               f"--es system '{self.sys['name']}' --es system_id {self.ma} --es title {ten} {pad}")
        elif self.kieu == "web":
            sh(f"am start -W -n {PKG}/vn.aow.monika.runner.WebGameActivity --es entry '{game}' --es player {self.cf['player']} --es title {ten}")
        else:
            sh(f"am start -W -n {PKG}/ru.woesss.j2me.installer.MonikaLaunchActivity -a android.intent.action.VIEW -d 'file://{game}' -t application/java-archive")
        while time.time() - bat_dau < giay:
            time.sleep(1.5)
            text = log()
            if s := sap(text):
                raise Hong("sập: " + s)
            for dong in text.splitlines():
                if "MonikaGame: error" in dong or "MonikaGame: no-first-frame" in dong:
                    raise Hong(dong.split("MonikaGame: ", 1)[1][:160])
            if self.kieu == "libretro" and "MonikaGame: loading-dismissed" in text or self.kieu != "libretro" and dang_mo(self.man):
                return time.time() - bat_dau
        raise Hong(f"quá {giay} giây chưa vào game")

    def vao(self, game: str, muon: str, giay: int) -> str:
        lau = self.mo(game, giay)
        if self.cf.get("hinh"):
            het = time.time() + 40
            while len(set(anh().resize((90, 200), 0).crop((8, 15, 82, 75)).getdata())) < 24:
                if time.time() > het:
                    raise Hong("game không vẽ hình")
                time.sleep(1)
        else:
            cho_mau(muon, 60 if self.kieu != "libretro" else 25)
        return f"{lau:.0f} giây"

    def bam(self) -> None:
        """Bấm như người chơi: nút trên tay cầm ảo, bàn phím ảo của game Java, hoặc chạm vào game web."""
        rong, cao = CO_MAN
        if self.kieu == "web":
            return cham(rong // 2, cao * self.cf.get("cham", 50) // 100, 200)
        if self.kieu == "java":
            return cham(rong // 2, cao * 80 // 100, 250)
        n = nut(self.cf["phim"])
        if not n:
            raise Hong(f"không thấy nút {self.cf['phim']} trên tay cầm ảo")
        cham(*n.center, 700)

    def bam_thay(self, muon: str) -> None:
        for lan in range(3):
            self.bam()
            try:
                return cho_mau(muon, 6)
            except Hong:
                if lan == 2:
                    raise

    def bam_hinh(self) -> str:
        truoc = anh()
        for _ in range(4):
            self.bam()
            time.sleep(2)
            if (khac := khac_nhau(truoc, anh())) > 0.03:
                return f"hình đổi {khac:.0%}"
        raise Hong("bấm phím mà hình không đổi")

    def luu_o(self) -> None:
        menu("Lưu ô 1")
        cho_mau("đỏ", 8)

    def tai_o(self) -> None:
        menu("Tải ô 1")
        cho_mau("đỏ", 12)
        self.bam_thay("xanh lá")

    def tay_cam(self) -> str:
        for _ in range(12):
            # Nút dưới của tay cầm = B của GBA. Android 11 nhả phím ngay sau khi nhấn nên một lần bấm dễ lọt giữa hai khung hình: gửi cả loạt.
            sh("input gamepad keyevent --longpress" + " 96" * 20)
            if mau().get("tím", 0) > 0.12:
                return "nhận cả nút B tay cầm"
        raise Hong("tay cầm: nút B không tới game")

    def but(self) -> str:
        h = anh()
        cot = [y for y in range(0, h.height, 4) if loai(h.getpixel((h.width // 2, y))) == "xanh lá"]
        if not cot:
            raise Hong("không thấy màn trên")
        cham(h.width // 2, max(cot) + (max(cot) - min(cot)) // 2, 800)
        cho_mau("xanh lơ", 8)
        return "nhận chạm màn dưới"

    def thoat(self) -> None:
        if self.kieu == "java":
            sh("input keyevent 4")
            n = next((n for _ in range(8) for n in ui.dump().walk() if n.label.startswith("Thoát")), None)
            if not n:
                n = nut("Thoát", 15, keo=True) or nut("Thoát game", 10, keo=True)
            if not n:
                raise Hong("menu game Java không có mục Thoát")
            cham(*n.center)
        else:
            menu("Thoát game")
        het = time.time() + 20
        while time.time() < het:
            if not dang_mo(self.man):
                return
            time.sleep(1)
        raise Hong("bấm Thoát mà game vẫn mở")

    def ghi_cheat(self, game: str) -> None:
        ten = Path(game).name.rpartition(".")[0]
        data = {"attempted": True, "set": "", "list": [{"name": f"ma {i}", "code": c, "enabled": True, "source": "user"} for i, c in enumerate(self.cf["cheat"], 1)]}
        tep = self.out / "cheat.json"
        tep.write_text(json.dumps(data))
        sh(f"mkdir -p {DATA}/files/cheats")
        adb("push", str(tep), f"{DATA}/files/cheats/{ten}-{java_hash(game)}.json", check=True)
        chu(f"{DATA}/files/cheats")

    def chay(self) -> dict:
        print(f"== {self.ma} ({self.sys['name']})", flush=True)
        sh(f"am force-stop {PKG}")
        game = self.dat_game("choi")
        tong = ""
        if self.buoc("Vào game", lambda: self.vao(game, "đỏ", 300), "vao-game"):
            da_luu = self.cf.get("o_luu") and self.buoc("Ô lưu", self.luu_o, "luu-o")
            if self.tuong_tac:
                self.buoc("Bấm phím", lambda: self.bam_thay("xanh lá"), "bam-phim")
                if da_luu and self.kq["Bấm phím"]["dat"]:
                    self.buoc("Ô lưu", self.tai_o, "tai-o")
            elif self.cf.get("hinh"):
                self.buoc("Bấm phím", self.bam_hinh, "bam-phim")
            if self.cf.get("but"):
                self.buoc("Bấm phím", self.but, "cham-man-duoi")
            if self.cf.get("tay_cam"):
                self.buoc("Bấm phím", self.tay_cam, "tay-cam")
            tong += log()
            if not self.buoc("Thoát", self.thoat, "thoat"):
                sh(f"am force-stop {PKG}")
            time.sleep(6)  # cho app và WebView ghi xong save như khi người chơi về Thư viện
            tong += log()
            sh(f"am force-stop {PKG}")
            sau = "xanh dương" if self.tuong_tac and self.cf.get("save", True) else "đỏ"
            self.buoc("Mở lại còn save", lambda: self.vao(game, sau, 120) if sau == "xanh dương" else self.vao(game, sau, 120) + ", không có save", "mo-lai")
        tong += log()
        if self.cf.get("cheat") and self.kq["Vào game"]["dat"]:
            sh(f"am force-stop {PKG}")
            khac = self.dat_game("cheat")
            self.ghi_cheat(khac)
            self.buoc("Cheat", lambda: self.vao(khac, "vàng", 120), "cheat")
            tong += log()
        sh(f"am force-stop {PKG}")
        s = sap(tong)
        self.kq["Không sập"] = {"dat": not s, "ghi": s or ""}
        if not all(b["dat"] for b in self.kq.values()):
            (self.out / f"{self.ma}.log.txt").write_text(tong, encoding="utf-8")
            loc_dong = [d for d in tong.splitlines() if any(k in d for k in ("MonikaGame", "Libretro Core", "AndroidRuntime", "Fatal signal", "DEBUG   :", "libretro", "chromium", "Monika"))]
            print("--- logcat (lọc) ---\n" + "\n".join(d[:240] for d in loc_dong[-50:]) + "\n---", flush=True)
        return {"ten": self.cf.get("ten", self.sys["name"]), "loi": self.sys.get("core") or self.cf.get("player") or "J2ME Loader", "buoc": self.kq}


def chuan_bi(apk: str) -> None:
    global UID, CO_MAN
    adb("root")
    time.sleep(3)
    adb("wait-for-device", timeout=300)
    # Cỡ màn như điện thoại phổ thông; nhỏ hơn máy thật để bộ vẽ phần mềm của máy ảo kịp.
    sh("wm size 720x1600; wm density 280; settings put system screen_off_timeout 1800000; settings put secure show_ime_with_hard_keyboard 0; "
       "settings put secure immersive_mode_confirmations confirmed; "
       # Hộp "Pixel Launcher isn't responding" của máy ảo che mất tay cầm ảo. Game sập vẫn bắt được vì bài thử đọc logcat.
       "settings put global hide_error_dialogs 1; am force-stop com.google.android.apps.nexuslauncher")
    adb("install", "-r", "-g", apk, check=True, timeout=300)
    UID = sh(f"stat -c %u {DATA}").strip()
    CO_MAN = (720, 1600)
    # Không gửi báo lỗi của máy ảo lẫn vào số liệu người chơi thật, và bỏ màn chào.
    sh(f"mkdir -p {DATA}/shared_prefs; echo '<?xml version=\"1.0\" encoding=\"utf-8\"?><map><boolean name=\"auto_send_crash\" value=\"false\" />"
       f"<boolean name=\"onboarding_done\" value=\"true\" /></map>' > {DATA}/shared_prefs/monika.xml")
    chu(f"{DATA}/shared_prefs")
    print("App chạy bằng:", sh(f"dumpsys package {PKG} | grep -m1 primaryCpuAbi").strip(), "· máy ảo:", sh("getprop ro.product.cpu.abilist").strip())


def thu_mot_he(ma: str, a, kq: dict) -> dict:
    """Máy ảo có lúc nghẽn làm hỏng một bước: thử lại đúng một lần từ app trắng và ghi rõ vào bảng. Game sập thì không thử lại."""
    lan1 = MotHe(ma, a.rom, a.out).chay()
    hong = [f"{c}: {b['ghi']}" for c, b in lan1["buoc"].items() if not b["dat"]]
    if not hong or not lan1["buoc"]["Không sập"]["dat"] or not may_ao_song():
        return lan1
    bao = bao_cao_app()
    kq["bao_cao"] += bao
    if bao:
        return lan1
    print(f"== {ma}: thử lại lần 2 từ app trắng", flush=True)
    sh(f"pm clear {PKG}")
    chuan_bi(a.apk)
    lan2 = MotHe(ma, a.rom, a.out).chay()
    if all(b["dat"] for b in lan2["buoc"].values()):
        lan2["lan_dau"] = "; ".join(hong)[:300]
    return lan2


def may_ao_song() -> bool:
    try:
        return "song" in adb("shell", "echo song", timeout=30)
    except subprocess.TimeoutExpired:
        return False


def bao_cao_app() -> list[str]:
    """Mở app như lần sau: app tự lập báo cáo nếu tiến trình game trước đó chết bất thường."""
    sh(f"am start -W -n {PKG}/vn.aow.monika.ui.MainActivity")
    time.sleep(12)
    ra = []
    for tep in sh(f"ls {DATA}/files/diag/reports/*.json 2>/dev/null").split():
        try:
            d = json.loads(sh(f"cat {tep}"))
            ra.append(f"{d.get('component')}: {d.get('kind')} {str(d.get('reason') or d.get('message') or '')[:120]} (bước {(d.get('session') or {}).get('stage')})")
        except ValueError:
            ra.append(tep)
    return ra


def main() -> int:
    global CONFIG, IN_ANH
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--apk", required=True)
    p.add_argument("--rom", type=Path, required=True)
    p.add_argument("--out", type=Path, required=True)
    p.add_argument("--nhom", default="")
    p.add_argument("--he", default="")
    p.add_argument("--in-anh", action="store_true", help="in ảnh thu nhỏ vào log")
    a = p.parse_args()
    IN_ANH = a.in_anh
    CONFIG = json.loads((GOC / "config/monika-config.json").read_text(encoding="utf-8"))
    a.out.mkdir(parents=True, exist_ok=True)
    chon = [h for h, c in HE.items() if (not a.nhom or c["nhom"] == a.nhom) and (not a.he or h in a.he.replace(" ", "").split(","))]
    if not chon:
        print("Nhóm này không có hệ nào cần thử")
        return 0
    chuan_bi(a.apk)
    kq = {"nen": f"Android {sh('getprop ro.build.version.release').strip()}", "he": {}, "bao_cao": []}
    api = int(sh("getprop ro.build.version.sdk").strip())
    for ma in chon:
        if ly_do := HE[ma].get("bo", {}).get(api):
            print(f"== {ma}: không thử trên máy này, {ly_do}")
            sys_ma = next(s for s in CONFIG["systems"] if s["id"] == ma)
            kq["he"][ma] = {"ten": sys_ma["name"], "loi": sys_ma.get("core") or HE[ma].get("player", ""), "bo": ly_do, "buoc": {}}
            continue
        if not (a.rom / HE[ma]["tep"]).is_file():
            kq["he"][ma] = {"ten": ma, "loi": "", "buoc": {"Vào game": {"dat": False, "ghi": "thiếu game thử"}}}
            continue
        try:
            kq["he"][ma] = thu_mot_he(ma, a, kq)
        except Exception as e:
            kq["he"][ma] = {"ten": ma, "loi": "", "buoc": {"Vào game": {"dat": False, "ghi": f"bài thử lỗi: {type(e).__name__}: {e}"[:200]}}}
        (a.out / "ket-qua.json").write_text(json.dumps(kq, ensure_ascii=False, indent=1), encoding="utf-8")
        if not may_ao_song():
            # Máy ảo chết hẳn: in tình trạng máy chủ để biết vì sao, các hệ sau không thử được nữa.
            subprocess.run("echo '--- máy ảo chết'; free -m; ps -eo pid,stat,rss,etime,args --sort=-rss | head -8 | cut -c1-200; sudo dmesg | tail -15", shell=True)
            for sau in chon[chon.index(ma) + 1:]:
                kq["he"][sau] = {"ten": sau, "loi": "", "buoc": {"Vào game": {"dat": False, "ghi": f"máy ảo đã chết khi thử {ma}"}}}
            (a.out / "ket-qua.json").write_text(json.dumps(kq, ensure_ascii=False, indent=1), encoding="utf-8")
            return 2
    kq["bao_cao"] += bao_cao_app()
    for b in kq["bao_cao"]:
        print("App tự ghi báo cáo lỗi:", b)
    (a.out / "ket-qua.json").write_text(json.dumps(kq, ensure_ascii=False, indent=1), encoding="utf-8")
    hong = [f"{m}/{c}" for m, h in kq["he"].items() for c, b in h["buoc"].items() if not b["dat"]]
    print(f"{kq['nen']}: {len(kq['he'])} hệ, {len(hong)} bước lỗi: {', '.join(hong)}")
    return 1 if hong or kq["bao_cao"] else 0


if __name__ == "__main__":
    sys.exit(main())
