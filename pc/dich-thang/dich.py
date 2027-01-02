#!/usr/bin/env python3
"""Dịch Monika PC thành một tệp .exe chạy thẳng, không cần máy Java (GraalVM native-image). Chạy trên Windows, cần Visual Studio C++. Lý do và số đo: docs/dac-ta/V217.

    dich.py dich <gói MonikaPC>                                  thay MonikaPC.exe của gói bằng bản dịch thẳng; chạy sau tao-lop.py
    dich.py thu <gói đã dịch> <thư mục có đúng một game thử>      dùng thử như người chơi, có lời báo lỗi nào là hỏng
    dich.py ghi-nhan <gói chưa dịch> <thư mục có game thử> [...]  app gọi thêm thứ gì bằng tên thì chạy lại lệnh này để cập nhật khai/; có thêm tham số thì đưa cho app
"""
import base64
import gzip
import hashlib
import importlib.util
import os
import shutil
import subprocess
import sys
import tempfile
import time
import urllib.request
import zipfile
from pathlib import Path

O_DAY = Path(__file__).resolve().parent
PC = O_DAY.parent
TAI = PC / "build/tai-ve"
KHAI = O_DAY / "khai"  # thứ mã Java gọi bằng tên: lớp, tệp đi kèm. Thứ mã C gọi thì QuetDll.java tự tìm
GRAAL = "graalvm-community-jdk-25.0.2_windows-x64_bin.zip"
GRAAL_URL = f"https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-25.0.2/{GRAAL}"
GRAAL_SHA256 = "72edc27ce2dd3c156332144a339c97995745cae291205ed2f9b5cc26aa9cb422"

TUY_CHON = [
    "-Os", "--gc=serial", "--no-fallback", "--enable-url-protocols=http,https", "--enable-native-access=ALL-UNNAMED", "-Djava.awt.headless=false",
    "-march=compatibility",  # mặc định đòi AVX2: máy trước 2013 và nhiều máy Celeron, Pentium sẽ không mở được app
    "-R:MaxNewSize=4m",  # dọn thường xuyên hơn nhưng mỗi lần rất nhanh, RAM không phình theo lúc cuộn
    "-H:+UnlockExperimentalVMOptions", "-H:NativeLinkerOption=/SUBSYSTEM:WINDOWS", "-H:NativeLinkerOption=/ENTRY:mainCRTStartup",
]


def graal() -> Path:
    goc = PC / "build/dich-thang/graal"
    if not goc.is_dir():
        TAI.mkdir(parents=True, exist_ok=True)
        tep = TAI / GRAAL
        if not tep.is_file():
            urllib.request.urlretrieve(GRAAL_URL, tep)
        if hashlib.sha256(tep.read_bytes()).hexdigest() != GRAAL_SHA256:
            sys.exit("LỖI: gói GraalVM tải về sai mã SHA-256")
        with zipfile.ZipFile(tep) as z:
            z.extractall(goc)
    return next(goc.glob("graalvm-*"))


def jar(app: Path) -> list[Path]:
    return sorted((app / "app").glob("*.jar"))


def thuoc_tinh(app: Path) -> dict[str, str]:
    """Các mục -D mà trình mở app của jpackage vẫn đưa cho máy Java."""
    dong = (app / "app/MonikaPC.cfg").read_text(encoding="utf-8").splitlines()
    return {k: v for d in dong if d.startswith("java-options=-Dmonika.") or d.startswith("java-options=-Djpackage.app-version") for k, v in [d.removeprefix("java-options=-D").split("=", 1)]}


def thu_vien(app: Path, ra: Path) -> None:
    """Thư viện viết bằng C của app: Skia nằm sẵn trong gói, còn của JNA thì bản Java gói trong .jar rồi bung ra thư mục tạm mỗi lần mở. Để cả hai cạnh .exe."""
    for ten in ("skiko-windows-x64.dll", "icudtl.dat"):
        shutil.copy2(app / "app" / ten, ra)
    for j in jar(app):
        with zipfile.ZipFile(j) as z:
            for ten in z.namelist():
                if ten == "com/sun/jna/win32-x86-64/jnidispatch.dll":
                    (ra / "jnidispatch.dll").write_bytes(z.read(ten))


