"""Copy one completed build's evidence before another development build reuses scenario labels."""
from pathlib import Path
import argparse,json,shutil,hashlib,datetime
p=argparse.ArgumentParser();p.add_argument('--tag',required=True);a=p.parse_args()
assert a.tag.replace('-','').isalnum()
root=Path(__file__).resolve().parents[1];base=root/'evidence';target=base/'ui-1.2.0'/(a.tag+'-verified')
assert not target.exists(),'Never overwrite a frozen evidence set'
cases=json.loads((base/'ui-1.2.0'/(a.tag+'-batch.json')).read_text(encoding='utf-8'))
assert cases and all(case['exit']==0 for case in cases),cases
target.mkdir();(target/'screens').mkdir();files={};results=[]
for case in cases:
 script=case['script'];prefix=case.get('prefix') or ('proxy-ui' if script=='proxy_ui_test.py' else ('slot-proof-' if script=='slot_proof_test.py' else 'hud-proof-' if script=='hud_proof_test.py' else 'ui-late-' if '--late' in case['args'] else 'ui-controls-' if '--controls' in case['args'] else 'ui-slice-')+case['loader']+'-'+case['language']+'-scale2-paper')
 result=base/(prefix+'-result.json');data=json.loads(result.read_text(encoding='utf-8'));assert data['status']=='PASS',result
 paths=list(base.glob('*'+prefix+'*'))+list((base/'screens').glob(prefix+'*'))
 for file in paths:
  if not file.is_file():continue
  copy=target/('screens/'+file.name if file.parent.name=='screens' else file.name)
  if file.name.endswith('-result.json'):
   content=file.read_text(encoding='utf-8');content=content.replace(json.dumps(str(base))[1:-1],json.dumps(str(target))[1:-1]);copy.write_text(content,encoding='utf-8')
  else:shutil.copy2(file,copy)
  files[str(file)]={'frozen':str(copy),'original_sha256':hashlib.sha256(file.read_bytes()).hexdigest(),'frozen_sha256':hashlib.sha256(copy.read_bytes()).hexdigest()}
 results.append({'case':case,'result':str(target/result.name)})
for name in (a.tag+'-build-manifest.json',a.tag+'-source-checkpoint.json',a.tag+'-source-checkpoint.zip',a.tag+'-batch.json'):
 file=base/'ui-1.2.0'/name
 if file.exists():shutil.copy2(file,target/name)
report={'frozen_at':datetime.datetime.now(datetime.timezone.utc).isoformat(),'cases':results,'files':files,'note':'Result JSON artifact paths are rewritten to the frozen folder; raw logs and media are unchanged. Original and frozen SHA-256 are recorded. This is a scoped development run, not full UI specification acceptance.'}
(target/'index.json').write_text(json.dumps(report,indent=2,ensure_ascii=False)+'\n',encoding='utf-8')
print(json.dumps({'target':str(target),'passed_cases':len(cases),'files':len(files)}))
