#!/usr/bin/env python3
"""Ghi sẵn các lớp Java mà Monika PC cần (kho CDS của máy Java), để lần mở nào cũng khỏi đọc và kiểm lại từng lớp:

    tao-cds.py <thư mục MonikaPC> <thư mục có đúng một game thử>
    tao-cds.py <thư mục MonikaPC>     chỉ kiểm kho đang dùng được, như sau khi cài

Chạy trên Windows, sau khi gói đã đủ tệp. Mở app thật, đi qua các màn hay dùng, chơi thử rồi đóng như người dùng để biết cần những lớp nào, sau đó
ghi kho monika.jsa. Game Java có kho riêng (game.jsa) vì nó chạy ở tiến trình khác, cần ít lớp hơn hẳn. Kho chỉ dùng được khi giờ của các tệp .jar
không đổi, nên đặt hết về [GIO]; cai-dat.iss và phat-hanh.py giữ đúng giờ đó. Xem thêm docs/dac-ta/V217, phần "RAM và lúc mở".
"""
import ctypes
import importlib.util
import os
import re
import subprocess
import sys
import tempfile
import time
from pathlib import Path

GIO = 1767225600  # 01/01/2026 00:00 UTC
TRAI, TREN, RONG, CAO = 40, 20, 900, 640
O_DAY = Path(__file__).resolve().parent


def mo(tep: Path, du_lieu: Path, java: str, *them: str, **kieu) -> subprocess.Popen:
    """Đường dẫn trong [java] phải không có dấu cách và chữ có dấu, nên các tệp tạm đều nằm cạnh app."""
    return subprocess.Popen([tep, *them], env=os.environ | {"LOCALAPPDATA": str(du_lieu), "_JAVA_OPTIONS": java}, **kieu)


def dung_thu(p: subprocess.Popen) -> None:
    """Đi qua các màn hay dùng, để lớp của chúng cũng vào kho."""
    u = ctypes.windll.user32
    u.FindWindowW.restype = ctypes.c_void_p

    def go(*ma: int) -> None:
        for m in ma:
            u.keybd_event(m, u.MapVirtualKeyW(m, 0), 0, 0)
            time.sleep(0.04)
        for m in reversed(ma):
            u.keybd_event(m, u.MapVirtualKeyW(m, 0), 2, 0)
            time.sleep(0.04)

    het = time.time() + 60
    while not (h := u.FindWindowW(None, "AowVN Monika")):
        if time.time() > het or p.poll() is not None:
            sys.exit("LỖI: app không mở được cửa sổ")
        time.sleep(0.2)
    time.sleep(6)
    u.SetForegroundWindow(ctypes.c_void_p(h))
    go(0x11, 0x32)  # Ctrl+2: Thư viện
    time.sleep(1.5)
    u.SetCursorPos(TRAI + 200, TREN + 290)  # thẻ game đầu tiên
    for co in (2, 4):
        u.mouse_event(co, 0, 0, 0, 0)
        time.sleep(0.1)
    time.sleep(1)
    go(0x0D)
    time.sleep(4)
    go(0x1B)  # Esc: menu trong game
    time.sleep(1.5)
    u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)


