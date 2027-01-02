#!/usr/bin/env python3
"""Ghi danh sách lớp Java mà game Java cần, để máy người dùng dựng kho lớp ghi sẵn (ClassArchive.kt) từ đó:

    tao-lop.py <thư mục MonikaPC>            chạy trước dich-thang/dich.py
    tao-lop.py <thư mục MonikaPC> --kiem     dựng kho ngay tại chỗ như bộ cài làm, rồi kiểm là dùng được

Chạy trên Windows, sau khi gói đã đủ tệp: chơi thử một game, máy Java ghi lại đã nạp lớp nào. Xem docs/dac-ta/V217, phần "RAM và lúc mở".
"""
import importlib.util
import os
import shutil
import subprocess
import sys
import tempfile
import time
from pathlib import Path

O_DAY = Path(__file__).resolve().parent


def mo(tep: Path, du_lieu: Path, java: str, *them: str, **kieu) -> subprocess.Popen:
    """Đường dẫn trong [java] không được có dấu cách."""
    return subprocess.Popen([tep, *them], env=os.environ | {"LOCALAPPDATA": str(du_lieu), "_JAVA_OPTIONS": java}, **kieu)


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


def kiem(app: Path) -> None:
    """Kho phải dùng được: lớp mở đầu của Monika phải đến từ kho chứ không đọc từ tệp .jar."""
    dau = time.time()
    ma = subprocess.run([app / "MonikaGame.exe", "--ghi-kho"]).returncode
    print(f"dựng kho: mã thoát {ma} sau {time.time() - dau:.1f} giây: {[f'{f.name} {f.stat().st_size / 2**20:.1f} MB' for f in (app / 'app').glob('*.jsa*')]}")
    lop = app / "kiem-kho.txt"
    mo(app / "MonikaGame.exe", app, f"-Xlog:class+load:file={lop.name}", "--kiem-kho", cwd=app).wait(60)
    dong = lop.read_text(encoding="utf-8", errors="replace").splitlines() if lop.is_file() else []
    print(f"{sum('shared objects file' in d for d in dong)} trong {len(dong)} lớp lấy từ kho")
    if ma or not any("vn.aow.monika.pc.MainKt source: shared objects file" in d for d in dong):
        sys.exit(f"LỖI: không dùng được kho lớp: {dong[-5:]}")
    lop.unlink()


def main() -> None:
    app = Path(sys.argv[1]).resolve()
    if "--kiem" in sys.argv:
        return kiem(app)
    subprocess.run(["attrib", "-R", str(app / "*"), "/S"], check=True)
    shutil.copy2(app / "app/MonikaPC.cfg", app / "app/MonikaGame.cfg")
    lop_java(app)


if __name__ == "__main__":
    main()