def di_vong(p: subprocess.Popen, dong_luc_choi: bool = False) -> bool:
    """Dùng app như người chơi: chuột, chuột lăn, gõ chữ, phóng to, hộp chọn thư mục, qua mọi trang, chơi, mở menu, rồi đóng. Trả về mọi bước có chạy không."""
    import ctypes
    u = ctypes.windll.user32
    u.FindWindowW.restype = u.GetForegroundWindow.restype = ctypes.c_void_p

    def go(*ma: int) -> None:
        for m in ma:
            u.keybd_event(m, u.MapVirtualKeyW(m, 0), 0, 0)
            time.sleep(0.04)
        for m in reversed(ma):
            u.keybd_event(m, u.MapVirtualKeyW(m, 0), 2, 0)
            time.sleep(0.04)
        time.sleep(0.5)

    def bam(x: int, y: int, *co: int) -> None:
        u.SetCursorPos(40 + x, 20 + y)
        time.sleep(0.1)
        for c in co or (2, 4):
            u.mouse_event(c, 0, 0, 0, 0)
            time.sleep(0.06)
        time.sleep(0.6)

    def lan(x: int, y: int, nac: int) -> None:
        u.SetCursorPos(40 + x, 20 + y)
        for _ in range(abs(nac)):
            u.mouse_event(0x0800, 0, 0, ctypes.c_uint((-120 if nac < 0 else 120) & 0xFFFFFFFF), 0)
            time.sleep(0.05)
        time.sleep(0.4)

    het = time.time() + 60
    while not (h := u.FindWindowW(None, "AowVN Monika")) or not u.IsWindowVisible(ctypes.c_void_p(h)):  # cửa sổ được tạo trước lúc hiện khá lâu
        if time.time() > het or p.poll() is not None:
            p.kill()
            print("LỖI: app không mở được cửa sổ")
            return False
        time.sleep(0.05)
    time.sleep(3)
    u.SetForegroundWindow(ctypes.c_void_p(h))
    lan(450, 400, -5)
    lan(450, 400, 5)
    for trang in (0x33, 0x34, 0x35, 0x31, 0x32):  # Ctrl+3, 4, 5, 1 rồi Ctrl+2: Thư viện
        go(0x11, trang)
        lan(450, 400, -2)
        lan(450, 400, 2)
    u.ShowWindow(ctypes.c_void_p(h), 3)
    time.sleep(0.8)
    u.ShowWindow(ctypes.c_void_p(h), 9)
    time.sleep(0.8)
    go(0x11, 0x46)  # Ctrl+F
    for chu in "AE":
        go(ord(chu))
    for chu in "ACV":  # chọn hết, chép, dán
        go(0x11, ord(chu))
    for _ in range(4):
        go(0x08)
    go(0x1B)
    go(0x11, 0x4F)  # Ctrl+O: hộp chọn thư mục của Windows
    het = time.time() + 8
    while not (hop := u.FindWindowW("#32770", "Chọn thư mục chứa game")) and time.time() < het:
        time.sleep(0.1)
    time.sleep(1)
    if hop:
        # Lần đầu mở hộp này Windows dựng khá lâu, phím Esc bấm sớm bị bỏ qua: bấm tới khi hộp đóng, không thì app kẹt sau hộp.
        het = time.time() + 15
        while u.IsWindow(ctypes.c_void_p(hop)) and time.time() < het:
            go(0x1B)
    else:
        print("LỖI: không mở được hộp chọn thư mục")
    bam(200, 290, 8, 16)  # chuột phải
    go(0x1B)
    go(0x11, 0x32)
    bam(200, 290)  # thẻ game đầu tiên
    go(0x0D)
    time.sleep(3)
    ten = ctypes.create_unicode_buffer(200)
    u.GetWindowTextW(ctypes.c_void_p(u.GetForegroundWindow()), ten, 200)
    print(f"Bấm Chơi xong, cửa sổ đứng trước: {ten.value}")
    for ma in (0x58, 0x26, 0x0D):
        go(ma)
    if not dong_luc_choi:
        go(0x1B)  # Esc: menu trong game
    u.PostMessageW(ctypes.c_void_p(h), 0x0010, 0, 0)
    return bool(hop)


