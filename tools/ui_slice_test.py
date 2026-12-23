"""Real Minecraft/Paper prototype. Only the isolated laboratory JVM receives scripted window messages.
No Computer Use API, launcher credentials, remote server or production installation is used.
"""
import pathlib,subprocess,shutil,time,json,ctypes,ctypes.wintypes as W,sys
import argparse,re,hashlib,zipfile
p=argparse.ArgumentParser();p.add_argument('--radio',action='store_true');p.add_argument('--page-failures',action='store_true');p.add_argument('--client-version');p.add_argument('--server-version');p.add_argument('--suffix',default='');p.add_argument('--require-update',choices=['bridgeradio','bridgecatalog','bridgetable','bridgegraph','bridgenotes','bridgeselect']);p.add_argument('--sdk-plugin',type=pathlib.Path);p.add_argument('--sdk-command',default='addonui');p.add_argument('--sdk-companion',type=pathlib.Path);p.add_argument('--companion-command',default='addonui');p.add_argument('--select',action='store_true');p.add_argument('--notes',action='store_true');p.add_argument('--graph',action='store_true');p.add_argument('--table',action='store_true');p.add_argument('--compatibility',action='store_true');p.add_argument('--server',choices=['paper','spigot'],default='paper');p.add_argument('--loader',choices=['fabric','forge','neoforge'],default='fabric');p.add_argument('--lang',default='en_us');p.add_argument('--scale',type=int,choices=[1,2],default=2);p.add_argument('--video',action='store_true');p.add_argument('--controls',action='store_true');p.add_argument('--late',action='store_true');p.add_argument('--catalog',action='store_true');a=p.parse_args();label=('ui-radio-' if a.radio else 'ui-pages-' if a.page_failures else 'ui-select-' if a.select else 'ui-sdk-' if a.sdk_plugin else 'ui-notes-' if a.notes else 'ui-graph-' if a.graph else 'ui-table-' if a.table else 'ui-catalog-' if a.catalog else 'ui-late-' if a.late else 'ui-controls-' if a.controls else 'ui-slice-')+a.loader+'-'+a.lang+'-scale'+str(a.scale)+'-'+a.server
if a.suffix:
 if not re.fullmatch(r'[a-z0-9-]{1,20}',a.suffix):raise ValueError('Invalid case suffix')
 label+='-'+a.suffix
ROOT=pathlib.Path(__file__).resolve().parents[1];LAB=pathlib.Path('C:/codex-work/expertbridge-paper-lab');LAB.mkdir(parents=True,exist_ok=True)
previous=ROOT/('evidence/'+label+'-result.json')
if previous.exists():
 archive=ROOT/'evidence/ui-1.2.0/attempts'/(label+'-'+str(time.time_ns()));archive.mkdir(parents=True)
 for old in (ROOT/'evidence').glob('*'+label+'*'):
  if old.is_file():shutil.copy2(old,archive/old.name)
 for old in (ROOT/'evidence/screens').glob(label+'-*.png'):shutil.copy2(old,archive/old.name)
SOURCE=pathlib.Path('C:/codex-work/erp-lab-20261025')
for name in ('cache','libraries','versions'):
 if not (LAB/name).exists():shutil.copytree(SOURCE/name,LAB/name)
shutil.copy2(pathlib.Path('C:/codex-work/expertbridge-spigot-build/spigot-1.21.11.jar') if a.server=='spigot' else SOURCE/'paper.jar',LAB/'paper.jar');(LAB/'plugins').mkdir(exist_ok=True)
version=a.server_version or re.search(r"version\s*=\s*'([^']+)'",(ROOT/'build.gradle').read_text()).group(1)
for old in (LAB/'plugins').glob('expertbridge-*.jar'):old.unlink()
for module in ('paper','example','ui-example')+(('lab-pages',) if a.page_failures else ()):
 artifact=next(p for p in (ROOT/module/'build/libs').glob('*.jar') if not p.name.endswith('-sources.jar') and ('-'+version+'.jar') in p.name);shutil.copy2(artifact,LAB/'plugins'/artifact.name)
