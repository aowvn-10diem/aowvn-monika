#!/usr/bin/env python3
"""Ghi danh sách lớp Java mà Monika PC cần, để máy người dùng dựng kho lớp ghi sẵn (ClassArchive.kt) từ đó:

    tao-lop.py <thư mục MonikaPC> <thư mục có đúng một game thử>
    tao-lop.py <thư mục MonikaPC> --kiem     dựng kho ngay tại chỗ như bộ cài làm, rồi kiểm là dùng được

Chạy trên Windows, sau khi gói đã đủ tệp. Mở app thật, đi qua các màn hay dùng, chơi thử rồi đóng như người dùng; máy Java ghi lại đã nạp lớp nào.
Game Java có danh sách riêng vì nó chạy ở tiến trình khác, cần ít lớp hơn hẳn. Script này cũng viết MonikaGame.cfg. Xem docs/dac-ta/V217, phần "RAM và lúc mở".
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

TRAI, TREN, RONG, CAO = 40, 20, 900, 640
O_DAY = Path(__file__).resolve().parent


def mo(tep: Path, du_lieu: Path, java: str, *them: str, **kieu) -> subprocess.Popen:
    """Đường dẫn trong [java] không được có dấu cách."""
    return subprocess.Popen([tep, *them], env=os.environ | {"LOCALAPPDATA": str(du_lieu), "_JAVA_OPTIONS": java}, **kieu)


def dung_thu(p: subprocess.Popen) -> None:
    """Đi qua các màn hay dùng."""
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
    while not (h := u.FindWindowW(None, "AowVN Monika")) or not u.IsWindowVisible(ctypes.c_void_p(h)):  # cửa sổ được tạo trước lúc hiện khá lâu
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


def ghi(tho: Path, ra: Path) -> None:
    """Viết lại đường dẫn của trình chạy game Java theo chỗ của danh sách, vì máy người dùng cài ở nơi khác; bỏ lớp của game thử."""
    goc = ra.parent.as_posix() + "/"
    dong = [d.replace(f" source: {goc}", " source: ") for d in tho.read_text(encoding="utf-8").splitlines()]
    dong = [d for d in dong if " source: " not in d or " source: resources/" in d]
    ra.write_text("\n".join(dong) + "\n", encoding="utf-8", newline="\n")
    tho.unlink()
    print(f"{ra.name}: {len(dong)} dòng, trong đó {sum(' source: ' in d for d in dong)} lớp của trình chạy game Java")
    if not any(d.startswith("vn/aow/monika/pc/MainKt") for d in dong) or any(":/" in d or ":\\" in d for d in dong):
        sys.exit(f"LỖI: {ra.name} thiếu lớp của Monika hoặc còn đường dẫn của máy dựng")


def lop_app(app: Path, game: Path) -> None:
    """Hai lượt, vì máy có card đồ họa và máy vẽ bằng CPU đi qua các lớp khác nhau. Máy dựng không có card nhưng Direct3D của Windows tự giả được."""
    gop: dict[str, None] = {}
    for kieu in ("DIRECT3D", "SOFTWARE_FAST"):
        gop |= dict.fromkeys(mot_luot(app, game, f"-Dskiko.renderApi={kieu}"))
    (app / "lop-tho.txt").write_text("\n".join(gop), encoding="utf-8")
    ghi(app / "lop-tho.txt", app / "app/lop-monika.txt")


def mot_luot(app: Path, game: Path, ve: str) -> list[str]:
    """Bấm chuột và phím thật nên máy dựng bận là có khi trượt: game chưa mở thì làm lại từ đầu."""
    if not any(di_mot_vong(app, game, ve) for _ in range(3)):
        sys.exit("LỖI: game thử không mở, danh sách sẽ thiếu lớp của màn chơi")
    # Số thứ tự của lớp chỉ cần cho lớp do trình nạp riêng đưa vào, app không có; để lại thì hai lượt trùng số.
    return [re.sub(r" id: \d+$", "", d) for d in (app / "lop-tho.txt").read_text(encoding="utf-8").splitlines()]


def di_mot_vong(app: Path, game: Path, ve: str) -> bool:
    """Trả về game thử có mở không."""
    tho = app / "lop-tho.txt"
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        du_lieu = Path(tam) / "AowVN Monika PC"
        du_lieu.mkdir()
        (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={game.as_posix()}\nbaiViet=false\ncuaSo={TRAI},{TREN},{RONG},{CAO},false\n", encoding="utf-8")
        p = mo(app / "MonikaPC.exe", Path(tam), f"{ve} -XX:DumpLoadedClassList={tho}")
        dung_thu(p)
        ma, mo_duoc = p.wait(120), (du_lieu / "nhat-ky/lan-choi-cuoi.txt").is_file()
        print(f"app, {ve}: mã thoát {ma}, game {'đã' if mo_duoc else 'không'} mở", flush=True)
        return mo_duoc


def lop_java(app: Path) -> None:
    """Chạy thử một game Java đúng như JavaPlayer.kt, lấy vài hình rồi đóng ống lệnh cho nó tự thoát."""
    spec = importlib.util.spec_from_file_location("dung", O_DAY / "dung-freej2me.py")
    dung = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(dung)
    tho, trinh_chay = app / "lop-tho.txt", app / "app/resources/java/freej2me.jar"
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        goc, nha = Path(tam).resolve(), Path(tam).resolve() / "nha"
        nha.mkdir()
        dung.dong_jar(goc / "thu.jar", dung.bien_dich([O_DAY / "thu-java/do/DoToc.java"], goc / "lop", "-cp", str(trinh_chay)),
                      "MIDlet-1: Do,,DoToc\nMIDlet-Name: Do\nMIDlet-Vendor: Monika\nMIDlet-Version: 1.0\nMicroEdition-Configuration: CLDC-1.1\nMicroEdition-Profile: MIDP-2.0")
        with open(goc / "nhat-ky.txt", "w", encoding="utf-8") as nhat_ky:
            p = mo(app / "MonikaGame.exe", goc, f"-Dfile.encoding=ISO_8859_1 -XX:DumpLoadedClassList={tho}",
                   "--choi-java", str(trinh_chay), str(goc / "thu.jar"), str(nha), "240", "320", "khung", cwd=nha, stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=nhat_ky)
            p.stdin.write(b"O\0\0\0\0")  # lời dặn đầu ván của CoreSession.kt: nhận được mới chạy game
            p.stdin.flush()
            nhan = len(p.stdout.read(1_000_000))
            p.stdin.write(b"K\2\0\0\0\x35\1K\2\0\0\0\x35\0")  # bấm rồi thả phím 5
            p.stdin.flush()
            time.sleep(0.5)
            p.stdin.close()
            while p.stdout.read(1 << 16):  # có chỗ cho hình cuối, không thì nó đứng chờ
                pass
            print(f"game Java: nhận {nhan} byte hình, mã thoát {p.wait(120)}")
        if nhan < 1_000_000:
            sys.exit("LỖI: game Java thử không chạy\n" + (goc / "nhat-ky.txt").read_text(encoding="utf-8", errors="replace")[:3000])
    ghi(tho, app / "app/lop-game.txt")


def viet_cfg(app: Path) -> None:
    """Bản game Java: không màn chào, dịch mã đủ hai bước vì game tính nhiều, kho riêng, và không dòng nào của máy Java được lọt vào ống đang chở hình."""
    chung = (app / "app/MonikaPC.cfg").read_text(encoding="utf-8").splitlines()
    bo = re.compile(r"-splash:|TieredStopAtLevel|-Xm[ns]|HeapFreeRatio")
    (app / "app/MonikaGame.cfg").write_text("\n".join(d.replace("monika.jsa", "game.jsa") for d in chung if not bo.search(d)) + "\njava-options=-Xlog:disable\n", encoding="utf-8")


def kiem(app: Path) -> None:
    """Kho phải dùng được: lớp mở đầu của Monika phải đến từ kho chứ không đọc từ tệp .jar."""
    dau = time.time()
    ma = subprocess.run([app / "MonikaGame.exe", "--ghi-kho"]).returncode
    print(f"dựng kho: mã thoát {ma} sau {time.time() - dau:.1f} giây: {[f'{f.name} {f.stat().st_size / 2**20:.1f} MB' for f in (app / 'app').glob('*.jsa*')]}")
    for tep in ("MonikaPC", "MonikaGame"):
        lop = app / f"kiem-{tep}.txt"
        mo(app / f"{tep}.exe", app, f"-Xlog:class+load:file={lop.name}", "--kiem-kho", cwd=app).wait(60)
        dong = lop.read_text(encoding="utf-8", errors="replace").splitlines() if lop.is_file() else []
        kho = sum("shared objects file" in d for d in dong)
        print(f"{tep}.exe: {kho} trong {len(dong)} lớp lấy từ kho")
        if ma or not any("vn.aow.monika.pc.MainKt source: shared objects file" in d for d in dong):
            sys.exit(f"LỖI: {tep}.exe không dùng được kho lớp: {dong[-5:]}")
        lop.unlink()


def main() -> None:
    app = Path(sys.argv[1]).resolve()
    if sys.argv[2] == "--kiem":
        return kiem(app)
    subprocess.run(["attrib", "-R", str(app / "*"), "/S"], check=True)
    viet_cfg(app)
    lop_app(app, Path(sys.argv[2]).resolve())
    lop_java(app)


if __name__ == "__main__":
    main()
