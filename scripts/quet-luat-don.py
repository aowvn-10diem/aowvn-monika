#!/usr/bin/env python3
"""Quét issue "crash-moi" đang mở, phân loại rồi (tuỳ chọn) đóng 3 nhóm không cần chẩn đoán.

Mặc định CHỈ ĐỌC: in bảng phân loại, không đụng vào issue nào.
Chỉ khi có --apply *và* biến môi trường CONFIRM_LUAT_DON=1 mới thực sự đóng.

Phạm vi (đọc kỹ): script này **không** phải luật A102 đầy đủ. A102 cần hai điều kiện:
bản vá đã nằm trong **bản chính thức** (tag) *và* số lượt quan sát không tăng
(docs/loi/desmume-con-lai-1911.md:33). Script chỉ đọc thân issue, không kiểm tag
cũng không kiểm lượt, nên chỉ áp 3 nhóm **không cần tag**:

  * Bản báo cáo không phải bản chính thức      -> khong-chinh-thuc -> đóng not planned
  * Loại "killed" (hệ thống thu hồi tiến trình) -> killed   -> đóng not planned, gom về #549
  * Loại "noexit" (thiếu dữ liệu thoát)         -> noexit   -> đóng not planned
  * Còn lại, kể cả "Chính thức: không rõ"       -> giu-mo   -> KHÔNG đóng

Đóng issue "theo bản phát hành" (kiểm tag + số lượt) vẫn phải làm tay hoặc bằng script khác.

Chốt an toàn:
  (a) --apply mà thiếu CONFIRM_LUAT_DON=1 thì từ chối chạy, không gọi gh.
  (b) Không bao giờ đóng issue ghi "Chính thức: có" trừ khi loại là killed/noexit.
  (c) "Chính thức: không rõ" (bot không kèm chứng thư) = chưa rõ bản dựng -> giữ mở.
  (d) #549 là issue theo dõi, luôn bỏ qua; issue không có khối chữ ký cũng bỏ qua.
  (e) Mọi lệnh gh đều ghim --repo; trước khi đóng đọc lại state, issue đã đóng thì bỏ qua.

Dùng:
    python scripts/quet-luat-don.py            # xem bảng (dry-run)
    CONFIRM_LUAT_DON=1 python scripts/quet-luat-don.py --apply
"""
import argparse
import json
import os
import re
import subprocess
import sys

NHAN = "crash-moi"

# Ghim repo: chạy script ở thư mục nào cũng không đóng nhầm issue của repo khác.
REPO = "aowvn-10diem/aowvn-monika"

BO_QUA = {549}  # issue theo dõi lowmem/killed, không bao giờ đóng

NHOM_KHONG_CHINH_THUC = "khong-chinh-thuc"
NHOM_KILLED = "killed"
NHOM_NOEXIT = "noexit"
NHOM_GIU_MO = "giu-mo"

NHOM_DONG_DUOC = (NHOM_KHONG_CHINH_THUC, NHOM_KILLED, NHOM_NOEXIT)

KHOI_MO = "<!-- aow-crash-v100"
KHOI_DONG = "<!-- /aow-crash-v100 -->"

# Thân issue bọc giá trị trong dấu nháy ngược (\x60) -> nhận cả có/không có nháy.
RE_LOI = re.compile(r"Lõi:\s*\x60?([^\x60\s·]+)\x60?")
RE_LOAI = re.compile(r"Loại:\s*\x60?([^\x60\s·]+)\x60?")

# Giá trị hợp lệ: "có", "không", "không rõ". Cố tình KHÔNG để "không" khớp tiền tố
# của "không rõ": bot ghi "Chính thức: không rõ (báo cáo không kèm chứng thư)" khi
# thiếu chứng thư (scripts/crash-issue-bot.py), tức bot không đoán -> script cũng không.
RE_CHINH_THUC = re.compile(r"Chính thức:\s*\x60?(có|không(?:\s+rõ)?)(?!\w)", re.IGNORECASE)

