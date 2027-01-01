#!/usr/bin/env python3
"""Gộp kết quả chơi thử (choi-thu.yml) thành một bảng đạt/lỗi theo hệ máy và nền tảng. Có LỖI, thiếu máy hoặc thiếu hệ nào thì thoát 1.

    choi-thu-bang.py <thư mục các artifact>      Biến: NEEDS (JSON kết quả các job), TAG, HE.
"""
from __future__ import annotations

import json
import os
import re
import sys
from pathlib import Path

CHE = ["Vào game", "Bấm phím", "Ô lưu", "Mở lại còn save", "Cheat", "Thoát", "Không sập"]
MAY = {"30": "Android 11", "34": "Android 14"}
NHOM = ("uu-tien", "con-lai", "3d")
# Không chạy được trên máy ảo x86_64: nói rõ để không ai tưởng đã thử.
CHI_MAY_THAT = [
    ("Nintendo 3DS", "lõi Citra cần OpenGL ES 3.2, máy ảo chỉ có 3.1"),
    ("Kirikiri", "engine ARM64 sập dưới lớp dịch ARM của máy ảo; thử bằng Firebase Test Lab hoặc điện thoại"),
    ("Ren'Py", "chạy bằng app ngoài JoiPlay"),
    ("Symbian", "chạy bằng app ngoài EKA2L1"),
]
WIN = {"nds": "Nintendo DS", "gba": "Game Boy Advance", "gbc": "Game Boy / Color", "nes": "NES / Famicom", "pce": "PC Engine", "lynx": "Atari Lynx",
       "a2600": "Atari 2600", "a7800": "Atari 7800", "ws": "WonderSwan", "ngp": "Neo Geo Pocket", "ps1": "PlayStation 1", "dc": "Sega Dreamcast"}


def o(kq: dict | None, ten: str) -> str:
    b = (kq or {}).get("buoc", {}).get(ten)
    return "–" if b is None else "✅" if b["dat"] else "❌"


def sach(x: str) -> str:
    return re.sub(r"[|<>`]", " ", x)


def android(goc: Path, he_chon: str) -> tuple[list[str], list[str]]:
    dong, loi, kq, them, bo = [], [], {}, [], []
    for api, ten in MAY.items():
        for nhom in NHOM:
            tep = goc / f"choi-thu-android-{api}-{nhom}" / "ket-qua.json"
            if not tep.is_file():
                if not he_chon:
                    loi.append(f"{ten}, nhóm {nhom}: máy ảo không trả kết quả")
                continue
            d = json.loads(tep.read_text(encoding="utf-8"))
            for ma, h in d["he"].items():
                kq.setdefault(ma, {})[api] = h
                if h.get("bo"):
                    bo.append(f"- {h['ten']} không thử trên {ten}: {h['bo']}.")
                if h.get("lan_dau"):
                    bo.append(f"- {h['ten']} trên {ten} đạt ở lần thử thứ hai. Lần đầu hỏng ở {sach(h['lan_dau'])}.")
                loi += [f"{ten} · {h['ten']} · {c}: {b['ghi']}" for c, b in h["buoc"].items() if not b["dat"]]
            loi += [f"{ten}: app tự ghi báo cáo lỗi {b}" for b in d.get("bao_cao", [])]
            if va := d.get("va_viet_hoa"):
                them.append(f"| Vá Việt hóa (Monika Pack) | {ten} | {'✅' if va['dat'] else '❌'} | {va['ghi']} |")
                if not va["dat"]:
                    loi.append(f"{ten} · Vá Việt hóa: {va['ghi']}")
    if kq:
        dong += ["### Android", "", "Mỗi ô: Android 11 rồi Android 14.", "", "| Hệ máy | Lõi | " + " | ".join(CHE) + " |", "| --- | --- |" + " :-: |" * len(CHE)]
        for ma, may in kq.items():
            dau = next(iter(may.values()))
            dong.append(f"| {dau['ten']} | {dau['loi']} | " + " | ".join("".join(o(may.get(a), c) for a in MAY) for c in CHE) + " |")
            thieu = [MAY[a] for a in MAY if a not in may]
            if thieu and not he_chon:
                loi.append(f"{dau['ten']}: chưa chạy trên {', '.join(thieu)}")
            if all(h.get("bo") for h in may.values()):
                loi.append(f"{dau['ten']}: không máy nào thử")
        if bo:
            dong += ["", *bo]
    if them:
        dong += ["", "| Luồng | Máy | Kết quả | Ghi chú |", "| --- | --- | :-: | --- |", *them]
    return dong, loi


