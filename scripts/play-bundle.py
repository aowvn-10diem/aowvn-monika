#!/usr/bin/env python3
"""V212: chuẩn bị lõi và Ruffle đóng sẵn cho AAB bản Google Play (dùng trong .github/workflows/bundle-play.yml).

Chỉ đọc tệp khóa và artifact đã dựng; không tải gì (Ruffle do workflow tải bằng curl rồi đưa vào đây kiểm).

  plan                     ma trận lõi × ABI bản Play, lấy từ kế hoạch dựng V198 (prepare-core-build.py)
  ruffle-url               in link tarball Ruffle đã ghim (chỉ registry.npmjs.org)
  ruffle --tarball --out   kiểm integrity/SHA-256 tarball và từng tệp, chép vào <out>/<assetDir>/
  stage --artifacts --jni --assets --report [--modules]
                           kiểm gói lõi đã dựng (SHA256SUMS, manifest, commit, ABI, căn trang 16 KB, SHA khóa),
                           đổ .so vào <jni>/<abi>/lib<core>_libretro_android.so, tệp hệ thống vào
                           <assets>/play-cores/system/<core>.zip, ghi danh sách lõi + giấy phép vào <report>.
                           Có --modules (V212 PR 2b): mỗi lõi vào thư mục module riêng <modules>/<core>/jni|assets/...
                           (module Play Feature Delivery :playcore_<core>), gói chính không có lõi nào.
  modules                  kiểm mỗi lõi trong tệp khóa có module playcores/<core> (tải khi cần, gộp vào APK chung,
                           không mã) và tên hiện cho người chơi; in danh sách module
  aab --aab (--modules|--base)
                           kiểm lõi trong AAB nằm đúng chỗ: mỗi lõi trong module playcore_<core> của nó (--modules)
                           hoặc trong gói chính (--base), không lẫn hai nơi
  apk --apk                kiểm APK tách từ AAB có đủ lõi, tệp hệ thống, Ruffle như tệp khóa; in bảng hệ có lõi
"""
import argparse
import base64
import hashlib
import importlib.util
import io
import json
import re
import struct
import sys
import tarfile
import zipfile
from pathlib import Path, PurePosixPath

ROOT = Path(__file__).resolve().parents[1]
PLAY_LOCK = ROOT / "engines/play-cores.lock.json"
SOURCES_LOCK = ROOT / "engines/sources.lock.json"
CONFIG = ROOT / "config/monika-config.json"
# Nhãn Non-commercial: không bao giờ vào bản Play (cùng danh sách với scripts/play-config.py).
NON_COMMERCIAL_CORES = frozenset({"snes9x", "genesis_plus_gx"})
ABI_MACHINE = {"arm64-v8a": (2, 183), "armeabi-v7a": (1, 40)}
# Play bắt buộc mọi .so 64-bit của app targetSdk 35+ căn trang 16 KB.
PAGE_ALIGN = 16384
PAGE_ALIGN_ABIS = frozenset({"arm64-v8a"})
RUFFLE_REGISTRY = "https://registry.npmjs.org/"
SAFE_NAME = re.compile(r"[A-Za-z0-9][A-Za-z0-9._-]*")
SHA256 = re.compile(r"[0-9a-f]{64}")
# Tệp hệ thống lõi: lấy thư mục nào trong mã nguồn đã ghim, nén dưới tiền tố nào (đúng như SystemFilesCache đọc).
SYSTEM_FILES = {"ppsspp-system": ("assets/", "PPSSPP/")}
ZIP_TIME = (2020, 1, 1, 0, 0, 0)
# V212 PR 2b: module Play Feature Delivery của từng lõi (cấu hình chung ở build.gradle.kts gốc).
MODULES_DIR = ROOT / "playcores"
MODULE_TITLES = ROOT / "app/src/play/res/values/playcores.xml"
MODULE_PREFIX = "playcore_"
DIST_NS = "http://schemas.android.com/apk/distribution"
ANDROID_NS = "http://schemas.android.com/apk/res/android"
# Toàn văn giấy phép đóng trong assets bản Play (Cài đặt → Giấy phép). GPL/MPL đòi kèm toàn văn khi phát bản dựng.
LICENSE_TEXTS = ROOT / "app/src/play/assets/licenses/spdx"
# Thành phần ngoài tệp khóa luôn có trong bản Play (danh sách ở app/build.gradle.kts, playLicenses).
EXTRA_LICENSES = ("GPL-3.0-only", "Apache-2.0", "MIT", "LGPL-2.1-only", "EPL-1.0", "Zlib")