COMMENT = {
    NHOM_KHONG_CHINH_THUC: (
        "Đóng theo luật dọn crash-moi: báo cáo này đến từ **bản app không chính thức** "
        "(chứng thư/bản dựng không phát hành tại GitHub Releases), nên chữ ký lỗi "
        "không đối chiếu được với bản chính thức.\n\n"
        "**Điều kiện mở lại:** lỗi xuất hiện lại với cùng chữ ký trên một bản phát hành "
        "chính thức (có trong trang Releases), hoặc đội Lỗi xác nhận tái hiện được trên "
        "bản chính thức. Khi đó mở lại issue và dẫn lại chữ ký."
    ),
    NHOM_KILLED: (
        "Đóng theo luật dọn crash-moi: **killed** là trường hợp hệ thống Android thu hồi tiến trình "
        "(low memory killer / tắt khi chạy nền), không phải lỗi trong mã app. "
        "Nhóm này được theo dõi tập trung tại #549.\n\n"
        "**Điều kiện mở lại:** có bằng chứng đây là lỗi app chứ không phải hệ thống thu hồi "
        "tiến trình (ví dụ app tự thoát khi còn nhiều RAM trống, hoặc tái hiện được trên "
        "máy có RAM dư). Khi đó mở lại và gắn bằng chứng vào #549."
    ),
    NHOM_NOEXIT: (
        "Đóng theo luật dọn crash-moi: **noexit** nghĩa là app biến mất mà không kịp ghi lại đường thoát, "
        "nên chưa đủ dữ liệu để chẩn đoán (không có khung gọi, không có mã lỗi).\n\n"
        "**Điều kiện mở lại:** gửi kèm bản ghi thoát đầy đủ (last-exit/noexit có khung gọi) "
        "hoặc gặp lại với chữ ký đã có ít nhất một khung gọi của lõi. Khi đó mở lại issue "
        "và đính bản ghi mới."
    ),
}

HANH_DONG = {
    NHOM_KHONG_CHINH_THUC: "đóng not planned (bản không chính thức)",
    NHOM_KILLED: "đóng not planned (gom #549)",
    NHOM_NOEXIT: "đóng not planned (thiếu dữ liệu)",
    NHOM_GIU_MO: "GIỮ MỞ (cần chẩn đoán)",
}


def chay_gh(args):
    """Gọi gh (luôn ghim REPO), trả stdout. Lỗi thì ném RuntimeError kèm stderr."""
    lenh = ["gh"] + list(args) + ["--repo", REPO]
    kq = subprocess.run(lenh, capture_output=True, text=True, encoding="utf-8")
    if kq.returncode != 0:
        raise RuntimeError("gh %s lỗi (%d): %s" % (" ".join(lenh[1:]), kq.returncode, kq.stderr.strip()))
    return kq.stdout


def lay_issue():
    """Danh sách issue mở có nhãn crash-moi, lọc lại nhãn phía client cho chắc."""
    raw = chay_gh([
        "issue", "list", "--state", "open", "--label", NHAN,
        "--json", "number,title,labels,body", "--limit", "200",
    ])
    ra = []
    for it in json.loads(raw or "[]"):
        nhan = [n.get("name", "") for n in (it.get("labels") or [])]
        if NHAN not in nhan:
            continue
        ra.append(it)
    return sorted(ra, key=lambda x: x.get("number", 0))


def con_mo(so):
    """Đọc lại state ngay trước khi đóng: issue có thể đã bị người khác đóng sau bước list."""
    raw = chay_gh(["issue", "view", str(so), "--json", "state"])
    try:
        return (json.loads(raw or "{}").get("state") or "").upper() == "OPEN"
    except ValueError:
        return False


def co_khoi_chu_ky(body):
    """Issue do bot tạo luôn có <!-- aow-crash-v100 ... --> ... <!-- /aow-crash-v100 -->."""
    b = body or ""
    return KHOI_MO in b and KHOI_DONG in b


def doc_truong(body, mau, mac_dinh=""):
    m = mau.search(body or "")
    return m.group(1) if m else mac_dinh


def chinh_thuc(body):
    """'co' / 'khong' / 'khong-ro' / None (issue cũ không ghi trường này)."""
    m = RE_CHINH_THUC.search(body or "")
    if not m:
        return None
    gt = " ".join(m.group(1).lower().split())
    if gt == "có":
        return "co"
    if gt == "không rõ":
        return "khong-ro"
    return "khong"


def phan_loai(body):
    """Nhóm dọn của một thân issue, hoặc None nếu không có khối chữ ký."""
    if not co_khoi_chu_ky(body):
        return None
    ct = chinh_thuc(body)
    if ct == "khong":
        return NHOM_KHONG_CHINH_THUC
    if ct == "khong-ro":
        # Chưa rõ bản dựng (bot không kèm chứng thư): không đóng, kể cả killed/noexit.
        return NHOM_GIU_MO
    loai = doc_truong(body, RE_LOAI).lower()
    if loai == "killed":
        return NHOM_KILLED
    if loai == "noexit":
        return NHOM_NOEXIT
    return NHOM_GIU_MO


