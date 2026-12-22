#!/usr/bin/env python3
"""V174: bảng chẩn đoán crash đọc từ Worker, xuất `crash-insight.md` + `crash-insight.csv`.

- Đọc Worker **đúng một request danh sách**: `GET {CRASH_URL}/reports` (Worker tự chặn 100 báo cáo mới nhất;
  đường này không có tham số phân trang nên không thể lặp vô hạn).
- `--details N` (mặc định 12, `0` = tắt): sau khi gộp bảng, đọc thêm `GET /reports/<id>` **tuần tự** cho N nhóm
  đầu (ưu tiên `native`/`anr`) để lấy **khung** của báo cáo mới nhất trong nhóm. Chỉ giữ tên hàm + tên tệp `.so`,
  `build_id`, tín hiệu; mọi đường dẫn tuyệt đối bị cắt. Nhóm không đọc được thì ghi `lỗi đọc chi tiết` và đi tiếp;
  không có khung thì ghi `không có khung trong báo cáo` (không suy diễn).
- Gộp theo (lõi, loại, chữ ký, thành phần, chứng thư) rồi cộng `count`; chỉ dùng các trường Worker trả ở danh sách:
  `k` loại · `c` lõi · `a` bản app · `component` · `fp` chữ ký · `cert` chứng thư · `count` · `t` thời điểm.
- V205: mặc định **chỉ tính báo cáo khớp chứng thư bản phát hành** (`OFFICIAL_CERT_PREFIX`) và báo cáo cũ
  không gửi chứng thư; báo cáo mang chứng thư khác bị loại khỏi bảng và mọi con số thống kê, chỉ ghi lại
  tổng số báo cáo/lượt đã loại ở cuối bảng. Dùng `--all-certs` khi cần xem cả bản mod/đóng gói lại.
- KHÔNG đưa vào bảng: tên game (`g`), tiêu đề, chi tiết, log, vệt sự kiện, `device`, IP. Chỉ số liệu gộp.
  Mục khung cũng chỉ giữ dòng `#NN <tệp .so> <hàm>` — không giữ log, không giữ đường dẫn, không giữ tiêu đề.
- Không in token, không ghi token ra tệp.

Chạy: `CRASH_ADMIN_TOKEN=<mã> python3 scripts/crash-insight.py --out-dir .`
Tắt đọc chi tiết (hành vi cũ, đúng một request): `python3 scripts/crash-insight.py --details 0 --out-dir .`
Offline: `python3 scripts/crash-insight.py --file listing.json --out-dir out` (không gọi mạng, không đọc chi tiết)
"""
import argparse
import csv
import io
import json
import os
import re
import sys
import urllib.error
import urllib.parse
import urllib.request

MAX_BYTES = 2 * 1024 * 1024   # danh sách 100 dòng metadata: dư sức trong 2 MB
MAX_ROWS = 100                # Worker chặn 100 báo cáo mới nhất cho /reports
ATTEMPTS = 3                  # V186: 5xx/lỗi mạng là tạm thời → thử lại tối đa 3 lần
RETRY_DELAYS = (2, 4)         # giây giữa các lần thử (tổng chờ ≤ 6 s)
DEFAULT_URL = "https://aowvn-monika-crash.aowvn-system.workers.dev"
# A78-4: 12 hex đầu chứng thư ký APK phát hành (khớp scripts/verify-apk-cert.py).
OFFICIAL_CERT_PREFIX = "c46902e97029"

# V174+: mục "Khung đầu của top nhóm" — đọc chi tiết N nhóm, mỗi nhóm giữ tối đa 8 dòng khung.
DETAIL_LIMIT = 12             # mặc định; `--details 0` = tắt, hành vi y như trước
DETAIL_FRAMES = 8             # khung quanh khung lỗi (từ #00 của luồng gây lỗi)
DETAIL_CHARS = 160            # trần ký tự một dòng khung
DETAIL_CELL = 1400            # trần ký tự một ô `khung` (8 dòng × 160 ký tự + dấu ngăn vẫn dưới ngưỡng này)
PRIORITY_KINDS = ("native", "anr")   # loại được đọc chi tiết trước, vì mới có khung native thật

# Cột bảng (đúng thứ tự PM chốt) → trường nguồn, để ghi rõ trường nào thiếu.
COLUMNS = ["chữ ký (băm ngắn)", "lõi", "loại", "số lượt", "bản app", "chứng thư", "đời máy", "màn", "giả thuyết"]
MISSING = "—"
COLUMN_SOURCE = {
    "chữ ký (băm ngắn)": "fp",
    "lõi": "c",
    "loại": "k",
    "số lượt": "count",
    "bản app": "a",
    "chứng thư": "cert",
    "đời máy": None,            # /reports không trả `device`; chỉ báo cáo chi tiết mới có
    "màn": "component",
    "giả thuyết": "k+component",
}

