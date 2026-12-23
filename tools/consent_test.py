"""Real Minecraft/Paper prototype. Only the isolated laboratory JVM receives scripted window messages.
No Computer Use API, launcher credentials, remote server or production installation is used.
"""
import pathlib,subprocess,shutil,time,json,ctypes,ctypes.wintypes as W,sys
import argparse
p=argparse.ArgumentParser();p.add_argument('--loader',choices=['fabric','forge','neoforge'],default='fabric');p.add_argument('--lang',default='en_us');p.add_argument('--scale',type=int,choices=[1,2],default=2);p.add_argument('--video',action='store_true');a=p.parse_args();label='consent-'+str(time.time_ns())
ROOT=pathlib.Path(__file__).resolve().parents[1];LAB=pathlib.Path('C:/codex-work/expertbridge-paper-lab');LAB.mkdir(parents=True,exist_ok=True)
SOURCE=pathlib.Path('C:/codex-work/erp-lab-20261025')
for name in ('cache','libraries','versions'):
 if not (LAB/name).exists():shutil.copytree(SOURCE/name,LAB/name)
shutil.copy2(SOURCE/'paper.jar',LAB/'paper.jar');(LAB/'plugins').mkdir(exist_ok=True)
for module in ('paper','example'):
 artifact=next(p for p in (ROOT/module/'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar'));shutil.copy2(artifact,LAB/'plugins'/artifact.name)
(LAB/'eula.txt').write_text('eula=true\n');(LAB/'server.properties').write_text('server-ip=127.0.0.1\nserver-port=25606\nonline-mode=false\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}]}\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\nmax-players=40\ndifficulty=peaceful\ngamemode=creative\nforce-gamemode=true\nenable-rcon=false\n')
JAVA='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe'
serverlog=ROOT/('evidence/paper-'+label+'.log');out=serverlog.open('w',encoding='utf-8')
# Reset only the laboratory player's saved state; preserve it as evidence.
playerdata=LAB/'world/playerdata/7ea00a25-0710-3300-a626-0d40114f0e56.dat'
for saved in (playerdata,playerdata.with_suffix('.dat_old')):
 if saved.exists():shutil.move(str(saved),str(saved.with_name(saved.name+'.lab-backup-'+str(time.time_ns()))))
server=subprocess.Popen([JAVA,'-Xmx1G','-XX:ActiveProcessorCount=4','-jar','paper.jar','--nogui'],cwd=LAB,stdin=subprocess.PIPE,stdout=out,stderr=subprocess.STDOUT,text=True)
launcher=None;pid=None;video=None;video_log=None;frames=[];result={'status':'FAIL','scenario':'EB-CONSENT-001','steps':[]}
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
 ctypes.windll.user32.PostMessageW(hwnd,512,0,800+(400<<16));time.sleep(.35)
 target=ROOT/'evidence/screens'/(globals()['label']+'-'+label+'.png')
 subprocess.run([sys.executable,str(ROOT/'tools/capture-client.py'),'--pid',str(pid),'--game-dir',str(game),'--out',str(target),*args],check=True,stdout=subprocess.DEVNULL)
 frames.append(str(target));result['steps'].append(label)
def input_key(vk,hold=.1):
 u=ctypes.windll.user32;u.PostMessageW(hwnd,256,vk,1);time.sleep(hold);u.PostMessageW(hwnd,257,vk,0xc0000001);time.sleep(.4)
