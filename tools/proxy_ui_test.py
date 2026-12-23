"""Loopback Velocity 3.4.0 + two Paper 1.21.11 backends, real Fabric client, scripted switch."""
import pathlib,subprocess,shutil,time,json,secrets,base64,sys,ctypes,ctypes.wintypes as W,re
ROOT=pathlib.Path(__file__).resolve().parents[1];BASE=pathlib.Path('C:/codex-work/expertbridge-velocity-lab');BASE.mkdir(parents=True,exist_ok=True)
archive=ROOT/'evidence/ui-1.2.0/attempts'/('proxy-ui-'+str(time.time_ns()));archive.mkdir(parents=True,exist_ok=True)
for old in list((ROOT/'evidence').glob('proxy-ui*'))+list((ROOT/'evidence/screens').glob('proxy-ui*')):
 if old.is_file():shutil.copy2(old,archive/old.name)
JAVA='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe';secret=base64.b64encode(secrets.token_bytes(32)).decode();logs={};processes={};files=[];pid=None;launcher=None
result={'scenario':'EB-PROXY-UI-001','status':'FAIL'};video=None;video_log=None
version=re.search(r"version\s*=\s*'([^']+)'",(ROOT/'build.gradle').read_text()).group(1)
def read(name):return logs[name].read_text(encoding='utf-8',errors='replace')
def wait(test,seconds=90):
 end=time.monotonic()+seconds
 while time.monotonic()<end:
  if test():return
  time.sleep(.2)
 raise TimeoutError('Proxy scenario timed out')
def console(name,line):processes[name].stdin.write(line+'\n');processes[name].stdin.flush()
def start(name,folder,jar):
 logs[name]=ROOT/('evidence/proxy-ui-'+name+'.log');f=logs[name].open('w',encoding='utf-8');files.append(f)
 processes[name]=subprocess.Popen([JAVA,'-Dexpertbridge.lab=true','-Xmx'+('512M' if name=='proxy' else '1G'),'-XX:ActiveProcessorCount=3','-jar',jar,'--nogui'] if name!='proxy' else [JAVA,'-Dexpertbridge.lab=true','-Xmx512M','-jar',jar],cwd=folder,stdin=subprocess.PIPE,stdout=f,stderr=subprocess.STDOUT,text=True)
def key(vk,duration=.08):
 bits=(u.MapVirtualKeyW(vk,0)<<16)|((1<<24) if vk in (33,34,35,36,37,38,39,40,45,46) else 0)
 u.PostMessageW(hwnd,256,vk,1|bits);time.sleep(duration);u.PostMessageW(hwnd,257,vk,0xc0000001|bits);time.sleep(.4)
def capture(name):
 u.PostMessageW(hwnd,512,0,800+(400<<16));time.sleep(.35)
 subprocess.run([sys.executable,str(ROOT/'tools/capture-client.py'),'--pid',str(pid),'--game-dir',str(game),'--out',str(ROOT/'evidence/screens'/('proxy-ui-'+name+'.png'))],check=True,stdout=subprocess.DEVNULL)
def click(x,y):
 xy=x+(y<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.12);u.PostMessageW(hwnd,513,1,xy);time.sleep(.08);u.PostMessageW(hwnd,514,0,xy);time.sleep(.5)
