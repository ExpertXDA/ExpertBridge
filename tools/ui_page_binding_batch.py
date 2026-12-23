"""Bounded SDK page providers on real clients, loader regressions and independent consumers."""
from pathlib import Path
import argparse,json,subprocess,sys,time
p=argparse.ArgumentParser();p.add_argument('--start',type=int,default=1);a=p.parse_args()
root=Path(__file__).resolve().parents[1];target=root/'evidence/ui-1.2.0/dev9-batch.json';cases=[]
cases.append(dict(script='ui_slice_test.py',args=['--page-failures'],loader='fabric',language='en_us',prefix='ui-pages-fabric-en_us-scale2-paper'))
cases.append(dict(script='ui_slice_test.py',args=['--page-failures','--compatibility','--client-version','1.2.0-dev.8','--suffix','c8-s9'],loader='fabric',language='en_us',prefix='ui-pages-fabric-en_us-scale2-paper-c8-s9'))
for loader in ('fabric','forge','neoforge'):
 language='en_us' if loader=='forge' else 'ru_ru';cases.append(dict(script='ui_slice_test.py',args=['--catalog'],loader=loader,language=language,prefix='ui-catalog-'+loader+'-'+language+'-scale2-paper'))
cases.append(dict(script='proxy_ui_test.py',args=[],loader='fabric',language='ru_ru',prefix='proxy-ui'))
cases.append(dict(script='ui_slice_test.py',args=['--sdk-plugin','C:/codex-work/expertbridge-sdk-smoke/dev6-final/build/libs/ExpertAddonSmoke-1.0.0.jar','--sdk-companion','C:/codex-work/expertbridge-sdk-smoke/dev9-final/build/libs/NewVersionSdk-1.0.0.jar','--companion-command','newversionsdkui','--suffix','sdk6-sdk9'],loader='fabric',language='en_us',prefix='ui-sdk-fabric-en_us-scale2-paper-sdk6-sdk9'))
previous=json.loads(target.read_text(encoding='utf-8')) if a.start>1 and target.exists() else [];results=[]
for index,case in enumerate(cases,1):
 if index<a.start:
  prior=next(item for item in previous if item.get('prefix')==case['prefix'] and item.get('exit')==0);results.append(dict(prior,reused_completed_attempt=True));continue
 print('BEGIN',index,case['prefix'],flush=True);started=time.monotonic();command=[sys.executable,'-X','utf8',str(root/'tools'/case['script']),'--loader',case['loader'],'--lang',case['language'],'--video']+case['args']
 with (root/('evidence/ui-1.2.0/dev9-case-'+str(index)+'.log')).open('w',encoding='utf-8') as log:code=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
 result=dict(case,exit=code,seconds=round(time.monotonic()-started,2))
 if code==0 and case['script']=='ui_slice_test.py':
  with (root/('evidence/ui-1.2.0/dev9-case-'+str(index)+'-geometry.log')).open('w',encoding='utf-8') as log:result['geometry_exit']=subprocess.run([sys.executable,str(root/'tools/ui_geometry_check.py'),'--prefix',case['prefix']],cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
  if result['geometry_exit']:result['exit']=result['geometry_exit']
 results.append(result);target.write_text(json.dumps(results,indent=2),encoding='utf-8');print('END',index,'PASS' if result['exit']==0 else 'FAIL',flush=True)
 if result['exit']:raise SystemExit(result['exit'])
