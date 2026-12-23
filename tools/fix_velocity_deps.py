from pathlib import Path
import shutil,urllib.request,json
root=Path.cwd();cache=Path.home()/'.gradle/caches/modules-2/files-2.1'
for name in ['examination-api','examination-string']:
 p=next(p for p in (cache/'net.kyori'/name).rglob('*.jar') if not p.name.endswith('-sources.jar'));shutil.copy2(p,root/'tools/lib'/p.name)
p=root/'velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java';s=p.read_text().replace('ClickEvent.openUrl(uri)','ClickEvent.openUrl(uri.toString())');p.write_text(s)
download=json.loads((root/'evidence/velocity-audit-2.txt').read_text())['downloads']['server:default'];dest=Path('C:/codex-work/expertbridge-velocity-lab/velocity.jar')
for url in [download['url'],download['url']+'?download=1']:
 try:
  req=urllib.request.Request(url,headers={'User-Agent':'ExpertBridge/1.0 (development compatibility test)','Accept':'application/octet-stream'});data=urllib.request.urlopen(req,timeout=15).read();dest.write_bytes(data);print(len(data));break
 except Exception as e:print(repr(e))