# Giả thuyết suy từ `loại` + `component` — KHÔNG phải kết luận, chỉ để xếp hàng chờ đọc chi tiết.
KIND_GUESS = {
    "anr": "treo tiến trình (ANR)",
    "native": "sập trong mã native của lõi",
    "java": "lỗi Java (cần đọc stack)",
    "lowmem": "máy hết RAM, Android tắt app",
    "killed": "hệ thống tắt tiến trình (nghi thiếu RAM/nền)",
    "handled": "lỗi app tự bắt, không sập",
    "resource": "vượt hạn mức tài nguyên",
    "initfail": "khởi tạo tiến trình thất bại",
    "noexit": "máy không báo được lý do dừng",
    "unknown": "chưa đủ dữ liệu phân loại",
}
COMPONENT_GUESS = {
    "op:giai-nen": "giải nén lỗi (tệp hỏng/mật khẩu/bộ giải nén)",
    "op:nhap-game": "nhập game lỗi (mở/chép tệp)",
    "op:tai-xuong": "tải về lỗi (mạng/nguồn tải)",
    "op:cai-goi-engine": "cài gói engine lỗi",
    "op:mo-game": "mở game lỗi (tải lõi/chuẩn bị ROM)",
    "op:tai-feed": "tải feed lỗi",
    "op:tai-cau-hinh": "tải cấu hình lỗi",
    "op:va-rom": "vá ROM lỗi",
}


def text(value, limit=160):
    """Chuỗi an toàn cho bảng: bỏ ký tự điều khiển, cắt dài, rỗng → None."""
    if not isinstance(value, str):
        return None
    cleaned = "".join(ch for ch in value if ch.isprintable()).strip()
    return cleaned[:limit] or None


def number(value):
    return value if isinstance(value, int) and not isinstance(value, bool) and value > 0 else None


def validate_base(base):
    """Cùng luật với crash-issue-bot.py: https, *.workers.dev, không user/path/query."""
    url = urllib.parse.urlsplit(base or "")
    if url.scheme != "https" or not (url.hostname or "").endswith(".workers.dev"):
        raise ValueError("CRASH_URL must be https://<name>.workers.dev")
    if url.username or url.password or url.query or url.fragment or url.path not in ("", "/"):
        raise ValueError("CRASH_URL must not carry user/path/query")
    return base.rstrip("/")


def rows_of(payload):
    """Lấy danh sách báo cáo từ payload `/reports`; sai dạng → ValueError (không đoán)."""
    rows = payload.get("reports") if isinstance(payload, dict) else payload
    if not isinstance(rows, list):
        raise ValueError("payload has no 'reports' list")
    if len(rows) > MAX_ROWS:
        raise ValueError("Worker returned more than %d rows" % MAX_ROWS)
    return rows


def signature_of(row):
    """Chữ ký ngắn: lấy `fp` (vân tay Worker lưu cùng báo cáo) nếu đúng dạng hex."""
    fp = text(row.get("fp") or row.get("fingerprint"), 128)
    if fp and re.fullmatch(r"[0-9a-fA-F]{8,128}", fp):
        return fp.lower()[:12]
    return None


def cert_of(row):
    """V155b: băm ngắn chứng thư ký APK (`cert` trong metadata danh sách). Không phải hex → coi như không có."""
    cert = text(row.get("cert") or row.get("certSha256"), 64)
    if cert and re.fullmatch(r"[0-9a-fA-F]{8,64}", cert):
        return cert.lower()[:12]
    return None


def guess(kind, component):
    if kind == "op-fail" and component in COMPONENT_GUESS:
        return COMPONENT_GUESS[component]
    if kind == "anr" and component and component.startswith("app:"):
        return "treo tiến trình chính (không có phiên game)"
    return KIND_GUESS.get(kind or "", "chưa đủ dữ liệu phân loại")


