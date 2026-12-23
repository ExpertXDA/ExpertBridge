"""Loopback Velocity 3.4.0 + two Paper 1.21.11 backends, real Fabric client, scripted switch."""
import pathlib,subprocess,shutil,time,json,secrets,base64,sys,ctypes,ctypes.wintypes as W
ROOT=pathlib.Path(__file__).resolve().parents[1];BASE=pathlib.Path('C:/codex-work/expertbridge-velocity-lab');BASE.mkdir(parents=True,exist_ok=True)
JAVA='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe';secret=base64.b64encode(secrets.token_bytes(32)).decode();logs={};processes={};files=[];pid=None;launcher=None
result={'scenario':'EB-PROXY-NETWORK-001','status':'FAIL'}
def read(name):return logs[name].read_text(encoding='utf-8',errors='replace')
def wait(test,seconds=90):
 end=time.monotonic()+seconds
 while time.monotonic()<end:
  if test():return
  time.sleep(.2)
 raise TimeoutError('Proxy scenario timed out')
def console(name,line):processes[name].stdin.write(line+'\n');processes[name].stdin.flush()
def start(name,folder,jar):
 logs[name]=ROOT/('evidence/proxy-'+name+'.log');f=logs[name].open('w',encoding='utf-8');files.append(f)
 processes[name]=subprocess.Popen([JAVA,'-Xmx'+('512M' if name=='proxy' else '1G'),'-XX:ActiveProcessorCount=3','-jar',jar,'--nogui'] if name!='proxy' else [JAVA,'-Xmx512M','-jar',jar],cwd=folder,stdin=subprocess.PIPE,stdout=f,stderr=subprocess.STDOUT,text=True)
