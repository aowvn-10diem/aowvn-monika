"""TẠM: in giấy phép của ba lõi (cả submodule) thành tar.gz base64 để chép vào kho. Xóa trước khi bỏ nháp."""
import base64, configparser, importlib.util, io, json, re, tarfile
from pathlib import Path
spec = importlib.util.spec_from_file_location("goi", Path(__file__).with_name("goi-loi.py"))
m = importlib.util.module_from_spec(spec); spec.loader.exec_module(m)
C = {"pcsx_rearmed": ("libretro/pcsx_rearmed", "228c14e10e9a8fae0ead8adf30daad2cdd8655b9"), "mupen64plus_next": ("libretro/mupen64plus-libretro-nx", "680e033fc8ed1a49df7b156d97164e0050ee13bc"),
     "flycast": ("flyinghead/flycast", "1dac3695fda391cfb4e03bd9f62c8018248b9365")}
raw = lambda r, p, c: m.gh(f"repos/{r}/contents/{p}?ref={c}", "-H", "Accept: application/vnd.github.raw")
out = io.BytesIO(); tar = tarfile.open(fileobj=out, mode="w:gz")
def add(name, data):
    i = tarfile.TarInfo(name); i.size = len(data); tar.addfile(i, io.BytesIO(data))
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
tar.close(); b = base64.b64encode(out.getvalue()).decode()
print("=== B64", len(b))
for i in range(0, len(b), 4000): print("B64 " + b[i:i + 4000])
import subprocess
m.retroarch.cache = m.HERE.parent / "build" / "tai-ve"
subprocess.run(["7z", "e", "-y", "-bso0", "-bsp0", "-o/tmp/ks", str(m.retroarch.fetch("RetroArch_cores.7z")), f"{m.retroarch.ROOT}cores/citra_libretro.dll"], check=True)
d = Path("/tmp/ks/citra_libretro.dll").read_bytes()
at = d.find(b"2025-11-19T18:48:37Z"); print("citra quanh ngày dựng:", d[at - 600:at + 600])
