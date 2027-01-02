#!/usr/bin/env python3
"""Dùng app Monika như một người chơi trên máy ảo Android đang bật (workflow dung-thu.yml): bấm từng thao tác, chụp từng màn.

  dung-thu.py <cách> nhãn=app.apk [--rom thư-mục] [--ra thư-mục]
  cách: doc (dọc, nền sáng) · toi (dọc, nền tối) · chu (chữ 150%) · ngang · taycam

Mỗi màn để lại ba thứ trong log, để đọc được cả khi không tải được artifact:
  - ảnh thu nhỏ (dòng "ANH", ghép lại bằng `ci-giao-dien.py ghep-anh <log> <thư mục>`);
  - dòng "BUOC <tên> {json}": số chạm, giây chờ, bước có đạt không;
  - dòng "SOI <tên> {json}": nút nhỏ hơn 48dp, chữ tương phản dưới 4,5:1, đo từ chính ảnh chụp.
Nhận xét đẹp xấu vẫn phải nhìn ảnh; số đo chỉ để chỉ chỗ cần nhìn. Game là tệp tự viết (choi-thu-rom.py), không có game thật.
"""
from __future__ import annotations

import argparse
import base64
import collections
import importlib.util
import io
import json
import re
import sys
import time
import zipfile
from pathlib import Path

GOC = Path(__file__).resolve().parents[1]


def _nap(ten: str, tep: str):
    spec = importlib.util.spec_from_file_location(ten, GOC / "scripts" / tep)
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


ui = _nap("ci_giao_dien", "ci-giao-dien.py")
adb, sh = ui.adb, ui.sh
PKG, MAIN = ui.PKG, ui.MAIN
KHO = "/sdcard/Download/Game cua toi"
CAO_ANH = 1280


# ---------- Game mẫu ----------

