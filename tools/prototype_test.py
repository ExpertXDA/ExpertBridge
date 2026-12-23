"""Real Minecraft/Paper prototype. Only the isolated laboratory JVM receives scripted window messages.
No Computer Use API, launcher credentials, remote server or production installation is used.
"""
import pathlib,subprocess,shutil,time,json,ctypes,ctypes.wintypes as W,sys
ROOT=pathlib.Path(__file__).resolve().parents[1];LAB=pathlib.Path('C:/codex-work/expertbridge-paper-lab');LAB.mkdir(parents=True,exist_ok=True)
SOURCE=pathlib.Path('C:/codex-work/erp-lab-20261025')
for name in ('cache','libraries','versions'):
 if not (LAB/name).exists():shutil.copytree(SOURCE/name,LAB/name)
shutil.copy2(SOURCE/'paper.jar',LAB/'paper.jar');(LAB/'plugins').mkdir(exist_ok=True)
for module in ('paper','example'):
 artifact=next(p for p in (ROOT/module/'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar'));shutil.copy2(artifact,LAB/'plugins'/artifact.name)
(LAB/'eula.txt').write_text('eula=true\n');(LAB/'server.properties').write_text('server-ip=127.0.0.1\nserver-port=25606\nonline-mode=false\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}]}\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\nmax-players=40\nenable-rcon=false\n')
JAVA='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe'
serverlog=ROOT/'evidence/paper-prototype.log';out=serverlog.open('w',encoding='utf-8')
server=subprocess.Popen([JAVA,'-Xmx1G','-XX:ActiveProcessorCount=4','-jar','paper.jar','--nogui'],cwd=LAB,stdin=subprocess.PIPE,stdout=out,stderr=subprocess.STDOUT,text=True)
launcher=None;pid=None;frames=[];result={'status':'FAIL','scenario':'EB-E2E-001','steps':[]}
def wait(test,seconds=90):
 end=time.monotonic()+seconds
 while time.monotonic()<end:
  if test():return
  if server.poll() is not None:raise RuntimeError('Server exited')
  time.sleep(.2)
 raise TimeoutError('Scenario condition timed out')
def log():return serverlog.read_text(encoding='utf-8',errors='replace')
def command(s):server.stdin.write(s+'\n');server.stdin.flush()
def capture(label,*args):
 target=ROOT/'evidence/screens'/(label+'.png')
 subprocess.run([sys.executable,str(ROOT/'tools/capture-client.py'),'--pid',str(pid),'--game-dir',str(game),'--out',str(target),*args],check=True,stdout=subprocess.DEVNULL)
 frames.append(str(target));result['steps'].append(label)
def input_key(vk,hold=.1):
 u=ctypes.windll.user32;u.PostMessageW(hwnd,256,vk,1);time.sleep(hold);u.PostMessageW(hwnd,257,vk,0xc0000001);time.sleep(.4)
try:
 wait(lambda:'Done (' in log());
 info=ROOT/'evidence/prototype-process.json';info.unlink(missing_ok=True)
 api=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11').rglob('fabric-api-0.141.6+1.21.11.jar'))
 # Force deterministic UI scale in this dedicated laboratory profile.
 game=pathlib.Path('C:/codex-work/expertbridge-clients/prototype');game.mkdir(parents=True,exist_ok=True)
 (game/'options.txt').write_text('onboardAccessibility:false\nlang:en_us\nguiScale:2\nrenderDistance:2\nsimulationDistance:2\nmaxFps:30\npauseOnLostFocus:false\n')
 launcher=subprocess.Popen([sys.executable,str(ROOT/'tools/launch-client.py'),'--label','prototype','--extra-mod',str(api),'--processors','4'],cwd=ROOT,stdout=subprocess.DEVNULL,stderr=subprocess.STDOUT)
 wait(info.exists);state=json.loads(info.read_text());pid=state['pid'];result['client']=state
 wait(lambda:'BridgeLab joined the game' in log(),120);command('bridgeexample grant BridgeLab');time.sleep(5)
 u=ctypes.windll.user32;handles=[]
 @ctypes.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
 def enum(h,p):
  owner=W.DWORD();u.GetWindowThreadProcessId(h,ctypes.byref(owner))
  if owner.value==pid and u.IsWindowVisible(h):handles.append(h)
  return True
 u.EnumWindows(enum,0)
 if len(handles)!=1:raise RuntimeError('Expected one client window')
 hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.5)
 capture('prototype-01-consent')
 capture('prototype-02-allowed','--click','224','380')
 time.sleep(2);input_key(119)
 capture('prototype-03-bindings')
 xy=290+(160<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.3)
 input_key(72);time.sleep(1)
 capture('prototype-05-rebound')
 input_key(27);input_key(72)
 wait(lambda:'BRIDGE_INPUT' in log() and 'type=PRESS' in log(),15)
 result['received_press']=True
 input_key(119);command('bridgeexample revoke BridgeLab');time.sleep(2);capture('prototype-06-revoked')
 before=log().count('type=PRESS');input_key(27);input_key(72);time.sleep(1);assert log().count('type=PRESS')==before
 command('bridgeexample grant BridgeLab');time.sleep(1);input_key(119);capture('prototype-07-regranted')
 input_key(27);input_key(72);time.sleep(1);assert log().count('type=PRESS')>before
 result['revoke_blocks_input']=True;result['binding_survives_regrant']=True;result['status']='PASS'
except Exception as e:
 result['error']=repr(e);print(repr(e),flush=True)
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
  try:launcher.wait(timeout=15)
  except subprocess.TimeoutExpired:pass
 if server.poll() is None:
  command('stop')
  try:server.wait(timeout=30)
  except subprocess.TimeoutExpired:server.terminate();result['server_shutdown']='FORCED'
 out.close();result['server_exit']=server.returncode;result['screenshots']=frames
 (ROOT/'evidence/prototype-result.json').write_text(json.dumps(result,indent=2),encoding='utf-8');print(json.dumps(result,indent=2),flush=True)
raise SystemExit(0 if result['status']=='PASS' else 1)
