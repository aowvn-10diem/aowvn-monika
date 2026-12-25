#!/usr/bin/env python3
"""Dựng FreeJ2ME-Plus (GPLv3) từ đúng commit đã ghim thành pc/build/java/freej2me.jar. Cần git và JDK 21.

Mới là phép thử V216: tệp này KHÔNG nằm trong kem-theo/, tức là không vào gói phát hành.
"""
import hashlib
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

NGUON = "https://github.com/TASEmulators/freej2me-plus"
COMMIT = "52b25f75824d247c23e352625be45157bfe87620"  # bản 1.53
# Sửa bốn dòng so với bản gốc (tệp, dòng cũ, dòng mới):
SUA = [
    # Mặc định lớp của game được tìm từ bộ nạp của cả chương trình, tức là từ mã của Monika.
    ("org/recompile/mobile/MIDletLoader.java", "super(new URL[] {url} );", "super(new URL[] {url}, MIDletLoader.class.getClassLoader());"),
    # Tệp phím ngoài /str/... chỉ có ở bản chạy trên web; rào cấm dò nó nên trình chạy dừng.
    ("org/recompile/freej2me/FreeJ2ME.java", "try { checkExtInputFile(); }", "try { if (false) checkExtInputFile(); }"),
    # Trình chạy chỉ nhận phím sau khi hàm mở game chạy xong: game chạy cả ván trong hàm đó, hoặc gói nhiều game, thì phím không ăn.
    ("org/recompile/freej2me/FreeJ2ME.java", "Mobile.getPlatform().runJar();", 'new Thread(() -> Mobile.getPlatform().runJar(), "MIDlet").start();'),
    # Bản gốc tự thêm TOP khi game chỉ ghi HCENTER, rồi lại từ chối chính số vừa thêm: bảng chọn của gói nhiều game chết vì dòng này.
    ("org/recompile/mobile/PlatformGraphics.java", 'throw new IllegalArgumentException("Invalid anchor combination: " + anchor + " " + vAlign);', ";"),
]


def dong_jar(jar: Path, tep: dict[str, Path], chinh: str | None) -> None:
    """Đóng gói theo thứ tự tên, giờ cố định: cùng mã nguồn, cùng javac thì ra cùng SHA-256."""
    with zipfile.ZipFile(jar, "w", zipfile.ZIP_DEFLATED, compresslevel=9) as z:
        def them(ten: str, du_lieu: bytes) -> None:
            z.writestr(zipfile.ZipInfo(ten, (2026, 1, 1, 0, 0, 0)), du_lieu, zipfile.ZIP_DEFLATED)
        if chinh is not None:
            them("META-INF/MANIFEST.MF", f"Manifest-Version: 1.0\n{chinh}\n".encode())
        for ten in sorted(tep):
            them(ten, tep[ten].read_bytes())


def bien_dich(nguon: list[Path], ra: Path, *them: str) -> dict[str, Path]:
    shutil.rmtree(ra, ignore_errors=True)
    ra.mkdir(parents=True)
    ds = ra.with_suffix(".txt")
    ds.write_text("\n".join(f'"{p.as_posix()}"' for p in nguon), encoding="utf-8")
    # Mức Java 8: bộ đọc lớp (ASM) trong trình chạy không hiểu lớp mới hơn.
    r = subprocess.run(["javac", "-nowarn", "-encoding", "UTF-8", "-source", "8", "-target", "8", "-d", str(ra), *them, f"@{ds}"],
                       capture_output=True, text=True, encoding="utf-8", errors="replace")
    if r.returncode:
        sys.exit("LỖI: javac\n" + r.stderr[-4000:])
    return {p.relative_to(ra).as_posix(): p for p in ra.rglob("*.class")}


def main() -> None:
    ra = Path(__file__).resolve().parent.parent / "build" / "java"
    ma = ra / "ma-nguon"
    if not (ma / ".git").is_dir():
        ma.mkdir(parents=True)
        subprocess.run(["git", "init", "-q", str(ma)], check=True)
    subprocess.run(["git", "-C", str(ma), "fetch", "-q", "--depth", "1", NGUON, COMMIT], check=True)
    subprocess.run(["git", "-C", str(ma), "-c", "core.autocrlf=false", "checkout", "-q", "--force", COMMIT], check=True)
    src = ma / "src"
    for tep_sua, cu, moi in SUA:
        noi_dung = (src / tep_sua).read_text(encoding="utf-8")
        if noi_dung.count(cu) != 1:
            sys.exit(f"LỖI: {tep_sua} không còn đúng một chỗ cần sửa")
        (src / tep_sua).write_text(noi_dung.replace(cu, moi), encoding="utf-8", newline="\n")
    nguon = [p for p in sorted(src.rglob("*.java"))
             if p.relative_to(src).parts[0] not in ("libretro", "win32pad") and not p.name.startswith("Libretro")]
    tep = bien_dich(nguon, ra / "lop")
    for goc, dau in ((ma / "resources", ""), (ma / "META-INF", "META-INF/")):
        tep |= {dau + p.relative_to(goc).as_posix(): p for p in goc.rglob("*") if p.is_file()}
    tep["LICENSE"] = ma / "LICENSE"
    jar = ra / "freej2me.jar"
    dong_jar(jar, tep, "Main-Class: org.recompile.freej2me.FreeJ2ME")
    print(f"freej2me.jar: {jar.stat().st_size} byte, sha256 {hashlib.sha256(jar.read_bytes()).hexdigest()}, {NGUON}/tree/{COMMIT}")


if __name__ == "__main__":
    main()
