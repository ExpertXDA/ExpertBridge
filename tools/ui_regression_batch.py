"""Run owned isolated game cases serially: the laboratory has one listener/player profile per case."""
from pathlib import Path
import subprocess, sys, json, time, argparse
p=argparse.ArgumentParser();p.add_argument("--tag",default="regression");p.add_argument("--start",type=int,default=1);a=p.parse_args();
if not a.tag.replace("-","").isalnum():raise ValueError("Invalid artifact tag")
root=Path(__file__).resolve().parents[1]
cases=[]
for loader in ('fabric','forge','neoforge'):
 for script,extra,lang in [('ui_slice_test.py',['--controls'],'ru_ru' if loader!='forge' else 'en_us'),('slot_proof_test.py',[],'ru_ru'),('hud_proof_test.py',[],'en_us')]:
  cases.append((script,extra,loader,lang))
for loader in ('fabric','forge','neoforge'):cases.append(('ui_slice_test.py',['--late'],loader,'ru_ru'))
cases.append(('proxy_ui_test.py',[], 'fabric','ru_ru'))
result_file=root/("evidence/ui-1.2.0/"+a.tag+"-batch.json")
results=json.loads(result_file.read_text())[:a.start-1] if a.start>1 and result_file.exists() else []
for index,(script,extra,loader,lang) in enumerate(cases):
 if index+1<a.start:continue
 command=[sys.executable,'-X','utf8',str(root/'tools'/script),'--loader',loader,'--lang',lang,'--scale','2','--video',*extra]
 if script=='proxy_ui_test.py':command=[sys.executable,'-X','utf8',str(root/'tools'/script)]
 path=root/'evidence/ui-1.2.0'/(a.tag+'-'+str(index+1)+'-'+loader+'-'+script+'.log')
 print('START',index+1,loader,script,*extra,flush=True)
 started=time.time()
 with path.open('w',encoding='utf-8') as log:process=subprocess.run(command,cwd=root,stdout=log,stderr=subprocess.STDOUT)
 results.append({'script':script,'args':extra,'loader':loader,'language':lang,'exit':process.returncode,'seconds':round(time.time()-started,2),'log':str(path)})
 (root/('evidence/ui-1.2.0/'+a.tag+'-batch.json')).write_text(json.dumps(results,indent=2),encoding='utf-8')
 print('END',index+1,'PASS' if process.returncode==0 else 'FAIL',flush=True)
raise SystemExit(0 if all(case['exit']==0 for case in results) else 1)