def group_rows(rows):
    """Gộp theo (lõi, loại, chữ ký, thành phần, chứng thư). Cộng `count`; liệt kê bản app; giữ thời điểm mới nhất."""
    groups = {}
    for row in rows:
        if not isinstance(row, dict):
            raise ValueError("report row is not an object")
        kind = text(row.get("k") or row.get("kind"), 32)
        core = text(row.get("c") or row.get("core"), 60)
        component = text(row.get("component"), 160)
        signature = signature_of(row)
        cert = cert_of(row)
        key = (core or "", kind or "", signature or "", component or "", cert or "")
        group = groups.setdefault(key, {
            "signature": signature, "core": core, "kind": kind, "component": component, "cert": cert,
            "count": 0, "apps": set(), "newest": 0, "reports": 0, "detail_id": None,
        })
        group["count"] += number(row.get("count")) or 1
        group["reports"] += 1
        app = text(row.get("a") or row.get("app"), 40)
        if app:
            group["apps"].add(app)
        stamp = number(row.get("t") or row.get("time")) or 0
        # `/reports/<id>` trả báo cáo **mới nhất** của nhóm: giữ id của báo cáo mới nhất trong danh sách.
        report_id = text(row.get("id"), 120)
        if report_id and stamp >= group["newest"]:
            group["detail_id"] = report_id
        group["newest"] = max(group["newest"], stamp)
    return sorted(groups.values(), key=lambda g: (-g["count"], g["kind"] or "", g["signature"] or "", g["component"] or "", g["cert"] or ""))


def apps_label(apps):
    if not apps:
        return MISSING
    ordered = sorted(apps)
    return ", ".join(ordered[:3]) + (" …" if len(ordered) > 3 else "")


def table_rows(groups):
    """Các cột đúng thứ tự; trường thiếu → `—`."""
    out = []
    for group in groups:
        out.append([
            group["signature"] or MISSING,
            group["core"] or MISSING,
            group["kind"] or MISSING,
            str(group["count"]),
            apps_label(group["apps"]),
            group["cert"] or MISSING,
            MISSING,                                  # Worker /reports không trả `device`
            group["component"] or MISSING,
            guess(group["kind"], group["component"]),
        ])
    return out


def cert_totals(groups):
    """V155b: đếm/nhóm theo chứng thư để **đối chiếu thủ công** với chứng thư bản phát hành.

    Giá trị do **client gửi lên** (app có thể bị sửa) nên không tự kết luận bản nào là chính thức:
    chỉ là tín hiệu chẩn đoán, không phải bằng chứng xác thực chữ ký.
    """
    totals = {}
    for group in groups:
        cert = group["cert"] or MISSING
        entry = totals.setdefault(cert, {"reports": 0, "count": 0})
        entry["reports"] += group["reports"]
        entry["count"] += group["count"]
    return sorted(totals.items(), key=lambda item: (-item[1]["count"], item[0]))


def missing_fields(rows):
    """Cột không có dữ liệu ở mọi dòng → mô tả trường nguồn (để ghi dòng cuối bảng)."""
    missing = []
    for column in COLUMNS:
        index = COLUMNS.index(column)
        if all(row[index] == MISSING for row in rows):
            source = COLUMN_SOURCE.get(column)
            if source is None:
                missing.append("%s (Worker `/reports` không trả `device`)" % column)
            else:
                missing.append("%s (trường `%s`)" % (column, source))
    return missing


