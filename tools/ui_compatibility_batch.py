"""Serial development checks for paging, input retention and UI schema compatibility."""
from pathlib import Path
import argparse,json,subprocess,sys,time
p=argparse.ArgumentParser();p.add_argument('--start',type=int,default=1);a=p.parse_args()
root=Path(__file__).resolve().parents[1];target=root/'evidence/ui-1.2.0/dev3-batch.json';cases=[]
for extra,suffix in [(['--client-version','1.2.0-dev.2'],'c2-s3'),(['--server-version','1.2.0-dev.2'],'c3-s2')]:
 cases.append(dict(script='ui_slice_test.py',args=['--controls','--compatibility','--suffix',suffix]+extra,loader='fabric',language='en_us',prefix='ui-controls-fabric-en_us-scale2-paper-'+suffix))
for flag in ('--catalog','--late'):
 for loader in ('fabric','forge','neoforge'):
  language='en_us' if loader=='forge' else 'ru_ru';cases.append(dict(script='ui_slice_test.py',args=[flag],loader=loader,language=language,prefix=('ui-catalog-' if flag=='--catalog' else 'ui-late-')+loader+'-'+language+'-scale2-paper'))
cases.append(dict(script='proxy_ui_test.py',args=[],loader='fabric',language='ru_ru',prefix='proxy-ui'))
results=[]
for index,case in enumerate(cases,1):
 if index<a.start:
  data=json.loads((root/('evidence/'+case['prefix']+'-result.json')).read_text(encoding='utf-8'));assert data['status']=='PASS',case;results.append(dict(case,exit=0,reused_completed_attempt=True));continue
 print('BEGIN',index,case['prefix'],flush=True);started=time.monotonic()
 command=[sys.executable,'-X','utf8',str(root/'tools'/case['script']),'--loader',case['loader'],'--lang',case['language'],'--video']+case['args']
 with (root/('evidence/ui-1.2.0/dev3-case-'+str(index)+'.log')).open('w',encoding='utf-8') as log:
  code=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
 result=dict(case,exit=code,seconds=round(time.monotonic()-started,2));results.append(result)
 target.write_text(json.dumps(results,indent=2),encoding='utf-8');print('END',index,'PASS' if code==0 else 'FAIL',flush=True)
 if code:raise SystemExit(code)
 if '--catalog' in case['args'] or '--late' in case['args']:
  subprocess.run([sys.executable,str(root/'tools/ui_geometry_check.py'),'--prefix',case['prefix']],cwd=root,check=True,stdout=subprocess.DEVNULL)
target.write_text(json.dumps(results,indent=2),encoding='utf-8')