def kho_app(app: Path, game: Path) -> Path:
    kho, lop = app / "app/monika.jsa", app / "lop.txt"
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        du_lieu = Path(tam) / "AowVN Monika PC"
        du_lieu.mkdir()
        (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={game.as_posix()}\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
        p = mo(app / "MonikaPC.exe", Path(tam), f"-XX:DumpLoadedClassList={lop}")
        dung_thu(p)
        print(f"chạy để biết cần lớp nào: mã thoát {p.wait(120)}, {len(lop.read_text(encoding='utf-8').splitlines())} dòng")
        if not (du_lieu / "nhat-ky/lan-choi-cuoi.txt").is_file():
            sys.exit("LỖI: game thử không mở, kho sẽ thiếu lớp của màn chơi")
        mo(app / "MonikaPC.exe", Path(tam), f"-Xshare:dump -XX:SharedClassListFile={lop} -XX:SharedArchiveFile={kho}").wait(180)
    lop.unlink()
    return kho


def kho_java(app: Path) -> Path:
    """Chạy thử một game Java đúng như JavaPlayer.kt, lấy vài hình rồi đóng ống lệnh cho nó tự thoát."""
    spec = importlib.util.spec_from_file_location("dung", O_DAY / "dung-freej2me.py")
    dung = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(dung)
    kho, nen, trinh_chay = app / "app/game.jsa", app / "app/game-nen.jsa", app / "app/resources/java/freej2me.jar"
    mo(app / "MonikaGame.exe", app, f"-Xshare:dump -XX:SharedArchiveFile={nen}").wait(180)
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        goc, nha = Path(tam).resolve(), Path(tam).resolve() / "nha"
        nha.mkdir()
        dung.dong_jar(goc / "thu.jar", dung.bien_dich([O_DAY / "thu-java/do/DoToc.java"], goc / "lop", "-cp", str(trinh_chay)),
                      "MIDlet-1: Do,,DoToc\nMIDlet-Name: Do\nMIDlet-Vendor: Monika\nMIDlet-Version: 1.0\nMicroEdition-Configuration: CLDC-1.1\nMicroEdition-Profile: MIDP-2.0")
        with open(goc / "nhat-ky.txt", "w", encoding="utf-8") as nhat_ky:
            p = mo(app / "MonikaGame.exe", goc, f"-Dfile.encoding=ISO_8859_1 -XX:+UseSerialGC -XX:SharedArchiveFile={nen} -XX:ArchiveClassesAtExit={kho}",
                   "--choi-java", str(trinh_chay), str(goc / "thu.jar"), str(nha), "240", "320", "khung", cwd=nha, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=nhat_ky)
            nhan = len(p.stdout.read(1_000_000))
            p.stdin.write(b"K\2\0\0\0\x35\1K\2\0\0\0\x35\0")  # bấm rồi thả phím 5
            p.stdin.flush()
            time.sleep(0.5)
            p.stdin.close()
            while p.stdout.read(1 << 16):  # có chỗ cho hình cuối, không thì nó đứng chờ
                pass
            print(f"game Java: nhận {nhan} byte hình, mã thoát {p.wait(120)}")
        if nhan < 1_000_000 or not kho.is_file():
            sys.exit("LỖI: không ghi được kho của game Java\n" + (goc / "nhat-ky.txt").read_text(encoding="utf-8", errors="replace")[:3000])
    return kho


def kiem(app: Path) -> None:
    """Kho phải dùng được: lớp mở đầu của Monika phải đến từ kho chứ không đọc từ tệp .jar."""
    for tep in ("MonikaPC", "MonikaGame"):
        lop = app / f"kiem-{tep}.txt"
        mo(app / f"{tep}.exe", app, f"-Xlog:class+load:file={lop.name}", "--kiem-kho", cwd=app).wait(60)
        dong = lop.read_text(encoding="utf-8", errors="replace").splitlines() if lop.is_file() else []
        kho = sum("shared objects file" in d for d in dong)
        print(f"{tep}.exe: {kho} trong {len(dong)} lớp lấy từ kho")
        if not any("vn.aow.monika.pc.MainKt source: shared objects file" in d for d in dong):
            sys.exit(f"LỖI: {tep}.exe không dùng được kho lớp: {dong[-5:]}")
        lop.unlink()


def main() -> None:
    app = Path(sys.argv[1]).resolve()
    if len(sys.argv) == 2:
        return kiem(app)
    game = Path(sys.argv[2]).resolve()
    subprocess.run(["attrib", "-R", str(app / "*"), "/S"], check=True)
    for tep in app.rglob("*"):
        os.utime(tep, (GIO, GIO))
    # Bản game Java: không màn chào, dịch mã đủ hai bước vì game tính nhiều, kho riêng, và không dòng nào của máy Java được lọt vào ống đang chở hình.
    chung = (app / "app/MonikaPC.cfg").read_text(encoding="utf-8").splitlines()
    bo = re.compile(r"-splash:|TieredStopAtLevel|-Xm[ns]|HeapFreeRatio")
    (app / "app/MonikaGame.cfg").write_text("\n".join(d.replace("$APPDIR/monika.jsa", "$APPDIR/game-nen.jsa;$APPDIR/game.jsa") for d in chung if not bo.search(d)) + "\njava-options=-Xlog:disable\n", encoding="utf-8")
    for kho in (kho_app(app, game), kho_java(app)):
        print(f"{kho.name}: {kho.stat().st_size / 2**20:.1f} MB")
    for tep in app.rglob("*"):
        os.utime(tep, (GIO, GIO))
    kiem(app)


if __name__ == "__main__":
    main()