def dat_game(rom: Path) -> None:
    """Thư mục game như máy người chơi: nhiều hệ, tên dài ngắn khác nhau, có tệp nén, tệp hỏng và tài liệu."""
    day = Path("dung-thu-game")
    day.mkdir(exist_ok=True)

    def ghi(ten: str, data: bytes) -> None:
        (day / ten).parent.mkdir(parents=True, exist_ok=True)
        (day / ten).write_bytes(data)

    lay = lambda ten: (rom / ten).read_bytes()
    ghi("Cuoc phieu luu cua Cao Nho (Việt hóa).gba", lay("gba.gba"))
    ghi("Thung lung trang - Ban Viet hoa day du phan mot.nds", lay("nds.nds"))
    ghi("Duong dua dem.iso", lay("psp.iso"))
    # App bỏ qua tệp dưới 8 KB khi dò máy; game thật luôn lớn hơn, nên độn game mẫu cho đủ cỡ.
    don = bytes((i * 197 + i // 251) % 256 for i in range(12 * 1024))
    jar = io.BytesIO(lay("java.jar"))
    with zipfile.ZipFile(jar, "a", zipfile.ZIP_STORED) as z:
        z.writestr("don.bin", don)
    ghi("Ninja 2010.jar", jar.getvalue())
    ghi("Ban bong.swf", lay("flash.swf") + don)
    ghi("Rung xanh.nes", lay("nes.nes"))
    ghi("Kiem khach bien Dong.sfc", lay("snes.sfc"))
    ghi("Nhim chay nhanh.md", lay("genesis.md"))
    ghi("Bong da duong pho.gbc", lay("gbc.gbc"))
    ghi("Xe tang sa mac.cue", lay("ps1/game.cue"))
    ghi("game.bin", lay("ps1/game.bin"))
    for ten in ("Vuon rau cua Min", "Thi tran trong suong", "Dao giau vang", "Ky si cuoi cung"):
        ghi(f"{ten}.gba", ui.gba_rom(ten[:12].upper()))
    ghi("Game hong.nds", bytes(range(256)) * 400)
    nen = io.BytesIO()
    with zipfile.ZipFile(nen, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("Lau dai bay.gba", ui.gba_rom("LAU DAI BAY"))
    (day / "nen").mkdir(exist_ok=True)
    Path("Lau dai bay.zip").write_bytes(nen.getvalue())
    Path("Huong dan choi.txt").write_text("Hướng dẫn chơi\n\n1. Bấm Chơi.\n2. Bấm Menu để lưu.\n", encoding="utf-8")
    goc = ui.gba_rom("LAU DAI BAY")
    # Bản vá IPS một byte, đúng kiểu người chơi tải về.
    Path("Ban va Viet hoa.ips").write_bytes(b"PATCH" + (0xA0).to_bytes(3, "big") + (1).to_bytes(2, "big") + b"V" + b"EOF")
    assert len(goc) == 32 * 1024
    sh(f'rm -rf "{KHO}" "/sdcard/Download/AowVN Monika" /sdcard/Download/*.zip /sdcard/Download/*.txt /sdcard/Download/*.ips')
    adb("push", str(day) + "/.", KHO, check=True)
    for tep in ("Lau dai bay.zip", "Huong dan choi.txt", "Ban va Viet hoa.ips"):
        adb("push", tep, f"/sdcard/Download/{tep}", check=True)
    sh("content call --method scan_volume --uri content://media --arg external_primary")


# ---------- Soi màn ----------

def _sang(c) -> float:
    k = [v / 255 for v in c]
    k = [v / 12.92 if v <= 0.03928 else ((v + 0.055) / 1.055) ** 2.4 for v in k]
    return 0.2126 * k[0] + 0.7152 * k[1] + 0.0722 * k[2]


def tuong_phan(anh, hop) -> float | None:
    """Tương phản của chữ trong hộp: màu nền là màu gặp nhiều nhất, màu chữ là màu lệch nền nhất còn đủ điểm ảnh."""
    x0, y0, x1, y1 = hop
    if x1 - x0 < 6 or y1 - y0 < 6:
        return None
    o = anh.crop((max(x0, 0), max(y0, 0), min(x1, anh.width), min(y1, anh.height)))
    dem = collections.Counter(tuple(v // 12 * 12 + 6 for v in p) for p in o.getdata())
    tong = sum(dem.values())
    if not tong:
        return None
    nen = _sang(dem.most_common(1)[0][0])
    tot = 1.0
    for mau, n in dem.items():
        if n >= max(4, tong * 0.006):
            s = _sang(mau)
            a, b = max(s, nen), min(s, nen)
            tot = max(tot, (a + 0.05) / (b + 0.05))
    return round(tot, 2)


def soi(goc, anh, mat_do: float) -> dict:
    dp = lambda px: round(px / mat_do)
    nho, mo = [], []
    rong, cao = anh.size
    for n in goc.walk():
        x0, y0, x1, y1 = n.box
        if x1 <= x0 or y1 <= y0 or n.a.get("package") not in (PKG, None):
            continue
        tron = x0 > 0 and x1 < rong and y0 > 0 and y1 < cao
        if n.a.get("clickable") == "true" and tron and min(dp(x1 - x0), dp(y1 - y0)) < 48:
            nho.append([n.words[:40], dp(x1 - x0), dp(y1 - y0)])
        if n.a.get("text") and tron:
            t = tuong_phan(anh, n.box)
            if t is not None and t < 4.5:
                mo.append([n.a["text"][:40], t])
    return {"nho": nho, "mo": mo}


class Ket(Exception):
    pass


class NguoiChoi:
    def __init__(self, nhan: str, cach: str, ra: Path):
        self.nhan, self.cach, self.ra = nhan, cach, ra
        self.so = self.cham = 0
        self.mat_do = 2.625
        self.bang: list[dict] = []
        self.pad = None
        self.giu_ngang = False

    # ---- Nhìn ----

    def chup(self, ten: str, soi_man: bool = True) -> None:
        from PIL import Image
        self.so += 1
        ten = f"{self.nhan}-{self.cach}-{self.so:02d}-{ten}"
        try:
            anh = Image.open(io.BytesIO(adb("exec-out", "screencap", "-p", binary=True))).convert("RGB")
        except Exception as e:  # ảnh hỏng không được làm hỏng cả lượt
            print(f"không chụp được {ten}: {e}", flush=True)
            return
        if soi_man:
            print(f"SOI {ten} {json.dumps(soi(ui.dump(), anh, self.mat_do), ensure_ascii=False)}", flush=True)
        anh.save(self.ra / f"{ten}.png")
        nho = anh.copy()
        nho.thumbnail((CAO_ANH, CAO_ANH))
        out = io.BytesIO()
        nho.save(out, "WEBP", quality=72, method=6)
        text = base64.b64encode(out.getvalue()).decode()
        for i in range(0, len(text), 6000):
            print(f"ANH {ten} {i // 6000} {text[i:i + 6000]}")
        print(f"ANH-HET {ten} {(len(text) + 5999) // 6000}", flush=True)

    def thay(self, mau: str, giay: float = 12):
        return ui.wait(mau, giay)

    def tim(self, mau: str, giay: float = 12, cuon: int = 0, sau_cung: bool = False):
        """Tìm chữ trên màn; [cuon]: số lần vuốt lên để tìm trong danh sách dài."""
        for lan in range(cuon + 1):
            het = time.time() + (giay if lan == 0 else 1)
            while True:
                hits = [n for n in ui.dump().walk() if n.label and re.search(mau, n.label, re.I) and n.box[2] > n.box[0] and n.box[3] > n.box[1]]
                if hits:
                    return hits[-1] if sau_cung else min(hits, key=lambda n: len(n.label))
                if cho := ui.find(ui.dump(), "isn't responding"):
                    print("máy ảo báo treo: " + cho.label, flush=True)
                    if "Monika" not in cho.label:  # Monika treo thật thì để nguyên cho ảnh ghi lại
                        if n := ui.find(ui.dump(), "^Wait$"):
                            sh("input tap %d %d" % n.center)
                            time.sleep(1)
                            continue
                if time.time() > het:
                    break
                time.sleep(0.4)
            if lan < cuon:
                self.vuot()
        raise Ket(f"không thấy “{mau}”")

    # ---- Bấm ----

    def bam(self, mau: str, giay: float = 12, cuon: int = 0, sau_cung: bool = False, lau: int = 0) -> None:
        n = self.tim(mau, giay, cuon, sau_cung)
        x, y = n.center
        sh(f"input swipe {x} {y} {x} {y} {lau}" if lau else f"input tap {x} {y}")
        self.cham += 1
        time.sleep(1.2)

    def vuot(self, len_tren: bool = True, phan: float = 0.45) -> None:
        w, h = ui.screen_size()
        a, b = int(h * 0.75), int(h * (0.75 - phan))
        if not len_tren:
            a, b = b, a
        x = w // 2 if h > w else w * 4 // 5  # màn ngang: bảng lọc và menu nằm bên phải
        sh(f"input swipe {x} {a} {x} {b} 450")
        time.sleep(1.0)

    def lui(self) -> None:
        sh("input keyevent 4")
        self.cham += 1
        time.sleep(1.2)

    def buoc(self, ten: str, viec, anh: bool = True) -> bool:
        cham, moc = self.cham, time.time()
        try:
            viec()
            loi = ""
        except Ket as e:
            loi = str(e)
        except Exception as e:  # lỗi của bài thử: ghi rõ rồi đi tiếp
            loi = f"bài thử lỗi: {type(e).__name__}: {e}"[:200]
        giay = round(time.time() - moc, 1)
        if anh or loi:
            self.chup(ten + ("-KET" if loi else ""))
        dong = {"ten": ten, "cham": self.cham - cham, "giay": giay, "loi": loi}
        self.bang.append(dong)
        print(f"BUOC {self.nhan}-{self.cach} {json.dumps(dong, ensure_ascii=False)}", flush=True)
        if loi:
            print("  chữ trên màn: " + " | ".join(n.label for n in ui.dump().walk() if n.label)[:900], flush=True)
        return not loi

    # ---- Chuyển màn ----

    def mo_app(self, them: str = "") -> None:
        sh(f"am start -W -n {MAIN} {them}")
        time.sleep(4)
        if self.giu_ngang:
            w, h = ui.screen_size()
            if w < h:  # màn hệ thống hoặc game dọc vừa qua làm máy ảo quay về dọc
                ui.make_landscape()

    def ve_thu_vien(self) -> None:
        sh(f"am force-stop {PKG}")
        self.mo_app("--ez open_library true")
        self.tim("^Chơi$|Chưa có game", 30)
        time.sleep(2)


def vao_game(giay: int = 240) -> None:
    het = time.time() + giay
    while time.time() < het:
        log = adb("logcat", "-d")
        if "MonikaGame: loading-dismissed" in log:
            time.sleep(2.5)
            return
        if m := re.search(r"FATAL EXCEPTION.*|Fatal signal.*|MonikaGame: error.*", log):
            raise Ket("game không vào được: " + m[0][:150])
        time.sleep(2)
    raise Ket(f"quá {giay} giây chưa vào game")


def chon_tep(p: NguoiChoi, ten: str) -> None:
    """Trình chọn tệp của Android (không phải màn của Monika)."""
    time.sleep(2.5)
    if not ui.find(ui.dump(), re.escape(ten)):
        if ui.find(ui.dump(), "^Show roots$"):
            p.bam("^Show roots$")
            p.bam("^Downloads$", sau_cung=True)
            time.sleep(2)
    p.bam("^" + re.escape(ten) + "$", 10, cuon=3)
    time.sleep(2)


# ---------- Hành trình ----------

def lan_dau(p: NguoiChoi, ngang: bool) -> None:
    def mo():
        p.mo_app()
        p.tim("Tìm game trong máy", 60)
        if ngang:
            ui.make_landscape()
            p.giu_ngang = True
            time.sleep(2)
    p.buoc("chao", mo)
    p.buoc("chao-cuon", lambda: p.vuot())

    def tim():
        p.bam("^Tìm game trong máy$", cuon=3)
        p.bam("Allow access|Cho phép", 20)
    p.buoc("trang-quyen-android", tim)

    def ve():
        p.lui()
        p.tim("game sẵn sàng", 60)
    p.buoc("thay-game", ve)
    p.buoc("thay-game-cuon", lambda: p.vuot())
    p.buoc("vao-thu-vien", lambda: (p.vuot(False), p.bam("^Vào Thư viện$", 5, cuon=6), p.tim("^Chơi$", 30), time.sleep(4)))


def thu_vien(p: NguoiChoi) -> None:
    for i in (1, 2):
        p.buoc(f"thu-vien-cuon-{i}", lambda: p.vuot())
    p.buoc("loc", lambda: (p.ve_thu_vien(), p.bam("^Lọc và sắp xếp$")))
    p.buoc("loc-ten-az", lambda: (p.bam("A.*Z|Tên", cuon=2), p.bam("^Xem .*game$", cuon=2)))
    p.buoc("loc-go", lambda: p.bam("^Xếp: ") , anh=False)
    p.buoc("theo-he-may", lambda: p.bam("^(Theo h|H)ệ máy"))
    p.buoc("theo-he-may-chon", lambda: p.bam("Game Boy Advance|GBA"))
    p.buoc("go-tim", lambda: (p.ve_thu_vien(), p.bam("^Tìm game trong máy$"), sh("input text rung"), time.sleep(2)))
    p.buoc("go-tim-khong-co", lambda: (sh("input text xyz"), time.sleep(2)))
    p.buoc("muc-doc", lambda: (p.ve_thu_vien(), p.bam("^Đọc$")))
    p.buoc("muc-tep", lambda: (p.bam("^Tệp$"), time.sleep(2)))
    p.buoc("menu-thu-vien", lambda: (p.bam("^Chơi$", sau_cung=False), p.bam("^Menu thư viện$")))
    p.buoc("dong-menu", lambda: p.lui(), anh=False)


def trang_game(p: NguoiChoi) -> None:
    p.buoc("menu-game", lambda: (p.ve_thu_vien(), p.bam("^Menu game$", cuon=1)))
    p.buoc("menu-game-cuon", lambda: p.vuot(phan=0.3))
    p.buoc("trang-game", lambda: (p.ve_thu_vien(), p.bam("^Mở trang game", cuon=1), time.sleep(2)))
    p.buoc("trang-game-cuon", lambda: p.vuot())
    p.buoc("xoa-game", lambda: (p.vuot(False), p.bam("^Xóa$|^Ẩn", cuon=1)))
    p.buoc("xoa-game-huy", lambda: p.bam("^Hủy$"), anh=False)


def them_game(p: NguoiChoi) -> None:
    p.buoc("them", lambda: (p.ve_thu_vien(), p.bam(r"Thêm$")))
    p.buoc("chon-tep-android", lambda: (p.bam("Thêm file từ máy|Chọn tệp"), time.sleep(3)))
    p.buoc("them-zip", lambda: (chon_tep(p, "Lau dai bay.zip"), time.sleep(0.5)))
    p.buoc("them-zip-xong", lambda: (time.sleep(5), p.tim("Lau dai bay", 20, cuon=3)))


def va_viet_hoa(p: NguoiChoi) -> None:
    def mo():
        p.ve_thu_vien()
        p.bam("^Tìm game trong máy$")
        sh("input text lau")
        time.sleep(2)
        p.lui()
        p.bam("^Menu game$", cuon=1)
        p.bam("Vá Việt hóa|Việt hóa", cuon=2)
        chon_tep(p, "Ban va Viet hoa.ips")
    p.buoc("va-viet-hoa", mo)
    p.buoc("va-viet-hoa-xong", lambda: time.sleep(4))


def choi(p: NguoiChoi, tim: str, ten: str, day_du: bool) -> None:
    def mo():
        p.ve_thu_vien()
        p.bam("^Tìm game trong máy$")
        sh(f"input text {tim}")
        time.sleep(1.5)
        p.lui()
        adb("logcat", "-c")
        hits = [n for n in ui.dump().walk() if n.label == "Chơi"]
        if not hits:
            raise Ket("không có nút Chơi")
        # Nút Chơi thấp nhất: nút trên ô game, không phải thẻ mục "Chơi" ở đầu trang.
        x, y = max(hits, key=lambda n: n.box[1]).center
        sh(f"input tap {x} {y}")
        p.cham += 1
        time.sleep(1.5)
    if not p.buoc(f"{ten}-dang-mo", mo):
        return
    if p.nhan and ui.find(ui.dump(), "thử nghiệm|Thử nghiệm"):
        p.buoc(f"{ten}-thu-nghiem", lambda: p.bam("^Vẫn chơi|^Chơi thử|^Tiếp tục|^Chơi$", sau_cung=True))
    if not p.buoc(f"{ten}-trong-game", vao_game):
        return
    if day_du:
        p.buoc(f"{ten}-sau-5-giay", lambda: time.sleep(5))
    p.buoc(f"{ten}-menu", lambda: (p.lui(), time.sleep(0.5)))
    if day_du:
        p.buoc(f"{ten}-menu-cuon", lambda: p.vuot(phan=0.25))
        p.buoc(f"{ten}-luu", lambda: p.bam("^Lưu ô 1$", cuon=1))
        p.buoc(f"{ten}-menu-da-luu", lambda: (time.sleep(2), p.lui()))
        p.buoc(f"{ten}-tai", lambda: p.bam("^Tải ô 1$", cuon=1))
        p.buoc(f"{ten}-tuy-chon", lambda: (time.sleep(2), p.lui(), p.bam("^Tùy chọn giả lập$", cuon=2)))
        p.buoc(f"{ten}-cheat", lambda: (p.lui(), p.lui(), p.bam("^Mã cheat$", cuon=3)))
        p.buoc(f"{ten}-sua-phim", lambda: (p.lui(), time.sleep(1), p.lui(), p.bam("^Giao diện phím$", cuon=3)))
        p.buoc(f"{ten}-sua-phim-thoat", lambda: (p.lui(), time.sleep(1)))
        p.buoc(f"{ten}-menu-cuoi", lambda: None if ui.find(ui.dump(), "^Thoát game$") else p.lui(), anh=False)
    p.buoc(f"{ten}-thoat", lambda: (p.bam("^Thoát game$", cuon=3), time.sleep(4)))


def tuy_chon(p: NguoiChoi, tim: str, ten: str) -> None:
    """Mở bảng tùy chọn giả lập của một hệ rồi cuộn tới hết, in mọi chữ ra log để dò chỗ còn tiếng Anh."""
    vao = lambda: (p.ve_thu_vien(), p.bam("^Tìm game trong máy$"), sh(f"input text {tim}"), time.sleep(1.5), p.lui())
    def mo():
        vao()
        hits = [n for n in ui.dump().walk() if n.label == "Chơi"]
        if not hits:
            raise Ket("không có nút Chơi")
        x, y = max(hits, key=lambda n: n.box[1]).center
        adb("logcat", "-c")  # dòng báo vào game của hệ trước còn đó thì bài thử bấm lui lúc game đang nạp
        sh(f"input tap {x} {y}")
        time.sleep(1.5)
        if ui.find(ui.dump(), "thử nghiệm|Thử nghiệm"):
            p.bam("^Vẫn chơi|^Chơi thử|^Tiếp tục|^Chơi$", sau_cung=True)
        vao_game()
    if not p.buoc(f"{ten}-trong-game", mo, anh=False):
        return
    if not p.buoc(f"{ten}-tuy-chon-1", lambda: (p.lui(), p.bam("^Tùy chọn giả lập$", cuon=3), time.sleep(1))):
        return
    chu: list[str] = []
    for trang in range(2, 60):
        moi = [n.label for n in ui.dump().walk() if n.label and n.label not in chu]
        if not moi:
            break
        chu += moi
        p.buoc(f"{ten}-tuy-chon-{trang}", lambda: p.vuot(phan=0.4), anh=trang <= 5)
    print(f"TUYCHON {ten} {json.dumps(chu, ensure_ascii=False)}", flush=True)


def game_khac(p: NguoiChoi) -> None:
    """Game Java và Flash: màn chơi riêng, không phải lớp phủ libretro."""
    for tim, ten in (("ninja", "java"), ("ban%sbong.swf", "flash")):
        def mo(tim=tim):
            p.ve_thu_vien()
            p.bam("^Tìm game trong máy$")
            sh(f"input text {tim.split('.')[0]}")
            time.sleep(1.5)
            p.lui()
            hits = [n for n in ui.dump().walk() if n.label == "Chơi"]
            x, y = max(hits, key=lambda n: n.box[1]).center
            sh(f"input tap {x} {y}")
            p.cham += 1
            time.sleep(12)
        p.buoc(f"{ten}-trong-game", mo)
        p.buoc(f"{ten}-menu", lambda: p.lui())
        sh(f"am force-stop {PKG}")


def gap_loi(p: NguoiChoi) -> None:
    def hong():
        p.ve_thu_vien()
        p.bam("^Tìm game trong máy$")
        sh("input text hong")
        time.sleep(1.5)
        p.lui()
        hits = [n for n in ui.dump().walk() if n.label in ("Chơi", "Giải nén")]
        x, y = max(hits, key=lambda n: n.box[1]).center
        sh(f"input tap {x} {y}")
        p.cham += 1
        time.sleep(15)
    p.buoc("loi-game-hong", hong)

    def sap():
        p.ve_thu_vien()
        adb("logcat", "-c")
        p.bam("^Chơi tiếp$|^Tiếp tục chơi$", cuon=1)
        vao_game(120)
        pid = next((d.split()[1] for d in sh("ps -A").splitlines() if d.endswith(f"{PKG}:game")), None)
        if not pid:
            raise Ket("không thấy tiến trình game")
        sh(f"kill -11 {pid}")
        time.sleep(4)
        sh(f"am force-stop {PKG}")
        p.mo_app()
        time.sleep(6)
    p.buoc("loi-game-sap", sap)
    p.buoc("loi-game-sap-dong", lambda: p.bam("^Để sau$|^Đóng$|^Bỏ qua$"), anh=False)

    def mat_mang():
        sh("svc wifi disable; svc data disable")
        sh(f"am force-stop {PKG}; rm -rf /data/data/{PKG}/cache")
        p.mo_app()
        time.sleep(4)
        p.bam("^Game$")
        time.sleep(6)
    p.buoc("loi-mat-mang", mat_mang)
    sh("svc wifi enable; svc data enable")


def phan_con_lai(p: NguoiChoi) -> None:
    def nha():
        sh(f"am force-stop {PKG}")
        time.sleep(4)
        p.mo_app()
        time.sleep(10)
    p.buoc("trang-chu", nha)
    if ui.find(ui.dump(), "^Bật bài viết$"):
        def bat():
            p.vuot(phan=0.3)  # menu nổi đang che nút
            p.bam("^Bật bài viết$")
            time.sleep(2)
            if n := ui.find(ui.dump(), "^Allow$|^Cho phép$"):
                sh("input tap %d %d" % n.center)
            time.sleep(10)
        p.buoc("trang-chu-co-bai", bat)
    for i in (1, 2, 3):
        p.buoc(f"trang-chu-cuon-{i}", lambda: p.vuot())
    p.buoc("tab-game", lambda: (p.bam("^Game$"), time.sleep(4)))
    p.buoc("bai-viet", lambda: _mo_bai(p))
    p.buoc("bai-viet-cuon", lambda: p.vuot())
    p.buoc("tab-tim", lambda: (p.lui(), p.bam("^Tìm kiếm$"), time.sleep(2)))
    def dong_ban_phim():
        if "mInputShown=true" in sh("dumpsys input_method"):  # bàn phím che menu nổi
            p.lui()
    p.buoc("menu-app", lambda: (dong_ban_phim(), p.bam("^Menu$")))
    p.buoc("tai-xuong", lambda: p.bam("^Tải xuống$"))
    p.buoc("cai-dat", lambda: (p.bam("^Menu$"), p.bam("^Cài đặt$"), time.sleep(1)))
    p.buoc("cai-dat-tay-cam", lambda: p.bam("^Tay cầm ảo$", cuon=2))
    p.buoc("cai-dat-cuon", lambda: p.vuot())
    p.buoc("cai-dat-hieu-nang", lambda: p.bam("^Hiệu năng giả lập$", cuon=3))
    p.buoc("cai-dat-cuoi", lambda: [p.vuot(phan=0.6) for _ in range(4)])


def _mo_bai(p: NguoiChoi) -> None:
    w, h = ui.screen_size()
    sh(f"input tap {w // 4} {h * 55 // 100}")
    p.cham += 1
    time.sleep(6)


def tay_cam(p: NguoiChoi) -> None:
    pad = ui.Pad()
    try:
        def nhan(*phim):
            for k in phim:
                pad.press(k)
                p.cham += 1
            time.sleep(1)
        p.buoc("tc-thu-vien", lambda: (p.ve_thu_vien(), nhan(pad.DOWN)))
        p.buoc("tc-xuong", lambda: nhan(pad.DOWN, pad.DOWN))
        p.buoc("tc-xuong-nua", lambda: nhan(pad.DOWN, pad.DOWN, pad.RIGHT))
        p.buoc("tc-mo-trang", lambda: nhan(pad.A))
        p.buoc("tc-trang-di", lambda: nhan(pad.DOWN, pad.RIGHT))
        p.buoc("tc-lui", lambda: nhan(pad.B))
        p.buoc("tc-trai-menu", lambda: nhan(pad.LEFT, pad.LEFT, pad.LEFT))
        p.buoc("tc-choi-tiep", lambda: (p.ve_thu_vien(), adb("logcat", "-c"), nhan(pad.DOWN, pad.A)))
    finally:
        pad.close()


def may_moi(apk: str, cach: str) -> None:
    sh(f"pm uninstall {PKG}")
    adb("install", "-r", apk, check=True, timeout=400)
    sh("settings put system font_scale %s" % ("1.5" if cach == "chu" else "1.0"))
    sh("cmd uimode night %s" % ("yes" if cach == "toi" else "no"))
    ui.lock_rotation(False)
    # Máy ảo chậm hay hiện "Pixel Launcher isn't responding" đè lên app; hộp này không phải của Monika.
    sh("settings put global hide_error_dialogs 1")
    time.sleep(3)


def chay(nhan: str, apk: str, cach: str, rom: Path, ra: Path) -> list[dict]:
    may_moi(apk, cach)
    dat_game(rom)
    p = NguoiChoi(nhan, cach, ra)
    m = re.findall(r"density: (\d+)", sh("wm density"))
    p.mat_do = int(m[-1]) / 160 if m else 2.625
    print("màn", ui.screen_size(), "mật độ", p.mat_do)
    lan_dau(p, cach == "ngang")
    if cach == "taycam":
        ui.make_landscape()
        p.giu_ngang = True
        tay_cam(p)
        return p.bang
    if cach == "tuychon":
        for tim, ten in (("cuoc", "gba"), ("duong%sdua", "psp"), ("thung", "nds"), ("xe%stang", "ps1")):
            tuy_chon(p, tim, ten)
        return p.bang
    thu_vien(p)
    trang_game(p)
    them_game(p)
    if cach in ("doc", "ngang"):
        va_viet_hoa(p)
    choi(p, "cuoc", "gba", day_du=cach in ("doc", "ngang"))
    p.buoc("thu-vien-sau-choi", p.ve_thu_vien)
    if cach in ("doc", "ngang"):
        choi(p, "duong%sdua", "psp", day_du=False)
        choi(p, "thung", "nds", day_du=False)
    if cach == "doc":
        game_khac(p)
        gap_loi(p)
    phan_con_lai(p)
    return p.bang


def main() -> int:
    a = argparse.ArgumentParser()
    a.add_argument("cach", choices=["doc", "toi", "chu", "ngang", "taycam", "tuychon"])
    a.add_argument("apk", nargs="+")
    a.add_argument("--rom", type=Path, default=Path("ra/rom"))
    a.add_argument("--ra", type=Path, default=Path("anh"))
    a = a.parse_args()
    a.ra.mkdir(parents=True, exist_ok=True)
    adb("root")
    time.sleep(3)
    adb("wait-for-device")
    sh("settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global hide_error_dialogs 1; "
       "settings put system screen_off_timeout 1800000; settings put secure immersive_mode_confirmations confirmed; "
       "settings put secure show_ime_with_hard_keyboard 1")
    hong = 0
    for t in a.apk:
        nhan, apk = t.split("=", 1)
        if not Path(apk).is_file():
            continue
        bang = chay(nhan, apk, a.cach, a.rom, a.ra)
        ui.note("| Bản | Cách | Bước | Chạm | Giây | Kết quả |")
        ui.note("|---|---|---|---|---|---|")
        for d in bang:
            ui.note(f"| {nhan} | {a.cach} | {d['ten']} | {d['cham']} | {d['giay']} | {d['loi'] or 'Đạt'} |")
        hong += sum(1 for d in bang if d["loi"])
    print("bước kẹt:", hong)
    return 0


if __name__ == "__main__":
    sys.exit(main())