def du_lieu_thu(tam: str, game: Path) -> Path:
    du_lieu = Path(tam) / "AowVN Monika PC"
    du_lieu.mkdir()
    (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={game.as_posix()}\nbaiViet=true\ncuaSo=40,20,900,640,false\n", encoding="utf-8")
    return du_lieu


def ghi_nhan(app: Path, game: Path) -> None:
    """Thêm vào KHAI những gì app gọi bằng tên khi chạy trên máy Java. Không bao giờ bớt: chỗ nào lượt này không đi qua thì mục cũ vẫn còn."""
    thu = PC / "build/dich-thang/dll"
    thu.mkdir(parents=True, exist_ok=True)
    thu_vien(app, thu)
    for ve in ("DIRECT3D", "SOFTWARE_FAST"):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
            du_lieu = du_lieu_thu(tam, game)
            p = subprocess.Popen([graal() / "bin/java.exe", f"-agentlib:native-image-agent=config-merge-dir={KHAI}", f"-Dskiko.renderApi={ve}", f"-Dskiko.library.path={thu}", f"-Djna.boot.library.path={thu}",
                                  f"-Dcompose.application.resources.dir={app / 'app/resources'}", *(f"-D{k}={v}" for k, v in thuoc_tinh(app).items()), "-cp", ";".join(map(str, jar(app))), "vn.aow.monika.pc.MainKt", *sys.argv[4:]],
                                 env=os.environ | {"LOCALAPPDATA": tam})
            if not sys.argv[4:]:
                di_vong(p)
            print(f"{ve}: mã thoát {p.wait(240)}, game {'đã' if (du_lieu / 'nhat-ky/lan-choi-cuoi.txt').is_file() else 'không'} mở", flush=True)
    print("KHAI|" + base64.b64encode(gzip.compress((KHAI / "reachability-metadata.json").read_bytes())).decode())


def vo_exe(app: Path, lam: Path) -> Path:
    """Biểu tượng, tên, số phiên bản và tờ khai của .exe. Tờ khai như của bản Java: đọc đường dẫn có dấu, và để Windows không phóng mờ cửa sổ."""
    so = thuoc_tinh(app)["jpackage.app-version"]
    (lam / "vo.rc").write_text(f"""#pragma code_page(65001)
1 ICON "{(PC / 'build/monika.ico').as_posix()}"
1 24 "{(PC / 'dong-goi/utf8.manifest').as_posix()}"
1 VERSIONINFO
FILEVERSION {so.replace('.', ',')},0
PRODUCTVERSION {so.replace('.', ',')},0
BEGIN
  BLOCK "StringFileInfo"
  BEGIN
    BLOCK "042A04B0"
    BEGIN
      VALUE "CompanyName", "AowVN"
      VALUE "FileDescription", "AowVN Monika"
      VALUE "FileVersion", "{so}"
      VALUE "InternalName", "MonikaPC"
      VALUE "OriginalFilename", "MonikaPC.exe"
      VALUE "ProductName", "AowVN Monika"
      VALUE "ProductVersion", "{so}"
    END
  END
  BLOCK "VarFileInfo"
  BEGIN
    VALUE "Translation", 0x042A, 1200
  END
END
""", encoding="utf-8")
    return lam / "vo.res"


def dich(app: Path) -> None:
    """Thay MonikaPC.exe của gói bằng bản dịch thẳng. MonikaGame.exe và máy Java ở lại, chỉ để chạy game Java."""
    lam = PC / "build/dich-thang/lam"
    shutil.rmtree(lam, ignore_errors=True)
    (lam / "kem").mkdir(parents=True)
    (lam / "kem/ban-dung.properties").write_text("".join(f"{k}={v}\n" for k, v in thuoc_tinh(app).items()), encoding="utf-8")
    subprocess.run(["attrib", "-R", str(app / "*"), "/S"], check=True)
    thu_vien(app, app)
    lop = ";".join(map(str, jar(app)))
    subprocess.run([graal() / "bin/java.exe", "-Dstdout.encoding=UTF-8", O_DAY / "QuetDll.java", lam / "jni/reachability-metadata.json", lop, *(graal() / f"bin/{t}.dll" for t in ("awt", "fontmanager", "javajpeg", "lcms")),
                    app / "skiko-windows-x64.dll", app / "jnidispatch.dll"], check=True)
    lenh = [*TUY_CHON, f"-H:NativeLinkerOption={vo_exe(app, lam).as_posix()}", f"-H:ConfigurationFileDirectories={KHAI.as_posix()},{(lam / 'jni').as_posix()}",
            "-cp", f"{lop};{lam / 'kem'}".replace("\\", "/"), "-o", (lam / "MonikaPC").as_posix(), "vn.aow.monika.pc.MainKt"]
    (lam / "lenh.txt").write_text("\n".join(f'"{x}"' for x in lenh), encoding="utf-8")
    vs = subprocess.run([Path(os.environ["ProgramFiles(x86)"]) / "Microsoft Visual Studio/Installer/vswhere.exe", "-latest", "-products", "*", "-property", "installationPath"], capture_output=True, text=True, check=True).stdout.strip()
    bat = lam / "dich.bat"
    bat.write_text(f'@call "{vs}\\VC\\Auxiliary\\Build\\vcvars64.bat" >nul\n@rc /nologo "{lam / "vo.rc"}" || exit /b 1\n@call "{graal()}\\bin\\native-image.cmd" "@{lam / "lenh.txt"}"\n', encoding="utf-8")
    if subprocess.run(["cmd", "/c", str(bat)]).returncode:
        sys.exit("LỖI: không dịch được")
    for f in [lam / "MonikaPC.exe", *lam.glob("*.dll")]:
        shutil.copy2(f, app)
    (app / "bin").mkdir(exist_ok=True)
    shutil.move(app / "jawt.dll", app / "bin/jawt.dll")  # Skia chỉ tìm tệp này ở <java.home>/bin
    don(app)
    print("ĐẠT:", ", ".join(f"{f.name} {f.stat().st_size / 2**20:.1f} MB" for f in sorted(app.iterdir()) if f.is_file()))


def don(app: Path) -> None:
    """Bỏ phần chỉ giao diện cần: từ nay nó nằm trong MonikaPC.exe. Tệp .jar nào có lớp mà game Java từng nạp thì ở lại."""
    can = {d.split(" ")[0] + ".class" for d in (app / "app/lop-game.txt").read_text(encoding="utf-8").splitlines() if d and d[0] not in "#@"}
    bo = [j for j in jar(app) if not can & set(zipfile.ZipFile(j).namelist())]
    cfg = app / "app/MonikaGame.cfg"
    cfg.write_text("\n".join(d for d in cfg.read_text(encoding="utf-8").splitlines() if not any(d.endswith(f"\\{j.name}") for j in bo)) + "\n", encoding="utf-8")
    # Trang tạo trang ghép và phat-hanh.py đọc số phiên bản ở tệp này.
    (app / "app/MonikaPC.cfg").write_text("[JavaOptions]\n" + "".join(f"java-options=-D{k}={v}\n" for k, v in thuoc_tinh(app).items()), encoding="utf-8")
    for f in [*bo, app / "app/skiko-windows-x64.dll", app / "app/icudtl.dat"]:
        f.unlink(missing_ok=True)
    print("còn lại cho game Java:", ", ".join(f"{j.name} {j.stat().st_size / 2**20:.1f} MB" for j in jar(app)))


def chu_trong(h: int) -> str:
    import ctypes
    ten = ctypes.create_unicode_buffer(300)
    ctypes.windll.user32.SendMessageTimeoutW(ctypes.c_void_p(h), 0x000D, 300, ten, 2, 500, None)
    return ten.value


def cua_so(pid: int) -> list[str]:
    """Chữ trong mọi cửa sổ đang hiện của một chương trình, để biết nó đang chờ gì."""
    import ctypes
    u, chu = ctypes.windll.user32, []

    @ctypes.WINFUNCTYPE(ctypes.c_int, ctypes.c_void_p, ctypes.c_void_p)
    def xem(h, sau):
        ai, lop = ctypes.c_ulong(), ctypes.create_unicode_buffer(60)
        u.GetWindowThreadProcessId(ctypes.c_void_p(h), ctypes.byref(ai))
        if ai.value == pid and u.IsWindowVisible(ctypes.c_void_p(h)):
            u.GetClassNameW(ctypes.c_void_p(h), lop, 60)
            if ten := chu_trong(h):
                chu.append(f"{lop.value}: {ten}")
            if not sau:
                u.EnumChildWindows(ctypes.c_void_p(h), xem, ctypes.c_void_p(1))
        return 1

    u.EnumWindows(xem, None)
    return chu


def thu_hop(lenh: list) -> bool:
    """Gõ tên tệp cần mở, lưu với tên gợi ý, chọn luôn thư mục đang mở, rồi trả lời Có và Không, như người dùng; tên có dấu."""
    import ctypes
    u = ctypes.windll.user32
    u.FindWindowW.restype = u.GetDlgItem.restype = ctypes.c_void_p
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        cho = Path(tam).resolve() / "Thư mục thử"
        cho.mkdir()
        (cho / "ghi chú.txt").write_text("x")
        p = subprocess.Popen([*lenh, "--tu-kiem-hop", cho, cho / "ket-qua"], stderr=subprocess.PIPE)
        for ten, chu, nut in (("Thử chọn tệp", cho / "ghi chú.txt", 1), ("Thử lưu tệp", None, 1), ("Thử chọn thư mục", None, 1), ("Thử hỏi", None, 6), ("Thử hỏi", None, 7)):
            het = time.time() + 20
            while not ((h := u.FindWindowW("#32770", ten)) and u.IsWindowVisible(ctypes.c_void_p(h))) and time.time() < het and p.poll() is None:
                time.sleep(0.05)
            time.sleep(1)
            if not h:
                print(f"Không thấy hộp '{ten}', đang mở: {cua_so(p.pid)}")
                break
            if chu:
                o: list[int] = []

                @ctypes.WINFUNCTYPE(ctypes.c_int, ctypes.c_void_p, ctypes.c_void_p)
                def tim(con, _):
                    lop = ctypes.create_unicode_buffer(40)
                    u.GetClassNameW(ctypes.c_void_p(con), lop, 40)
                    if lop.value == "Edit" and u.IsWindowVisible(ctypes.c_void_p(con)):
                        o.append(con)
                    return 1

                u.EnumChildWindows(ctypes.c_void_p(h), tim, None)
                if o:
                    u.SendMessageW(ctypes.c_void_p(o[-1]), 0x000C, None, ctypes.c_wchar_p(str(chu)))
            u.PostMessageW(ctypes.c_void_p(h), 0x0111, nut, None)
            time.sleep(0.7)
        try:
            p.wait(10)
        except subprocess.TimeoutExpired:
            print(f"Còn treo, cửa sổ đang mở: {cua_so(p.pid)}")
            p.kill()
        loi = p.stderr.read().decode("utf-8", "replace")
        duoc = (cho / "ket-qua").read_text(encoding="utf-8").splitlines() if (cho / "ket-qua").is_file() else []
        duoc[1:2] = [Path(x).name for x in duoc[1:2]]  # hộp lưu mở ở Tài liệu của máy, với tên app gợi ý
        can = [str(cho / "ghi chú.txt"), "bản lưu.zip", str(cho), "true", "false"]
        print(f"{'ĐẠT' if duoc == can else 'LỖI'}: các hộp của Windows {duoc}", loi[:3000])
        return duoc == can


def thu(app: Path, game: Path) -> None:
    """Mở bản chạy thẳng, dùng như người chơi hai lần, lần sau đóng app giữa lúc chơi; in mọi thứ nó kể. Lời báo lỗi nào cũng là hỏng."""
    hong = []
    for dong in (False, True):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
            du_lieu, ke = du_lieu_thu(tam, game), Path(tam) / "ke.txt"
            with open(ke, "wb") as f:
                p = subprocess.Popen([app / "MonikaPC.exe", *sys.argv[4:]], env=os.environ | {"LOCALAPPDATA": tam}, stdout=f, stderr=f)
                du = di_vong(p, dong)
                try:
                    ma = p.wait(30)
                except subprocess.TimeoutExpired:
                    ma = "không chịu thoát"
                    p.kill()
            loi = ke.read_text(encoding="utf-8", errors="replace")
            print(loi[:8000])
            for f in sorted((du_lieu / "nhat-ky").glob("*.txt")):
                print(f"-- {f.name}\n{f.read_text(encoding='utf-8', errors='replace')[-2500:]}")
            choi = du_lieu / "nhat-ky/lan-choi-cuoi.txt"
            dat = du and ma == 0 and "\tat " not in loi and choi.is_file() and "lượt hình" in choi.read_text(encoding="utf-8", errors="replace")
            print(f"{'ĐẠT' if dat else 'LỖI'}: đóng {'giữa lúc chơi' if dong else 'khi đang mở menu'}, mã thoát {ma}")
            hong += [] if dat else [dong]
    sys.exit(not thu_hop([app / "MonikaPC.exe"]) or bool(hong))


if __name__ == "__main__":
    if sys.argv[1] == "dich":
        dich(Path(sys.argv[2]).resolve())
    else:
        {"ghi-nhan": ghi_nhan, "thu": thu}[sys.argv[1]](Path(sys.argv[2]).resolve(), Path(sys.argv[3]).resolve())
