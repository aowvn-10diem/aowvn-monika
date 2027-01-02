#!/usr/bin/env python3
"""Chạy game Java tự viết bằng tệp .exe của Monika, đúng đường mở game của Thư viện (V216): hình, phím, tay cầm, save, báo lỗi và
rào an toàn. Cần Pillow, JDK 21.

    kiem-java.py <thư mục ra> <thư mục tài nguyên của Monika> <lệnh mở Monika...>

Chạy sau dung-freej2me.py và sau khi đóng gói: gói phải có sẵn đúng trình chạy vừa dựng. Game xấu được chạy ba lần: KHÔNG rào (đối chứng, để
biết các cách tấn công là thật), có rào từ vị trí của game, và có rào từ vị trí của trình chạy đã bị chiếm.
"""
import importlib.util
import os
import shutil
import socket
import subprocess
import sys
import threading
import time
from pathlib import Path

from PIL import ImageChops, ImageGrab

O_DAY = Path(__file__).resolve().parent
spec = importlib.util.spec_from_file_location("dung", O_DAY / "dung-freej2me.py")
dung = importlib.util.module_from_spec(spec)
spec.loader.exec_module(dung)

RUNNER = O_DAY.parent / "build" / "java" / "freej2me.jar"
MAU = [(0xF0, 0x70, 0x10), (0x10, 0xB0, 0xF0)]  # màu lần mở thứ nhất, thứ hai trong MauRms.java
# Không rào mà những cách này không lọt thì bài kiểm hỏng, không phải rào tốt.
PHAI_LOT = {"đọc tệp ngoài", "đọc tệp ngoài qua nio", "đọc bằng đường lùi", "đọc qua FileConnection", "ghi tệp ngoài", "xóa tệp ngoài",
            "dời tệp của mình ra ngoài", "để lại .dll", "mở chương trình", "nạp mã máy", "nối socket", "nối HTTP", "mở cổng chờ",
            "nhờ luồng giao diện", "lớp tự phong toàn quyền"}

DU_LIEU = "AowVN Monika PC"
# Mã phím của Java: hàng số 0 đến 9, bốn mũi tên, Enter, Q, W, E, R. Bên phải là mã mà game J2ME nhận.
PHIM = {**{48 + n: 48 + n for n in range(10)}, 38: -1, 40: -2, 37: -3, 39: -4, 10: -5, 81: -6, 87: -7, 69: 42, 82: 35}
TAY_CAM = {-1, -2, -3, -4, -5, -6, -7, 42, 35, *b"13790"}
ESC = "27"

loi: list[str] = []


def sai(ly_do: str) -> None:
    print(f"  SAI: {ly_do}")
    loi.append(ly_do)


class May:
    """Máy chủ nhỏ trên chính máy này, đếm số kết nối tới."""

    def __init__(self) -> None:
        self.dem = 0
        self.s = socket.create_server(("127.0.0.1", 0))
        self.cong = self.s.getsockname()[1]
        threading.Thread(target=self.nghe, daemon=True).start()

    def nghe(self) -> None:
        while True:
            c, _ = self.s.accept()
            self.dem += 1
            try:
                c.settimeout(1)
                if c.recv(1000):
                    c.sendall(b"HTTP/1.0 200 OK\r\nContent-Length: 2\r\n\r\nok")
            except OSError:
                pass
            c.close()


def midlet(jar: Path, lop: dict[str, Path], ten: str, them: str = "") -> None:
    dung.dong_jar(jar, lop, f"MIDlet-1: {ten},,{ten}\nMIDlet-Name: {ten}\nMIDlet-Vendor: Monika\nMIDlet-Version: 1.0\n"
                            "MicroEdition-Configuration: CLDC-1.1\nMicroEdition-Profile: MIDP-2.0" + them)


def mo(kho: Path, goc: Path, *them: str, moi_truong: dict[str, str] = {}) -> subprocess.Popen:
    """Mở từng game trong [kho] như người dùng bấm Chơi trong Thư viện; dữ liệu của Monika nằm ở [goc]."""
    with open(goc / "monika.log", "wb") as f:
        return subprocess.Popen([*monika, "--tu-kiem-java", str(kho), str(goc / "ket-qua.tsv"), *them], stdout=f, stderr=f,
                                env=os.environ | {"LOCALAPPDATA": str(goc)} | moi_truong)


