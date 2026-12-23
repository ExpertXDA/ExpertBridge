"""Native-loader dedicated server + laboratory API mod + actual packaged Fabric client."""
import pathlib,subprocess,shutil,time,json,sys,os,ctypes,ctypes.wintypes as W,argparse
p=argparse.ArgumentParser();p.add_argument('loader',choices=['fabric','neoforge','forge']);a=p.parse_args()
ROOT=pathlib.Path(__file__).resolve().parents[1];SHORT=pathlib.Path('C:/codex-work/expertbridge-build');label='native-'+a.loader;folder=SHORT/'run'/(a.loader+'-server');folder.mkdir(parents=True,exist_ok=True)
(folder/'eula.txt').write_text('eula=true\n');(folder/'server.properties').write_text('server-ip=127.0.0.1\nserver-port=25626\nonline-mode=false\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:grass_block","height":1}]}\nview-distance=2\nsimulation-distance=2\ndifficulty=peaceful\ngamemode=creative\nforce-gamemode=true\npause-when-empty-seconds=-1\n')
mods=folder/'mods';mods.mkdir(exist_ok=True);artifact=next((ROOT/('lab-'+a.loader)/'build/libs').glob('*-'+a.loader+'.jar'));shutil.copy2(artifact,mods/artifact.name)
serverlog=ROOT/('evidence/'+label+'-server.log');sf=serverlog.open('w',encoding='utf-8');env=os.environ.copy();env['JAVA_HOME']='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot'
cmd=[str(SHORT/('forge/gradlew.bat' if a.loader=='forge' else 'gradlew.bat'))]
if a.loader=='forge':cmd+=['-p',str(SHORT/'forge'),'runServer']
else:cmd+=[':'+a.loader+':runServer']
cmd+=['--offline','--console=plain']
if a.loader=='fabric':cmd+=['--args=--nogui']
server=subprocess.Popen(cmd,cwd=SHORT,stdin=subprocess.PIPE,stdout=sf,stderr=subprocess.STDOUT,env=env,text=True)
launcher=None;pid=None;result={'scenario':'EB-NATIVE-'+a.loader.upper(),'status':'FAIL'}
def log():return serverlog.read_text(encoding='utf-8',errors='replace')
def wait(test,seconds=150):
 end=time.monotonic()+seconds
 while time.monotonic()<end:
  if test():return
  if server.poll() is not None:raise RuntimeError('Native server exited before scenario completed')
  time.sleep(.2)
 raise TimeoutError('Native server scenario timed out')
try:
 wait(lambda:'NATIVE_PROBE_API_REGISTERED' in log(),180)
 game=pathlib.Path('C:/codex-work/expertbridge-clients')/label;game.mkdir(parents=True,exist_ok=True);(game/'options.txt').write_text('onboardAccessibility:false\nlang:en_us\nguiScale:2\nrenderDistance:2\nsimulationDistance:5\nmaxFps:30\npauseOnLostFocus:false\n')
 api=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11').rglob('fabric-api-0.141.6+1.21.11.jar'));info=ROOT/('evidence/'+label+'-process.json');info.unlink(missing_ok=True)
 launcher=subprocess.Popen([sys.executable,'-X','utf8',str(ROOT/'tools/launch-client.py'),'--label',label,'--port','25626','--extra-mod',str(api),'--processors','4'],cwd=ROOT,stdout=(ROOT/('evidence/'+label+'-launcher.log')).open('w'),stderr=subprocess.STDOUT)
 wait(info.exists);state=json.loads(info.read_text());pid=state['pid'];result['client']=state;wait(lambda:'BridgeLab joined the game' in log(),120);time.sleep(5)
 u=ctypes.windll.user32;handles=[]
 @ctypes.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
 def enum(h,p):
  owner=W.DWORD();u.GetWindowThreadProcessId(h,ctypes.byref(owner))
  if owner.value==pid and u.IsWindowVisible(h):handles.append(h)
  return True
 u.EnumWindows(enum,0);assert len(handles)==1;hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.3)
 def capture(name):subprocess.run([sys.executable,str(ROOT/'tools/capture-client.py'),'--pid',str(pid),'--game-dir',str(game),'--out',str(ROOT/'evidence/screens'/(label+'-'+name+'.png'))],check=True,stdout=subprocess.DEVNULL)
 capture('consent');xy=154+(432<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(1)
 u.PostMessageW(hwnd,256,71,1);time.sleep(.1);u.PostMessageW(hwnd,257,71,0xc0000001);wait(lambda:'NATIVE_PROBE_REVOKED' in log(),15)
 u.PostMessageW(hwnd,256,119,1);u.PostMessageW(hwnd,257,119,0xc0000001);capture('revoked');server.wait(timeout=30)
 result['api_registered']=True;result['input_received']=True;result['revoke_after_press']=True;result['server_exit']=server.returncode;result['status']='PASS' if server.returncode==0 else 'FAIL'
except Exception as e:result['error']=repr(e);print(repr(e),flush=True)
finally:
 if pid:
  u=ctypes.windll.user32
  @ctypes.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
  def close(h,p):
   owner=W.DWORD();u.GetWindowThreadProcessId(h,ctypes.byref(owner))
   if owner.value==pid:u.PostMessageW(h,16,0,0)
   return True
  u.EnumWindows(close,0)
 if launcher:
  try:launcher.wait(timeout=10)
  except subprocess.TimeoutExpired:pass
 # Send a graceful stop on failure as well as the probe's normal self-stop.
 if server.poll() is None:
  try:server.stdin.write('stop\n');server.stdin.flush()
  except (OSError,BrokenPipeError):pass
 if server.poll() is None:
  try:server.wait(timeout=40)
  except subprocess.TimeoutExpired:result['server_shutdown']='BLOCKED: laboratory timeout; process metadata retained'
 sf.close();(ROOT/('evidence/'+label+'-result.json')).write_text(json.dumps(result,indent=2),encoding='utf-8');print(json.dumps(result,indent=2),flush=True)
raise SystemExit(0 if result['status']=='PASS' else 1)
