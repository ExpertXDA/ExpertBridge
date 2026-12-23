'use strict'
// 32 independent Minecraft protocol connections; no rendering claim and no account credentials.
const fs=require('node:fs'),path=require('node:path'),{spawn}=require('node:child_process')
const mc=require('C:/codex-work/expertbridge-protocol-load/node_modules/minecraft-protocol')
const ROOT=path.resolve(__dirname,'..'),LAB='C:/codex-work/expertbridge-network-load',PORT=25636
const sleep=ms=>new Promise(r=>setTimeout(r,ms));const result={scenario:'EB-LOAD-032',status:'FAIL',clients:[],errors:[]}
fs.mkdirSync(LAB,{recursive:true});const source='C:/codex-work/expertbridge-paper-lab'
for(const name of ['cache','libraries','versions'])if(!fs.existsSync(path.join(LAB,name)))fs.cpSync(path.join(source,name),path.join(LAB,name),{recursive:true})
fs.copyFileSync(path.join(source,'paper.jar'),path.join(LAB,'paper.jar'));fs.mkdirSync(path.join(LAB,'plugins'),{recursive:true})
for(const module of ['paper','example']){const folder=path.join(ROOT,module,'build/libs'),jar=fs.readdirSync(folder).find(n=>n.endsWith('.jar')&&!n.endsWith('-sources.jar'));fs.copyFileSync(path.join(folder,jar),path.join(LAB,'plugins',jar))}
fs.writeFileSync(path.join(LAB,'eula.txt'),'eula=true\n');fs.writeFileSync(path.join(LAB,'bukkit.yml'),'settings:\n  connection-throttle: -1\n')
fs.writeFileSync(path.join(LAB,'server.properties'),`server-ip=127.0.0.1\nserver-port=${PORT}\nonline-mode=false\nmax-players=40\nview-distance=2\nsimulation-distance=2\ndifficulty=peaceful\ngamemode=creative\nforce-gamemode=true\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:grass_block","height":1}]}\n`)
const logfile=path.join(ROOT,'evidence/load-32-server.log');fs.writeFileSync(logfile,'');let trace='';const clients=[]
const server=spawn('C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe',['-Xmx1536M','-XX:ActiveProcessorCount=4','-jar','paper.jar','--nogui'],{cwd:LAB,stdio:['pipe','pipe','pipe']})
server.stdout.on('data',b=>{trace+=b.toString();fs.appendFileSync(logfile,b)});server.stderr.on('data',b=>fs.appendFileSync(logfile,b))
function command(c){server.stdin.write(c+'\n')}
async function until(test,ms=90000){let end=Date.now()+ms;while(Date.now()<end){if(test())return;if(server.exitCode!==null)throw Error('Server exited: '+server.exitCode);await sleep(50)}throw Error('Timeout')}
function str(s){const bytes=Buffer.from(s,'utf8'),head=Buffer.alloc(2);head.writeUInt16BE(bytes.length);return Buffer.concat([head,bytes])}
function hello(){const head=Buffer.alloc(5);head[0]=0;head.writeInt32BE(1,1);return Buffer.concat([head,str('1.0.0-dev.1')])}
function frame(type,epoch,revision){const b=Buffer.alloc(type===2?10:17);b[0]=type;b.writeBigInt64BE(epoch,1);if(type===2)b[9]=1;else b.writeBigInt64BE(revision,9);return b}
function input(epoch,seq){const b=Buffer.alloc(17);b[0]=5;b.writeBigInt64BE(epoch,1);b.writeBigInt64BE(BigInt(seq),9);return Buffer.concat([b,str('example:scarf/grab'),Buffer.from([0])])}
function connect(index){return new Promise((resolve,reject)=>{
 const username='BridgeBot'+index,state={username,index,epoch:0n,revision:0n,ready:false,sent:0,consented:false};result.clients.push(state)
 const client=mc.createClient({host:'127.0.0.1',port:PORT,username,auth:'offline',version:'1.21.11',hideErrors:true,profilesFolder:path.join(LAB,'offline-profiles')});clients.push(client)
 const send=data=>client.write('custom_payload',{channel:'expertbridge:main',data})
 client.on('error',e=>{result.errors.push(username+': '+e.message);reject(e)});client.on('kick_disconnect',p=>result.errors.push(username+' kicked '+JSON.stringify(p)))
 client.on('playerJoin',()=>{client.write('custom_payload',{channel:'minecraft:register',data:Buffer.from('expertbridge:main')});command('bridgeexample grant '+username);setTimeout(()=>send(hello()),150)})
 client.on('position',p=>{if(p.teleportId!==undefined)client.write('teleport_confirm',{teleportId:p.teleportId})})
 client.on('custom_payload',packet=>{
  if(packet.channel!=='expertbridge:main')return;const b=packet.data,type=b[0]
  if(type===8){send(hello());return}
  if(type===1){state.epoch=b.readBigInt64BE(1);state.consented=false;return}
  if(type!==3)return
  state.revision=b.readBigInt64BE(9);const count=b.readUInt16BE(18)
  if(!state.consented){state.consented=true;send(frame(2,state.epoch));return}
  send(frame(4,state.epoch,state.revision))
  if(count>0&&!state.ready){state.ready=true;resolve({state,send})}
 })
 setTimeout(()=>{if(!state.ready)reject(Error(username+' handshake timeout'))},30000).unref()
})}
;(async()=>{
 try{
  await until(()=>trace.includes('Done ('));result.serverPid=server.pid;const start=Date.now();const peers=[]
  for(let i=0;i<32;i++){peers.push(await connect(i));await sleep(80)}
  result.simultaneous_ready=peers.length;command('mspt');const before=trace.split('type=PRESS').length-1
  for(let n=0;n<40;n++){for(const peer of peers){peer.send(input(peer.state.epoch,n));peer.state.sent++}await sleep(26)}
  await until(()=>trace.split('type=PRESS').length-1-before===1280,15000);result.accepted_events=1280;result.elapsed_ms=Date.now()-start;command('mspt');await sleep(1000)

  // Attack frames are delivered through real Minecraft connections after the legal rate window expires.
  await sleep(1100);const peer=peers[0];let count=trace.split('type=PRESS').length-1
  peer.send(input(peer.state.epoch,40));await until(()=>trace.split('type=PRESS').length-1===count+1,5000)
  peer.send(input(peer.state.epoch,40));peer.send(input(peer.state.epoch-1n,41))
  const badHead=Buffer.alloc(17);badHead[0]=5;badHead.writeBigInt64BE(peer.state.epoch,1);badHead.writeBigInt64BE(42n,9);peer.send(Buffer.concat([badHead,str('unowned:command/op'),Buffer.from([0])]))
  peer.send(Buffer.alloc(32701));await sleep(300);if(trace.split('type=PRESS').length-1!==count+1)throw Error('Invalid input was accepted')
  peer.send(input(peer.state.epoch,43));await until(()=>trace.split('type=PRESS').length-1===count+2,5000);result.replay_stale_unknown_oversize_rejected=true
  await sleep(1100);count=trace.split('type=PRESS').length-1;for(let seq=50;seq<150;seq++)peer.send(input(peer.state.epoch,seq));await sleep(500);result.rate_limit_accepted=trace.split('type=PRESS').length-1-count;if(result.rate_limit_accepted>40)throw Error('Rate limit exceeded')
  await sleep(1100)
  const heldPeer=peers[31],hold=input(heldPeer.state.epoch,40);hold[hold.length-1]=2;heldPeer.send(hold);await until(()=>trace.includes('type=HOLD_START'),5000)
  await until(()=>trace.includes('type=HOLD_END synthetic=true'),6000);result.watchdog_real_connection=true
  // Start again and abruptly drop TCP; the server must end the hold immediately on quit.
  const heldAgain=input(heldPeer.state.epoch,41);heldAgain[heldAgain.length-1]=2;const ends=trace.split('type=HOLD_END synthetic=true').length-1;heldPeer.send(heldAgain);await sleep(100);heldPeer.state.abruptly_disconnected=true;clients[31].socket.destroy();await until(()=>trace.split('type=HOLD_END synthetic=true').length-1>ends,3000);result.abrupt_disconnect_ends_hold=true
  result.status=result.errors.length?'FAIL':'PASS'

 }catch(e){result.error=e.stack}
 finally{
  for(const client of clients)try{client.end('Laboratory complete')}catch{}
  await sleep(500);command('stop');await new Promise(r=>{if(server.exitCode!==null)return r();server.once('exit',r);setTimeout(r,30000).unref()})
  result.server_exit=server.exitCode
  fs.writeFileSync(path.join(ROOT,'evidence/load-32-result.json'),JSON.stringify(result,(_,v)=>typeof v==='bigint'?v.toString():v,2));console.log(JSON.stringify({status:result.status,ready:result.simultaneous_ready,events:result.accepted_events,error:result.error,errors:result.errors},null,2));process.exitCode=result.status==='PASS'?0:1
 }
})()
