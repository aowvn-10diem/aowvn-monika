import ctypes, os, re, shutil, subprocess, sys, time
from pathlib import Path
import psutil
u = ctypes.windll.user32; u.FindWindowW.restype = ctypes.c_void_p
goc = Path(sys.argv[1]); ra = Path('D:/xem'); ra.mkdir(exist_ok=True)
def chay(ten, app, opt):
    d = ra/ten; d.mkdir(exist_ok=True); (d/'AowVN Monika PC').mkdir(exist_ok=True)
    (d/'AowVN Monika PC/cai-dat.properties').write_text('baiViet=false\ncuaSo=40,20,900,640,false\n')
    o = f"{opt} -Xlog:class+load:file={d.as_posix()}/cl.txt -Xlog:cds*=info,class+path=info:file={d.as_posix()}/cds.txt -XX:NativeMemoryTracking=summary".replace('D:','D\\:') if 0 else f"{opt} -XX:NativeMemoryTracking=summary"
    o += f" -Xlog:class+load:file=cl-{ten}.txt -Xlog:cds*=info,class+path=info:file=cds-{ten}.txt"
    t = time.perf_counter()
    p = subprocess.Popen([app/'MonikaPC.exe'], cwd=d, env=os.environ | {'LOCALAPPDATA': str(d), '_JAVA_OPTIONS': o})
    while not (h := u.FindWindowW(None, 'AowVN Monika')) and time.perf_counter() < t+40: time.sleep(.005)
    print(f'== {ten}: cửa sổ {1000*(time.perf_counter()-t):.0f} ms'); time.sleep(6)
    ma = [c for c in [psutil.Process(p.pid), *psutil.Process(p.pid).children(recursive=True)] if c.name().lower()=='monikapc.exe']
    tt = max(ma, key=lambda c: c.memory_info().private); b = tt.memory_full_info()
    print(f'   commit {b.private/2**20:.0f} uss {b.uss/2**20:.0f} rss {b.rss/2**20:.0f}')
    chu = subprocess.run(['jcmd', str(tt.pid), 'VM.native_memory', 'summary', 'scale=MB'], capture_output=True, text=True, errors='replace').stdout
    print('   ' + ', '.join(f'{a.strip()} {c}' for a,_,c in re.findall(r'^(?:-\s+)?(\S.*?)(?: \(|:) ?reserved=(\d+)MB, committed=(\d+)MB', chu, re.M) if c!='0'))
    u.PostMessageW(ctypes.c_void_p(h), 0x10, 0, 0)
    try: p.wait(40)
    except Exception: print('   không tắt'); subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)])
    cl = next(iter([*d.rglob(f'cl-{ten}.txt'), *app.rglob(f'cl-{ten}.txt')]), None); cds = next(iter([*d.rglob(f'cds-{ten}.txt'), *app.rglob(f'cds-{ten}.txt')]), None)
    if cl:
        c = cl.read_text(errors='replace').splitlines(); print('   lớp: nền', sum('shared objects file' in x and '(top)' not in x for x in c), 'trên', sum('(top)' in x for x in c), 'từ jar', sum('.jar' in x for x in c), 'jrt', sum('jrt:' in x for x in c)); print('\n'.join('     '+x[:200] for x in [x for x in c if '.jar' in x][:3]))
    if cds:
        c = cds.read_text(errors='replace').splitlines(); print('\n'.join('     '+x[:260] for x in c if re.search('mismatch|fail|disab|invalid|error|unable|modif|chang|differ|not match|Skipping|relocat|regenerat|LCP|Mapped|requested|size', x, re.I))[:6000])
app = ra/'app'
if not app.exists(): shutil.copytree(goc, app); subprocess.run(['attrib','-R',str(app/'*'),'/S'])
for f in app.rglob('*'): os.utime(f,(1767225600,)*2)
print('\n'.join((app/'app/MonikaPC.cfg').read_text().splitlines()[-16:]))
print([(str(f.relative_to(app)), f.stat().st_size) for f in app.rglob('*.jsa')])
k = app/'app/monika.jsa'
chay('san', app, ''); print(k.stat().st_mtime, k.stat().st_size)
chay('lai', app, ''); print(k.stat().st_mtime, k.stat().st_size)
chay('tai-cho', app, '-XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0')
chay('khong', app, '-Xshare:off')
k.unlink(); 
chay('thoat', app, f'-XX:-AutoCreateSharedArchive -XX:SharedArchiveFile={(app/"runtime/bin/server/classes.jsa").as_posix()} -XX:ArchiveClassesAtExit={(ra/"m2.jsa").as_posix()}'); print((ra/'m2.jsa').exists() and (ra/'m2.jsa').stat().st_size)
chay('thoat2', app, f'-XX:-AutoCreateSharedArchive -XX:SharedArchiveFile={(ra/"m2.jsa").as_posix()}')
