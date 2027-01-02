#!/usr/bin/env python3
"""Dịch Monika PC thành một tệp .exe chạy thẳng, không cần máy Java (GraalVM native-image). Chạy trên Windows, cần Visual Studio C++.

    dich.py ghi-nhan <gói MonikaPC> <thư mục có đúng một game thử>   mở app trên máy Java của GraalVM, đi qua các màn, ghi lại thứ được gọi bằng tên
    dich.py thu <bản đã dịch> <thư mục có game thử> [tham số]       mở thử, in mọi lời báo lỗi
    dich.py dich <gói MonikaPC> <nơi ra>                            chép gói, thay MonikaPC.exe bằng bản dịch thẳng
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
KHAI = PC / "build/dich-thang/khai"  # thứ được gọi bằng tên: lớp, tệp đi kèm, hàm gọi từ mã C
GRAAL = "graalvm-community-jdk-25.0.2_windows-x64_bin.zip"
GRAAL_URL = f"https://github.com/graalvm/graalvm-ce-builds/releases/download/jdk-25.0.2/{GRAAL}"
GRAAL_SHA256 = "72edc27ce2dd3c156332144a339c97995745cae291205ed2f9b5cc26aa9cb422"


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


def tao_lop():
    spec = importlib.util.spec_from_file_location("lop", PC / "dong-goi/tao-lop.py")
    lop = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(lop)
    return lop


def ghi_nhan(app: Path, game: Path) -> None:
    lop = tao_lop()
    KHAI.mkdir(parents=True, exist_ok=True)
    thu = PC / "build/dich-thang/dll"
    thu.mkdir(exist_ok=True)
    thu_vien(app, thu)
    for ve in ("DIRECT3D", "SOFTWARE_FAST"):
        with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
            du_lieu = Path(tam) / "AowVN Monika PC"
            du_lieu.mkdir()
            (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={game.as_posix()}\nbaiViet=true\ncuaSo={lop.TRAI},{lop.TREN},{lop.RONG},{lop.CAO},false\n", encoding="utf-8")
            p = subprocess.Popen([graal() / "bin/java.exe", f"-agentlib:native-image-agent=config-merge-dir={KHAI}", f"-Dskiko.renderApi={ve}", f"-Dskiko.library.path={thu}", f"-Djna.boot.library.path={thu}",
                                  f"-Dcompose.application.resources.dir={app / 'app/resources'}", *(f"-D{k}={v}" for k, v in thuoc_tinh(app).items()), "-cp", ";".join(map(str, jar(app))), "vn.aow.monika.pc.MainKt"],
                                 env=os.environ | {"LOCALAPPDATA": tam})
            lop.dung_thu(p)
            print(f"{ve}: mã thoát {p.wait(120)}, game {'đã' if (du_lieu / 'nhat-ky/lan-choi-cuoi.txt').is_file() else 'không'} mở", flush=True)
    for f in KHAI.iterdir():
        print("KHAI|" + base64.b64encode(gzip.compress(f.read_bytes())).decode())


def sua_exe(exe: Path) -> None:
    """Cùng tờ khai với bản Java: đọc đường dẫn có dấu, và để Windows không phóng mờ cửa sổ."""
    mt = sorted(Path(os.environ["ProgramFiles(x86)"]).glob("Windows Kits/10/bin/*/x64/mt.exe"))[-1]
    subprocess.run([mt, "-nologo", "-manifest", PC / "dong-goi/utf8.manifest", f"-outputresource:{exe};#1"], check=True)


def dich(app: Path, ra: Path) -> None:
    shutil.rmtree(ra, ignore_errors=True)
    shutil.copytree(app, ra)
    subprocess.run(["attrib", "-R", str(ra / "*"), "/S"], check=True)
    lam = PC / "build/dich-thang/lam"
    shutil.rmtree(lam, ignore_errors=True)
    (lam / "kem").mkdir(parents=True)
    (lam / "kem/ban-dung.properties").write_text("".join(f"{k}={v}\n" for k, v in thuoc_tinh(app).items()), encoding="utf-8")
    lenh = ["-Os", "--gc=serial", "--enable-url-protocols=http,https", "-R:MaxNewSize=4m", "--no-fallback", "-H:+UnlockExperimentalVMOptions", "-H:+AddAllCharsets", f"-H:ConfigurationFileDirectories={KHAI.as_posix()}", "-H:IncludeResources=ban-dung.properties",
            "-Djava.awt.headless=false", "--enable-native-access=ALL-UNNAMED", "-H:NativeLinkerOption=/SUBSYSTEM:WINDOWS", "-H:NativeLinkerOption=/ENTRY:mainCRTStartup",
            "-cp", ";".join(p.as_posix() for p in [*jar(app), lam / "kem"]), "-o", (lam / "MonikaPC").as_posix(), "vn.aow.monika.pc.MainKt"]
    (lam / "lenh.txt").write_text("\n".join(f'"{x}"' for x in lenh), encoding="utf-8")
    vs = subprocess.run([Path(os.environ["ProgramFiles(x86)"]) / "Microsoft Visual Studio/Installer/vswhere.exe", "-latest", "-products", "*", "-property", "installationPath"], capture_output=True, text=True, check=True).stdout.strip()
    bat = lam / "dich.bat"
    bat.write_text(f'@call "{vs}\\VC\\Auxiliary\\Build\\vcvars64.bat" >nul\n@call "{graal()}\\bin\\native-image.cmd" "@{lam / "lenh.txt"}"\n', encoding="utf-8")
    if subprocess.run(["cmd", "/c", str(bat)]).returncode:
        sys.exit("LỖI: không dịch được")
    for f in [lam / "MonikaPC.exe", *lam.glob("*.dll")]:
        shutil.copy2(f, ra)
    thu_vien(app, ra)
    (ra / "bin").mkdir()
    shutil.move(ra / "jawt.dll", ra / "bin")  # Skia chỉ tìm tệp này ở <java.home>/bin
    sua_exe(ra / "MonikaPC.exe")
    print("ĐẠT:", ", ".join(f"{f.name} {f.stat().st_size / 2**20:.1f} MB" for f in sorted(ra.iterdir()) if f.is_file()))


def thu(app: Path, game: Path) -> None:
    """Mở bản chạy thẳng, đi qua các màn như lúc ghi nhận; in mọi thứ nó kể. Không có cửa sổ hay game không mở là hỏng."""
    import ctypes
    u = ctypes.windll.user32
    with tempfile.TemporaryDirectory(ignore_cleanup_errors=True) as tam:
        du_lieu = Path(tam) / "AowVN Monika PC"
        du_lieu.mkdir()
        (du_lieu / "cai-dat.properties").write_text(f"thuMucGame={game.as_posix()}\nbaiViet=true\ncuaSo=40,20,900,640,false\n", encoding="utf-8")
        ke = Path(tam) / "ke.txt"
        with open(ke, "wb") as f:
            p = subprocess.Popen([app / "MonikaPC.exe", *sys.argv[4:]], env=os.environ | {"LOCALAPPDATA": tam}, stdout=f, stderr=f)
            lop = tao_lop()
            thay = False
            for _ in range(75):
                time.sleep(0.2)
                thay = bool(u.FindWindowW(None, "AowVN Monika") and u.IsWindowVisible(ctypes.c_void_p(u.FindWindowW(None, "AowVN Monika"))))
                if thay or p.poll() is not None:
                    break
            if thay:
                lop.dung_thu(p)
            else:
                p.kill()
            ma = p.wait(60)
        print(ke.read_text(encoding="utf-8", errors="replace")[:20000])
        mo = (du_lieu / "nhat-ky/lan-choi-cuoi.txt").is_file()
        for f in sorted((du_lieu / "nhat-ky").glob("*.txt")) if (du_lieu / "nhat-ky").is_dir() else []:
            print(f"-- {f.name}\n{f.read_text(encoding='utf-8', errors='replace')[-3000:]}")
        print(f"{'ĐẠT' if thay and mo else 'LỖI'}: cửa sổ {thay}, game mở {mo}, mã thoát {ma}")
        sys.exit(not (thay and mo))


if __name__ == "__main__":
    viec, app, kia = sys.argv[1], Path(sys.argv[2]).resolve(), Path(sys.argv[3]).resolve()
    {"ghi-nhan": ghi_nhan, "dich": dich, "thu": thu}[viec](app, kia)