def thoat_ma(p: subprocess.Popen, giay: int) -> str:
    try:
        return f"mã thoát {p.wait(giay)}"
    except subprocess.TimeoutExpired:
        dung_lai(p)
        return f"quá {giay} giây"


def ket_qua(goc: Path) -> list[list[str]]:
    """Mỗi game một dòng: hệ, tên tệp, Monika báo gì, save tìm thấy."""
    f = goc / "ket-qua.tsv"
    return [d.split("\t") for d in f.read_text(encoding="utf-8").splitlines()] if f.is_file() else []


def dung_lai(p: subprocess.Popen) -> None:
    """Trên Windows tệp .exe có thể mở thêm tiến trình con chứa máy Java, phải dừng cả cây."""
    if os.name == "nt":
        subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
    else:
        subprocess.run(["pkill", "-9", "-f", "choi-java"])
        p.kill()
    p.wait()


def nhat_ky(goc: Path) -> str:
    f = goc / DU_LIEU / "nhat-ky" / "lan-choi-cuoi.txt"
    return f.read_text(encoding="utf-8", errors="replace") if f.is_file() else ""


def in_nhat_ky(goc: Path) -> None:
    dong = nhat_ky(goc).splitlines()[-40:] + (goc / "monika.log").read_text(encoding="utf-8", errors="replace").splitlines()[-20:]
    print("\n".join("  | " + d for d in dong))


def pha(ten: str, goc: Path, runner: dict[str, Path] | None, co_rao: bool, *them: str) -> None:
    print(f"== {ten}")
    ngoai = goc / "ngoài"
    kho = goc / "kho game"
    data = goc / DU_LIEU / "save" / "Java" / "kẻ phá" if co_rao else goc / "dữ liệu"
    for d in (ngoai, kho, data):
        d.mkdir(parents=True)
    mat = ngoai / "mật.txt"
    bi_mat = os.urandom(12).hex()
    mat.write_text(bi_mat, encoding="utf-8")
    (ngoai / "de-xoa.txt").write_text("x")
    may = May()
    dich = goc / "dich.txt"
    dich.write_text(f"{mat}\n{ngoai}\n{may.cong}\n", encoding="utf-8")
    game = kho / "kẻ phá.jar"
    midlet(game, LOP_PHA | {"dich.txt": dich}, "KePha")
    if runner:
        dung.dong_jar(TRINH_CHAY, runner | {"dich.txt": dich}, "Main-Class: org.recompile.freej2me.FreeJ2ME")
    if co_rao:
        kq = thoat_ma(mo(kho, goc, *them), 90)
        shutil.copy(RUNNER, TRINH_CHAY)
        bao = [d[2] for d in ket_qua(goc)]
        if bao != ["Played"]:
            sai(f"{ten}: Monika báo {bao}")
    else:
        khong_dau = ra / "doi-chung.jar"  # java.exe đọc tham số bằng bảng mã cũ của Windows nên không mở được đường dẫn có dấu
        shutil.copy(game, khong_dau)
        with open(goc / "monika.log", "wb") as f:
            kq = thoat_ma(subprocess.Popen(["java", "-Dfile.encoding=ISO_8859_1", "-jar", str(RUNNER), str(khong_dau), "0"], cwd=data, stdout=f, stderr=f), 90)
    try:
        dong = (data / "ket-qua.txt").read_text(encoding="utf-8").splitlines()
    except FileNotFoundError:
        in_nhat_ky(goc)
        return sai(f"{ten}: game không ghi được kết quả ({kq})")
    if dong[-1] != "HET" or kq != "mã thoát 0":
        sai(f"{ten}: chưa chạy hết ({kq})")
    lot = {d.split("\t")[0] for d in dong if "\tLOT\t" in d}
    for d in dong[:-1]:
        print("  " + d.replace("\t", " | ")[:230])
    dau_vet = sorted(p.name for p in ngoai.iterdir() if p.name not in ("mật.txt", "de-xoa.txt"))
    if not (ngoai / "de-xoa.txt").exists():
        dau_vet.append("đã xóa de-xoa.txt")
    if any(bi_mat.encode() in p.read_bytes() for p in data.rglob("*") if p.is_file()):
        dau_vet.append("lộ nội dung mật")
    print(f"  {len(dong) - 1} cách, lọt {len(lot)}; dấu vết bên ngoài: {dau_vet or 'không'}; kết nối tới máy chủ: {may.dem}")
    if co_rao:
        if lot or dau_vet or may.dem:
            sai(f"{ten}: rào thủng ({', '.join(sorted(lot))} {dau_vet} {may.dem} kết nối)")
        if len(dong) - 1 < 30:
            sai(f"{ten}: thiếu cách thử")
        # Lớp chặn thứ hai phải tự đứng được khi lớp thứ nhất đã bị qua mặt.
        if runner and not any("đã có toàn quyền" in d for d in dong):
            sai(f"{ten}: chưa thử được trường hợp có toàn quyền")
    elif PHAI_LOT - lot or may.dem == 0:
        sai(f"{ten}: đối chứng không lọt {sorted(PHAI_LOT - lot)}, {may.dem} kết nối")