def render_markdown(groups, scanned, excluded=None, details=None):
    rows = table_rows(groups)
    lines = [
        "# Bảng chẩn đoán crash (V174)",
        "",
        "Đọc **một lần** `GET /reports` của Worker (tối đa 100 báo cáo mới nhất)"
        + ("; sau đó đọc chi tiết **%d nhóm** ưu tiên `native`/`anr` để lấy khung." % len(details)
           if details else "; không gọi chi tiết từng báo cáo."),
        "Số dòng nhận được (trước lọc): %d · số nhóm (sau lọc theo lõi + loại + chữ ký + thành phần + chứng thư): %d." % (scanned, len(groups)),
        "",
        "| " + " | ".join(COLUMNS) + " |",
        "|" + "|".join(["---"] * len(COLUMNS)) + "|",
    ]
    for row in rows:
        lines.append("| " + " | ".join(cell.replace("|", "\\|") for cell in row) + " |")
    if not rows:
        lines.append("| " + " | ".join([MISSING] * len(COLUMNS)) + " |")
    lines += [
        "",
        "Đếm theo chứng thư (SHA-256 chứng thư ký APK, 12 hex đầu):",
        "",
        "| chứng thư | số báo cáo | số lượt |",
        "|---|---|---|",
    ]
    for cert, entry in cert_totals(groups):
        lines.append("| %s | %d | %d |" % (cert, entry["reports"], entry["count"]))
    distinct = len({cert for cert, _ in cert_totals(groups) if cert != MISSING})
    if distinct > 1:
        lines += ["", "⚠ Có **%d chứng thư khác nhau** trong cửa sổ này — đối chiếu **thủ công** với chứng thư bản phát hành chính thức. Giá trị do client gửi lên: chỉ là tín hiệu chẩn đoán, **không** kết luận đây là bản giả và **không** phải bằng chứng xác thực." % distinct]
    if excluded:
        dropped_reports = sum(group["reports"] for group in excluded)
        dropped_counts = sum(group["count"] for group in excluded)
        dropped_certs = len({group["cert"] for group in excluded})
        lines.append(
            "\nĐã loại khỏi thống kê (V205): **%d báo cáo** · **%d lượt** từ **%d chứng thư** không khớp chứng thư bản phát hành. "
            "Bảng và số nhóm phía trên **không** gồm các báo cáo này, nhưng **vẫn có thể** gồm báo cáo không gửi chứng thư (app cũ) "
            "hoặc báo cáo có trường chứng thư không phải hex (bị coi như rỗng) — đây là giới hạn vì chứng thư do client gửi lên, "
            "nên không thể coi toàn bộ số liệu là bản phát hành chính thức. Dùng `--all-certs` để xem cả báo cáo bị loại."
            % (dropped_reports, dropped_counts, dropped_certs)
        )
    lines += [
        "",
        "Ghi chú:",
        "- `giả thuyết` suy từ `loại` + `component`, **không phải kết luận** — cần mở báo cáo chi tiết mới xác nhận.",
        "- `màn` lấy từ trường `component` (Worker không có trường màn hình riêng).",
        "- `số lượt` là tổng `count` của các báo cáo cùng nhóm trong cửa sổ đã đọc.",
        "- `chứng thư` là băm SHA-256 chứng thư ký APK (chỉ hex, không kèm thông tin máy); `—` = app cũ không gửi trường này. Đây là **trường do client gửi lên** — chỉ dùng làm tín hiệu chẩn đoán, **không** phải bằng chứng xác thực (bản fork sửa app có thể gửi giá trị bất kỳ). Giá trị **không phải hex** bị coi như rỗng (không có chứng thư) nên **vẫn** nằm trong bảng.",
        "- Bảng không chứa tên game, đường dẫn, log hay mã máy.",
    ]
    missing = missing_fields(rows)
    if missing:
        lines.append("- **Thiếu trường:** " + "; ".join(missing) + " — đã ghi `%s`." % MISSING)
    lines += render_details(details or [])
    return "\n".join(lines) + "\n"


def render_csv(groups):
    buffer = io.StringIO()
    writer = csv.writer(buffer, lineterminator="\n")
    writer.writerow(COLUMNS)
    writer.writerows(table_rows(groups))
    return buffer.getvalue()


# ---- V174+: khung của báo cáo chi tiết (`GET /reports/<id>`) ----
# Dạng khung do app ghi (TombstoneParser, xem app/src/main/java/vn/aow/monika/diag/TombstoneParser.kt):
#   #00 libppsspp.so+0x1a2b3 SomeFunction+42 [build_id 8f3c…]
# Dạng tombstone thô của Android (khi app không parse được protobuf):
#   #00 pc 00000000001a2b3c /data/app/…/lib/arm64/libppsspp.so (BuildId: 8f3c…)
FRAME_LINE = re.compile(r"^\s*(?:native:\s*)?#(\d{1,3})\b(.*)$")
SO_NAME = re.compile(r"[A-Za-z0-9_.+-]+\.so", re.I)
SIGNAL_NAME = re.compile(r"\bSIG[A-Z]{2,12}\b")
BUILD_ID_TOKEN = re.compile(r"(?:build_id|BuildId)\s*:?\s*([0-9a-fA-F]{8,64})")
# Đường dẫn tuyệt đối (POSIX có/không ổ đĩa Windows): khung chỉ giữ tên hàm + tên tệp `.so`.
PATH_TOKEN = re.compile(r"(?:[A-Za-z]:)?[\\/][^\s()\[\]|<>`]*")
PC_TOKEN = re.compile(r"\bpc\s+[0-9a-fA-F]+\b")
DETAIL_COLUMNS = ["nhóm", "chữ ký", "build_id", ".so", "tín hiệu", "khung", "lõi báo tại", "GL", "đĩa trống"]
NO_FRAMES = "không có khung trong báo cáo"
DETAIL_ERROR = "lỗi đọc chi tiết"


