"""Final dev.5 serial game checks; geometry is a required gate, not inferred from server actions."""
from pathlib import Path
import argparse,json,subprocess,sys,time
p=argparse.ArgumentParser();p.add_argument('--start',type=int,default=1);a=p.parse_args()
root=Path(__file__).resolve().parents[1];target=root/'evidence/ui-1.2.0/dev5-batch.json';cases=[]
for flag in ('--graph','--late'):
 for loader in ('fabric','forge','neoforge'):
  language='en_us' if loader=='forge' else 'ru_ru';cases.append(dict(script='ui_slice_test.py',args=[flag],loader=loader,language=language,prefix=('ui-graph-' if flag=='--graph' else 'ui-late-')+loader+'-'+language+'-scale2-paper'))
for flag,extra,suffix in [('--table',['--client-version','1.2.0-dev.4','--require-update','bridgegraph'],'c4-s5'),('--table',['--server-version','1.2.0-dev.4'],'c5-s4'),('--controls',['--server-version','1.2.0-dev.2'],'c5-s2')]:
 cases.append(dict(script='ui_slice_test.py',args=[flag,'--compatibility','--suffix',suffix]+extra,loader='fabric',language='en_us',prefix=('ui-table-' if flag=='--table' else 'ui-controls-')+'fabric-en_us-scale2-paper-'+suffix))
cases.append(dict(script='slot_proof_test.py',args=[],loader='fabric',language='ru_ru',prefix='slot-proof-fabric-ru_ru-scale2-paper'))
cases.append(dict(script='proxy_ui_test.py',args=[],loader='fabric',language='ru_ru',prefix='proxy-ui'))
results=[]
for index,case in enumerate(cases,1):
 if index<a.start:
  data=json.loads((root/('evidence/'+case['prefix']+'-result.json')).read_text(encoding='utf-8'));assert data['status']=='PASS',case;results.append(dict(case,exit=0,reused_completed_attempt=True));continue
 print('BEGIN',index,case['prefix'],flush=True);started=time.monotonic()
 command=[sys.executable,'-X','utf8',str(root/'tools'/case['script']),'--loader',case['loader'],'--lang',case['language'],'--video']+case['args']
 with (root/('evidence/ui-1.2.0/dev5-case-'+str(index)+'.log')).open('w',encoding='utf-8') as log:code=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
 result=dict(case,exit=code,seconds=round(time.monotonic()-started,2))
 if code==0 and (case['script']=='slot_proof_test.py' or any(flag in case['args'] for flag in ('--graph','--late','--table'))):
  with (root/('evidence/ui-1.2.0/dev5-case-'+str(index)+'-geometry.log')).open('w',encoding='utf-8') as log:result['geometry_exit']=subprocess.run([sys.executable,str(root/'tools/ui_geometry_check.py'),'--prefix',case['prefix']],cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
  if result['geometry_exit']:result['exit']=result['geometry_exit']
 results.append(result);target.write_text(json.dumps(results,indent=2),encoding='utf-8');print('END',index,'PASS' if result['exit']==0 else 'FAIL',flush=True)
 if result['exit']:raise SystemExit(result['exit'])
target.write_text(json.dumps(results,indent=2),encoding='utf-8')
