from pathlib import Path
p=Path('core/src/main/java/dev/expertbridge/core/RemoteApi.java');s=p.read_text(encoding='utf-8').replace('actions.put(a.id(),a);for(var p:peers.keySet())','for(var e:peers.entrySet())endLocal(e.getKey(),e.getValue(),a.id());actions.put(a.id(),a);for(var p:peers.keySet())');p.write_text(s,encoding='utf-8')
p=Path('minecraft-common/src/main/java/dev/expertbridge/client/BridgeScreen.java');s=p.read_text(encoding='utf-8').replace('String identity=ClientBridge.origin+" · "+ClientBridge.network+" / "+ClientBridge.server;', 'String identity=advanced?ClientBridge.origin+" · "+ClientBridge.network+" / "+ClientBridge.server:t("server",ClientBridge.origin).getString();').replace('g.drawString(font,t(consent?"consent":advanced?"advanced_hint":"subtitle"),left,52,0xffb9b4c9);','g.drawWordWrap(font,t(consent?"consent":advanced?"advanced_hint":"subtitle"),left,52,contentWidth,0xffb9b4c9);');p.write_text(s,encoding='utf-8')
import json
for lang,label in [('en_us','Server: %s'),('ru_ru','Сервер: %s')]:
 p=Path('minecraft-common/src/main/resources/assets/expertbridge/lang/'+lang+'.json');data=json.loads(p.read_text(encoding='utf-8'));data['expertbridge.server']=label;p.write_text(json.dumps(data,ensure_ascii=False,indent=2),encoding='utf-8')
p=Path('tools/platform_test.py');s=p.read_text(encoding='utf-8').replace("p.add_argument('--lang',default='en_us');", "p.add_argument('--lang',default='en_us');p.add_argument('--scale',type=int,choices=[1,2],default=2);p.add_argument('--video',action='store_true');")
s=s.replace("label='e2e-'+a.loader+'-'+a.lang", "label='e2e-'+a.loader+'-'+a.lang+'-scale'+str(a.scale)")
s=s.replace("lang:'+a.lang+'\\nguiScale:2\\n", "lang:'+a.lang+'\\nguiScale:'+str(a.scale)+'\\ntutorialStep:none\\n")
s=s.replace("launcher=None;pid=None;frames=[];", "launcher=None;pid=None;video=None;video_log=None;frames=[];")
s=s.replace("target=ROOT/'evidence/screens'", "ctypes.windll.user32.PostMessageW(hwnd,512,0,800+(400<<16));time.sleep(.35)\n target=ROOT/'evidence/screens'")
s=s.replace("hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.5)",r'''hwnd=handles[0];u.SetForegroundWindow(hwnd);time.sleep(.5)
 scale=a.scale;logical_width=854//scale;logical_height=480//scale;content_width=min(620,logical_width-24);left=(logical_width-content_width)//2
 def click(x,y):
  xy=int(x)+(int(y)<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.4)
 if a.video:
  import imageio_ffmpeg
  video_log=(ROOT/('evidence/'+label+'-video.log')).open('w');video_path=ROOT/('evidence/'+label+'.mp4')
  video=subprocess.Popen([imageio_ffmpeg.get_ffmpeg_exe(),'-hide_banner','-loglevel','warning','-y','-f','gdigrab','-draw_mouse','0','-framerate','15','-i','hwnd='+str(hwnd),'-an','-c:v','libx264','-preset','ultrafast','-pix_fmt','yuv420p',str(video_path)],stdin=subprocess.PIPE,stdout=video_log,stderr=subprocess.STDOUT,text=True)
''')
s=s.replace("capture('prototype-02-allowed','--click','154','432')", "click((left+58)*scale,(logical_height-26)*scale);capture('prototype-02-allowed')")
s=s.replace('xy=590+(230<<16);u.PostMessageW(hwnd,512,0,xy);u.PostMessageW(hwnd,513,1,xy);u.PostMessageW(hwnd,514,0,xy);time.sleep(.3)', 'click((left+content_width-100)*scale,116*scale)')
needle="result['chat_suppresses_input']=True"
s=s.replace(needle,needle+r'''
 baseline=log().count('type=PRESS');input_key(119);click((left+content_width-11)*scale,116*scale);capture('hidden');input_key(27);input_key(72);time.sleep(.3);assert log().count('type=PRESS')==baseline;result['hidden_suppresses_input']=True
 input_key(119);click((left+content_width-11)*scale,116*scale);input_key(27);input_key(72);assert log().count('type=PRESS')>baseline
 input_key(119);click((left+content_width-100)*scale,116*scale)
 u.PostMessageW(hwnd,256,17,1);time.sleep(.04);u.PostMessageW(hwnd,256,72,1);time.sleep(.04);u.PostMessageW(hwnd,257,72,0xc0000001);u.PostMessageW(hwnd,257,17,0xc0000001);time.sleep(.5);capture('chord-assigned');input_key(27)
 baseline=log().count('type=CHORD');u.PostMessageW(hwnd,256,17,1);time.sleep(.04);u.PostMessageW(hwnd,256,72,1);time.sleep(.08);u.PostMessageW(hwnd,257,72,0xc0000001);u.PostMessageW(hwnd,257,17,0xc0000001);wait(lambda:log().count('type=CHORD')>baseline,5);result['chord']=True
 input_key(119);click((left+content_width-100)*scale,116*scale);input_key(72);capture('single-restored');input_key(27)
''')
s=s.replace('finally:\n if pid:',r'''finally:
 if video:
  try:
   if video.poll() is None:video.stdin.write('q\n');video.stdin.flush()
   video.wait(timeout=10)
   result['video_exit']=video.returncode
  except Exception as e:result['video_error']=repr(e)
  if video_log:video_log.close()
 if pid:''')
# Fix literal q newline in generated Python.
s=s.replace("video.stdin.write('q\\n')","video.stdin.write('q\n')")
p.write_text(s,encoding='utf-8')