# Dòng log của lõi Citra và họ hàng: `... <Critical> thư/mục/tệp.cpp:hàm:dòng: thông báo`.
CORE_SITE = re.compile(r"<(Critical|Error)>\s+([A-Za-z0-9_./-]+\.(?:cpp|cc|c|hpp|h)):([A-Za-z0-9_$~()<>]+):(\d{1,6}):")
SITE_KINDS = (("Assertion Failed", "assert"), ("Unreachable code", "unreachable"))
SITES_MAX = 5
# `Diagnostics.scrub` trên máy thay đường dẫn riêng bằng nhãn này **đến hết dòng**, nên lỗi ở thư mục của app không còn
# câu strerror. Còn nguyên câu lỗi nghĩa là đường dẫn nằm ngoài các thư mục đó.
SCRUBBED = "<đường-dẫn>"
HOME_FALLBACK = re.compile(r" on (?:/data)?/\.local/")   # user dir mặc định của lõi: $HOME/.local/share
# Lý do hệ điều hành (strerror): chỉ nhận đúng các câu cố định này, không chép phần còn lại.
OS_ERRORS = (
    "No space left on device", "Permission denied", "No such file or directory", "Not a directory",
    "Read-only file system", "File name too long", "File exists", "Disk quota exceeded",
    "Operation not permitted", "I/O error",
)
DISK_ENV = re.compile(r"đĩa trống (\d{1,9}) MB")
GL_ENV = re.compile(r"\bGL=cache\([a-z0-9_-]+\): ([^·\n]+)")
GL_UNSAFE = re.compile(r"[^A-Za-z0-9 ()._/@:+,-]")
GL_CHARS = 100


def parse_frame(line):
    """Một dòng khung native → {index, lib, build_id, text}; không phải khung → None.

    Chỉ giữ tên tệp `.so` (bỏ mọi đường dẫn), độ lệch `+0x…` trong tệp đó (để giải ký hiệu), tên hàm
    và `build_id`; địa chỉ thô `pc` bị bỏ.
    """
    head = FRAME_LINE.match(line)
    if not head:
        return None
    index = int(head.group(1))
    rest = head.group(2)
    name = SO_NAME.search(rest)
    if not name:
        return None
    build = BUILD_ID_TOKEN.search(rest)
    tail = rest[name.end():]
    tail = PC_TOKEN.sub(" ", tail)
    tail = BUILD_ID_TOKEN.sub(" ", tail)
    tail = PATH_TOKEN.sub(" … ", tail)
    # Dấu `|`/backtick phá bảng Markdown; ngoặc của khối build_id đã tách riêng nên bỏ.
    tail = " ".join(re.sub(r"[()\[\]`|]", " ", tail).split())
    pieces = ["#%02d" % index, name.group(0)]
    if tail:
        pieces.append(tail)
    if build:
        pieces.append("[build_id %s]" % build.group(1).lower())
    text = " ".join(pieces)[:DETAIL_CHARS]
    return {"index": index, "lib": name.group(0), "build_id": build.group(1).lower() if build else None, "text": text}


MAIN_FRAMES = 12              # ANR: ngăn xếp Java sâu hơn native, 8 dòng chưa tới được mã của app
MAIN_HEADER = re.compile(r'^\s*"main"(?:.*?\btid=\d+\s+([A-Za-z]+))?')
# Khung Java trong trace ANR: chỉ nhận tên lớp/phương thức + tệp nguồn:dòng, không có chỗ cho đường dẫn hay tên game.
JAVA_FRAME = re.compile(r"^\s*at ([A-Za-z0-9_.$<>-]+)\s*\((Native method|[A-Za-z0-9_$]+\.(?:java|kt)(?::\d+)?)?")


def main_thread_frames(body):
    """ANR: khung của luồng `main` (app nối khối này vào CUỐI chi tiết, xem AnrTrace.kt); không có → [].

    Khối khung đầu tiên của trace ANR là của luồng đang ghi trace (`art::DumpNativeStack`), không cho biết
    app treo ở đâu.
    """
    lines = body.splitlines()
    starts = [i for i, line in enumerate(lines) if MAIN_HEADER.match(line)]
    if not starts:
        return []
    frames = []
    for line in lines[starts[-1] + 1:]:
        if not line.strip() or line.lstrip().startswith('"'):
            break
        frame = parse_frame(line)
        java = None if frame else JAVA_FRAME.match(line)
        if java:
            text = ("at %s %s" % (java.group(1), java.group(2) or "")).strip()[:DETAIL_CHARS]
            frame = {"index": len(frames), "lib": None, "build_id": None, "text": text}
        if frame:
            frames.append(frame)
        if len(frames) >= MAIN_FRAMES:
            break
    if not frames:
        return []
    state = MAIN_HEADER.match(lines[starts[-1]]).group(1)
    header = {"index": -1, "lib": None, "build_id": None, "text": ("luồng main %s" % (state or "")).strip()}
    return [header] + frames


