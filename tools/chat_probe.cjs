const fs=require('node:fs'),path=require('node:path'),mc=require('C:/codex-work/expertbridge-protocol-load/node_modules/minecraft-protocol')
const root=path.resolve(__dirname,'..'),packets=[],result={scenario:'EB-NO-MOD-PACKETS',status:'FAIL'}
const client=mc.createClient({host:'127.0.0.1',port:25606,username:'LinkProbe',auth:'offline',version:'1.21.11',clientSettings:{locale:'ru_ru'},profilesFolder:'C:/codex-work/expertbridge-protocol-load/offline-chat'})
const urls=['https://fabricmc.net/use/installer/','https://files.minecraftforge.net/net/minecraftforge/forge/index_1.21.11.html','https://neoforged.net/']
client.on('system_chat',p=>packets.push(p));client.on('error',e=>result.error=e.message)
client.on('playerJoin',()=>setTimeout(()=>{
 const text=JSON.stringify(packets,(_,v)=>typeof v==='bigint'?v.toString():v);result.https_links_present=urls.every(u=>text.includes(u));result.click_events_present=text.includes('open_url');result.warning_once=(text.match(/Для дополнительных возможностей сервера нужен ExpertBridge/g)||[]).length===1;result.status=result.https_links_present&&result.click_events_present&&result.warning_once?'PASS':'FAIL';fs.writeFileSync(path.join(root,'evidence/no-mod-chat-packets.json'),JSON.stringify({result,packets},(_,v)=>typeof v==='bigint'?v.toString():v,2));client.end('Probe complete');console.log(result);process.exitCode=result.status==='PASS'?0:1
},12000))
setTimeout(()=>{if(client.socket&&!client.socket.destroyed)client.socket.destroy();if(!fs.existsSync(path.join(root,'evidence/no-mod-chat-packets.json'))){result.error='timeout';fs.writeFileSync(path.join(root,'evidence/no-mod-chat-packets.json'),JSON.stringify({result,packets},(_,v)=>typeof v==='bigint'?v.toString():v,2));process.exitCode=1}},25000).unref()