try:
 wait(lambda:'Done (' in log());
 info=ROOT/('evidence/'+label+'-process.json');info.unlink(missing_ok=True)
 api=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11').rglob('fabric-api-0.141.6+1.21.11.jar'))
 # Force deterministic UI scale in this dedicated laboratory profile.
 game=pathlib.Path('C:/codex-work/expertbridge-clients')/label;game.mkdir(parents=True,exist_ok=True)
 (game/'options.txt').write_text('onboardAccessibility:false\nlang:'+a.lang+'\nguiScale:'+str(a.scale)+'\ntutorialStep:none\nrenderDistance:2\nsimulationDistance:2\nmaxFps:30\npauseOnLostFocus:false\n')
 cmd=[sys.executable,str(ROOT/'tools/launch-client.py'),'--label',label,'--processors','4']
 if a.loader=='fabric':cmd+=['--extra-mod',str(api)]
 else:cmd+=['--loader-profile','C:/codex-work/erp-standalone-launcher/versions/'+('neoforge-21.11.48/neoforge-21.11.48.json' if a.loader=='neoforge' else '1.21.11-forge-61.2.4/1.21.11-forge-61.2.4.json')]
 launcher=subprocess.Popen(cmd,cwd=ROOT,stdout=(ROOT/('evidence/launcher-'+label+'.log')).open('w'),stderr=subprocess.STDOUT)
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
 scale=a.scale;logical_width=854//scale;logical_height=480//scale;content_width=min(620,logical_width-24);left=(logical_width-content_width)//2
 def click(x,y):
  xy=int(x)+(int(y)<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.4)
 if a.video:
  import imageio_ffmpeg
  video_log=(ROOT/('evidence/'+label+'-video.log')).open('w');video_path=ROOT/('evidence/'+label+'.mp4')
  video=subprocess.Popen([imageio_ffmpeg.get_ffmpeg_exe(),'-hide_banner','-loglevel','warning','-y','-f','gdigrab','-draw_mouse','0','-framerate','15','-i','hwnd='+str(hwnd),'-an','-c:v','libx264','-preset','ultrafast','-pix_fmt','yuv420p',str(video_path)],stdin=subprocess.PIPE,stdout=video_log,stderr=subprocess.STDOUT,text=True)


 capture('01-first-consent')
 w=(content_width-12)//3
 click((left+2*(w+6)+58)*scale,(logical_height-26)*scale);capture('02-denied');input_key(71);time.sleep(.5);assert 'type=PRESS' not in log();result['denial_blocks_input']=True
 input_key(119);click((left+46)*scale,(logical_height-24)*scale);click((left+158)*scale,(logical_height-24)*scale);capture('03-permission-settings')
 click((left+w+6+58)*scale,(logical_height-26)*scale);time.sleep(1);input_key(71);wait(lambda:'type=PRESS' in log(),10)
 profile=game/'config/expertbridge/profiles.properties';wait(lambda:profile.exists() and any(l.startswith('trust.') and l.endswith('=true') for l in profile.read_text().splitlines()),5);result['remember_persisted']=True;capture('04-remembered')
 result['first_client']=state;u.PostMessageW(hwnd,16,0,0);launcher.wait(timeout=15)
 clientlog=ROOT/('evidence/'+label+'.log');shutil.copy2(clientlog,ROOT/'evidence/consent-first-client.log');info.unlink(missing_ok=True);oldjoins=log().count('BridgeLab joined the game');presses=log().count('type=PRESS')
 launcher=subprocess.Popen(cmd,cwd=ROOT,stdout=(ROOT/'evidence/consent-reconnect-launcher.log').open('w'),stderr=subprocess.STDOUT)
 wait(info.exists);state=json.loads(info.read_text());pid=state['pid'];result['second_client']=state;wait(lambda:log().count('BridgeLab joined the game')>oldjoins,90);time.sleep(4)
 handles=[];u.EnumWindows(enum,0);assert len(handles)==1;hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.3);input_key(71);wait(lambda:log().count('type=PRESS')>presses,10);result['remember_auto_accepts_after_restart']=True;capture('05-reconnected')
 input_key(119);click((left+46)*scale,(logical_height-24)*scale);click((left+158)*scale,(logical_height-24)*scale);capture('06-trust-revoked');input_key(27)
 presses=log().count('type=PRESS');input_key(71);time.sleep(.3);assert log().count('type=PRESS')==presses;result['trust_revoke_blocks_input']=True
 wait(lambda:any(l.startswith('trust.') and l.endswith('=false') for l in profile.read_text().splitlines()),5);result['trust_revoke_persisted']=True
 input_key(84)
 for character in '/bridgeexample fallback':u.PostMessageW(hwnd,258,ord(character),0)
 input_key(13);wait(lambda:'fallback example: GRAB' in clientlog.read_text(encoding='utf-8',errors='replace'),8);capture('07-fallback');result['fallback_after_denial']=True
 result['status']='PASS'
finally:
 if video:
  try:
   if video.poll() is None:video.stdin.write('q\n');video.stdin.flush()
   video.wait(timeout=10)
   result['video_exit']=video.returncode
  except Exception as e:result['video_error']=repr(e)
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
  try:launcher.wait(timeout=15)
  except subprocess.TimeoutExpired:pass
 if server.poll() is None:
  command('stop')
  try:server.wait(timeout=30)
  except subprocess.TimeoutExpired:server.terminate();result['server_shutdown']='FORCED'
 out.close();result['server_exit']=server.returncode;result['screenshots']=frames
 (ROOT/('evidence/consent-result.json')).write_text(json.dumps(result,indent=2),encoding='utf-8');print(json.dumps(result,indent=2),flush=True)
raise SystemExit(0 if result['status']=='PASS' else 1)