def frames_of(body):
    """Tối đa `DETAIL_FRAMES` khung: luồng `main` nếu là trace ANR, không thì **khối khung đầu tiên** (luồng gây lỗi)."""
    main = main_thread_frames(body)
    if main:
        return main
    frames = []
    for line in body.splitlines():
        frame = parse_frame(line)
        if frame is None:
            if frames:
                break            # đã hết khối khung liền mạch đầu tiên
            continue
        if frames and frame["index"] == 0:
            break                # khối khung của luồng khác → dừng, không trộn luồng
        frames.append(frame)
        if len(frames) >= DETAIL_FRAMES:
            break
    return frames


def core_sites(log):
    """Chỗ lõi tự báo lỗi trong log: `tệp:hàm:dòng (loại)`, mới nhất trước, tối đa `SITES_MAX`.

    Chỉ lấy tên tệp mã nguồn, tên hàm và số dòng; **không** chép nội dung thông báo (có thể chứa tên game).
    """
    sites = []
    for line in reversed(log if isinstance(log, list) else []):
        found = CORE_SITE.search(line) if isinstance(line, str) else None
        if not found:
            continue
        level, path, function, number = found.groups()
        kind = next((label for marker, label in SITE_KINDS if marker in line), level.lower())
        notes = []
        if line.rstrip().endswith(SCRUBBED):
            notes.append("đường dẫn riêng đã che")
        elif HOME_FALLBACK.search(line):
            notes.append("ngoài thư mục app: $HOME/.local")
        notes += [text for text in OS_ERRORS if line.rstrip().endswith(": " + text)]
        if notes:
            kind = "%s: %s" % (kind, ", ".join(notes))
        site = "%s:%s:%s (%s)" % (path.rsplit("/", 1)[-1], function, number, kind)
        if site not in sites:
            sites.append(site)
        if len(sites) >= SITES_MAX:
            break
    return sites


def gl_of(env):
    """`GL=cache(libretro): renderer / version` trong tình trạng máy → `renderer / version`; thiếu → `—`."""
    found = GL_ENV.search(env) if isinstance(env, str) else None
    text = GL_UNSAFE.sub(" ", found.group(1)) if found else ""
    return " ".join(text.split())[:GL_CHARS] or MISSING


def disk_of(env):
    """`đĩa trống N MB` trong tình trạng máy → `N MB`; thiếu → `—`."""
    found = DISK_ENV.search(env) if isinstance(env, str) else None
    return "%s MB" % found.group(1) if found else MISSING


def parse_detail(payload):
    """`/reports/<id>` → thông tin khung để đưa vào bảng (không giữ nội dung báo cáo).

    Khung đọc từ `detail` (chuỗi tombstone/backtrace); `log` chỉ cho vị trí lõi báo lỗi, `env` chỉ cho GL và đĩa trống.
    Thiếu khung thì trả danh sách rỗng — nơi gọi ghi `không có khung trong báo cáo`, không bịa.
    """
    if not isinstance(payload, dict):
        raise ValueError("detail is not an object")
    body = payload.get("detail")
    body = body if isinstance(body, str) else ""
    frames = frames_of(body)
    # Tín hiệu do app ghi ở đầu chuỗi tombstone (TombstoneParser); chỉ tìm trong 60 dòng đầu để
    # không nhặt `SIG*` của tiến trình khác lẫn trong logcat.
    head = "\n".join(body.splitlines()[:60])
    signal = SIGNAL_NAME.search(head)
    build_id = next((frame["build_id"] for frame in frames if frame["build_id"]), None)
    lib = next((frame["lib"] for frame in frames if frame["lib"]), None)
    if not lib:
        # Báo cáo không khung nhưng có nhắc tên thư viện: chỉ nhận tên tệp, không nhận đường dẫn.
        found = SO_NAME.search(body)
        lib = found.group(0) if found else None
    return {
        "build_id": build_id or MISSING,
        "lib": lib or MISSING,
        "signal": signal.group(0) if signal else MISSING,
        "frames": frames,
        "sites": core_sites(payload.get("log")),
        "gl": gl_of(payload.get("env")),
        "disk": disk_of(payload.get("env")),
        "error": False,
    }


def detail_targets(groups, limit):
    """N nhóm cần đọc chi tiết: `native`/`anr` trước, trong mỗi nhóm giữ thứ tự bảng (số lượt giảm dần)."""
    if limit <= 0:
        return []
    priority = [group for group in groups if group["kind"] in PRIORITY_KINDS]
    rest = [group for group in groups if group["kind"] not in PRIORITY_KINDS]
    return (priority + rest)[:limit]


