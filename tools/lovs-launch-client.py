"""Standalone JAR smoke in an isolated, offline loopback lab. No launcher credentials are read."""
import argparse, pathlib, urllib.request, json, hashlib, shutil, os, subprocess, uuid, re, socket, time
p=argparse.ArgumentParser();p.add_argument('--bridge-version');p.add_argument('--bridge-jar',type=pathlib.Path);p.add_argument('--username',default='BridgeLab');p.add_argument('--port',type=int,default=25606);p.add_argument('--baseline',action='store_true');p.add_argument('--assets-dir');p.add_argument('--extra-mod',action='append',default=[]);p.add_argument('--label',default='fabric-jar');p.add_argument('--loader',default='0.19.2');p.add_argument('--loader-profile');p.add_argument('--heap',default='2G');p.add_argument('--processors',type=int);p.add_argument('--nmt',action='store_true');a=p.parse_args()
ROOT=pathlib.Path(__file__).resolve().parents[1];HOME=pathlib.Path.home()
if not re.fullmatch(r'[A-Za-z0-9_]{1,16}',a.username):raise ValueError('Invalid offline lab username')
if not re.fullmatch(r'[a-z0-9_-]{1,64}',a.label):raise ValueError('Invalid lab instance label')
if not re.fullmatch(r'(512M|768M|[1-4]G)',a.heap):raise ValueError('Invalid lab heap')
CACHE=ROOT/'qa-runs'/'launcher-cache';CACHE.mkdir(parents=True,exist_ok=True)
GAME=ROOT/'qa-runs'/'clients'/a.label;GAME.mkdir(parents=True,exist_ok=True)
BASE=HOME/'.gradle/caches/fabric-loom/1.21.11/mojang_minecraft_info.json'
base=json.loads(BASE.read_text())
cached_profile=CACHE/('fabric-profile-'+a.loader+'.json')
seed=pathlib.Path('C:/codex-work/erp-launcher-cache')/cached_profile.name
if not cached_profile.exists() and seed.is_file():shutil.copy2(seed,cached_profile)
legacy=CACHE/'fabric-profile.json'
if not a.loader_profile and not cached_profile.exists() and legacy.exists():
 prior=json.loads(legacy.read_text())
 if prior.get('id')=='fabric-loader-'+a.loader+'-1.21.11':cached_profile.write_text(json.dumps(prior))
if a.loader_profile:profile=json.loads(pathlib.Path(a.loader_profile).read_text())
elif cached_profile.exists():profile=json.loads(cached_profile.read_text())
else:
 profile=json.load(urllib.request.urlopen('https://meta.fabricmc.net/v2/versions/loader/1.21.11/'+a.loader+'/profile/json',timeout=20));cached_profile.write_text(json.dumps(profile))
kind='neoforge' if a.loader_profile and 'neoforge' in a.loader_profile.lower() else 'forge' if a.loader_profile else 'fabric'
(CACHE/'fabric-profile.json').write_text(json.dumps(profile,indent=2))
records=[]
def obtain(url,path,sha1=None):
 path=pathlib.Path(path)
 if not path.exists() and path.is_relative_to(CACHE):
  seed=pathlib.Path('C:/codex-work/erp-launcher-cache')/path.relative_to(CACHE)
  if seed.is_file() and (not sha1 or hashlib.sha1(seed.read_bytes()).hexdigest()==sha1):path.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(seed,path)
 if path.is_file() and (not sha1 or hashlib.sha1(path.read_bytes()).hexdigest()==sha1):return path
 path.parent.mkdir(parents=True,exist_ok=True)
 if sha1:
  candidates=list((HOME/'.gradle/caches/modules-2/files-2.1').glob('*/*/*/'+sha1+'/'+path.name))
  if candidates:shutil.copy2(candidates[0],path);return path
 urllib.request.urlretrieve(url,path)
 if sha1 and hashlib.sha1(path.read_bytes()).hexdigest()!=sha1:raise RuntimeError('Artifact SHA-1 mismatch: '+path.name)
 return path
def permitted(rules):
 if not rules:return True
 allow=False
 for rule in rules:
  spec=rule.get('os',{});match=('name' not in spec or spec['name']=='windows') and ('arch' not in spec or spec['arch'] in ('amd64','x86_64')) and not rule.get('features')
  if match:allow=rule['action']=='allow'
 return allow
libs=[];selected={}
for library in base['libraries']+profile['libraries']:
 parts=library['name'].split(':');key=':'.join(parts[:2]+parts[3:]);selected[key]=library
for library in selected.values():
 if not permitted(library.get('rules')):continue
 artifact=library.get('downloads',{}).get('artifact')
 if artifact:
  destination=CACHE/'libraries'/artifact['path']
  installed=pathlib.Path(a.loader_profile).parents[2]/'libraries'/artifact['path'] if a.loader_profile else None
  if installed and installed.exists() and not destination.exists():destination.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(installed,destination)
  jar=obtain(artifact['url'],destination,artifact.get('sha1'))
 else:
  parts=library['name'].split(':');group,name,version=parts[:3];classifier='-'+parts[3] if len(parts)>3 else ''
  rel=group.replace('.','/')+'/'+name+'/'+version+'/'+name+'-'+version+classifier+'.jar'
  url=library.get('url','https://libraries.minecraft.net/').rstrip('/')+'/'+rel
  jar=obtain(url,CACHE/'libraries'/rel)
 libs.append(str(jar))
 records.append({'name':library['name'],'sha256':hashlib.sha256(jar.read_bytes()).hexdigest()})
