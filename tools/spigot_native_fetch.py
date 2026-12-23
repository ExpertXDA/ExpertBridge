import pathlib,urllib.request,json,subprocess,os,time
root=pathlib.Path('C:/codex-work/expertbridge-spigot-build');report=pathlib.Path.cwd()/'evidence/spigot-native-fetch.log'
metadata=json.load(urllib.request.urlopen('https://hub.spigotmc.org/versions/1.21.11.json',timeout=20));(pathlib.Path.cwd()/'evidence/spigot-version.json').write_text(json.dumps(metadata,indent=2),encoding='utf-8')
with report.open('w',encoding='utf-8') as out:
 for name,repo in [('Bukkit','bukkit'),('CraftBukkit','craftbukkit'),('Spigot','spigot'),('BuildData','builddata')]:
  folder=root/name;folder.mkdir(exist_ok=True);commit=metadata['refs'][name];url='https://hub.spigotmc.org/stash/scm/spigot/'+repo+'.git'
  if not (folder/'.git').exists():subprocess.run(['git','init',str(folder)],stdout=out,stderr=subprocess.STDOUT,check=True);subprocess.run(['git','-C',str(folder),'remote','add','origin',url],stdout=out,stderr=subprocess.STDOUT,check=True)
  cmd=['git','-c','http.version=HTTP/1.1','-C',str(folder),'fetch','--depth','1','origin',commit];print(name,'fetching exact revision',flush=True)
  try:subprocess.run(cmd,stdout=out,stderr=subprocess.STDOUT,timeout=60,check=True)
  except Exception as e:out.write(repr(e)+'\n');out.flush();print(name,repr(e),flush=True);break
  subprocess.run(['git','-C',str(folder),'checkout','--detach','FETCH_HEAD'],stdout=out,stderr=subprocess.STDOUT,check=True)
 else:print('All pinned repositories fetched',flush=True)