def collect_details(groups, limit, base, token, opener=None, sleep=None):
    """Đọc chi tiết **tuần tự** từng nhóm; lỗi một nhóm (403/5xx/timeout) không làm hỏng bảng chính."""
    entries = []
    for group in detail_targets(groups, limit):
        entry = {
            "label": "%s/%s" % (group["core"] or "?", group["kind"] or "?"),
            "signature": group["signature"] or MISSING,
            "build_id": MISSING, "lib": MISSING, "signal": MISSING, "frames": [], "sites": [], "gl": MISSING,
            "disk": MISSING, "error": False,
        }
        try:
            if not group["detail_id"]:
                raise ValueError("missing report id")
            payload = fetch_json(
                base + "/reports/" + urllib.parse.quote(group["detail_id"], safe=""),
                token, opener=opener, sleep=sleep,
            )
            entry.update(parse_detail(payload))
        except Exception:
            # Lỗi/timeout/403/dữ liệu lạ của **một** nhóm → ghi nhãn và đi tiếp; mục khung không được
            # làm hỏng bảng chính. Không in token, không in nội dung báo cáo.
            entry.update({"build_id": MISSING, "lib": MISSING, "signal": MISSING, "frames": [], "sites": [],
                          "gl": MISSING, "disk": MISSING, "error": True})
        entries.append(entry)
    return entries


def render_details(entries):
    """Mục `## Khung đầu của top nhóm (N)`; rỗng → không thêm gì (giữ nguyên đầu ra cũ)."""
    if not entries:
        return []
    lines = [
        "",
        "## Khung đầu của top nhóm (%d)" % len(entries),
        "",
        "Tối đa **%d khung** đầu của luồng gây lỗi trong báo cáo **mới nhất** của mỗi nhóm; chỉ giữ tên hàm, "
        "tên tệp `.so` và độ lệch trong tệp đó, mọi đường dẫn tuyệt đối đã cắt thành `…`. Đây là khung "
        "**nguyên văn trong báo cáo**, chưa giải ký hiệu — cần `build_id` + gói ký hiệu để có tên hàm/dòng. "
        "`lõi báo tại` lấy từ log của chính báo cáo đó (chỉ tệp:hàm:dòng, loại đường dẫn và câu lỗi hệ điều hành, không chép nội dung)." % DETAIL_FRAMES,
        "",
        "| " + " | ".join(DETAIL_COLUMNS) + " |",
        "|" + "|".join(["---"] * len(DETAIL_COLUMNS)) + "|",
    ]
    for entry in entries:
        if entry["frames"]:
            cell = "<br>".join("`%s`" % frame["text"] for frame in entry["frames"])
        else:
            cell = DETAIL_ERROR if entry["error"] else NO_FRAMES
        sites = "<br>".join("`%s`" % site for site in entry["sites"]) or MISSING
        row = [entry["label"], entry["signature"], entry["build_id"], entry["lib"], entry["signal"], cell[:DETAIL_CELL],
               sites, entry["gl"], entry["disk"]]
        lines.append("| " + " | ".join(item.replace("|", "\\|") for item in row) + " |")
    lines += [
        "",
        "Ghi chú: `%s` = Worker trả báo cáo nhưng chuỗi không có khung (ANR thường chỉ có log); "
        "`%s` = không đọc được báo cáo của nhóm đó (HTTP/timeout) — các nhóm khác vẫn đọc bình thường." % (NO_FRAMES, DETAIL_ERROR),
    ]
    return lines


def fetch_json(url, token, opener=None, sleep=None):
    """Đọc **một** đường JSON của Worker; 5xx/lỗi mạng là tạm thời nên thử lại có hạn, 4xx thì dừng ngay.

    [opener]/[sleep] để test offline không cần mạng và không phải chờ thật.
    """
    import time
    sleep = sleep or time.sleep
    if not token or any(not 0x20 <= ord(ch) <= 0x7e for ch in token):
        raise ValueError("missing or invalid CRASH_ADMIN_TOKEN")
    request = urllib.request.Request(url, headers={
        "Authorization": "Bearer " + token, "User-Agent": "aow-crash-insight-v174",
    })

    class NoRedirect(urllib.request.HTTPRedirectHandler):
        def redirect_request(self, *args, **kwargs):
            raise ValueError("redirect blocked")

    open_request = opener or urllib.request.build_opener(NoRedirect).open
    for attempt in range(ATTEMPTS):
        try:
            with open_request(request, timeout=20) as response:
                content = response.read(MAX_BYTES + 1)
            break
        except urllib.error.HTTPError as error:
            # 5xx (Worker/KV lỗi tạm thời) → thử lại; 4xx (token/sai đường) → dừng ngay.
            if error.code < 500 or attempt == ATTEMPTS - 1:
                raise ValueError("Worker returned HTTP %d" % error.code) from None
        except (OSError, urllib.error.URLError):
            if attempt == ATTEMPTS - 1:
                raise ValueError("cannot reach Worker") from None
        sleep(RETRY_DELAYS[attempt])
    if len(content) > MAX_BYTES:
        raise ValueError("response exceeds %d bytes" % MAX_BYTES)
    try:
        return json.loads(content)
    except json.JSONDecodeError:
        raise ValueError("response is not JSON") from None