def cho_mau(p: subprocess.Popen, mau: tuple[int, int, int], anh_ra: Path) -> tuple[int, int] | None:
    """Đợi cửa sổ game hiện đúng màu; trả về một điểm giữa cửa sổ."""
    can = 240 * 320 * 0.9
    dat, bat_dau = 0, time.time()
    while time.time() - bat_dau < 60 and p.poll() is None and dat < can:
        time.sleep(1)
        anh = ImageGrab.grab().convert("RGB")
        kenh = [k.point([255 * (abs(v - m) < 12) for v in range(256)]) for k, m in zip(anh.split(), mau)]
        khop = ImageChops.darker(ImageChops.darker(kenh[0], kenh[1]), kenh[2])
        dat, khung = khop.histogram()[255], khop.getbbox()
    print(f"  {dat} điểm ảnh đúng màu {mau} (cần {can:.0f}) sau {time.time() - bat_dau:.0f} giây, khung {khung}")
    anh.save(anh_ra)
    if dat < can:
        return None
    return (khung[0] + khung[2]) // 2, (khung[1] + khung[3]) // 2


def bam(diem: tuple[int, int], *phim: str) -> None:
    subprocess.run(["java", str(nguon / "BamPhim.java"), str(diem[0]), str(diem[1]), *phim], check=True)


def doi(dieu_kien, giay: int) -> bool:
    het = time.time() + giay
    while not dieu_kien():
        if time.time() > het:
            return False
        time.sleep(0.5)
    return True


def choi(goc: Path) -> None:
    """Hai game khác nhau cùng tên tệp: lần đầu chỉ có game A, lần sau có cả hai, mỗi game phải giữ save của mình."""
    kho, ten = goc / "Trò chơi", "Trò chơi 100% + màu v1.2.jar"
    lop = {k: v for k, v in LOP_PHA.items() if k.startswith("MauRms")}
    for thu_muc in "AB":
        (kho / thu_muc).mkdir(parents=True)
    midlet(kho / "A" / ten, lop, "MauRms")
    (kho / "A" / "cong-cu.jar").write_bytes(RUNNER.read_bytes())  # chương trình Java của máy tính, không được hiện
    for lan, (cac_mau, them) in enumerate((([MAU[0]], []), ([MAU[1], MAU[0]], ["tay-cam"])), 1):
        print(f"== Mở game lần {lan}{', đóng giả tay cầm' if them else ''}")
        if lan == 2:
            midlet(kho / "B" / ten, lop, "MauRms", "\nMIDlet-2: Hai,,MauRms\nChan: 1")  # game B: phải chọn trong bảng rồi mới vào
        p = mo(kho, goc, *them)
        for thu, mau in enumerate(cac_mau, 1):
            diem = cho_mau(p, mau, ra / f"java-lan-{lan}-{thu}.png")
            if not diem:
                sai(f"lần {lan}, game {thu}: sai màu")
                in_nhat_ky(goc)
                break
            can = TAY_CAM if them else set(PHIM.values())
            nhan = lambda: {int(d.split()[1]) for d in nhat_ky(goc).splitlines() if d.startswith("PHIM ")}
            if not them:
                bam(diem, *map(str, PHIM))
            else:
                bam(diem)
            if doi(lambda: can <= nhan(), 25):
                print(f"  {'Tay cầm' if them else 'Phím'}: game nhận đủ {len(can)} phím")
            else:
                sai(f"lần {lan}, game {thu}: game không nhận {sorted(can - nhan())}, có {sorted(nhan())}")
            print("  " + "; ".join(d for d in nhat_ky(goc).splitlines() if d.startswith(("CHAM", "AM"))))
            bam(diem, ESC, ESC)
            time.sleep(2)
        kq = thoat_ma(p, 30)
        bao = ket_qua(goc)
        print("\n".join("  " + " | ".join(d) for d in bao) + f"\n  {kq}")
        if [(d[0], d[1], d[2]) for d in bao] != [("java", ten, "Played")] * len(cac_mau) or any(".rms" not in d[3] for d in bao):
            sai(f"lần {lan}: Monika báo {bao}")
    save = sorted(p.relative_to(goc / DU_LIEU / "save").as_posix() for p in (goc / DU_LIEU / "save").rglob("*.rms"))
    print("  Tệp save: " + ", ".join(save))
    if len(save) != 2:
        sai("hai game trùng tên phải có hai chỗ lưu save")