def windows(goc: Path, ket_qua: str) -> list[str]:
    """monika-pc.yml tự đòi đủ game và đúng màu; ở đây chỉ bày lại theo hệ máy."""
    ra = ["", "### Windows", ""]
    tep = next(iter(sorted(goc.glob("windows/**/khong-dau/ket-qua.tsv"))), None)
    dem: dict[str, list[bool]] = {}
    if tep:
        for d in tep.read_text(encoding="utf-8").splitlines():
            he, ten, kq = (d.split("\t") + ["", ""])[:3]
            if not ten.startswith("Hỏng"):
                dem.setdefault(he, []).append(kq == "Played")
    tep = next(iter(goc.glob("windows/**/bam-phim/bam-phim.json")), None)
    bam = json.loads(tep.read_text(encoding="utf-8")) if tep else {}

    def phim(he: str, khoa: str) -> str:
        return "–" if he not in ("gba", "nds", "ps1") else "✅" if bam.get(he, {}).get(khoa) else "❌"

    ra += ["| Hệ máy | Mở game, lên hình, thoát | Bấm phím | Mở lại còn save |", "| --- | :-: | :-: | :-: |"]
    ra += [f"| {ten} | {'✅' if dem.get(he) and all(dem[he]) else '❌'} | {phim(he, 'bam')} | {phim(he, 'save')} |" for he, ten in WIN.items()]
    chung = "✅" if ket_qua == "success" else "❌"
    ra += [f"| Java (J2ME), gồm tay cầm và rào an toàn | {chung} | {chung} | {chung} |", "", f"{chung} Bộ cài: cài, nâng cấp, gỡ; đường dẫn có dấu; tệp game hỏng phải báo lỗi."]
    return ra


def main(goc: Path) -> int:
    needs = json.loads(os.environ.get("NEEDS", "{}"))
    he = os.environ.get("HE", "")
    tag = os.environ.get("TAG", "")
    ket = {k: v.get("result", "skipped") for k, v in needs.items()}
    dong, loi = [], []
    if ket.get("chuan-bi") != "skipped":
        dong, loi = android(goc, he)
        if ket.get("chuan-bi") != "success":
            loi.append("không chuẩn bị được APK hoặc game thử")
        elif ket.get("android") != "success" and not loi:
            loi.append("máy ảo Android báo lỗi, xem log của job")
        if ket.get("nhap-game") != "skipped":
            dat = ket.get("nhap-game") == "success"
            dong += ["", f"{'✅' if dat else '❌'} Nhập game từ zip/rar/7z, máy hết chỗ, xuất và nhập save, cài đè giữ save."]
            if not dat:
                loi.append("nhập game, giữ save, cài đè: xem log job “Nhập game, giữ save, cài đè”")
    if ket.get("windows", "skipped") != "skipped":
        dong += windows(goc, ket["windows"])
        if ket["windows"] != "success":
            loi.append("Windows: xem log job “Windows”")
    dau = f"## Chơi thử {tag or 'từ nhánh ' + os.environ.get('GITHUB_REF_NAME', '')}: " + ("ĐẠT" if not loi else f"{len(loi)} LỖI")
    cuoi = ["", "Chỉ thử được trên máy thật: " + "; ".join(f"**{a}** ({b})" for a, b in CHI_MAY_THAT) + ". Xem docs/TEST-MAY-THAT.md."]
    text = "\n".join([dau, "", *([f"- {sach(x)}" for x in loi] + [""] if loi else []), *dong, *cuoi]) + "\n"
    print(text)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf-8") as f:
            f.write(text)
    return 1 if loi else 0


if __name__ == "__main__":
    sys.exit(main(Path(sys.argv[1])))
