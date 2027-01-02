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
        c = cds.read_text(errors='replace').splitlines(); print('\n'.join('     '+x[:260] for x in c if re.search('mismatch|fail|disab|invalid|error|unable|modif|chang|differ|not match|Skipping|relocat|regenerat|LCP|Mapped|requested|zzz|class,path', x, re.I) and 'opened' not in x and 'size' not in x)[:2500])

app = ra/'app'
shutil.copytree(goc, app); subprocess.run(['attrib','-R',str(app/'*'),'/S'])
for f in app.rglob('*'): os.utime(f,(1767225600,)*2)
cfg = app/'app/MonikaPC.cfg'; cfg.write_text(cfg.read_text().replace('java-options=-XX:+AutoCreateSharedArchive\n','').replace('java-options=-XX:+AutoCreateSharedArchive',''))
k = app/'app/monika.jsa'; k.unlink()
nen = (app/'runtime/bin/server/classes.jsa').as_posix()
chay('ghi', app, f'-XX:SharedArchiveFile={nen} -XX:ArchiveClassesAtExit={k.as_posix()}'); print(k.exists() and k.stat().st_size)
chay('dung', app, '')
D0 = '-XX:+UnlockDiagnosticVMOptions -XX:ArchiveRelocationMode=0'
chay('tai-cho', app, D0)
khac = Path('D:/Máy tính/Monika thử'); khac.parent.mkdir(); shutil.copytree(app, khac)
khong_dau = Path('D:/May tinh/Monika thu'); khong_dau.parent.mkdir(); shutil.copytree(app, khong_dau)
chay('khong-dau', khong_dau, '')
for f in khac.rglob('*'): os.utime(f,(1767225600,)*2)
o = ra/'tt'; o.mkdir()
for ten, opt in (('co', ''), ('tat', '-Xshare:off'), ('log', '-Xlog:cds*=info:file=D\\:/xem/tt/cds.txt'), ('sai', '-XX:SharedArchiveFile=D:/khong-co.jsa')):
    p = subprocess.Popen([khac/'MonikaPC.exe'], cwd=o, stdout=open(o/'ra.txt','w'), stderr=subprocess.STDOUT, env=os.environ | {'LOCALAPPDATA': str(o), '_JAVA_OPTIONS': opt})
    time.sleep(8); print('thử', ten, 'mã', p.poll(), 'cửa sổ', bool(u.FindWindowW(None, 'AowVN Monika'))); print((o/'ra.txt').read_text(errors='replace')[:1500])
    subprocess.run(['taskkill','/F','/T','/PID',str(p.pid)], capture_output=True); time.sleep(1)
for f in o.rglob('cds.txt'): print(f.read_text(errors='replace')[:3000])
for f in [*khac.rglob('hs_err*'), *o.rglob('hs_err*')]: print(f, f.read_text(errors='replace')[:3000])
subprocess.run(['taskkill','/F','/IM','MonikaPC.exe'], capture_output=True)
def ghi(ten, o, them=''):
    chay(ten+'-0', app, o); chay(ten, app, o)
ghi('tre-nho', D0+' -Xmn3m -Xms8m'); ghi('tre-4', D0+' -Xmn4m')
ghi('xss', D0+' -Xss512k'); ghi('ma-nho', D0+' -XX:ReservedCodeCacheSize=24m -XX:InitialCodeCacheSize=1m')
ghi('khong-nmt-ma', D0+' -XX:+UseStringDeduplication -XX:-UsePerfData')
ds = ra/'ds.txt'
chay('ds', app, f'-XX:SharedArchiveFile={nen} -XX:DumpLoadedClassList={ds.as_posix()}'); print(ds.exists() and len(ds.read_text().splitlines()))
mot = ra/'mot.jsa'
r = subprocess.run([app/'MonikaPC.exe'], env=os.environ | {'_JAVA_OPTIONS': f'-Xshare:dump -XX:SharedClassListFile={ds.as_posix()} -XX:SharedArchiveFile={mot.as_posix()}'}); print(r.returncode, mot.exists() and mot.stat().st_size)
if mot.exists(): ghi('mot-kho', D0+f' -XX:SharedArchiveFile={mot.as_posix()}')
