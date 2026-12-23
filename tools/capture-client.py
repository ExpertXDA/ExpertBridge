"""Script-only capture/input for the specific laboratory JVM. No other user window is selected."""
import argparse, ctypes, ctypes.wintypes as W, pathlib, json, time, shutil
parser=argparse.ArgumentParser();parser.add_argument('--pid',type=int,required=True);parser.add_argument('--out',required=True);parser.add_argument('--game-dir',required=True);parser.add_argument('--key');parser.add_argument('--combo',nargs=2,choices=('f3','t'));parser.add_argument('--hold',type=float,default=0);parser.add_argument('--click',nargs=2,type=int);args=parser.parse_args()
u=ctypes.windll.user32
handles=[]
callback=ctypes.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
@callback
def enum(hwnd,param):
    pid=W.DWORD();u.GetWindowThreadProcessId(hwnd,ctypes.byref(pid))
    if pid.value==args.pid and u.IsWindowVisible(hwnd):handles.append(hwnd)
    return True
u.EnumWindows(enum,0)
if len(handles)!=1:raise RuntimeError(f'Expected one lab window, found {len(handles)}')
hwnd=handles[0]
rect=W.RECT();u.GetWindowRect(hwnd,ctypes.byref(rect))
keys={'enter':13,'esc':27,'f1':112,'f2':113,'f3':114,'f5':116,'tab':9,'e':69,'w':87,'t':84,'f8':119,'g':71,'h':72,'shift':16,
      **{str(i):48+i for i in range(1,10)}}
if args.combo:
    first,second=(keys[key] for key in args.combo)
    u.PostMessageW(hwnd,256,first,1)
    time.sleep(.12)
    u.PostMessageW(hwnd,256,second,1)
    time.sleep(.08)
    u.PostMessageW(hwnd,257,second,0xc0000001)
    u.PostMessageW(hwnd,257,first,0xc0000001)
    time.sleep(.4)
if args.key:
    vk=keys[args.key.lower()];u.PostMessageW(hwnd,256,vk,1);time.sleep(args.hold);u.PostMessageW(hwnd,257,vk,0xc0000001);time.sleep(.4)
if args.click:
    xy=args.click[0]+(args.click[1]<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.4)
out=pathlib.Path(args.out);out.parent.mkdir(parents=True,exist_ok=True)
screens=pathlib.Path(args.game_dir)/'screenshots';screens.mkdir(exist_ok=True)
before=set(screens.glob('*.png'))
u.PostMessageW(hwnd,256,113,1);u.PostMessageW(hwnd,257,113,0xc0000001)
deadline=time.monotonic()+10
while time.monotonic()<deadline:
    added=set(screens.glob('*.png'))-before
    if added:
        source=max(added,key=lambda p:p.stat().st_mtime)
        try:shutil.copy2(source,out);break
        except PermissionError:pass
    time.sleep(.1)
else:raise RuntimeError('Minecraft did not create its framebuffer screenshot')
print(json.dumps({'pid':args.pid,'hwnd':hwnd,'image':str(out),'width':rect.right-rect.left,'height':rect.bottom-rect.top}))
