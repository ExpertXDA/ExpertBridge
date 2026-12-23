import pathlib,urllib.request,xml.etree.ElementTree as ET,json,hashlib
root=pathlib.Path.cwd();meta=ET.fromstring((root/'evidence/velocity-audit-0.txt').read_text());version=next(v.findtext('value') for v in meta.findall('.//snapshotVersion') if v.findtext('extension')=='jar' and v.find('classifier') is None)
url='https://repo.papermc.io/repository/maven-public/com/velocitypowered/velocity-api/3.4.0-SNAPSHOT/velocity-api-'+version+'.jar';target=root/'tools/lib'/('velocity-api-'+version+'.jar');urllib.request.urlretrieve(url,target);print(target.name,hashlib.sha256(target.read_bytes()).hexdigest())
(root/'tools/lib/velocity-api-4.2.0.jar').unlink()
cache=pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1'
import shutil
for pattern in ['org.slf4j/slf4j-api/2.0.17/**/slf4j-api-2.0.17.jar','org.jetbrains/annotations/26.0.2/**/annotations-26.0.2.jar']:
 p=next(cache.glob(pattern));shutil.copy2(p,root/'tools/lib'/p.name)
build=json.loads((root/'evidence/velocity-audit-2.txt').read_text());download=build['downloads']['server:default'];dest=pathlib.Path('C:/codex-work/expertbridge-velocity-lab/velocity.jar');dest.parent.mkdir(exist_ok=True,parents=True);urllib.request.urlretrieve(download['url'],dest);print('server',dest.stat().st_size,hashlib.sha256(dest.read_bytes()).hexdigest(),download)
p=root/'velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java';s=p.read_text().replace('  executor.submit(()->{\n   bridge=', '  CompletableFuture.runAsync(()->{\n   bridge=').replace('  }).join();','  },executor).join();');p.write_text(s)
