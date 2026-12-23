"""Verify matching development artifacts without confusing build checks with runtime acceptance."""
from pathlib import Path
import hashlib, json, re, zipfile, datetime, xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
version=re.search(r"version\s*=\s*'([^']+)'",(root/'build.gradle').read_text(encoding='utf-8')).group(1)
schema=int(re.search(r'SCHEMA\s*=\s*(\d+)',(root/'api/src/main/java/dev/expertbridge/api/UiDocument.java').read_text(encoding='utf-8')).group(1))
artifacts=[]
for module in ('api','core','paper','example','ui-example','status-example','fabric','forge','neoforge','velocity'):
 files=[p for p in (root/module/'build/libs').glob('*.jar') if ('-'+version) in p.name and not p.name.endswith('-sources.jar')]
 assert len(files)==1,(module,[f.name for f in files])
 file=files[0];metadata={}
 with zipfile.ZipFile(file) as jar:
  assert jar.testzip() is None,file
  names=jar.namelist();assert not any('JournalCrashChild' in name or name.endswith('Test.class') for name in names),file
  if module in ('ui-example','status-example'):assert not any(name.startswith(('dev/expertbridge/api/','dev/expertbridge/core/','dev/expertbridge/paper/')) for name in names),file
  for name in ('plugin.yml','fabric.mod.json','velocity-plugin.json','META-INF/mods.toml','META-INF/neoforge.mods.toml','assets/expertbridge/build.properties'):
   if name not in names:continue
   text=jar.read(name).decode('utf-8');assert '${bridgeVersion}' not in text,(file,name)
   if name.endswith('.json'):actual=json.loads(text)['version']
   elif name.endswith('.toml'):actual=re.search(r'(?m)^version\s*=\s*[\'"]([^\'\"]+)',text).group(1)
   elif name.endswith('.properties'):actual=re.search(r'(?m)^version=(.+)$',text).group(1).strip()
   else:actual=re.search(r'(?m)^version:\s*[\'"]?([^\'\"\r\n]+)',text).group(1).strip()
   # A standalone consumer has its own version; bridge and loader versions must agree.
   if module!='example':assert actual==version,(file,name,actual,version)
   metadata[name]=actual
 artifacts.append({'module':module,'file':str(file),'sha256':hashlib.sha256(file.read_bytes()).hexdigest(),'bytes':file.stat().st_size,'metadata':metadata})
suites=[ET.parse(file).getroot() for file in (root/'evidence/tests/core/test').glob('TEST-*.xml')]
tests={key:sum(int(suite.get(key,0)) for suite in suites) for key in ('tests','failures','errors','skipped')}
assert tests['tests']>0 and tests['failures']==tests['errors']==0,tests
report={'version':version,'schema':schema,'generated_at':datetime.datetime.now(datetime.timezone.utc).isoformat(),'core_tests':tests,'artifacts':artifacts,'scope':'Development build and archive checks; runtime cases have separate results and hashes. Full UI 1.2 acceptance remains incomplete.'}
target=root/'evidence/ui-1.2.0/development-build-manifest.json';target.write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')
print(json.dumps({'version':version,'schema':schema,'core_tests':tests,'verified_artifacts':len(artifacts)},ensure_ascii=False))