def key(vk,duration=.08):u.PostMessageW(hwnd,256,vk,1);time.sleep(duration);u.PostMessageW(hwnd,257,vk,0xc0000001);time.sleep(.4)
def capture(name):subprocess.run([sys.executable,str(ROOT/'tools/capture-client.py'),'--pid',str(pid),'--game-dir',str(game),'--out',str(ROOT/'evidence/screens'/('proxy-'+name+'.png'))],check=True,stdout=subprocess.DEVNULL)
def click(x,y):xy=x+(y<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.5)
try:
 for name,port in [('one',25617),('two',25618)]:
  folder=BASE/name;folder.mkdir(exist_ok=True)
  source=pathlib.Path('C:/codex-work/erp-lab-20261025')
  for item in ('cache','libraries','versions'):
   if not (folder/item).exists():shutil.copytree(source/item,folder/item)
  shutil.copy2(source/'paper.jar',folder/'paper.jar');(folder/'plugins/ExpertBridge').mkdir(parents=True,exist_ok=True)
  for module in ('paper','example'):
   jar=next(p for p in (ROOT/module/'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar'));shutil.copy2(jar,folder/'plugins'/jar.name)
  shutil.copy2(next(p for p in (ROOT/'lab-paper/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar')),folder/'plugins/network-lab.jar')
  (folder/'plugins/ExpertBridge/config.yml').write_text('identity:\n  network-id: labnetwork\n  server-id: '+name+'\nprotocol:\n  min: 1\n  max: 1\nproxy:\n  enabled: true\n  shared-secret: '+secret+'\n',encoding='utf-8')
  (folder/'eula.txt').write_text('eula=true\n');(folder/'server.properties').write_text('server-ip=127.0.0.1\nserver-port='+str(port)+'\nonline-mode=false\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:grass_block","height":1}]}\nview-distance=2\nsimulation-distance=2\ndifficulty=peaceful\ngamemode=creative\nforce-gamemode=true\n')
  start(name,folder,'paper.jar')
 (BASE/'plugins/expertbridge').mkdir(parents=True,exist_ok=True);shutil.copy2(next(p for p in (ROOT/'velocity/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar')),BASE/'plugins/expertbridge.jar')
 shutil.copy2(next(p for p in (ROOT/'lab-velocity/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar')),BASE/'plugins/network-lab.jar')
 (BASE/'plugins/expertbridge/config.properties').write_text('identity.network-id=labnetwork\nproxy.shared-secret='+secret+'\n')
 (BASE/'velocity.toml').write_text('config-version = "2.7"\nbind = "127.0.0.1:25616"\nmotd = "ExpertBridge isolated proxy laboratory"\nshow-max-players = 40\nonline-mode = false\nforce-key-authentication = false\nplayer-info-forwarding-mode = "NONE"\nforwarding-secret-file = "forwarding.secret"\nannounce-forge = true\n[servers]\none = "127.0.0.1:25617"\ntwo = "127.0.0.1:25618"\ntry = ["one"]\n[forced-hosts]\n"lobby.example.com" = ["one"]\n"factions.example.com" = ["one"]\n"minigames.example.com" = ["one"]\n[advanced]\nlogin-ratelimit = 0\n')
 start('proxy',BASE,'velocity.jar');wait(lambda:'Done (' in read('one') and 'Done (' in read('two') and 'Done (' in read('proxy'),120)
 game=pathlib.Path('C:/codex-work/expertbridge-clients/proxy-test');game.mkdir(parents=True,exist_ok=True);(game/'options.txt').write_text('onboardAccessibility:false\nlang:ru_ru\nguiScale:2\nrenderDistance:2\nsimulationDistance:5\nmaxFps:30\npauseOnLostFocus:false\n')
 api=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11').rglob('fabric-api-0.141.6+1.21.11.jar'))
 info=ROOT/'evidence/proxy-test-process.json';info.unlink(missing_ok=True)
 launcher=subprocess.Popen([sys.executable,'-X','utf8',str(ROOT/'tools/launch-client.py'),'--label','proxy-test','--port','25616','--extra-mod',str(api),'--processors','4'],cwd=ROOT,stdout=(ROOT/'evidence/proxy-launcher.log').open('w'),stderr=subprocess.STDOUT)
 wait(info.exists);state=json.loads(info.read_text());pid=state['pid'];result['client']=state;wait(lambda:'BridgeLab joined the game' in read('one'),120);console('one','bridgeexample grant BridgeLab');time.sleep(5)
 u=ctypes.windll.user32;handles=[]
 @ctypes.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
 def enum(h,p):
  owner=W.DWORD();u.GetWindowThreadProcessId(h,ctypes.byref(owner))
  if owner.value==pid and u.IsWindowVisible(h):handles.append(h)
  return True
 u.EnumWindows(enum,0);assert len(handles)==1;hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.5)
 capture('01-consent-ru');click(154,432);time.sleep(2);key(71);wait(lambda:'type=PRESS' in read('one'),15);result['backend_one_input']=True

 # Assign a nondefault key to the network action, then keep it through backend changes.
 key(119);click(630,308);key(75);capture('network-key-k');key(27)
 baseline=read('one').count('NETWORK_INPUT type=HOLD_START');u.PostMessageW(hwnd,256,75,1);time.sleep(.6);wait(lambda:read('one').count('NETWORK_INPUT type=HOLD_START')>baseline,5)
 console('proxy','bridge-lab-switch BridgeLab two');wait(lambda:'BridgeLab joined the game' in read('two'),30);console('two','bridgeexample grant BridgeLab');time.sleep(3);u.PostMessageW(hwnd,257,75,0xc0000001)
 wait(lambda:'NETWORK_INPUT type=HOLD_END synthetic=true' in read('one'),8);result['backend_switch_resets_hold']=True
 key(71);wait(lambda:'BRIDGE_INPUT' in read('two') and 'type=PRESS' in read('two'),15);result['backend_two_input']=True;result['once_consent_survives_same_network']=True
 current='two'
 for cycle in range(10):
  target='one' if current=='two' else 'two';before=read(target).count('BridgeLab joined the game');console('proxy','bridge-lab-switch BridgeLab '+target);wait(lambda:read(target).count('BridgeLab joined the game')>before,25);time.sleep(2)
  count=read(target).count('NETWORK_INPUT type=PRESS');key(75);wait(lambda:read(target).count('NETWORK_INPUT type=PRESS')>count,8);current=target
 result['network_binding_survives_switches']=True;result['repeated_backend_switches']=11
 key(119);capture('02-backend-two-ru');console('two','bridgeexample revoke BridgeLab');time.sleep(2);capture('03-revoked-ru');key(27);before=read('two').count('type=PRESS');key(71);assert read('two').count('type=PRESS')==before;result['revoke_blocks_input']=True
 result['status']='PASS'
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
 for name in ('proxy','one','two'):
  if name not in processes:continue
  proc=processes[name]
  if proc.poll() is None:
   console(name,'shutdown' if name=='proxy' else 'stop')
   try:proc.wait(timeout=30)
   except subprocess.TimeoutExpired:proc.terminate();result[name+'_shutdown']='FORCED'
  result[name+'_exit']=proc.returncode
 for f in files:f.close()
 (ROOT/'evidence/proxy-result.json').write_text(json.dumps(result,indent=2),encoding='utf-8');print(json.dumps(result,indent=2),flush=True)
raise SystemExit(0 if result['status']=='PASS' else 1)
