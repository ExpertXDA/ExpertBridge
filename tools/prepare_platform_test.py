from pathlib import Path
p=Path('tools/prototype_test.py');s=p.read_text()
s=s.replace("ROOT=pathlib.Path(__file__)","import argparse\np=argparse.ArgumentParser();p.add_argument('--loader',choices=['fabric','forge','neoforge'],default='fabric');p.add_argument('--lang',default='en_us');a=p.parse_args();label='e2e-'+a.loader+'-'+a.lang\nROOT=pathlib.Path(__file__)")
s=s.replace("ROOT/'evidence/paper-prototype.log'","ROOT/('evidence/paper-'+label+'.log')").replace("ROOT/'evidence/prototype-process.json'","ROOT/('evidence/'+label+'-process.json')").replace("Path('C:/codex-work/expertbridge-clients/prototype')","Path('C:/codex-work/expertbridge-clients')/label")
s=s.replace("'onboardAccessibility:false\\nlang:en_us\\n", "'onboardAccessibility:false\\nlang:'+a.lang+'\\n")
s=s.replace("launcher=subprocess.Popen([sys.executable,str(ROOT/'tools/launch-client.py'),'--label','prototype','--extra-mod',str(api),'--processors','4'],cwd=ROOT,stdout=subprocess.DEVNULL,stderr=subprocess.STDOUT)","cmd=[sys.executable,str(ROOT/'tools/launch-client.py'),'--label',label,'--processors','4']\n if a.loader=='fabric':cmd+=['--extra-mod',str(api)]\n else:cmd+=['--loader-profile','C:/codex-work/erp-standalone-launcher/versions/'+('neoforge-21.11.48/neoforge-21.11.48.json' if a.loader=='neoforge' else '1.21.11-forge-61.2.4/1.21.11-forge-61.2.4.json')]\n launcher=subprocess.Popen(cmd,cwd=ROOT,stdout=(ROOT/('evidence/launcher-'+label+'.log')).open('w'),stderr=subprocess.STDOUT)")
s=s.replace("(label+'.png')","(globals()['label']+'-'+label+'.png')")
s=s.replace("'--click','224','380'","'--click','154','432'")
s=s.replace('xy=290+(160<<16)','xy=570+(230<<16)')
s=s.replace("result['received_press']=True",r'''result['received_press']=True
 # Full input timing uses real GLFW callbacks delivered to this laboratory window.
 baseline=log().count('type=HOLD_START');input_key(72,.6);wait(lambda:log().count('type=HOLD_START')>baseline,5);assert 'type=HOLD_END' in log()
 result['hold_start_end']=True
 baseline=log().count('type=DOUBLE_PRESS');input_key(72,.03);time.sleep(.3)
 u.PostMessageW(hwnd,256,72,1);time.sleep(.03);u.PostMessageW(hwnd,257,72,0xc0000001);time.sleep(.08);u.PostMessageW(hwnd,256,72,1);time.sleep(.03);u.PostMessageW(hwnd,257,72,0xc0000001);time.sleep(.3)
 assert log().count('type=DOUBLE_PRESS')>baseline;result['double_press']=True
 baseline=log().count('type=PRESS');input_key(84);input_key(72);input_key(27);time.sleep(.3);assert log().count('type=PRESS')==baseline;result['chat_suppresses_input']=True
''')
s=s.replace("(ROOT/'evidence/prototype-result.json')","(ROOT/('evidence/'+label+'-result.json'))")
Path('tools/platform_test.py').write_text(s)
