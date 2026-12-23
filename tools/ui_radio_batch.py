"""Exclusive choices on all loaders, negotiated fallback and existing complex-control regressions."""
from pathlib import Path
import argparse,json,subprocess,sys,time
p=argparse.ArgumentParser();p.add_argument('--start',type=int,default=1);a=p.parse_args()
root=Path(__file__).resolve().parents[1];target=root/'evidence/ui-1.2.0/dev10-batch.json';cases=[]
for loader in ('fabric','forge','neoforge'):
 language='en_us' if loader=='forge' else 'ru_ru';cases.append(dict(script='ui_slice_test.py',args=['--radio'],loader=loader,language=language,prefix='ui-radio-'+loader+'-'+language+'-scale2-paper'))
for flag,extra,suffix in [('--notes',['--client-version','1.2.0-dev.9','--require-update','bridgeradio'],'c9-s10'),('--notes',['--server-version','1.2.0-dev.9'],'c10-s9'),('--select',[],'c10-s10'),('--page-failures',[],'c10-s10'),('--graph',[],'c10-s10')]:
 cases.append(dict(script='ui_slice_test.py',args=[flag,'--compatibility','--suffix',suffix]+extra,loader='fabric',language='en_us',prefix=('--notes'==flag and 'ui-notes-' or '--select'==flag and 'ui-select-' or '--page-failures'==flag and 'ui-pages-' or 'ui-graph-')+'fabric-en_us-scale2-paper-'+suffix))
cases.append(dict(script='proxy_ui_test.py',args=[],loader='fabric',language='ru_ru',prefix='proxy-ui'))
cases.append(dict(script='ui_slice_test.py',args=['--sdk-plugin','C:/codex-work/expertbridge-sdk-smoke/dev6-final/build/libs/ExpertAddonSmoke-1.0.0.jar','--sdk-companion','C:/codex-work/expertbridge-sdk-smoke/dev9-final/build/libs/NewVersionSdk-1.0.0.jar','--companion-command','newversionsdkui','--suffix','sdk6-sdk9-c10'],loader='fabric',language='en_us',prefix='ui-sdk-fabric-en_us-scale2-paper-sdk6-sdk9-c10'))
previous=json.loads(target.read_text(encoding='utf-8')) if a.start>1 and target.exists() else [];results=[]
for index,case in enumerate(cases,1):
 if index<a.start:
  prior=next(item for item in previous if item.get('prefix')==case['prefix'] and item.get('exit')==0);results.append(dict(prior,reused_completed_attempt=True));continue
 print('BEGIN',index,case['prefix'],flush=True);started=time.monotonic();command=[sys.executable,'-X','utf8',str(root/'tools'/case['script']),'--loader',case['loader'],'--lang',case['language'],'--video']+case['args']
 with (root/('evidence/ui-1.2.0/dev10-case-'+str(index)+'.log')).open('w',encoding='utf-8') as log:code=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
 result=dict(case,exit=code,seconds=round(time.monotonic()-started,2))
 if code==0 and case['script']=='ui_slice_test.py':
  with (root/('evidence/ui-1.2.0/dev10-case-'+str(index)+'-geometry.log')).open('w',encoding='utf-8') as log:result['geometry_exit']=subprocess.run([sys.executable,str(root/'tools/ui_geometry_check.py'),'--prefix',case['prefix']],cwd=root,stdout=log,stderr=subprocess.STDOUT).returncode
  if result['geometry_exit']:result['exit']=result['geometry_exit']
 results.append(result);target.write_text(json.dumps(results,indent=2),encoding='utf-8');print('END',index,'PASS' if result['exit']==0 else 'FAIL',flush=True)
 if result['exit']:raise SystemExit(result['exit'])
