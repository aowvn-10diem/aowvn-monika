"""TẠM: đọc giấy phép bộ vẽ Angrylion (N64) và xem những phần đặc biệt trong lõi 3DS. Xóa trước khi bỏ nháp."""
import importlib.util, json, re, subprocess, urllib.parse
from pathlib import Path
spec = importlib.util.spec_from_file_location("goi", Path(__file__).with_name("goi-loi.py"))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
raw = lambda r, p, c: m.gh(f"repos/{r}/contents/{urllib.parse.quote(p)}?ref={c}", "-H", "Accept: application/vnd.github.raw").decode("utf-8", "replace")
tree = lambda r, c: [x for x in json.loads(m.gh(f"repos/{r}/git/trees/{c}?recursive=1"))["tree"] if x["type"] == "blob"]
def show(r, p, c, limit=100000):
    print(f"TEP|{r}@{c[:8]}/{p}")
    for line in raw(r, p, c)[:limit].splitlines(): print("LIC|" + line)

N, NC = "libretro/mupen64plus-libretro-nx", "680e033fc8ed1a49df7b156d97164e0050ee13bc"
files = tree(N, NC)
for x in files:
    name = x["path"].rsplit("/", 1)[-1]
    if re.search(r"(?i)licen[cs]e|copying|copyright|notice|mame", name) or "angrylion" in x["path"].lower() and name.lower().startswith("readme"): print("  n64", x["path"], x["size"])
for x in files:
    if "angrylion" in x["path"].lower() and re.search(r"(?i)licen[cs]e|copying|readme", x["path"].rsplit("/", 1)[-1]): show(N, x["path"], NC)
part = [x for x in files if "angrylion" in x["path"].lower()]
print("\\n".join(f"ANGRY|{x['path']} {x['size']}" for x in part))
for x in part:
    if x["path"].endswith((".c", ".h", ".cpp", ".txt", ".md")):
        text = raw(N, x["path"], NC); hits = [l.strip()[:200] for l in text.splitlines() if re.search(r"(?i)licen[cs]e|copyright|commercial|\bMAME\b|author", l)]
        print("HIT|", x["path"], hits[:12])
show(N, "mupen64plus-core/LICENSES", NC); show(N, "mupen64plus-rsp-hle/LICENSES", NC, 2500)
make = raw(N, "Makefile.common", NC)
print("\n".join("MAKE|" + l for l in make.splitlines() if re.search(r"(?i)angrylion|THR_AL", l)))

T, TC = "libretro/citra", "5263fae3344e5e9af43036e0e38bec2d10fb2407"
files = tree(T, TC)
for x in files:  # chỉ tên và cỡ tệp, không in nội dung khóa
    if re.search(r"(?i)key|licen[cs]e|copying|open_source_archives|font", x["path"].rsplit("/", 1)[-1]) and x["path"].startswith(("src/core", "src/common", "externals", "src/citra_libretro")): print("  3ds", x["path"], x["size"])
for x in files:
    if x["path"].startswith("externals/open_source_archives") and x["path"].lower().endswith(("readme.md", "license.md", "license.txt")): show(T, x["path"], TC)
print(raw(T, ".gitmodules", TC))