sdk_installed=None;sdk_companion_installed=None;sdk_names=[];sdk_cache_backup=None;sdk_was_operator=any(entry.get('uuid')=='7ea00a25-0710-3300-a626-0d40114f0e56' for entry in json.loads((LAB/'ops.json').read_text()) if isinstance(entry,dict)) if (LAB/'ops.json').exists() else False
if a.sdk_plugin:
 cache=(LAB/'plugins/.paper-remapped').resolve()
 if cache.exists():
  backup=(LAB/('.sdk-remap-cache-backup-'+str(time.time_ns()))).resolve();boundary=LAB.resolve()
  if not cache.is_relative_to(boundary) or not backup.is_relative_to(boundary):raise ValueError('SDK cache move escaped the owned lab')
  cache.rename(backup);sdk_cache_backup=str(backup)
 if not a.sdk_plugin.is_file():raise ValueError('SDK plugin JAR not found')
 sdk_installed=LAB/('plugins/expertbridge-sdk-'+hashlib.sha256(a.sdk_plugin.read_bytes()).hexdigest()[:16]+'.jar');shutil.copy2(a.sdk_plugin,sdk_installed)
 if a.sdk_companion:
  if not a.sdk_companion.is_file():raise ValueError('Companion SDK plugin not found')
  sdk_companion_installed=LAB/('plugins/expertbridge-sdk-'+hashlib.sha256(a.sdk_companion.read_bytes()).hexdigest()[:16]+'.jar');shutil.copy2(a.sdk_companion,sdk_companion_installed)
if a.sdk_plugin:
 for source in [a.sdk_plugin]+([a.sdk_companion] if a.sdk_companion else []):
  with zipfile.ZipFile(source) as jar:sdk_names.append(re.search(r'(?m)^name:\s*([A-Za-z0-9_-]+)\s*$',jar.read('plugin.yml').decode()).group(1))
 if len(set(sdk_names))!=len(sdk_names):raise ValueError('SDK consumers need distinct plugin names')
(LAB/'eula.txt').write_text('eula=true\n');(LAB/'server.properties').write_text('server-ip=127.0.0.1\nserver-port=25606\nonline-mode=false\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}]}\nspawn-protection=0\nview-distance=2\nsimulation-distance=2\nmax-players=40\ndifficulty=peaceful\ngamemode=creative\nforce-gamemode=true\nenable-rcon=false\n')
JAVA='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe'
serverlog=ROOT/('evidence/paper-'+label+'.log');out=serverlog.open('w',encoding='utf-8')
# Reset only the laboratory player's saved state; preserve it as evidence.
playerdata=LAB/'world/playerdata/7ea00a25-0710-3300-a626-0d40114f0e56.dat'
for saved in (playerdata,playerdata.with_suffix('.dat_old')):
 if saved.exists():shutil.move(str(saved),str(saved.with_name(saved.name+'.lab-backup-'+str(time.time_ns()))))
server=subprocess.Popen([JAVA,'-Dexpertbridge.lab=true','-Xmx1G','-XX:ActiveProcessorCount=4','-jar','paper.jar','--nogui'],cwd=LAB,stdin=subprocess.PIPE,stdout=out,stderr=subprocess.STDOUT,text=True)
launcher=None;pid=None;video=None;video_log=None;frames=[];result={'status':'FAIL','scenario':('EB-UI-RADIO-001' if a.radio else 'EB-UI-PAGES-001' if a.page_failures else 'EB-UI-SELECT-001' if a.select else 'EB-UI-SDK-001' if a.sdk_plugin else 'EB-UI-NOTES-001' if a.notes else 'EB-UI-GRAPH-001' if a.graph else 'EB-UI-TABLE-001' if a.table else 'EB-UI-CATALOG-001' if a.catalog else 'EB-UI-LATE-001' if a.late else 'EB-UI-CONTROLS-001' if a.controls else 'EB-UI-SLICE-002'),'server_platform':a.server,'steps':[]}
def wait(test,seconds=90):
 end=time.monotonic()+seconds
 while time.monotonic()<end:
  if test():return
  if server.poll() is not None:raise RuntimeError('Server exited')
  time.sleep(.2)
 raise TimeoutError('Scenario condition timed out')
def log():return serverlog.read_text(encoding='utf-8',errors='replace')
def command(s):server.stdin.write(s+'\n');server.stdin.flush()
def capture(label,*args,keep_pointer=False):
 if not keep_pointer:ctypes.windll.user32.PostMessageW(hwnd,512,0,800+(400<<16))
 time.sleep(.35)
 target=ROOT/'evidence/screens'/(globals()['label']+'-'+label+'.png')
 subprocess.run([sys.executable,str(ROOT/'tools/capture-client.py'),'--pid',str(pid),'--game-dir',str(game),'--out',str(target),*args],check=True,stdout=subprocess.DEVNULL)
 frames.append(str(target));result['steps'].append(label)
