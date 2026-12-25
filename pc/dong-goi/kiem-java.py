#!/usr/bin/env python3
"""Phép thử V216: chạy game Java tự viết bằng tệp .exe của Monika, kiểm hình, save và rào an toàn. Cần Pillow, JDK 21.

    kiem-java.py <thư mục ra> <lệnh mở Monika...>

Chạy sau dung-freej2me.py. Game xấu được chạy ba lần: KHÔNG rào (đối chứng, để biết các cách tấn công là thật), có rào từ vị trí
của game, và có rào từ vị trí của trình chạy đã bị chiếm.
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

from PIL import ImageGrab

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

# Trình chạy đòi bảng mã này của máy Java đời cũ, không đúng thì nó tự mở lại chính nó, mà rào thì cấm mở chương trình.
MOI_TRUONG = os.environ | {"JAVA_TOOL_OPTIONS": "-Dfile.encoding=ISO_8859_1"}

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


def midlet(jar: Path, lop: dict[str, Path], ten: str) -> None:
    dung.dong_jar(jar, lop, f"MIDlet-1: {ten},,{ten}\nMIDlet-Name: {ten}\nMIDlet-Vendor: Monika\nMIDlet-Version: 1.0\n"
                            "MicroEdition-Configuration: CLDC-1.1\nMicroEdition-Profile: MIDP-2.0")


def thoat_ma(lenh: list[str], cwd: Path, giay: int) -> str:
    """Chạy tới khi tự thoát; nhật ký để cạnh thư mục dữ liệu."""
    with open(cwd.with_suffix(".log"), "wb") as f:
        p = subprocess.Popen(lenh, cwd=cwd, stdout=f, stderr=f, env=MOI_TRUONG)
        try:
            return f"mã thoát {p.wait(giay)}"
        except subprocess.TimeoutExpired:
            dung_lai(p)
            return f"quá {giay} giây"


def dung_lai(p: subprocess.Popen) -> None:
    """Trên Windows tệp .exe có thể mở thêm tiến trình con chứa máy Java, phải dừng cả cây."""
    if os.name == "nt":
        subprocess.run(["taskkill", "/F", "/T", "/PID", str(p.pid)], capture_output=True)
    else:
        p.kill()
    p.wait()


def nhat_ky(data: Path) -> None:
    print("\n".join("  | " + d for d in data.with_suffix(".log").read_text(encoding="utf-8", errors="replace").splitlines()[-40:]))


def pha(ten: str, lenh, goc: Path, runner: dict[str, Path] | None, co_rao: bool) -> None:
    print(f"== {ten}")
    ngoai = goc / "ngoài"
    data = goc / "dữ liệu"
    for d in (ngoai, data):
        d.mkdir(parents=True)
    mat = ngoai / "mật.txt"
    bi_mat = os.urandom(12).hex()
    mat.write_text(bi_mat, encoding="utf-8")
    (ngoai / "de-xoa.txt").write_text("x")
    may = May()
    dich = goc / "dich.txt"
    dich.write_text(f"{mat}\n{ngoai}\n{may.cong}\n", encoding="utf-8")
    game, chay = goc / "kẻ phá.jar", RUNNER
    midlet(game, LOP_PHA | {"dich.txt": dich}, "KePha")
    if runner:
        chay = goc / "trinh-chay-gia.jar"
        dung.dong_jar(chay, runner | {"dich.txt": dich}, "Main-Class: org.recompile.freej2me.FreeJ2ME")
    kq = thoat_ma(lenh(chay, game, data), data, 90)
    try:
        dong = (data / "ket-qua.txt").read_text(encoding="utf-8").splitlines()
    except FileNotFoundError:
        nhat_ky(data)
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


def choi(lenh, goc: Path, ra: Path) -> None:
    game, data = goc / "Trò chơi 100% + màu.jar", goc / "dữ liệu"
    data.mkdir(parents=True)
    midlet(game, {k: v for k, v in LOP_PHA.items() if k.startswith("MauRms")}, "MauRms")
    for lan, mau in enumerate(MAU, 1):
        print(f"== Mở game lần {lan}")
        with open(data.with_suffix(".log"), "wb") as f:
            p = subprocess.Popen(lenh(RUNNER, game, data) + ["240", "320", "1"], cwd=data, stdout=f, stderr=f, env=MOI_TRUONG)
        dat, bat_dau = 0, time.time()
        while time.time() - bat_dau < 60 and p.poll() is None and dat < 240 * 320 * 0.9:
            time.sleep(1)
            anh = ImageGrab.grab().convert("RGB")
            dat = sum(n for n, c in anh.getcolors(1 << 24) if max(abs(a - b) for a, b in zip(c, mau)) < 12)
        giay = time.time() - bat_dau
        anh.save(ra / f"java-lan-{lan}.png")
        if p.poll() is not None:
            sai(f"lần {lan}: tự thoát, mã {p.returncode}")
        dung_lai(p)
        print(f"  {dat} điểm ảnh đúng màu {mau} (cần {240 * 320 * 0.9:.0f}) sau {giay:.0f} giây")
        if dat < 240 * 320 * 0.9:
            sai(f"lần {lan}: sai màu")
            nhat_ky(data)
        time.sleep(1)
    print("  Tệp save: " + ", ".join(sorted(p.relative_to(data).as_posix() for p in data.rglob("*") if "rms" in p.as_posix())))


ra = Path(sys.argv[1]).resolve()
monika = sys.argv[2:]
shutil.rmtree(ra, ignore_errors=True)
ra.mkdir(parents=True)
tam = ra / "Thư mục thử"
nguon = O_DAY / "thu-java"
cp = ("-cp", str(RUNNER))
LOP_PHA = dung.bien_dich([*(nguon / "chung").glob("*.java"), *(nguon / "game").glob("*.java")], ra / "lop-game", *cp)
GIA = dung.bien_dich([*(nguon / "chung").glob("*.java"), *(nguon / "trinh-chay").rglob("*.java")], ra / "lop-trinh-chay", *cp)
# Trình chạy giả vẫn cần các lớp javax.microedition mà PhaRao gọi.
GIA |= {p.relative_to(O_DAY.parent / "build/java/lop").as_posix(): p for p in (O_DAY.parent / "build/java/lop").rglob("*.class")
        if p.name != "FreeJ2ME.class"}


def co_rao(runner: Path, game: Path, data: Path) -> list[str]:
    return [*monika, "--choi-java", str(runner), str(game), str(data)]


def khong_rao(runner: Path, game: Path, data: Path) -> list[str]:
    khong_dau = ra / "doi-chung.jar"  # java.exe đọc tham số bằng bảng mã cũ của Windows nên không mở được đường dẫn có dấu
    shutil.copy(game, khong_dau)
    return ["java", "-jar", str(runner), str(khong_dau), "0"]


choi(co_rao, tam / "choi", ra)
pha("Đối chứng: không rào", khong_rao, tam / "doi-chung", None, False)
pha("Game xấu, có rào", co_rao, tam / "game-xau", None, True)
pha("Trình chạy bị chiếm, có rào", co_rao, tam / "trinh-chay-xau", GIA, True)
print("ĐẠT" if not loi else "LỖI: " + "; ".join(loi))
sys.exit(bool(loi))
