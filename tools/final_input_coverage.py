from pathlib import Path
p=Path('velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java');s=p.read_text(encoding='utf-8').replace('p->p!=peer&&p.ids.contains(a.id())','p->p!=peer&&!p.backend.equals(peer.backend)&&p.ids.contains(a.id())');p.write_text(s,encoding='utf-8')
# Extend current real UI test with mouse and focus reset scenarios.
p=Path('tools/platform_test.py');s=p.read_text(encoding='utf-8').replace("result['chord']=True",r'''result['chord']=True
 input_key(119);click((left+content_width-100)*scale,116*scale)
 u.PostMessageW(hwnd,0x20b,1<<16,600+(230<<16));time.sleep(.08);u.PostMessageW(hwnd,0x20c,1<<16,600+(230<<16));time.sleep(.4);capture('mouse-assigned');input_key(27)
 baseline=log().count('type=PRESS');u.PostMessageW(hwnd,0x20b,1<<16,600+(230<<16));time.sleep(.08);u.PostMessageW(hwnd,0x20c,1<<16,600+(230<<16));wait(lambda:log().count('type=PRESS')>baseline,5);result['mouse_button']=True
''')
s=s.replace("capture('single-restored');input_key(27)",r'''capture('single-restored');input_key(27)
 baseline=log().count('type=HOLD_END');u.PostMessageW(hwnd,256,72,1);time.sleep(.5);u.PostMessageW(hwnd,8,0,0);wait(lambda:log().count('type=HOLD_END')>baseline,5);result['focus_callback_resets_hold']=True;u.PostMessageW(hwnd,7,0,0);u.PostMessageW(hwnd,257,72,0xc0000001);time.sleep(.3)
''')
p.write_text(s,encoding='utf-8')
