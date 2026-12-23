from pathlib import Path
for name in ['native-forge-server.log','native-forge-run.log','platform-final-fabric.log','e2e-fabric-ru_ru-scale2-video.log','spigot-build.log']:
 p=Path('evidence')/name
 if p.exists():
  lines=p.read_text(encoding='utf-8',errors='replace').splitlines();print(name,p.stat().st_size)
  if 'native-forge-server' in name:lines=[l for l in lines if any(x in l for x in ['NATIVE_PROBE','Caused by:','Stopping server','ERROR'])]
  if name=='spigot-build.log':lines=[l for l in lines if any(x in l for x in ['Exception','Caused by:','fatal','error:'])]
  print('\n'.join(l[:350] for l in lines[-8:]))