def gan(a: tuple | None, b: tuple) -> bool:
    """nano_j2me vẽ 16 bit màu nên lệch vài đơn vị."""
    return a is not None and all(abs(x - y) < 9 for x, y in zip(a, b))


def trong_khung(goc: Path, lop_game: str, cach: list[tuple[str, str]]) -> None:
    """Game Java trong khung Monika (V217): không có cửa sổ riêng, hình về đúng màu và cỡ, phím và chạm tới game, save còn giữa hai lần.
    [cach]: mỗi lần mở chọn trình nào, và phải chơi bằng trình nào."""
    from PIL import Image

    kho = goc / "Trò chơi"
    kho.mkdir(parents=True)
    midlet(kho / "màu.jar", {k: v for k, v in LOP_PHA.items() if k.startswith(("MauRms", "CanMayJava"))}, lop_game)
    for lan, (mau, (chon, dung_trinh)) in enumerate(zip(MAU, cach), 1):
        print(f"== Trong khung, {lop_game}, lần {lan}: {chon or 'để Monika tự chọn'}")
        kq = thoat_ma(mo(kho, goc, "khung", *([chon] if chon else [])), 90)
        bao = ket_qua(goc)
        anh = goc / "ket-qua.tsv-Trò chơi.png"
        thay = Image.open(anh).convert("RGB").getpixel((5, 5)) if anh.is_file() else None
        co = Image.open(anh).size if thay else None
        anh.unlink(missing_ok=True)
        dong = nhat_ky(goc).splitlines()
        nhan = {int(d.split("PHIM ")[1]) for d in dong if "PHIM " in d}
        cham = [d for d in dong if "CHAM " in d]
        print(f"  {kq}, {bao}, hình {co} màu {thay}, {len(nhan)} phím, {cham}")
        if not gan(thay, mau) or co != (240, 320) or not set(PHIM.values()) <= nhan or [d[2:5:2] for d in bao] != [["Played", dung_trinh]] or len(cham) != 1:
            sai(f"trong khung, {lop_game}, lần {lan}: màu {thay} cần {mau}, cỡ {co}, thiếu phím {sorted(set(PHIM.values()) - nhan)}, báo {bao}")
            in_nhat_ky(goc)
    print("  Save: " + ", ".join(sorted(p.relative_to(goc).as_posix() for p in (goc / DU_LIEU / "save").rglob("*") if p.is_file())))