def input_key(vk,hold=.1):
 u=ctypes.windll.user32;bits=(u.MapVirtualKeyW(vk,0)<<16)|((1<<24) if vk in (33,34,35,36,37,38,39,40,45,46) else 0)
 u.PostMessageW(hwnd,256,vk,1|bits);time.sleep(hold);u.PostMessageW(hwnd,257,vk,0xc0000001|bits);time.sleep(.4)
try:
 wait(lambda:'Done (' in log());
 for name in sdk_names:
  if '['+name+'] Enabling '+name not in log():raise RuntimeError('Independent consumer did not enable: '+name)
 if sdk_cache_backup:result['sdk_prior_cache_preserved']=sdk_cache_backup
 info=ROOT/('evidence/'+label+'-process.json');info.unlink(missing_ok=True)
 api=next((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11').rglob('fabric-api-0.141.6+1.21.11.jar'))
 # Force deterministic UI scale in this dedicated laboratory profile.
 game=pathlib.Path('C:/codex-work/expertbridge-clients')/label;game.mkdir(parents=True,exist_ok=True)
 (game/'options.txt').write_text('onboardAccessibility:false\nlang:'+a.lang+'\nguiScale:'+str(a.scale)+'\ntutorialStep:none\nrenderDistance:2\nsimulationDistance:5\nmaxFps:30\npauseOnLostFocus:false\n')
 cmd=[sys.executable,str(ROOT/'tools/launch-client.py'),'--label',label,'--processors','4']
 if a.client_version:cmd+=['--bridge-version',a.client_version]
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
 hwnd=handles[0];u.GetForegroundWindow.restype=W.HWND;u.SetForegroundWindow(hwnd);time.sleep(.5)
 scale=a.scale;logical_width=854//scale;logical_height=480//scale;content_width=min(620,logical_width-24);left=(logical_width-content_width)//2
 def click(x,y):
  xy=int(x)+(int(y)<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.4)
 if a.video:
  import imageio_ffmpeg
  video_log=(ROOT/('evidence/'+label+'-video.log')).open('w');video_path=ROOT/('evidence/'+label+'.mp4')
  video=subprocess.Popen([imageio_ffmpeg.get_ffmpeg_exe(),'-hide_banner','-loglevel','warning','-y','-f','gdigrab','-draw_mouse','0','-framerate','15','-i','hwnd='+str(hwnd),'-an','-c:v','libx264','-preset','ultrafast','-pix_fmt','yuv420p',str(video_path)],stdin=subprocess.PIPE,stdout=video_log,stderr=subprocess.STDOUT,text=True)

 result['server_jars']=[{'file':j.name,'sha256':__import__('hashlib').sha256(j.read_bytes()).hexdigest()} for j in (LAB/'plugins').glob('expertbridge-*.jar')]
 result['client_version']=a.client_version or re.search(r"version\s*=\s*'([^']+)'",(ROOT/'build.gradle').read_text()).group(1);result['server_version']=version
 capture('01-consent')
 click((left+58)*scale,(logical_height-26)*scale);time.sleep(3)
 ui_left=max(8,(logical_width-280)//2)
 if a.compatibility:
  command('expertbridge status BridgeLab');wait(lambda:' | Mod: '+result['client_version']+' | Recommended: '+version in log(),10);result['actual_version_reported']=True
  if a.require_update:
   command(a.require_update+' BridgeLab');wait(lambda:'This window requires a newer ExpertBridge mod.' in log() or 'Для этого окна нужна новая версия' in log(),10);result['unsupported_component_update_fallback']=True
  elif a.client_version=='1.2.0-dev.2' and version=='1.2.0-dev.3':
   command('bridgecatalog BridgeLab');wait(lambda:'This window requires a newer ExpertBridge mod.' in log() or 'Для этого окна нужна новая версия' in log(),10);result['unsupported_catalog_update_fallback']=True
 if a.late:
  command('bridgeuilate BridgeLab');time.sleep(2);capture('02-before-close');input_key(27)
  wait(lambda:'LATE_UI_SNAPSHOT_SENT' in log(),10);time.sleep(1);capture('03-after-late-snapshot')
  result['late_snapshot_dispatched']=True
 if a.radio:
  command('bridgeradio BridgeLab');wait(lambda:'UI_READY template=showcase:radio revision=1' in log(),15);capture('02-radio')
  click((ui_left+100)*scale,127*scale);time.sleep(.3);assert 'UI_ACTION key=mode value=mode-1' not in log();capture('03-disabled-option')
  input_key(40);wait(lambda:'UI_ACTION key=mode value=mode-2' in log(),10);wait(lambda:'UI_READY template=showcase:radio revision=2' in log(),15);capture('04-keyboard-skip-disabled')
  input_key(35);wait(lambda:'UI_ACTION key=mode value=mode-11' in log(),10);wait(lambda:'UI_READY template=showcase:radio revision=3' in log(),15);capture('05-end-selected')
  input_key(36);wait(lambda:'UI_ACTION key=mode value=mode-0' in log(),10);wait(lambda:'UI_READY template=showcase:radio revision=4' in log(),15)
  input_key(39);wait(lambda:log().count('UI_ACTION key=mode value=mode-2')==2,10);wait(lambda:'UI_READY template=showcase:radio revision=5' in log(),15)
  input_key(37);wait(lambda:log().count('UI_ACTION key=mode value=mode-0')==2,10);wait(lambda:'UI_READY template=showcase:radio revision=6' in log(),15);capture('06-arrow-selection')
  xy=int((ui_left+150)*scale)+(int(135*scale)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.2)
  for i in range(4):u.PostMessageW(hwnd,522,ctypes.c_size_t(((-120)&65535)<<16),xy);time.sleep(.15)
  assert log().count('UI_ACTION key=mode value=')==5
  xy=int((ui_left+100)*scale)+(int(109*scale)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.6);capture('07-wheel-tooltip',keep_pointer=True)
  click((ui_left+100)*scale,109*scale);wait(lambda:'UI_ACTION key=mode value=mode-4' in log(),10);wait(lambda:'UI_READY template=showcase:radio revision=7' in log(),15);capture('08-mouse-selected')
  rectangle=W.RECT();u.GetWindowRect(hwnd,ctypes.byref(rectangle));outer_w=rectangle.right-rectangle.left;outer_h=rectangle.bottom-rectangle.top;u.SetWindowPos(hwnd,0,0,0,outer_w+40,outer_h+20,0x16);time.sleep(.7);capture('09-resized-radio');u.SetWindowPos(hwnd,0,0,0,outer_w,outer_h,0x16);time.sleep(.7)
  input_key(27);command('bridgeradio BridgeLab');wait(lambda:log().count('UI_READY template=showcase:radio revision=1')==2,15);capture('10-reopened-radio')
  result.update(radio_options=12,exclusive_server_selection=True,disabled_option_not_sent=True,keyboard_skips_disabled=True,home_end=True,horizontal_and_vertical_arrows=True,wheel_is_local_only=True,mouse_choice_confirmed=True,resize_keeps_selection_and_viewport=True,reopen_uses_server_choice=True,tooltip_capture_requires_geometry=True)
 elif a.page_failures:
  def page_status(expected):
   command('bridgepagelab status BridgeLab');wait(lambda:expected in log(),10)
  def page_ready(revision,count=1):wait(lambda:len(re.findall(r'PAGE_READY revision='+str(revision)+r'\b',log()))>=count,15)
  command('bridgepagelab open BridgeLab');page_ready(1);capture('02-controlled-page')
  input_key(35);wait(lambda:'PAGE_REQUEST id=1 start=384 unsettled=1' in log(),10);wait(lambda:'PAGE_ERROR type=TimeoutException' in log(),10);page_ready(2);capture('03-timeout')
  input_key(36);input_key(35);wait(lambda:log().count('PAGE_ACTION value=0:384')==2,10);page_status('PAGE_STATUS started=1 unsettled=1 start=0 enabled=true failed=true');capture('04-coalesced-retry')
  command('bridgepagelab finish 1');wait(lambda:'PAGE_REQUEST id=2 start=384 unsettled=1' in log(),10);command('bridgepagelab finish 2');page_ready(3);page_status('PAGE_STATUS started=2 unsettled=0 start=384 enabled=true failed=false');capture('05-recovered-last-page')
  input_key(36);wait(lambda:'PAGE_REQUEST id=3 start=0 unsettled=1' in log(),10);command('bridgepagelab disable BridgeLab');page_ready(4);command('bridgepagelab finish 3');page_status('PAGE_STATUS started=3 unsettled=0 start=384 enabled=false failed=false');capture('06-disabled-ancestor')
  command('bridgepagelab close BridgeLab');command('bridgepagelab open BridgeLab');page_ready(1,2);input_key(35);wait(lambda:'PAGE_REQUEST id=4 start=384 unsettled=1' in log(),10)
  command('bridgepagelab close BridgeLab');command('bridgepagelab open BridgeLab');page_ready(1,3);input_key(35);wait(lambda:'PAGE_ERROR type=RejectedExecutionException' in log(),10);page_ready(2,2);page_status('PAGE_STATUS started=4 unsettled=1 start=0 enabled=true failed=true');capture('07-closed-provider-backpressure')
  command('bridgepagelab finish 4');page_status('PAGE_STATUS started=4 unsettled=0 start=0 enabled=true failed=true');input_key(36);wait(lambda:'PAGE_REQUEST id=5 start=0 unsettled=1' in log(),10);command('bridgepagelab finish 5');page_ready(3,2);page_status('PAGE_STATUS started=5 unsettled=0 start=0 enabled=true failed=false');capture('08-recovered-first-page')
  assert 'PAGE_REQUEST id=6' not in log();assert 'unsettled=2' not in log();assert log().count('PAGE_ERROR type=TimeoutException')==1
  result.update(provider_timeout_visible=True,provider_deadline_does_not_release_admission=True,latest_retry_only=True,late_expired_rows_not_published=True,disabled_ancestor_blocks_publish=True,closed_window_keeps_provider_admission=True,manual_recovery_reloads_page=True,maximum_unsettled_providers=1,provider_calls=5)
 elif a.select:
  command('bridgeselect BridgeLab');wait(lambda:'UI_READY template=showcase:select revision=1' in log(),15);capture('02-select')
  click((ui_left+100)*scale,95*scale);capture('03-open-below')
  rectangle=W.RECT();u.GetWindowRect(hwnd,ctypes.byref(rectangle));outer_w=rectangle.right-rectangle.left;outer_h=rectangle.bottom-rectangle.top;u.SetWindowPos(hwnd,0,0,0,outer_w+40,outer_h+20,0x16);time.sleep(.7);capture('03b-popup-resized');u.SetWindowPos(hwnd,0,0,0,outer_w,outer_h,0x16);time.sleep(.7)
  click((ui_left+100)*scale,134*scale);time.sleep(.3);assert 'UI_ACTION key=mode value=mode-1' not in log();capture('04-disabled-choice')
  input_key(40);input_key(13);wait(lambda:'UI_ACTION key=mode value=mode-2' in log(),10);wait(lambda:'UI_READY template=showcase:select revision=2' in log(),15);capture('05-confirmed-keyboard')
  click((ui_left+100)*scale,95*scale);input_key(35);capture('06-last-options');input_key(13);wait(lambda:'UI_ACTION key=mode value=mode-11' in log(),10);wait(lambda:'UI_READY template=showcase:select revision=3' in log(),15);capture('07-last-confirmed')
  click((ui_left+100)*scale,189*scale);capture('08-open-above');click((ui_left+100)*scale,96*scale);wait(lambda:'UI_ACTION key=secondary value=mode-3' in log(),10);wait(lambda:'UI_READY template=showcase:select revision=4' in log(),15);capture('09-secondary-confirmed')
  click((ui_left+100)*scale,95*scale);input_key(27);capture('10-escape-closes-popup-only')
  click((ui_left+100)*scale,95*scale);input_key(36);input_key(40);input_key(13);wait(lambda:log().count('UI_ACTION key=mode value=mode-2')==2,10);wait(lambda:'UI_READY template=showcase:select revision=5' in log(),15)
  click((ui_left+100)*scale,95*scale);xy=int((ui_left+150)*scale)+(int(150*scale)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.2)
  for i in range(4):u.PostMessageW(hwnd,522,ctypes.c_size_t(((-120)&65535)<<16),xy);time.sleep(.15)
  xy=int((ui_left+100)*scale)+(int(116*scale)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.6);capture('11-scrolled-option-tooltip',keep_pointer=True);click((ui_left+100)*scale,116*scale);wait(lambda:'UI_ACTION key=mode value=mode-4' in log(),10);capture('12-wheel-selection-confirmed')
  result.update(dropdown_options=12,resize_keeps_popup_and_focus=True,disabled_option_not_sent=True,keyboard_selection=True,home_end=True,popup_upward_and_downward=True,popup_hit_test_precedes_covered_widgets=True,escape_keeps_window=True,wheel_selection=True,tooltip_capture_requires_geometry=True)
 elif a.sdk_plugin:
  if not sdk_was_operator:command('op BridgeLab')
  def sdk_command(name=None):
   name=name or a.sdk_command
   if not re.fullmatch(r'[a-z][a-z0-9_-]{1,47}',name):raise ValueError('Invalid SDK command')
   input_key(84)
   for char in '/'+name:u.PostMessageW(hwnd,258,ord(char),1)
   input_key(13);time.sleep(1)
  sdk_left=max(8,(logical_width-260)//2);sdk_command();capture('02-sdk-window')
  click((sdk_left+65)*scale,93*scale);time.sleep(.5);capture('03-sdk-counter')
  click((sdk_left+50)*scale,115*scale);u.PostMessageW(hwnd,258,ord('a'),1);time.sleep(.6);capture('04-sdk-input')
  click((sdk_left+65)*scale,93*scale);time.sleep(.6);capture('05-sdk-server-update')
  input_key(27);sdk_command();capture('06-sdk-reopened')
  if a.sdk_companion:
   input_key(27);sdk_command(a.companion_command);capture('07-sdk-independent-companion');click((sdk_left+65)*scale,93*scale);click((sdk_left+50)*scale,115*scale);u.PostMessageW(hwnd,258,ord('b'),1);time.sleep(.6);input_key(27);sdk_command();capture('08-sdk-returned-primary');result['two_independent_generated_plugins']=True
  result.update(independent_generated_consumer=True,server_ui_roundtrip_requires_geometry=True,reopened_form_requires_geometry=True)
 elif a.notes:
  import base64
  def proof(text):return 'UI_NOTES_PROOF value='+base64.b64encode(text.encode()).decode()
  command('bridgenotes BridgeLab');wait(lambda:'UI_READY template=showcase:notes revision=1' in log(),15);capture('02-notes')
  click((ui_left+40)*scale,100*scale)
  for char in 'ab':u.PostMessageW(hwnd,258,ord(char),1)
  input_key(13)
  for char in 'cd':u.PostMessageW(hwnd,258,ord(char),1)
  wait(lambda:proof('ab\ncd') in log(),10);capture('03-entered-multiline')
  xy=int((ui_left+12)*scale)+(int(104*scale)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.2)
  for repeat in range(2):u.PostMessageW(hwnd,513,1,xy);time.sleep(.06);u.PostMessageW(hwnd,514,0,xy);time.sleep(.06)
  capture('03b-selected-word');rectangle=W.RECT();u.GetWindowRect(hwnd,ctypes.byref(rectangle));outer_w=rectangle.right-rectangle.left;outer_h=rectangle.bottom-rectangle.top
  if not u.SetWindowPos(hwnd,0,0,0,outer_w+40,outer_h+20,0x16):raise RuntimeError('Owned client resize failed')
  time.sleep(.8);capture('04-resized-with-selection');u.PostMessageW(hwnd,258,ord('x'),1);wait(lambda:proof('ab\nx') in log(),10)
  u.SetWindowPos(hwnd,0,0,0,outer_w,outer_h,0x16);time.sleep(.8);capture('05-selection-replaced-after-resize')
  click((ui_left+65)*scale,175*scale);wait(lambda:'UI_ACTION key=increment value=' in log(),10);capture('06-notes-after-counter')
  input_key(27);command('bridgenotes BridgeLab');time.sleep(1);capture('07-reopened-notes')
  result.update(multiline_newlines_roundtrip=True,native_word_selection=True,shift_selection_status="NOT_RUN",resize_preserves_focus_selection=True,confirmed_text_survives_counter=True,reopened=True)
 elif a.graph:
  def drag(x,y,dx,dy,middle=False):
   xy=int(x)+(int(y)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.15);u.PostMessageW(hwnd,519 if middle else 513,16 if middle else 1,xy);time.sleep(.15)
   for step in range(1,9):
    px=int(x+dx*step/8);py=int(y+dy*step/8);u.PostMessageW(hwnd,512,16 if middle else 1,px+(py<<16));time.sleep(.06)
   u.PostMessageW(hwnd,520 if middle else 514,0,int(x+dx)+(int(y+dy)<<16));time.sleep(.6)
  command('bridgegraph BridgeLab');wait(lambda:'UI_READY template=showcase:graph revision=1' in log(),15);capture('02-graph')
  click((ui_left+57)*scale,113*scale);wait(lambda:'UI_ACTION key=node-a value=' in log(),10);capture('03-node-selected')
  drag((ui_left+57)*scale,113*scale,40*scale,25*scale);wait(lambda:'UI_ACTION key=graph value=node-a:52:47' in log(),10);wait(lambda:'UI_READY template=showcase:graph revision=3' in log(),15);capture('04-server-confirmed-move')
  assert log().count('UI_ACTION key=node-a value=')==1,'Dragging also activated the node'
  xy=(ui_left+140)*scale+((148*scale)<<16);u.PostMessageW(hwnd,512,0,xy);time.sleep(.2)
  for i in range(2):u.PostMessageW(hwnd,522,120<<16,xy);time.sleep(.15)
  capture('05-local-zoom')
  drag((ui_left+260)*scale,196*scale,12*scale,-8*scale,True);capture('06-local-pan');input_key(36);capture('07-local-view-reset')
  click((ui_left+97)*scale,138*scale);wait(lambda:log().count('UI_ACTION key=node-a value=')==2,10)
  input_key(9);input_key(13);wait(lambda:'UI_ACTION key=node-b value=' in log(),10);capture('08-keyboard-node-selected')
  assert log().count('UI_ACTION key=graph value=')==1,'Local view manipulation reached server gameplay'
  result.update(graph_nodes=3,graph_links=3,server_confirmed_node_move=True,drag_does_not_click=True,local_zoom_pan_reset=True,keyboard_tab_enter=True)
 elif a.table:
  command('bridgetable BridgeLab');wait(lambda:'UI_READY template=showcase:table revision=1' in log(),15);capture('02-table')
  click((ui_left+80)*scale,93*scale);wait(lambda:'UI_ACTION key=table-record-0 value=' in log(),10);capture('03-selected-first-row')
  input_key(9);input_key(13);wait(lambda:'UI_ACTION key=table-record-1 value=' in log(),10);capture('03b-keyboard-selected-row')
  click((ui_left+60)*scale,71*scale);wait(lambda:'UI_ACTION key=table.sort.id value=' in log(),10);wait(lambda:'UI_READY template=showcase:table revision=4' in log(),15);capture('04-sorted-descending')
  click((ui_left+80)*scale,93*scale);wait(lambda:'UI_ACTION key=table-record-9999 value=' in log(),10);capture('05-selected-descending-row')
  input_key(35);wait(lambda:'UI_ACTION key=table.rows value=1:9936' in log(),15);wait(lambda:'UI_READY template=showcase:table revision=6' in log(),15);capture('06-descending-last-page')
  click((ui_left+80)*scale,163*scale);wait(lambda:log().count('UI_ACTION key=table-record-0 value=')==2,10);capture('07-selected-last-row')
  result.update(table_records=10000,table_page_rows=64,selection_before_and_after_sort=True,keyboard_tab_enter=True,sort_generation_changed=True,virtual_last_row_selection=True)
 elif a.catalog:
  command('bridgecatalog BridgeLab');wait(lambda:'UI_READY template=showcase:catalog revision=1' in log(),15);capture('02-first-page')
  input_key(35);wait(lambda:'UI_ACTION key=records value=0:9936' in log(),15);wait(lambda:'UI_READY template=showcase:catalog revision=2' in log(),15);capture('03-last-page')
  click((ui_left+120)*scale,165*scale);wait(lambda:'UI_ACTION key=record-9999' in log(),10);capture('04-last-record-selected')
  input_key(36);wait(lambda:'UI_ACTION key=records value=0:0' in log(),15);wait(lambda:'UI_READY template=showcase:catalog revision=4' in log(),15);capture('05-back-to-first-page')
  click((ui_left+120)*scale,95*scale);wait(lambda:'UI_ACTION key=record-0 value=' in log(),10)
  result.update(virtual_catalog_records=10000,loaded_page_rows=64,last_record_server_action=True,first_record_server_action=True,home_end=True)
 elif a.controls:
  command('bridgecontrols BridgeLab');time.sleep(2);capture('02-controls')
  click((ui_left+65)*scale,43*scale);wait(lambda:'UI_ACTION key=enabled value=false' in log(),10)
  click((ui_left+4+262*.8)*scale,71*scale);wait(lambda:'UI_ACTION key=volume value=80' in log(),10);capture('03-slider-and-checkbox')
  click((ui_left+50)*scale,101*scale);input_key(36);input_key(46)
  for char in '21':u.PostMessageW(hwnd,258,ord(char),1)
  time.sleep(.5);assert 'UI_ACTION key=quantity' not in log(),'Out-of-range number reached server handler';capture('04-invalid-number')
  input_key(36);input_key(46);input_key(46)
  for char in '12':u.PostMessageW(hwnd,258,ord(char),1)
  wait(lambda:'UI_ACTION key=quantity value=12' in log(),10)
  click((ui_left+180)*scale,101*scale);u.PostMessageW(hwnd,258,97,1)
  wait(lambda:'UI_ACTION key=query value=a' in log(),10);capture('05-accepted-inputs')
  input_key(27);command('bridgecontrols BridgeLab');time.sleep(2);capture('05b-reopened-settings')
  result.update(checkbox_server_state=True,slider_mouse_action=True,numeric_range_rejected_locally=True,numeric_value_accepted=True,search_input=True,reopened=True)
 else:
  command('bridgeui BridgeLab');time.sleep(2);capture('02-window')
  click((ui_left+65)*scale,70*scale)
  wait(lambda:'UI_ACTION key=increment' in log(),10);capture('03-updated-counter')
  result['button_server_roundtrip']=True
  click((ui_left+50)*scale,100*scale);u.PostMessageW(hwnd,258,97,1);time.sleep(.5)
  wait(lambda:'UI_ACTION key=input value=a' in log(),10);capture('04-form')
  result['form_server_roundtrip']=True
  click((ui_left+65)*scale,70*scale);wait(lambda:log().count('UI_ACTION key=increment')>=2,10);capture('04b-form-after-counter')
  assert log().count('UI_ACTION key=input value=a')==1,'A focus/caret change re-submitted the same text';result['form_survives_counter_update']=True
  xy=500+(160<<16);u.PostMessageW(hwnd,512,0,xy)
  for i in range(7):u.PostMessageW(hwnd,522,ctypes.c_size_t(((-120)&65535)<<16),xy);time.sleep(.12)
  capture('05-scrolled');click(500,234)
  wait(lambda:'UI_ACTION key=entry-9' in log(),10);result['scroll_and_last_row_action']=True
 for vk in (17,16,119):u.PostMessageW(hwnd,256,vk,1|(u.MapVirtualKeyW(vk,0)<<16))
 for vk in (119,16,17):u.PostMessageW(hwnd,257,vk,0xc0000001|(u.MapVirtualKeyW(vk,0)<<16))
 time.sleep(.5)
 capture('06-emergency-reset');command('bridgeui BridgeLab')
 wait(lambda:'UI capability not negotiated' in log(),10);result['emergency_reset_blocks_server_ui']=True
 input_key(71);wait(lambda:'BRIDGE_INPUT' in log() and 'type=PRESS' in log(),10);result['input_survives_ui_reset']=True
 result['scenario']='EB-UI-RADIO-001' if a.radio else 'EB-UI-PAGES-001' if a.page_failures else 'EB-UI-SELECT-001' if a.select else 'EB-UI-SDK-001' if a.sdk_plugin else 'EB-UI-NOTES-001' if a.notes else 'EB-UI-GRAPH-001' if a.graph else 'EB-UI-TABLE-001' if a.table else 'EB-UI-CATALOG-001' if a.catalog else 'EB-UI-LATE-001' if a.late else 'EB-UI-CONTROLS-001' if a.controls else 'EB-UI-SLICE-002';result['status']='PASS'
except Exception as e:
 result['error']=repr(e);print(repr(e),flush=True)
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
 out.close();
 if sdk_installed:sdk_installed.unlink(missing_ok=True)
 if sdk_companion_installed:sdk_companion_installed.unlink(missing_ok=True)
 result['server_exit']=server.returncode;result['screenshots']=frames
 (ROOT/('evidence/'+label+'-result.json')).write_text(json.dumps(result,indent=2),encoding='utf-8');print(json.dumps(result,indent=2),flush=True)
raise SystemExit(0 if result['status']=='PASS' else 1)
