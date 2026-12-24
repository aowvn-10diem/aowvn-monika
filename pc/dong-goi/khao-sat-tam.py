"""TẠM: in giấy phép của lõi 3DS (cả submodule) để đọc và chép vào kho. Xóa trước khi bỏ nháp."""
import importlib.util, json, re
from pathlib import Path
spec = importlib.util.spec_from_file_location("goi", Path(__file__).with_name("goi-loi.py"))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
C = {"citra": ("libretro/citra", "5263fae3344e5e9af43036e0e38bec2d10fb2407")}
raw = lambda r, p, c: m.gh(f"repos/{r}/contents/{p}?ref={c}", "-H", "Accept: application/vnd.github.raw")
def add(name, data):
    print("TEP|" + name)
    for line in data.decode("utf-8", "replace").splitlines(): print("LIC|" + line)
def take(core, repo, commit, at, deep):
    t = json.loads(m.gh(f"repos/{repo}/git/trees/{commit}" + ("?recursive=1" if deep else "")))
    for x in t["tree"]:
        if x["type"] == "blob" and re.fullmatch(r"(?i)(copying|licen[cs]e|notice|copyright)([.-][a-z0-9.-]+)?", x["path"].rsplit("/", 1)[-1]):
            print("  ", core, at + x["path"], x["size"]); add(f"{core}/{at}{x['path']}", raw(repo, x["path"], commit))
    return t
for core, (repo, commit) in C.items():
    t = take(core, repo, commit, "", True)
    subs = {x["path"]: x["sha"] for x in t["tree"] if x["type"] == "commit"}
    if not subs: continue
    try: mods = raw(repo, ".gitmodules", commit).decode()
    except Exception as e: print("   lỗi không có .gitmodules", core); continue
    urls = dict(re.findall(r"path = (\S+)\s+url = (\S+)", mods))
    for p, sha in subs.items():
        r = re.sub(r"^(https://|git@)github.com[/:]|(\.git)?/?$", "", urls.get(p, ""))
        try: take(core, r, sha, p + "/", False)
        except Exception as e: print("   lỗi", p, r, str(e)[:200])
j = json.loads(m.gh("repos/pal1000/mesa-dist-win/releases/latest")); print("MESA", j["tag_name"], [(a["name"], a["size"], a.get("digest")) for a in j["assets"]])