try:
 for name,port in [('one',25617),('two',25618)]:
  folder=BASE/name;folder.mkdir(exist_ok=True)
  source=pathlib.Path('C:/codex-work/erp-lab-20261025')
  for item in ('cache','libraries','versions'):
   if not (folder/item).exists():shutil.copytree(source/item,folder/item)
  shutil.copy2(source/'paper.jar',folder/'paper.jar');(folder/'plugins/ExpertBridge').mkdir(parents=True,exist_ok=True)
  for old in (folder/'plugins').glob('expertbridge-*.jar'):old.unlink()
  for module in ('paper','example','ui-example','status-example'):
   jar=next(p for p in (ROOT/module/'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar') and ('-'+version+'.jar') in p.name);shutil.copy2(jar,folder/'plugins'/jar.name)
  (folder/'plugins/ExpertBridge/config.yml').write_text('identity:\n  network-id: labnetwork\n  server-id: '+name+'\nprotocol:\n  min: 1\n  max: 1\nproxy:\n  enabled: true\n  shared-secret: '+secret+'\n',encoding='utf-8')
  (folder/'eula.txt').write_text('eula=true\n');(folder/'server.properties').write_text('server-ip=127.0.0.1\nserver-port='+str(port)+'\nonline-mode=false\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:grass_block","height":1}]}\nview-distance=2\nsimulation-distance=2\ndifficulty=peaceful\ngamemode=creative\nforce-gamemode=true\n')
  start(name,folder,'paper.jar')
 (BASE/'plugins/expertbridge').mkdir(parents=True,exist_ok=True);shutil.copy2(next(p for p in (ROOT/'velocity/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar') and ('-'+version+'.jar') in p.name),BASE/'plugins/expertbridge.jar')
 legacy=BASE/'plugins/network-lab.jar'
 if legacy.exists():shutil.move(str(legacy),str(archive/'network-lab.jar'))
 for old in (BASE/'plugins').glob('expertbridge-lab-velocity-*.jar'):old.unlink()
 lab=next(p for p in (ROOT/'lab-velocity/build/libs').glob('*.jar') if not p.name.endswith('-sources.jar') and ('-'+version+'.jar') in p.name);shutil.copy2(lab,BASE/'plugins'/lab.name)
 (BASE/'plugins/expertbridge/config.properties').write_text('identity.network-id=labnetwork\nproxy.shared-secret='+secret+'\n')
 (BASE/'velocity.toml').write_text('config-version = "2.7"\nbind = "127.0.0.1:25616"\nmotd = "ExpertBridge isolated proxy laboratory"\nshow-max-players = 40\nonline-mode = false\nforce-key-authentication = false\nplayer-info-forwarding-mode = "NONE"\nforwarding-secret-file = "forwarding.secret"\nannounce-forge = true\n[servers]\none = "127.0.0.1:25617"\ntwo = "127.0.0.1:25618"\ntry = ["one"]\n[forced-hosts]\n"lobby.example.com" = ["one"]\n"factions.example.com" = ["one"]\n"minigames.example.com" = ["one"]\n[advanced]\nlogin-ratelimit = 0\n')
 start('proxy',BASE,'velocity.jar');wait(lambda:'Done (' in read('one') and 'Done (' in read('two') and 'Done (' in read('proxy'),120)
 game=pathlib.Path('C:/codex-work/expertbridge-clients/proxy-ui-test');game.mkdir(parents=True,exist_ok=True);(game/'options.txt').write_text('onboardAccessibility:false\nlang:ru_ru\nguiScale:2\nrenderDistance:2\nsimulationDistance:5\nmaxFps:30\npauseOnLostFocus:false\n')
 api=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11').rglob('fabric-api-0.141.6+1.21.11.jar'))
 info=ROOT/'evidence/proxy-ui-test-process.json';info.unlink(missing_ok=True)
 launcher=subprocess.Popen([sys.executable,'-X','utf8',str(ROOT/'tools/launch-client.py'),'--label','proxy-ui-test','--port','25616','--extra-mod',str(api),'--processors','4'],cwd=ROOT,stdout=(ROOT/'evidence/proxy-ui-launcher.log').open('w'),stderr=subprocess.STDOUT)
 wait(info.exists);state=json.loads(info.read_text());pid=state['pid'];result['client']=state;wait(lambda:'BridgeLab joined the game' in read('one'),120);console('one','bridgeexample grant BridgeLab');time.sleep(5)
 u=ctypes.windll.user32;handles=[]
 @ctypes.WINFUNCTYPE(W.BOOL,W.HWND,W.LPARAM)
 def enum(h,p):
  owner=W.DWORD();u.GetWindowThreadProcessId(h,ctypes.byref(owner))
  if owner.value==pid and u.IsWindowVisible(h):handles.append(h)
  return True
 u.EnumWindows(enum,0);assert len(handles)==1;hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.5)
 import imageio_ffmpeg
 video_log=(ROOT/'evidence/proxy-ui-video.log').open('w')
 video=subprocess.Popen([imageio_ffmpeg.get_ffmpeg_exe(),'-hide_banner','-loglevel','warning','-y','-f','gdigrab','-draw_mouse','0','-framerate','15','-i','hwnd='+str(hwnd),'-an','-c:v','libx264','-preset','ultrafast','-pix_fmt','yuv420p',str(ROOT/'evidence/proxy-ui.mp4')],stdin=subprocess.PIPE,stdout=video_log,stderr=subprocess.STDOUT,text=True)
 capture('01-consent-ru');click(154,432);time.sleep(2);key(71);wait(lambda:'type=PRESS' in read('one'),15);result['backend_one_input']=True
 console('one','bridgeui BridgeLab');wait(lambda:'UI_READY template=showcase:main revision=1' in read('one'),15);capture('02-backend-one-window');click(276,140)
 wait(lambda:'UI_ACTION key=increment' in read('one'),15);result['backend_one_ui']=True;key(27)
 console('one','bridgetable BridgeLab');wait(lambda:'UI_READY template=showcase:table revision=1' in read('one'),15);click(306,186)
 wait(lambda:'UI_ACTION key=table-record-0 value=' in read('one'),15);click(276,142)
 wait(lambda:'UI_ACTION key=table.sort.id value=' in read('one'),15);key(35)
 wait(lambda:'UI_ACTION key=table.rows value=1:9936' in read('one'),15);wait(lambda:'UI_READY template=showcase:table revision=4' in read('one'),15);capture('02b-proxy-sorted-table-last-page');click(306,326)
 wait(lambda:read('one').count('UI_ACTION key=table-record-0 value=')==2,15);result['proxy_table_sort_paging_selection']=True;key(27)
 console('one','bridgegraph BridgeLab');wait(lambda:'UI_READY template=showcase:graph revision=1' in read('one'),15);click(260,226)
 wait(lambda:'UI_ACTION key=node-a value=' in read('one'),15)
 xy=260+(226<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.15);u.PostMessageW(hwnd,513,1,xy);time.sleep(.15)
 for step in range(1,9):u.PostMessageW(hwnd,512,1,(260+step*10)+((226+round(step*50/8))<<16));time.sleep(.12)
 u.PostMessageW(hwnd,514,0,340+(276<<16));wait(lambda:'UI_ACTION key=graph value=node-a:52:47' in read('one'),15);capture('02c-proxy-confirmed-graph-move');result['proxy_graph_selection_and_move']=True;key(27)
 console('one','bridgenotes BridgeLab');wait(lambda:'UI_READY template=showcase:notes revision=1' in read('one'),15);click(226,200)
 for char in 'ab':u.PostMessageW(hwnd,258,ord(char),1)
 key(13)
 for char in 'cd':u.PostMessageW(hwnd,258,ord(char),1)
 wait(lambda:'UI_NOTES_PROOF value=YWIKY2Q=' in read('one'),15);capture('02d-proxy-multiline');result['proxy_multiline_roundtrip']=True;key(27)
 console('one','bridgeselect BridgeLab');wait(lambda:'UI_READY template=showcase:select revision=1' in read('one'),15);click(346,190);key(35);key(13)
 wait(lambda:'UI_ACTION key=mode value=mode-11' in read('one'),15);capture('02e-proxy-dropdown-confirmed');result['proxy_dropdown_roundtrip']=True;key(27)
 before_radio=read('one').count('UI_ACTION key=mode value=mode-11')
 console('one','bridgeradio BridgeLab');wait(lambda:'UI_READY template=showcase:radio revision=1' in read('one'),15);click(346,254);key(35)
 wait(lambda:'UI_READY template=showcase:radio revision=2' in read('one'),15);assert read('one').count('UI_ACTION key=mode value=mode-11')==before_radio+1;capture('02f-proxy-radio-confirmed');result['proxy_radio_roundtrip']=True;key(27)
 console('one','bridgecontrols BridgeLab');time.sleep(2);click(276,86);click(574,142)
 wait(lambda:'UI_ACTION key=volume value=80' in read('one'),15);capture('03-backend-one-controls');before=read('one').count('UI_ACTION')
 console('proxy','bridge-lab-switch BridgeLab two')
 wait(lambda:'BridgeLab joined the game' in read('two'),30);console('two','bridgeexample grant BridgeLab');time.sleep(4)
 capture('04-switched-with-window-open');console('two','bridgeui BridgeLab');wait(lambda:'UI_READY template=showcase:main revision=1' in read('two'),15);click(276,140)
 wait(lambda:'UI_ACTION key=increment' in read('two'),15);assert read('one').count('UI_ACTION')==before;result['backend_two_ui']=True;result['old_backend_receives_no_new_actions']=True;capture('05-backend-two-window');key(27)
 console('two','gamemode survival BridgeLab');console('two','item replace entity BridgeLab hotbar.0 with minecraft:diamond[minecraft:custom_name={text:"ProxySlotProof"}] 12');console('two','bridgeslot BridgeLab');console('two','bridgestatus BridgeLab');time.sleep(2);key(69);wait(lambda:'SLOT_READY' in read('two'),15);capture('06-backend-two-inventory')
 click(282,374);click(34,82);wait(lambda:'SLOT_PROOF slot=DIAMOND:12 cursor=AIR:0' in read('two'),15)
 key(27);key(69);time.sleep(1);capture('07-reopened-slot');click(34,82);click(282,374);key(27);result['proxy_inventory_cursor_and_reopen']=True
 for vk in (17,16,119):u.PostMessageW(hwnd,256,vk,1|(u.MapVirtualKeyW(vk,0)<<16))
 for vk in (119,16,17):u.PostMessageW(hwnd,257,vk,0xc0000001|(u.MapVirtualKeyW(vk,0)<<16))
 time.sleep(1);console('two','bridgeui BridgeLab');wait(lambda:'UI capability not negotiated' in read('two'),15);key(71);wait(lambda:'type=PRESS' in read('two'),15);result['proxy_reset_keeps_input']=True;capture('08-emergency-reset')
 result['server_artifacts']={name:[{'file':j.name,'sha256':__import__('hashlib').sha256(j.read_bytes()).hexdigest()} for j in (BASE/('plugins' if name=='proxy' else name+'/plugins')).glob('*.jar')] for name in ('proxy','one','two')}
 result['status']='PASS'
except Exception as e:result['error']=repr(e);print(repr(e),flush=True)
finally:
 if video:
  try:
   video.stdin.write('q\n');video.stdin.flush();video.wait(timeout=10);result['video_exit']=video.returncode
  except Exception as error:result['video_error']=repr(error)
  if video_log:video_log.close()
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
 (ROOT/'evidence/proxy-ui-result.json').write_text(json.dumps(result,indent=2),encoding='utf-8');print(json.dumps(result,indent=2),flush=True)
raise SystemExit(0 if result['status']=='PASS' else 1)