client=base['downloads']['client'];original=obtain(client['url'],CACHE/'minecraft-1.21.11-client.jar',client['sha1']);libs.append(str(original))
mods=GAME/'mods';mods.mkdir(exist_ok=True)
if any(mods.glob('*.jar')):raise ValueError('Refusing to reuse a populated lab mods directory; use a unique label')
if not a.baseline:
 version=a.bridge_version or re.search(r"version\s*=\s*'([^']+)'",(ROOT/'build.gradle').read_text()).group(1)
 if not re.fullmatch(r'[0-9]+\.[0-9]+\.[0-9]+(?:-[a-zA-Z0-9.-]+)?',version):raise ValueError('Invalid bridge version')
 jar=a.bridge_jar or ROOT/kind/'build/libs'/('expertbridge-'+version+'-'+kind+'.jar')
 if jar.name!='expertbridge-'+version+'-'+kind+'.jar':raise ValueError('Pinned client JAR name does not match version and loader')
 shutil.copy2(jar,mods/jar.name)
for extra in a.extra_mod:shutil.copy2(extra,mods/pathlib.Path(extra).name)
if not (GAME/'options.txt').exists():(GAME/'options.txt').write_text('onboardAccessibility:false\nlang:en_us\nrenderDistance:3\nsimulationDistance:5\nmaxFps:60\npauseOnLostFocus:false\n')
assets=HOME/'.gradle/caches/fabric-loom/assets'
if not (assets/'indexes'/str(base['assetIndex']['id']+'.json')).exists():assets=HOME/'.gradle/caches/neoformruntime/assets'
if a.assets_dir:assets=pathlib.Path(a.assets_dir).resolve()
asset_index=assets/'indexes'/(base['assetIndex']['id']+'.json')
if not asset_index.is_file():raise ValueError('Asset index is missing')
asset_hash=hashlib.sha1(asset_index.read_bytes()).hexdigest()
if a.assets_dir and asset_hash!=base['assetIndex']['sha1']:raise ValueError('Explicit asset index does not match official client manifest')
args=['--username',a.username,'--version','1.21.11','--gameDir',str(GAME),'--assetsDir',str(assets),'--assetIndex',base['assetIndex']['id'],'--uuid',str(uuid.uuid3(uuid.NAMESPACE_DNS,'ExpertBridge-offline-laboratory:'+a.username if a.username != 'BridgeLab' else 'ExpertBridge-offline-laboratory')),'--accessToken','0','--userType','legacy','--quickPlayMultiplayer','127.0.0.1:'+str(a.port),'--width','854','--height','480']
java='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe'
argfile=GAME/'launch.args'
def expand(value):
 library_root=pathlib.Path(a.loader_profile).parents[2]/'libraries' if a.loader_profile else CACHE/'libraries'
 return value.replace('${library_directory}',str(library_root)).replace('${classpath_separator}',';').replace('${version_name}',profile['id'])
extra_jvm=[expand(v) for v in profile.get('arguments',{}).get('jvm',[]) if isinstance(v,str)]
extra_game=[expand(v) for v in profile.get('arguments',{}).get('game',[]) if isinstance(v,str)]
lab_jvm=['-Xmx'+a.heap,'-Dfile.encoding=UTF-8','-Dexpertbridge.lab=true']
if a.processors:lab_jvm+=['-XX:ActiveProcessorCount='+str(max(1,min(8,a.processors)))]
if a.nmt:lab_jvm+=['-XX:NativeMemoryTracking=summary']
command=lab_jvm+extra_jvm+['-cp',';'.join(libs),profile['mainClass']]+args+extra_game
argfile.write_text('\n'.join('"'+s.replace('\\','/').replace('"','\\"')+'"' for s in command),encoding='utf-8')
(ROOT/'evidence'/(a.label+'-dependencies.json')).write_text(json.dumps(records,indent=2))
for attempt in range(120):
 try:
  with socket.create_connection(('127.0.0.1',a.port),timeout=.5):break
 except OSError:time.sleep(.5)
else:raise RuntimeError('Isolated lab server is not ready on port '+str(a.port))
log=(ROOT/'evidence'/(a.label+'.log')).open('w',encoding='utf-8')
process=subprocess.Popen([java,'@'+str(argfile)],cwd=GAME,stdout=log,stderr=subprocess.STDOUT,creationflags=subprocess.CREATE_NO_WINDOW)
(ROOT/'evidence'/(a.label+'-process.json')).write_text(json.dumps({'pid':process.pid,'game_dir':str(GAME),'baseline':a.baseline,'erp':not a.baseline,'loader_profile':profile['id'],'assets_dir':str(assets),'asset_index_sha1':asset_hash,'asset_index_matches_manifest':asset_hash==base['assetIndex']['sha1'],'heap':a.heap,'active_processor_count':a.processors,'jars':[{'file':j.name,'sha256':hashlib.sha256(j.read_bytes()).hexdigest()} for j in mods.glob('*.jar')]}))
print('Standalone laboratory JVM PID:',process.pid,flush=True)
process.wait();log.close();sys_exit=process.returncode
raise SystemExit(sys_exit)