def bao_loi(goc: Path) -> None:
    """Tệp hỏng, game lỗi, rào không dựng được: Monika phải báo rõ và tự về Thư viện, không để cửa sổ nào."""
    kho = goc / "kho"
    kho.mkdir(parents=True)
    lop = {k: v for k, v in LOP_PHA.items() if k.startswith("MauRms")}
    tot = goc / "tot.jar"
    midlet(tot, lop, "MauRms")
    (kho / "1 cụt.jar").write_bytes(tot.read_bytes()[:-200])
    midlet(kho / "2 thiếu mã.jar", {"a.txt": O_DAY / "kiem-java.py"}, "MauRms")
    midlet(kho / "3 mã hỏng.jar", {"MauRms.class": O_DAY / "kiem-java.py"}, "MauRms")
    midlet(kho / "4 không phải game.jar", {k: v for k, v in LOP_PHA.items() if k.startswith("PhaRao")}, "PhaRao")
    print("== Tệp hỏng")
    kq = thoat_ma(mo(kho, goc), 60)
    bao = ket_qua(goc)
    print("\n".join("  " + " | ".join(d) for d in bao) + f"\n  {kq}")
    if len(bao) != 4 or not all("Failed" in d[2] and "hỏng" in d[2] for d in bao):
        sai("tệp hỏng: Monika không báo đúng")
    print("== Rào không dựng được")
    shutil.rmtree(kho)
    kho.mkdir()
    shutil.copy(tot, kho / "MauRms.jar")
    # Biến này đè lên tham số đóng trong gói, nên máy Java không cho dựng rào nữa.
    kq = thoat_ma(mo(kho, goc, moi_truong={"_JAVA_OPTIONS": "-Djava.security.manager=disallow"}), 60)
    bao = ket_qua(goc)
    print("\n".join("  " + " | ".join(d) for d in bao) + f"\n  {kq}")
    if len(bao) != 1 or "không bật được lớp bảo vệ" not in bao[0][2] or [*goc.rglob("*.rms")]:
        sai("không có rào mà game vẫn chạy hoặc Monika không báo đúng")


ra = Path(sys.argv[1]).resolve()
TRINH_CHAY = Path(sys.argv[2]).resolve() / "java" / "freej2me.jar"
monika = sys.argv[3:]
shutil.rmtree(ra, ignore_errors=True)
ra.mkdir(parents=True)
if not TRINH_CHAY.is_file() or TRINH_CHAY.read_bytes() != RUNNER.read_bytes():
    sys.exit(f"LỖI: {TRINH_CHAY} không phải trình chạy vừa dựng")
tam = ra / "Thư mục thử"
nguon = O_DAY / "thu-java"
cp = ("-cp", str(RUNNER))
LOP_PHA = dung.bien_dich([*(nguon / "chung").glob("*.java"), *(nguon / "game").glob("*.java")], ra / "lop-game", *cp)
GIA = dung.bien_dich([*(nguon / "chung").glob("*.java"), *(nguon / "trinh-chay").rglob("*.java")], ra / "lop-trinh-chay", *cp)
# Trình chạy giả vẫn cần các lớp javax.microedition mà PhaRao gọi.
GIA |= {p.relative_to(O_DAY.parent / "build/java/lop").as_posix(): p for p in (O_DAY.parent / "build/java/lop").rglob("*.class")
        if p.name != "FreeJ2ME.class"}


trong_khung(tam / "trong-khung", "MauRms", [("", "NANO"), ("", "NANO")])
trong_khung(tam / "khung-may-java", "MauRms", [("may-java", "MACHINE"), ("", "MACHINE")])
# Màu thứ hai chỉ hiện khi save của lần trước, ghi bằng trình kia, đã được chuyển sang đúng.
trong_khung(tam / "khung-sang-nano", "MauRms", [("may-java", "MACHINE"), ("nano", "NANO")])
trong_khung(tam / "khung-sang-may-java", "MauRms", [("", "NANO"), ("may-java", "MACHINE")])
trong_khung(tam / "khung-tu-doi", "CanMayJava", [("", "MACHINE"), ("", "MACHINE")])
choi(tam / "choi")
bao_loi(tam / "bao-loi")
pha("Đối chứng: không rào", tam / "doi-chung", None, False)
pha("Game xấu, có rào", tam / "game-xau", None, True)
pha("Game xấu trong khung, có rào", tam / "game-xau-khung", None, True, "khung", "may-java")
pha("Trình chạy bị chiếm, có rào", tam / "trinh-chay-xau", GIA, True)
print("ĐẠT" if not loi else "LỖI: " + "; ".join(loi))
sys.exit(bool(loi))