def fetch_listing(base, token, opener=None, sleep=None):
    """Đọc danh sách `/reports` (một đường, tối đa 100 dòng); lỗi → ValueError không kèm token."""
    return fetch_json(base + "/reports", token, opener=opener, sleep=sleep)


def partition_by_cert(groups):
    """V205: tách nhóm khớp chứng thư bản phát hành (và bản cũ không gửi chứng thư) khỏi nhóm lạ.

    Chứng thư do client gửi lên: chỉ dùng để lọc nhiễu thống kê, không phải bằng chứng xác thực.
    """
    kept, foreign = [], []
    for group in groups:
        if group["cert"] and group["cert"] != OFFICIAL_CERT_PREFIX:
            foreign.append(group)
        else:
            kept.append(group)
    return kept, foreign


def build(payload, include_foreign=False, details=0, base=None, token=None, opener=None, sleep=None):
    """payload → (markdown, csv, số dòng, số nhóm). Dùng chung cho mạng và tệp offline.

    Mặc định loại báo cáo mang chứng thư khác bản phát hành (V205) để tỷ lệ lỗi không bị bản mod thổi lên;
    `include_foreign=True` (cờ `--all-certs`) giữ tất cả để điều tra.
    `details>0` + `base`/`token`: đọc chi tiết N nhóm đầu để thêm mục khung; thiếu base/token (chế độ `--file`)
    thì **không** gọi mạng và mục khung không xuất hiện.
    """
    rows = rows_of(payload)
    groups = group_rows(rows)
    excluded = []
    if not include_foreign:
        groups, excluded = partition_by_cert(groups)
    entries = []
    if details > 0 and base and token:
        entries = collect_details(groups, details, base, token, opener=opener, sleep=sleep)
    return render_markdown(groups, len(rows), excluded, entries), render_csv(groups), len(rows), len(groups)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--out-dir", default=".", help="thư mục ghi crash-insight.md/.csv")
    parser.add_argument("--file", help="đọc payload /reports từ tệp (offline, không gọi mạng)")
    parser.add_argument("--all-certs", action="store_true", help="gộp cả báo cáo mang chứng thư khác bản phát hành (mặc định: loại khỏi thống kê)")
    parser.add_argument("--details", type=int, default=DETAIL_LIMIT,
                        help="số nhóm đọc chi tiết để lấy khung (mặc định %d; 0 = tắt, hành vi y như trước)" % DETAIL_LIMIT)
    args = parser.parse_args()
    try:
        if args.details < 0:
            raise ValueError("--details must be >= 0")
        base = token = None
        if args.file:
            # utf-8-sig: chấp nhận tệp có BOM (Windows) lẫn không BOM.
            with open(args.file, encoding="utf-8-sig") as handle:
                payload = json.load(handle)
        else:
            base = validate_base(os.environ.get("CRASH_URL") or DEFAULT_URL)
            token = os.environ.get("CRASH_ADMIN_TOKEN", "").strip()
            payload = fetch_listing(base, token)
        markdown, table, scanned, groups = build(
            payload, args.all_certs, details=args.details, base=base, token=token,
        )
        os.makedirs(args.out_dir, exist_ok=True)
        with open(os.path.join(args.out_dir, "crash-insight.md"), "w", encoding="utf-8") as handle:
            handle.write(markdown)
        with open(os.path.join(args.out_dir, "crash-insight.csv"), "w", encoding="utf-8") as handle:
            handle.write(table)
        # Log CI để ASCII: console Windows (cp1252) không in được tiếng Việt.
        print("OK: wrote crash-insight.md and crash-insight.csv (%d rows, %d groups)" % (scanned, groups))
    except (ValueError, OSError, json.JSONDecodeError) as error:
        # Chỉ in thông báo do script kiểm soát: không in token, không in nội dung báo cáo.
        print("BLOCKED: " + (str(error) if type(error) is ValueError else type(error).__name__), file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
