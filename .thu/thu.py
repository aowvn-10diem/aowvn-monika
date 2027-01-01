import base64, ctypes, io, os, subprocess, sys, time, tkinter as tk, threading
from ctypes import wintypes as W
from PIL import ImageGrab, Image
u=ctypes.windll.user32
try: ctypes.windll.shcore.SetProcessDpiAwareness(2)
except Exception: pass
def anh(ten, box=None, w=900, q=55):
    im=ImageGrab.grab(box).convert("RGB"); full=im.copy()
    if im.width>w: im=im.resize((w,im.height*w//im.width),Image.LANCZOS)
    b=io.BytesIO(); im.save(b,"WEBP",quality=q); d=base64.b64encode(b.getvalue()).decode()
    for i in range(0,len(d),3000): print(f"ANH|{ten}|{d[i:i+3000]}|",flush=True)
    return full
nen=subprocess.Popen([sys.executable,"-c","""
import tkinter as tk
r=tk.Tk(); r.overrideredirect(True); r.geometry(f'{r.winfo_screenwidth()}x{r.winfo_screenheight()}+0+0'); r.configure(bg='#00ff00'); r.title('NEN'); r.mainloop()"""])
time.sleep(2)
cp=open("cp.txt").read()
env=os.environ|{"LOCALAPPDATA":os.path.abspath("dl")}
t0=time.time()
log=open("app.log","wb")
p=subprocess.Popen(["java","-Dskiko.logging.enabled=true","-cp",cp,*(["-Dskiko.renderApi=DIRECT3D",".thu/D3d.java"] if os.environ.get("RA") else ["vn.aow.monika.pc.MainKt"])],env=env,stdout=log,stderr=log)
u.FindWindowW.restype=W.HWND; u.FindWindowW.argtypes=[W.LPCWSTR,W.LPCWSTR]
h=None
while time.time()-t0<40:
    h=u.FindWindowW(None,"AowVN Monika")
    if h and u.IsWindowVisible(W.HWND(h)): break
    time.sleep(.03)
print("cua so sau",round(time.time()-t0,2),"s",h,flush=True)
H=W.HWND(h)
def rect():
    r=W.RECT(); u.GetWindowRect(H,ctypes.byref(r)); return (r.left,r.top,r.right,r.bottom)
for i in range(3): time.sleep(.25); anh(f"chao{i}",w=700,q=45)
time.sleep(4); im=anh("nha"); r=rect(); print("rect",r)
M=14
print("goc", [im.getpixel((r[0]+M+d,r[1]+M+d)) for d in range(0,8)])
print("giua", im.getpixel(((r[0]+r[2])//2, r[1]+M+5)), "style",hex(u.GetWindowLongW(H,-16)&0xffffffff),"ex",hex(u.GetWindowLongW(H,-20)&0xffffffff))
anh("goc",(r[0],r[1],r[0]+160,r[1]+120),w=640,q=80) if False else None
g=ImageGrab.grab((r[0],r[1],r[0]+120,r[1]+90)).convert("RGB").resize((720,540),0); b=io.BytesIO(); g.save(b,"WEBP",quality=70); d=base64.b64encode(b.getvalue()).decode()
for i in range(0,len(d),3000): print(f"ANH|goc|{d[i:i+3000]}|")
def chuot(x,y,ev=0): u.SetCursorPos(int(x),int(y)); ev and u.mouse_event(ev,0,0,0,0); time.sleep(.05)
def ht(x,y): return u.SendMessageW(H,0x84,0,W.LPARAM((int(y)<<16)|(int(x)&0xffff)))
cx=(r[0]+r[2])//2
print("hit tieu de",ht(cx,r[1]+M+15),"max",ht(r[2]-M-46-20,r[1]+M+15),"dong",ht(r[2]-M-20,r[1]+M+15),"min",ht(r[2]-M-110,r[1]+M+15),"trai",ht(r[0]+5,(r[1]+r[3])//2),"goc",ht(r[2]-5,r[3]-5),"trong",ht(cx,(r[1]+r[3])//2))
# keo that
u.SetForegroundWindow(H)
chuot(cx,r[1]+M+15); chuot(cx,r[1]+M+15,2)
for i in range(10): chuot(cx-6*i,r[1]+M+15+4*i)
chuot(cx-60,r[1]+M+55,4); time.sleep(.5); print("keo toi",rect())
def phim(*k):
    for x in k: u.keybd_event(x,0,1 if x in(0x25,0x26,0x27,0x28,0x5B) else 0,0); time.sleep(.05)
    for x in reversed(k): u.keybd_event(x,0,(1 if x in(0x25,0x26,0x27,0x28,0x5B) else 0)|2,0); time.sleep(.05)
phim(0x5B,0x25); time.sleep(1.5); print("win trai",rect(),"arranged",u.IsWindowArranged(H)); anh("xep",w=700)
phim(0x1B); time.sleep(.5)
phim(0x5B,0x26);time.sleep(1); print("win len",rect())
# bam nut phong to that
r=rect(); u.ShowWindow(H,9); time.sleep(1); r=rect(); print("tra lai",r)
m=M if not u.IsWindowArranged(H) else 0
chuot(r[2]-m-66,r[1]+m+15); time.sleep(.4); anh("re",(max(0,r[2]-300),max(0,r[1]),r[2],r[1]+120),w=600,q=80)
chuot(r[2]-m-66,r[1]+m+15,2); chuot(r[2]-m-66,r[1]+m+15,4); time.sleep(1.5); print("phong to",rect(),"zoomed",u.IsZoomed(H)); anh("phongto",w=700)
r=rect(); chuot(r[2]-10-66,15,2); chuot(r[2]-10-66,15,4); time.sleep(1.2); print("thu lai",rect(),"zoomed",u.IsZoomed(H))
phim(0x7A); time.sleep(2); print("F11",rect()); anh("f11",w=700); phim(0x1B); time.sleep(1.5); print("esc",rect()); anh("sau",w=700)
u.PostMessageW(H,0x112,0xF060,0)
try: print("thoat",p.wait(10))
except Exception as e: print("khong thoat"); p.kill()
nen.kill(); log.close(); print(open("app.log",encoding="utf8",errors="replace").read()[-3000:])

print(open("dl/AowVN Monika PC/nhat-ky/cua-so.txt",encoding="utf8").read())
