from pathlib import Path
root=Path.cwd()
# No bridge handshake; verify actual chat payloads and URL click events received from Paper.
(root/'tools/chat_probe.cjs').write_text(r'''
const fs=require('node:fs'),path=require('node:path'),mc=require('C:/codex-work/expertbridge-protocol-load/node_modules/minecraft-protocol')
const root=path.resolve(__dirname,'..'),packets=[],result={scenario:'EB-NO-MOD-PACKETS',status:'FAIL'}
const client=mc.createClient({host:'127.0.0.1',port:25606,username:'LinkProbe',auth:'offline',version:'1.21.11',clientSettings:{locale:'ru_ru'},profilesFolder:'C:/codex-work/expertbridge-protocol-load/offline-chat'})
const urls=['https://fabricmc.net/use/installer/','https://files.minecraftforge.net/net/minecraftforge/forge/index_1.21.11.html','https://neoforged.net/']
client.on('system_chat',p=>packets.push(p));client.on('error',e=>result.error=e.message)
client.on('playerJoin',()=>setTimeout(()=>{
 const text=JSON.stringify(packets,(_,v)=>typeof v==='bigint'?v.toString():v);result.https_links_present=urls.every(u=>text.includes(u));result.click_events_present=text.includes('open_url');result.warning_once=(text.match(/Для дополнительных возможностей сервера нужен ExpertBridge/g)||[]).length===1;result.status=result.https_links_present&&result.click_events_present&&result.warning_once?'PASS':'FAIL';fs.writeFileSync(path.join(root,'evidence/no-mod-chat-packets.json'),JSON.stringify({result,packets},(_,v)=>typeof v==='bigint'?v.toString():v,2));client.end('Probe complete');console.log(result);process.exitCode=result.status==='PASS'?0:1
},12000))
setTimeout(()=>{if(client.socket&&!client.socket.destroyed)client.socket.destroy();if(!fs.existsSync(path.join(root,'evidence/no-mod-chat-packets.json'))){result.error='timeout';fs.writeFileSync(path.join(root,'evidence/no-mod-chat-packets.json'),JSON.stringify({result,packets},(_,v)=>typeof v==='bigint'?v.toString():v,2));process.exitCode=1}},25000).unref()
'''.strip()+'\n',encoding='utf-8')
s=(root/'tools/platform_test.py').read_text(encoding='utf-8');prefix=s[:s.index('try:\n wait(')];prefix=prefix.replace("label='e2e-'+a.loader+'-'+a.lang+'-scale'+str(a.scale)","label='no-mod-'+str(time.time_ns())").replace("'scenario':'EB-E2E-001'","'scenario':'EB-NO-MOD-001'")
start=prefix.index('server=subprocess.Popen')
prefix=prefix[:start]+'''config=LAB/'plugins/ExpertBridge/config.yml';config.parent.mkdir(parents=True,exist_ok=True);config.write_text("identity:\\n  network-id: standalone\\n  server-id: survival\\nprotocol:\\n  min: 1\\n  max: 1\\nclient:\\n  download-links:\\n    fabric: 'https://fabricmc.net/use/installer/'\\n    forge: 'https://files.minecraftforge.net/net/minecraftforge/forge/index_1.21.11.html'\\n    neoforge: 'https://neoforged.net/'\\n",encoding='utf-8')
'''+prefix[start:]
setup=s[s.index('try:\n wait('):s.index(" capture('prototype-01-consent')")]
setup=setup.replace("cmd=[sys.executable,str(ROOT/'tools/launch-client.py'),'--label',label,'--processors','4']","cmd=[sys.executable,str(ROOT/'tools/launch-client.py'),'--label',label,'--baseline','--processors','4']")
body=r'''
 clientlog=ROOT/('evidence/'+label+'.log');wait(lambda:'Для дополнительных возможностей сервера нужен ExpertBridge' in clientlog.read_text(encoding='utf-8',errors='replace'),15)
 time.sleep(6);capture('01-download-hint');text=clientlog.read_text(encoding='utf-8',errors='replace');assert text.count('Для дополнительных возможностей сервера нужен ExpertBridge')==1;assert 'Fabric' in text and 'Forge' in text and 'NeoForge' in text;result['warning_once']=True;result['three_loader_labels']=True
 probe=subprocess.run(['node',str(ROOT/'tools/chat_probe.cjs')],cwd=ROOT,stdout=(ROOT/'evidence/no-mod-packet-probe.log').open('w'),stderr=subprocess.STDOUT,timeout=35);assert probe.returncode==0;result['packet_urls_and_click_events']=True
 input_key(84)
 for character in '/bridgeexample fallback':u.PostMessageW(hwnd,258,ord(character),0)
 input_key(13);wait(lambda:'fallback example: GRAB' in clientlog.read_text(encoding='utf-8',errors='replace'),8);capture('02-fallback');result['fallback_without_mod']=True;result['status']='PASS'
'''
cleanup=s[s.index('finally:\n if video:'):].replace("'evidence/'+label+'-result.json'","'evidence/no-mod-result.json'")
(root/'tools/no_mod_test.py').write_text(prefix+setup+body+cleanup,encoding='utf-8')
