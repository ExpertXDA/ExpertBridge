"""Schema-14 dropdowns, overlay geometry, resize and backward compatibility on owned game clients."""
from pathlib import Path
import argparse,json,subprocess,sys,time
p=argparse.ArgumentParser();p.add_argument('--start',type=int,default=1);a=p.parse_args()
root=Path(__file__).resolve().parents[1];target=root/'evidence/ui-1.2.0/dev8-batch.json';cases=[]
for loader in ('fabric','forge','neoforge'):
 language='en_us' if loader=='forge' else 'ru_ru';cases.append(dict(script='ui_slice_test.py',args=['--select'],loader=loader,language=language,prefix='ui-select-'+loader+'-'+language+'-scale2-paper'))
for flag,extra,suffix in [('--notes',['--client-version','1.2.0-dev.7','--require-update','bridgeselect'],'c7-s8'),('--notes',['--server-version','1.2.0-dev.7'],'c8-s7'),('--controls',['--server-version','1.2.0-dev.2'],'c8-s2'),('--graph',[],'c8-s8'),('--table',[],'c8-s8')]:
 cases.append(dict(script='ui_slice_test.py',args=[flag,'--compatibility','--suffix',suffix]+extra,loader='fabric',language='en_us',prefix=('ui-notes-' if flag=='--notes' else 'ui-graph-' if flag=='--graph' else 'ui-table-' if flag=='--table' else 'ui-controls-')+'fabric-en_us-scale2-paper-'+suffix))
cases.append(dict(script='proxy_ui_test.py',args=[],loader='fabric',language='ru_ru',prefix='proxy-ui'))
previous=json.loads(target.read_text(encoding='utf-8')) if a.start>1 and target.exists() else [];results=[]
for index,case in enumerate(cases,1):
 if index<a.start:
  prior=next(item for item in previous if item.get('prefix')==case['prefix'] and item.get('exit')==0);results.append(dict(prior,reused_completed_attempt=True));continue
 print('BEGIN',index,case['prefix'],flush=True);started=time.monotonic();command=[sys.executable,'-X','utf8',str(root/'tools'/case['script']),'--loader',case['loader'],'--lang',case['language'],'--video']+case['args']
 with (root/('evidence/ui-1.2.0/dev8-case-'+str(index)+'.log')).open('w',encoding='utf-8') as log:code=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
 result=dict(case,exit=code,seconds=round(time.monotonic()-started,2))
 if code==0 and any(flag in case['args'] for flag in ('--select','--notes','--graph','--table')):
  with (root/('evidence/ui-1.2.0/dev8-case-'+str(index)+'-geometry.log')).open('w',encoding='utf-8') as log:result['geometry_exit']=subprocess.run([sys.executable,str(root/'tools/ui_geometry_check.py'),'--prefix',case['prefix']],cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
  if result['geometry_exit']:result['exit']=result['geometry_exit']
 results.append(result);target.write_text(json.dumps(results,indent=2),encoding='utf-8');print('END',index,'PASS' if result['exit']==0 else 'FAIL',flush=True)
 if result['exit']:raise SystemExit(result['exit'])
