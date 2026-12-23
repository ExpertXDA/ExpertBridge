from pathlib import Path
s=Path('tools/platform_test.py').read_text(encoding='utf-8')
prefix=s[:s.index('try:\n wait(')]
prefix=prefix.replace("label='e2e-'+a.loader+'-'+a.lang+'-scale'+str(a.scale)","label='consent-'+str(time.time_ns())")
prefix=prefix.replace("'scenario':'EB-E2E-001'","'scenario':'EB-CONSENT-001'")
setup=s[s.index('try:\n wait('):s.index(" capture('prototype-01-consent')")]
body=r'''
 capture('01-first-consent')
 w=(content_width-12)//3
 click((left+2*(w+6)+58)*scale,(logical_height-26)*scale);capture('02-denied');input_key(71);time.sleep(.5);assert 'type=PRESS' not in log();result['denial_blocks_input']=True
 input_key(119);click((left+46)*scale,(logical_height-24)*scale);click((left+158)*scale,(logical_height-24)*scale);capture('03-permission-settings')
 click((left+w+6+58)*scale,(logical_height-26)*scale);time.sleep(1);input_key(71);wait(lambda:'type=PRESS' in log(),10)
 profile=game/'config/expertbridge/profiles.properties';wait(lambda:profile.exists() and any(l.startswith('trust.') and l.endswith('=true') for l in profile.read_text().splitlines()),5);result['remember_persisted']=True;capture('04-remembered')
 result['first_client']=state;u.PostMessageW(hwnd,16,0,0);launcher.wait(timeout=15)
 clientlog=ROOT/('evidence/'+label+'.log');shutil.copy2(clientlog,ROOT/'evidence/consent-first-client.log');info.unlink(missing_ok=True);oldjoins=log().count('BridgeLab joined the game');presses=log().count('type=PRESS')
 launcher=subprocess.Popen(cmd,cwd=ROOT,stdout=(ROOT/'evidence/consent-reconnect-launcher.log').open('w'),stderr=subprocess.STDOUT)
 wait(info.exists);state=json.loads(info.read_text());pid=state['pid'];result['second_client']=state;wait(lambda:log().count('BridgeLab joined the game')>oldjoins,90);time.sleep(4)
 handles=[];u.EnumWindows(enum,0);assert len(handles)==1;hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.3);input_key(71);wait(lambda:log().count('type=PRESS')>presses,10);result['remember_auto_accepts_after_restart']=True;capture('05-reconnected')
 input_key(119);click((left+46)*scale,(logical_height-24)*scale);click((left+158)*scale,(logical_height-24)*scale);capture('06-trust-revoked');input_key(27)
 presses=log().count('type=PRESS');input_key(71);time.sleep(.3);assert log().count('type=PRESS')==presses;result['trust_revoke_blocks_input']=True
 wait(lambda:any(l.startswith('trust.') and l.endswith('=false') for l in profile.read_text().splitlines()),5);result['trust_revoke_persisted']=True
 input_key(84)
 for character in '/bridgeexample fallback':u.PostMessageW(hwnd,258,ord(character),0)
 input_key(13);wait(lambda:'fallback example: GRAB' in clientlog.read_text(encoding='utf-8',errors='replace'),8);capture('07-fallback');result['fallback_after_denial']=True
 result['status']='PASS'
'''
cleanup=s[s.index('finally:\n if video:'):]
Path('tools/consent_test.py').write_text(prefix+setup+body+cleanup.replace("'evidence/'+label+'-result.json'","'evidence/consent-result.json'"),encoding='utf-8')