def duoc_dong(so, body, nhom):
    """Hàng rào cuối trước khi đóng thật: trả (bool, lý do)."""
    if so in BO_QUA:
        return False, "issue theo dõi #%d" % so
    if nhom not in NHOM_DONG_DUOC:
        return False, "nhóm giữ mở"
    if chinh_thuc(body) == "co" and nhom not in (NHOM_KILLED, NHOM_NOEXIT):
        return False, "bản chính thức, không thuộc killed/noexit"
    return True, ""


def lap_ke_hoach(issues):
    """Chỉ đọc: dựng các dòng bảng và danh sách việc sẽ làm khi --apply."""
    dong, viec = [], []
    for it in issues:
        so = it.get("number")
        body = it.get("body") or ""
        if so in BO_QUA:
            dong.append((so, "bo-qua", "-", "-", "-", "bỏ qua (issue theo dõi)"))
            continue
        nhom = phan_loai(body)
        if nhom is None:
            dong.append((so, "bo-qua", "-", "-", "-", "bỏ qua (thiếu khối chữ ký)"))
            continue
        loi = doc_truong(body, RE_LOI, "?")
        loai = doc_truong(body, RE_LOAI, "?")
        ct = {"co": "có", "khong": "không", "khong-ro": "không rõ"}.get(chinh_thuc(body), "?")
        dong.append((so, nhom, loi, loai, ct, HANH_DONG[nhom]))
        ok, _ = duoc_dong(so, body, nhom)
        if ok:
            viec.append({"number": so, "nhom": nhom, "body": body})
    return dong, viec


def in_bang(dong, out):
    out.write("| Issue | Nhóm | Lõi | Loại | Chính thức | Hành động |\n")
    out.write("|---|---|---|---|---|---|\n")
    for so, nhom, loi, loai, ct, hanh in dong:
        out.write("| #%s | %s | %s | %s | %s | %s |\n" % (so, nhom, loi, loai, ct, hanh))


def main(argv=None, env=None, out=None):
    env = os.environ if env is None else env
    out = sys.stdout if out is None else out
    ap = argparse.ArgumentParser(
        description="Quét issue crash-moi, đóng 3 nhóm không cần chẩn đoán (mặc định chỉ đọc).")
    ap.add_argument("--apply", action="store_true",
                    help="thực sự đóng issue (cần CONFIRM_LUAT_DON=1)")
    args = ap.parse_args(argv)

    if args.apply and env.get("CONFIRM_LUAT_DON") != "1":
        out.write("TỪ CHỐI: --apply cần CONFIRM_LUAT_DON=1 trong môi trường. Chưa có gì bị thay đổi.\n")
        return 2

    issues = lay_issue()
    dong, viec = lap_ke_hoach(issues)
    out.write("Chế độ: %s\n\n" % ("APPLY" if args.apply else "DRY-RUN (chỉ đọc)"))
    in_bang(dong, out)
    out.write("\n")

    dem = {}
    for _, nhom, _, _, _, _ in dong:
        dem[nhom] = dem.get(nhom, 0) + 1

    if not args.apply:
        out.write("Tổng: %d issue mở. " % len(dong))
        out.write(", ".join("%s=%d" % (k, dem[k]) for k in sorted(dem)))
        out.write(". Sẽ đóng %d issue khi chạy --apply.\n" % len(viec))
        return 0

    da_dong = 0
    da_bo = 0
    for v in viec:
        so = v["number"]
        try:
            # Đọc lại state: issue có thể đã bị người khác đóng giữa list và close.
            if not con_mo(so):
                out.write("BỎ QUA #%d — đã đóng trong lúc quét, không comment lần hai\n" % so)
                da_bo += 1
                continue
            chay_gh(["issue", "close", str(so), "--reason", "not planned",
                     "--comment", COMMENT[v["nhom"]]])
        except RuntimeError as e:
            out.write("LỖI #%d (%s): %s\n" % (so, v["nhom"], e))
            continue
        da_dong += 1
        out.write("ĐÃ ĐÓNG #%d — %s\n" % (so, v["nhom"]))

    out.write("\nTổng: đóng %d issue, bỏ qua %d issue đã đóng, còn %d issue không đóng "
              "(giữ mở và bỏ qua).\n"
              % (da_dong, da_bo, len(dong) - da_dong - da_bo))
    return 0 if da_dong + da_bo == len(viec) else 1


if __name__ == "__main__":
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    sys.exit(main())