def _corebuild():
    spec = importlib.util.spec_from_file_location("corebuild", ROOT / "scripts/prepare-core-build.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


def sha256(data):
    return hashlib.sha256(data).hexdigest()


def load_play_lock(path=PLAY_LOCK):
    lock = json.loads(Path(path).read_text(encoding="utf-8"))
    if lock.get("schemaVersion") != 1:
        raise ValueError("play-cores.lock.json: phiên bản chưa hỗ trợ")
    if lock.get("jniName") != "lib{core}_libretro_android.so":
        raise ValueError("play-cores.lock.json: jniName phải là lib{core}_libretro_android.so")
    cores = lock.get("cores") or {}
    if not cores:
        raise ValueError("play-cores.lock.json: không có lõi")
    for name, core in cores.items():
        if name in NON_COMMERCIAL_CORES:
            raise ValueError("Lõi nhãn Non-commercial không được vào bản Play: " + name)
        if not re.fullmatch(r"[a-z0-9_]+", name):
            raise ValueError("Tên lõi lạ: " + name)
        if core.get("source") != "engines/sources.lock.json#cores." + name:
            raise ValueError("Lõi Play phải trỏ đúng công thức V198 của chính nó: " + name)
        abis = core.get("abis") or []
        if not abis or len(set(abis)) != len(abis) or set(abis) - set(ABI_MACHINE):
            raise ValueError("ABI lõi Play trống, trùng hoặc lạ: " + name)
        pinned = core.get("sha256") or {}
        if set(pinned) - set(abis) or any(not SHA256.fullmatch(v) for v in pinned.values()):
            raise ValueError("sha256 lõi Play sai dạng hoặc ngoài ABI: " + name)
        if core.get("systemFiles") not in (None, *SYSTEM_FILES):
            raise ValueError("Tệp hệ thống lõi chưa hỗ trợ: " + name)
    return lock


def check_modules(play_lock, modules_dir=MODULES_DIR, titles=MODULE_TITLES):
    """Mỗi lõi trong tệp khóa có đúng một module tải khi cần; không có module thừa (lõi đã gỡ khỏi bản Play)."""
    import xml.etree.ElementTree as ET
    cores = set(play_lock["cores"])
    modules_dir, titles = Path(modules_dir), Path(titles)
    present = {d.name for d in modules_dir.iterdir() if d.is_dir()} if modules_dir.is_dir() else set()
    errors = [f"thiếu module playcores/{c}" for c in sorted(cores - present)]
    errors += [f"module thừa playcores/{c} (lõi không còn trong tệp khóa)" for c in sorted(present - cores)]
    names = {}
    if titles.is_file():
        names = {e.get("name"): (e.text or "").strip() for e in ET.parse(titles).getroot().iter("string")}
    for core in sorted(cores & present):
        manifest = modules_dir / core / "src/main/AndroidManifest.xml"
        try:
            root = ET.parse(manifest).getroot()
        except (OSError, ET.ParseError) as error:
            errors.append(f"{core}: manifest hỏng ({error})")
            continue
        module = root.find(f"{{{DIST_NS}}}module")
        title = f"@string/{MODULE_PREFIX}title_{core}"
        if module is None or module.get(f"{{{DIST_NS}}}title") != title:
            errors.append(f"{core}: dist:module phải có dist:title=\"{title}\"")
            continue
        delivery = module.find(f"{{{DIST_NS}}}delivery")
        if delivery is None or [c.tag for c in delivery] != [f"{{{DIST_NS}}}on-demand"]:
            errors.append(f"{core}: chỉ được giao khi cần (dist:on-demand)")
        fusing = module.find(f"{{{DIST_NS}}}fusing")
        if fusing is None or fusing.get(f"{{{DIST_NS}}}include") != "true":
            errors.append(f"{core}: thiếu dist:fusing include=true (APK chung tách từ AAB phải có lõi)")
        app = root.find("application")
        if app is None or app.get(f"{{{ANDROID_NS}}}hasCode") != "false" or len(app):
            errors.append(f"{core}: module lõi không được có mã hay thành phần (application hasCode=false, rỗng)")
        if any(child.tag not in (f"{{{DIST_NS}}}module", "application") for child in root):
            errors.append(f"{core}: manifest module chỉ được có dist:module và application")
        if not names.get(f"{MODULE_PREFIX}title_{core}"):
            errors.append(f"{core}: thiếu tên module trong {titles.relative_to(ROOT) if titles.is_relative_to(ROOT) else titles}")
    if errors:
        raise ValueError("Module lõi bản Play chưa đạt:\n- " + "\n- ".join(errors))
    return [MODULE_PREFIX + c for c in sorted(cores)]


def spdx_ids(expression):
    """`MIT OR Apache-2.0` → ["MIT", "Apache-2.0"]; `GPL-2.0-or-later` → ["GPL-2.0"] (cùng quy tắc với PlayLicenses.kt)."""
    ids = []
    for part in re.split(r" OR | AND ", expression):
        part = part.strip().strip("()")
        for suffix in ("-only", "-or-later"):
            if part.endswith(suffix):
                part = part[: -len(suffix)]
        if part and part not in ids:
            ids.append(part)
    return ids


def check_license_texts(play_lock, texts_dir=LICENSE_TEXTS):
    """Mọi giấy phép của lõi, Ruffle và thành phần đi kèm phải có toàn văn trong assets bản Play; thiếu là dừng."""
    expressions = [(core, d["license"]) for core, d in sorted(play_lock["cores"].items())]
    expressions.append(("ruffle", play_lock["ruffle"]["license"]))
    expressions += [("đi kèm", e) for e in EXTRA_LICENSES]
    missing, found = [], set()
    for owner, expression in expressions:
        for spdx in spdx_ids(expression):
            path = Path(texts_dir) / f"{spdx}.txt"
            if not path.is_file() or path.stat().st_size < 500:
                missing.append(f"{owner}: {spdx}")
            found.add(spdx)
    if missing:
        raise ValueError("thiếu toàn văn giấy phép trong app/src/play/assets/licenses/spdx: " + ", ".join(missing))
    return sorted(found)


def plan(play_lock, corebuild=None, sources_lock=SOURCES_LOCK, config=CONFIG):
    """Ma trận dựng: đúng các cặp lõi × ABI của bản Play, mỗi cặp phải có trong kế hoạch V198."""
    corebuild = corebuild or _corebuild()
    sources = corebuild.load_lock(Path(sources_lock), Path(config))
    full = {(i["core"], i["abi"]): i for i in corebuild.plan(sources)["include"]}
    include = []
    for name, core in sorted(play_lock["cores"].items()):
        recipe = sources["cores"].get(name)
        if recipe is None:
            raise ValueError("Lõi Play chưa có công thức V198: " + name)
        if core.get("license") != recipe["license"]:
            raise ValueError("Giấy phép lõi Play khác công thức V198: " + name)
        for abi in core["abis"]:
            item = full.get((name, abi))
            if item is None:
                raise ValueError("Công thức V198 chưa dựng " + name + "/" + abi)
            include.append({**item, "commit": recipe["commit"]})
    return {"include": include}, sources["toolchain"]["cmake"]


def ruffle_url(play_lock):
    ruffle = play_lock["ruffle"]
    package, version = ruffle["package"], ruffle["version"]
    if not re.fullmatch(r"@[a-z0-9-]+/[a-z0-9-]+", package) or not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Gói/phiên bản Ruffle lạ")
    expected = f"{RUFFLE_REGISTRY}{package}/-/{package.split('/')[1]}-{version}.tgz"
    if ruffle["tarball"] != expected:
        raise ValueError("Link Ruffle phải là tarball đúng gói/phiên bản trên registry.npmjs.org")
    return expected


def stage_ruffle(play_lock, tarball, out):
    """Kiểm tarball (sha512 integrity + SHA-256) rồi chỉ chép đúng các tệp lock khai, phẳng, không thư mục con."""
    ruffle = play_lock["ruffle"]
    ruffle_url(play_lock)
    data = Path(tarball).read_bytes()
    algo, _, value = ruffle["integrity"].partition("-")
    if algo != "sha512" or base64.b64decode(value) != hashlib.sha512(data).digest():
        raise ValueError("Ruffle: integrity sha512 không khớp lock")
    if sha256(data) != ruffle["tarballSha256"]:
        raise ValueError("Ruffle: SHA-256 tarball không khớp lock")
    if not SAFE_NAME.fullmatch(ruffle["assetDir"]):
        raise ValueError("Ruffle: assetDir lạ")
    target = Path(out) / ruffle["assetDir"]
    if target.exists() and any(target.iterdir()):
        raise ValueError("Ruffle: thư mục đích đã có tệp; không ghi đè")
    target.mkdir(parents=True, exist_ok=True)
    files = ruffle["files"]
    if not files or "ruffle.js" not in files:
        raise ValueError("Ruffle: lock thiếu ruffle.js")
    with tarfile.open(fileobj=io.BytesIO(data), mode="r:gz") as archive:
        members = {m.name: m for m in archive.getmembers()}
        for name, digest in sorted(files.items()):
            if not SAFE_NAME.fullmatch(name) or ".." in name or not SHA256.fullmatch(digest):
                raise ValueError("Ruffle: tên/SHA tệp lạ: " + name)
            member = members.get("package/" + name)
            if member is None or not member.isfile():
                raise ValueError("Ruffle: tarball thiếu tệp " + name)
            content = archive.extractfile(member).read()
            if sha256(content) != digest:
                raise ValueError("Ruffle: SHA-256 không khớp lock: " + name)
            (target / name).write_bytes(content)
    return sorted(files)


def load_alignments(data):
    """p_align của mọi PT_LOAD (ELF little-endian 32/64-bit)."""
    if len(data) < 52 or data[:4] != b"\x7fELF" or data[5] != 1 or data[4] not in (1, 2):
        raise ValueError("không phải ELF little-endian")
    if data[4] == 2:
        phoff, = struct.unpack_from("<Q", data, 32)
        phentsize, phnum = struct.unpack_from("<HH", data, 54)
        layout, need = "<IIQQQQQQ", 56
    else:
        phoff, = struct.unpack_from("<I", data, 28)
        phentsize, phnum = struct.unpack_from("<HH", data, 42)
        layout, need = "<IIIIIIII", 32
    if phentsize < need or phoff + phnum * phentsize > len(data):
        raise ValueError("bảng program header hỏng")
    aligns = []
    for index in range(phnum):
        fields = struct.unpack_from(layout, data, phoff + index * phentsize)
        if fields[0] == 1:  # PT_LOAD
            aligns.append(fields[7])
    if not aligns:
        raise ValueError("không có PT_LOAD")
    return aligns


def check_elf(data, abi):
    cls, machine = ABI_MACHINE[abi]
    if (len(data) < 20 or data[:4] != b"\x7fELF" or data[4] != cls
            or int.from_bytes(data[18:20], "little") != machine or int.from_bytes(data[16:18], "little") != 3):
        raise ValueError("ELF sai ABI hoặc không phải thư viện động")
    return min(load_alignments(data))


def empty_library(abi):
    """Thư viện ELF rỗng (chỉ header và một PT_LOAD căn 16 KB), để module có đủ thư mục ABI."""
    cls, machine = ABI_MACHINE[abi]
    ehsize, phentsize = (64, 56) if cls == 2 else (52, 32)
    size = ehsize + phentsize
    ident = b"\x7fELF" + bytes((cls, 1, 1)) + bytes(9)
    if cls == 2:
        header = ident + struct.pack("<HHIQQQIHHHHHH", 3, machine, 1, 0, ehsize, 0, 0, ehsize, phentsize, 1, 0, 0, 0)
        segment = struct.pack("<IIQQQQQQ", 1, 4, 0, 0, 0, size, size, PAGE_ALIGN)
    else:
        flags = 0x05000000  # ARM EABI5
        header = ident + struct.pack("<HHIIIIIHHHHHH", 3, machine, 1, 0, ehsize, 0, flags, ehsize, phentsize, 1, 0, 0, 0)
        segment = struct.pack("<IIIIIIII", 1, 0, 0, 0, size, size, 4, PAGE_ALIGN)
    return header + segment


def read_sums(path):
    sums = {}
    for line in Path(path).read_text(encoding="utf-8").splitlines():
        digest, _, name = line.partition("  ")
        if SHA256.fullmatch(digest) and name:
            sums[name] = digest
    return sums


def verified_file(directory, name):
    """Tệp trong artifact một lõi, phải có trong SHA256SUMS của chính artifact đó và khớp."""
    sums_path = directory / "SHA256SUMS"
    if not sums_path.is_file():
        raise ValueError(f"{directory.name}: thiếu SHA256SUMS")
    path = directory / name
    if not path.is_file() or path.is_symlink():
        raise ValueError(f"{directory.name}: thiếu {name}")
    expected = read_sums(sums_path).get(name)
    if expected is None or sha256(path.read_bytes()) != expected:
        raise ValueError(f"{directory.name}: {name} không khớp SHA256SUMS")
    return path


def deterministic_zip(entries, target):
    with zipfile.ZipFile(target, "w", zipfile.ZIP_DEFLATED) as archive:
        for name, content in sorted(entries.items()):
            info = zipfile.ZipInfo(name, ZIP_TIME)
            info.compress_type = zipfile.ZIP_DEFLATED
            info.external_attr = 0o100644 << 16
            archive.writestr(info, content)


def system_zip(source_tarball, core_id, kind, target):
    """Tệp hệ thống từ đúng commit đã ghim: <core>/<thư mục> trong mã nguồn → <tiền tố>/... trong zip."""
    folder, prefix = SYSTEM_FILES[kind]
    root = PurePosixPath(core_id) / folder
    entries = {}
    with tarfile.open(source_tarball, mode="r:gz") as archive:
        for member in archive:
            path = PurePosixPath(member.name)
            if not member.isfile() or root not in path.parents:
                continue
            relative = path.relative_to(root)
            if ".." in relative.parts or relative.is_absolute():
                raise ValueError("Đường lạ trong mã nguồn: " + member.name)
            entries[prefix + relative.as_posix()] = archive.extractfile(member).read()
    if not entries:
        raise ValueError(f"{core_id}: mã nguồn không có thư mục {folder}")
    deterministic_zip(entries, target)
    return len(entries)


def stage(play_lock, artifacts, jni, assets, report, sources_lock=SOURCES_LOCK, modules=None):
    """Kiểm và đổ lõi. Gom mọi lỗi rồi mới báo, để một lượt chạy thấy hết lõi hỏng.

    [modules] (V212 PR 2b): đổ lõi vào thư mục module riêng thay cho [jni]/[assets] của gói chính.
    """
    sources = json.loads(Path(sources_lock).read_text(encoding="utf-8"))
    artifacts, jni, assets, report = map(Path, (artifacts, jni, assets, report))
    modules = Path(modules) if modules else None
    for directory in (jni, assets / "play-cores", *([modules] if modules else [])):
        if directory.exists() and any(directory.iterdir()):
            raise ValueError(f"{directory} đã có tệp; không ghi đè")
    rows, errors, filled = [], [], json.loads(json.dumps(play_lock))
    for name, core in sorted(play_lock["cores"].items()):
        recipe = sources["cores"][name]
        core_jni = modules / name / "jni" if modules else jni
        core_assets = modules / name / "assets" if modules else assets
        for abi in core["abis"]:
            where = artifacts / f"play-core-{name}-{abi}"
            try:
                pack_path = verified_file(where, f"{name}-{abi}.zip")
                with zipfile.ZipFile(pack_path) as pack:
                    manifest = json.loads(pack.read("manifest.json"))
                    so_name = name + "_libretro_android.so"
                    data = pack.read(so_name)
                    licenses = {n: pack.read(n) for n in pack.namelist()
                                if n.startswith("LICENSES/") or n in ("SOURCE.txt", "manifest.json")}
                for key, want in (("core", name), ("abi", abi), ("repository", recipe["repository"]),
                                  ("commit", recipe["commit"]), ("license", recipe["license"])):
                    if manifest.get(key) != want:
                        raise ValueError(f"manifest.{key} không khớp công thức V198")
                digest = sha256(data)
                if (manifest.get("files") or {}).get(so_name, {}).get("sha256") != digest:
                    raise ValueError("SHA-256 .so không khớp manifest")
                align = check_elf(data, abi)
                if abi in PAGE_ALIGN_ABIS and align < PAGE_ALIGN:
                    raise ValueError(f"chưa căn trang 16 KB (p_align {align}); Play từ chối")
                pinned = (core.get("sha256") or {}).get(abi)
                if pinned and pinned != digest:
                    raise ValueError(f"SHA-256 {digest} khác tệp khóa ({pinned})")
                filled["cores"][name].setdefault("sha256", {})[abi] = digest
                out = core_jni / abi / play_lock["jniName"].format(core=name)
                out.parent.mkdir(parents=True, exist_ok=True)
                out.write_bytes(data)
                for rel, content in licenses.items():
                    dest = report / "giay-phep" / f"{name}-{abi}" / rel
                    if ".." in PurePosixPath(rel).parts:
                        raise ValueError("Đường lạ trong gói lõi: " + rel)
                    dest.parent.mkdir(parents=True, exist_ok=True)
                    dest.write_bytes(content)
                rows.append({"core": name, "abi": abi, "module": MODULE_PREFIX + name if modules else "",
                             "systems": core["systems"], "repository": recipe["repository"],
                             "commit": recipe["commit"], "license": recipe["license"], "sha256": digest,
                             "size": len(data), "pAlign": align, "buildId": manifest.get("buildId", ""),
                             "builderCommit": manifest.get("builderCommit", ""),
                             "lockSha256": "khớp" if pinned else "chưa ghim"})
            except (ValueError, KeyError, OSError, zipfile.BadZipFile, json.JSONDecodeError) as error:
                errors.append(f"{name}/{abi}: {error}")
        kind = core.get("systemFiles")
        if kind:
            tarball = f"{name}-{recipe['commit']}-source.tar.gz"
            try:
                where = next((artifacts / f"play-core-{name}-{abi}" for abi in core["abis"]
                              if (artifacts / f"play-core-{name}-{abi}" / tarball).is_file()), None)
                if where is None:
                    raise ValueError("thiếu mã nguồn " + tarball)
                target = core_assets / "play-cores" / "system" / f"{name}.zip"
                target.parent.mkdir(parents=True, exist_ok=True)
                count = system_zip(verified_file(where, tarball), name, kind, target)
                rows.append({"core": name, "abi": "(tệp hệ thống)", "module": MODULE_PREFIX + name if modules else "",
                             "systems": core["systems"],
                             "repository": recipe["repository"], "commit": recipe["commit"],
                             "license": recipe["license"], "sha256": sha256(target.read_bytes()),
                             "size": target.stat().st_size, "pAlign": 0, "buildId": f"{count} tệp",
                             "builderCommit": "", "lockSha256": "—"})
            except (ValueError, OSError, tarfile.TarError) as error:
                errors.append(f"{name}/tệp hệ thống: {error}")
    if errors:
        raise ValueError("Lõi bản Play chưa đạt:\n- " + "\n- ".join(errors))
    if modules:
        # bundletool đòi mọi module có thư viện native cùng bộ ABI với gói chính, nên lõi chỉ có một ABI được thêm một
        # .so rỗng cho ABI còn lại. Tên khác tên lõi và PLAY_CORE_MODULES không ghi ABI đó, nên app không coi là có lõi.
        for name, core in sorted(play_lock["cores"].items()):
            for abi in sorted(set(ABI_MACHINE) - set(core["abis"])):
                target = modules / name / "jni" / abi / f"lib{name}_abi_placeholder.so"
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(empty_library(abi))
    write_report(report, rows, filled)
    return rows


def write_report(report, rows, filled):
    report.mkdir(parents=True, exist_ok=True)
    (report / "play-cores.json").write_text(json.dumps(rows, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    (report / "play-cores.lock.da-dien.json").write_text(
        json.dumps(filled, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    lines = ["# Lõi đóng sẵn trong AAB bản Google Play", "",
             "Mỗi lõi dựng từ mã nguồn ghim (engines/sources.lock.json). Mã nguồn tương ứng: kho và commit dưới đây;"
             " giấy phép từng lõi trong thư mục giay-phep/. Cột Nơi đóng: gói chính, hoặc module Play tải khi cần.", "",
             "| Lõi | ABI | Hệ | Giấy phép | Nguồn @ commit | SHA-256 | Cỡ | Tệp khóa | Nơi đóng |",
             "|---|---|---|---|---|---|---|---|---|"]
    for r in rows:
        lines.append(f"| {r['core']} | {r['abi']} | {', '.join(r['systems'])} | {r['license']} | "
                     f"{r['repository']} @ `{r['commit']}` | `{r['sha256']}` | {r['size']} | {r['lockSha256']} | "
                     f"{r.get('module') or 'gói chính'} |")
    (report / "LOI-VA-GIAY-PHEP.md").write_text("\n".join(lines) + "\n", encoding="utf-8")


def aab_layout(play_lock, aab, modules):
    """V212 PR 2b: lõi × ABI trong AAB ở đúng module (hoặc base khi tắt module); không lõi nào nằm hai nơi."""
    with zipfile.ZipFile(aab) as archive:
        names = set(archive.namelist())
    problems, lines = [], ["| Lõi | Nơi đóng trong AAB | ABI |", "|---|---|---|"]
    for name, core in sorted(play_lock["cores"].items()):
        so = play_lock["jniName"].format(core=name)
        home = MODULE_PREFIX + name if modules else "base"
        other = "base" if modules else MODULE_PREFIX + name
        for abi in core["abis"]:
            if f"{home}/lib/{abi}/{so}" not in names:
                problems.append(f"thiếu {home}/lib/{abi}/{so}")
        if any(n.startswith(f"{other}/lib/") and n.endswith("/" + so) for n in names):
            problems.append(f"{name} còn nằm ở {other}")
        if core.get("systemFiles"):
            asset = f"play-cores/system/{name}.zip"
            if f"{home}/assets/{asset}" not in names:
                problems.append(f"thiếu {home}/assets/{asset}")
            if f"{other}/assets/{asset}" in names:
                problems.append(f"tệp hệ thống {name} còn nằm ở {other}")
        if modules and f"{home}/manifest/AndroidManifest.xml" not in names:
            problems.append(f"thiếu module {home}")
        lines.append(f"| {name} | {home} | {', '.join(core['abis'])} |")
    if modules:
        extra = sorted({n.split("/", 1)[0] for n in names if n.startswith(MODULE_PREFIX)}
                       - {MODULE_PREFIX + c for c in play_lock["cores"]})
        problems += [f"module lạ {m} (không có trong tệp khóa)" for m in extra]
    if problems:
        raise ValueError("Lõi trong AAB chưa đúng chỗ: " + "; ".join(problems))
    return "\n".join(lines)


def apk_table(play_lock, apk):
    """APK tách từ AAB phải chứa đúng mọi lõi × ABI trong tệp khóa (bắt lỗi Gradle không đóng gói thư mục sinh ra)."""
    with zipfile.ZipFile(apk) as archive:
        names = set(archive.namelist())
    missing, lines = [], ["| Hệ | Lõi | " + " | ".join(sorted(ABI_MACHINE)) + " |",
                          "|---|---|" + "---|" * len(ABI_MACHINE)]
    for name, core in sorted(play_lock["cores"].items()):
        cells = []
        for abi in sorted(ABI_MACHINE):
            present = f"lib/{abi}/" + play_lock["jniName"].format(core=name) in names
            if abi in core["abis"] and not present:
                missing.append(f"{name}/{abi}")
            cells.append("có" if present else "—")
        if core.get("systemFiles") and f"assets/play-cores/system/{name}.zip" not in names:
            missing.append(f"{name}/tệp hệ thống")
        lines.append(f"| {', '.join(core['systems'])} | {name} | " + " | ".join(cells) + " |")
    ruffle = play_lock.get("ruffle")
    if ruffle:
        absent = [f for f in ruffle["files"] if f"assets/{ruffle['assetDir']}/{f}" not in names]
        missing += ["ruffle/" + f for f in absent]
        lines.append(f"| flash | ruffle {ruffle['version']} (assets) | " + " | ".join(
            ["—" if absent else "có"] * len(ABI_MACHINE)) + " |")
    if missing:
        raise ValueError("APK tách từ AAB thiếu: " + ", ".join(missing))
    return "\n".join(lines)


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--lock", type=Path, default=PLAY_LOCK)
    sub = parser.add_subparsers(dest="cmd", required=True)
    sub.add_parser("plan")
    sub.add_parser("ruffle-url")
    ruffle = sub.add_parser("ruffle")
    ruffle.add_argument("--tarball", type=Path, required=True)
    ruffle.add_argument("--out", type=Path, required=True)
    st = sub.add_parser("stage")
    for name in ("artifacts", "jni", "assets", "report"):
        st.add_argument("--" + name, type=Path, required=True)
    st.add_argument("--modules", type=Path, help="đổ mỗi lõi vào thư mục module Play riêng (V212 PR 2b)")
    sub.add_parser("modules")
    sub.add_parser("licenses")
    sub.add_parser("apk").add_argument("--apk", type=Path, required=True)
    aab = sub.add_parser("aab")
    aab.add_argument("--aab", type=Path, required=True)
    where = aab.add_mutually_exclusive_group(required=True)
    where.add_argument("--modules", action="store_true")
    where.add_argument("--base", action="store_true")
    args = parser.parse_args(argv)
    lock = load_play_lock(args.lock)
    if args.cmd == "plan":
        matrix, cmake = plan(lock)
        print("matrix=" + json.dumps(matrix, separators=(",", ":")))
        print("cmake=" + cmake)
    elif args.cmd == "ruffle-url":
        print(ruffle_url(lock))
    elif args.cmd == "ruffle":
        names = stage_ruffle(lock, args.tarball, args.out)
        print("ĐẠT: Ruffle " + lock["ruffle"]["version"] + " — " + ", ".join(names))
    elif args.cmd == "apk":
        print(apk_table(lock, args.apk))
    elif args.cmd == "aab":
        print(aab_layout(lock, args.aab, args.modules))
    elif args.cmd == "modules":
        print("ĐẠT: " + ", ".join(check_modules(lock)))
    elif args.cmd == "licenses":
        print("ĐẠT: toàn văn giấy phép " + ", ".join(check_license_texts(lock)))
    else:
        check_license_texts(lock)
        if args.modules:
            check_modules(lock)
        rows = stage(lock, args.artifacts, args.jni, args.assets, args.report, modules=args.modules)
        print("ĐẠT: " + ", ".join(f"{r['core']}/{r['abi']}" for r in rows))
    return 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except ValueError as error:
        print("LỖI: " + str(error), file=sys.stderr)
        sys.exit(1)
