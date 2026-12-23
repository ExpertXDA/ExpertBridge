'use strict'
// Real loopback Minecraft connections with a real Fabric control. No accounts or remote servers.
const fs=require('node:fs'), path=require('node:path'), crypto=require('node:crypto'), {spawn}=require('node:child_process')
const mc=require('C:/codex-work/expertbridge-protocol-load/node_modules/minecraft-protocol')
const root=path.resolve(__dirname,'..'), version=/version\s*=\s*'([^']+)'/.exec(fs.readFileSync(path.join(root,'build.gradle'),'utf8'))[1], label='animation-load-'+Date.now(), port=Number(process.argv[2]||25644)
const customRig=process.argv.includes('--custom-rig')
const profileGpu=process.argv.includes('--profile-gpu')
const lab=path.join('C:/codex-work/expertbridge-animation-lab',label)
const evidence=path.join(root,'evidence','animation-1.3',label)
const prior='C:/codex-work/expertbridge-paper-lab'
const sleep=ms=>new Promise(r=>setTimeout(r,ms))
const result={status:'FAIL',version,bones:customRig?14:7,clients:[],phases:[],jars:{},errors:[]}
const clients=[], control=[]
fs.mkdirSync(path.join(lab,'plugins'),{recursive:true});fs.mkdirSync(evidence,{recursive:true})
for(const name of ['cache','libraries','versions'])fs.cpSync(path.join(prior,name),path.join(lab,name),{recursive:true})
fs.copyFileSync(path.join(prior,'paper.jar'),path.join(lab,'paper.jar'))
for(const [module,file] of [['paper','expertbridge-paper'],['animation-example','expertbridge-animation-example']]){
 const name=file+'-'+version+'.jar', target=path.join(lab,'plugins',name)
 fs.copyFileSync(path.join(root,module,'build','libs',name),target)
 result.jars[name]=crypto.createHash('sha256').update(fs.readFileSync(target)).digest('hex')
}
fs.writeFileSync(path.join(lab,'eula.txt'),'eula=true\n')
fs.writeFileSync(path.join(lab,'bukkit.yml'),'settings:\n  connection-throttle: -1\n')
fs.writeFileSync(path.join(lab,'server.properties'),`server-ip=127.0.0.1\nserver-port=${port}\nonline-mode=false\nmax-players=40\nview-distance=3\nsimulation-distance=3\ngamemode=creative\nforce-gamemode=true\ndifficulty=peaceful\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}]}\n`)
const server=spawn('C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe',
 ['-Xmx2G','-XX:ActiveProcessorCount=4','-Dexpertbridge.lab=true','-jar','paper.jar','--nogui'],{cwd:lab})
let trace='', launcher, graph, graphicalPid
const log=path.join(evidence,'paper.log')
for(const source of [server.stdout,server.stderr])source.on('data',buf=>{trace+=buf.toString();fs.appendFileSync(log,buf)})
const command=line=>server.stdin.write(line+'\n')
async function until(test,ms=90000){
 const deadline=Date.now()+ms
 while(Date.now()<deadline){
  if(test())return
  if(server.exitCode!==null)throw Error('Paper exited '+server.exitCode)
  await sleep(60)
 }
 throw Error('Timeout')
}
function str(value){const bytes=Buffer.from(value),head=Buffer.alloc(2);head.writeUInt16BE(bytes.length);return Buffer.concat([head,bytes])}
function hello(){return Buffer.concat([Buffer.from([0,0,0,0,1]),str(version)])}
function frame(op,epoch,tail){
 const head=Buffer.alloc(9);head[0]=op;head.writeBigInt64BE(epoch,1)
 return Buffer.concat([head,tail])
}
async function connect(index){
 const username='AnimLoad'+index, state={username,epoch:0n,consent:false,active:false,poses:0,plays:0,bytes:0,chunks:0}
 result.clients.push(state)
 const client=mc.createClient({host:'127.0.0.1',port,username,auth:'offline',version:'1.21.11',hideErrors:true,profilesFolder:path.join(lab,'offline-profiles')})
 clients.push(client)
 const send=data=>client.write('custom_payload',{channel:'expertbridge:main',data})
 control[index]={send,state}
 client.on('error',error=>result.errors.push(username+' '+error.message))
 client.on('kick_disconnect',packet=>result.errors.push(username+' kicked '+JSON.stringify(packet)))
 client.on('playerJoin',()=>{client.write('custom_payload',{channel:'minecraft:register',data:Buffer.from('expertbridge:main')});setTimeout(()=>send(hello()),150)})
 client.on('position',packet=>{if(packet.teleportId!==undefined)client.write('teleport_confirm',{teleportId:packet.teleportId})})
 let transfer
 client.on('custom_payload',({channel,data})=>{
  if(channel!=='expertbridge:main')return
  switch(data[0]){
   case 8:send(hello());break
   case 1:state.epoch=data.readBigInt64BE(1);state.consent=false;state.active=false;break
   case 3:
    if(!state.consent){state.consent=true;send(frame(2,state.epoch,Buffer.from([1])));break}
    send(frame(4,state.epoch,data.subarray(9,17)))
    if(!state.active){state.active=true;send(frame(21,state.epoch,Buffer.from([2])))}
    break
   case 22:
    state.bytes+=data.length
    if(data[17]===0)state.poses++
    if(data[17]===1)state.plays++
    if(data[17]!==3)break
    state.chunks++
    const hash=data.subarray(20,84).toString(), size=data.readInt32BE(84), index=data[88]
    if(index===0)transfer={hash,size,parts:[]}
    if(!transfer||transfer.hash!==hash||transfer.parts.length!==index)break
    transfer.parts.push(data.subarray(89))
    if(transfer.parts.length===Math.ceil(size/24576)){
     const asset=Buffer.concat(transfer.parts)
     if(asset.length===size&&crypto.createHash('sha256').update(asset).digest('hex')===hash){
      if(state.blockReady)state.withheld=hash
      else send(frame(23,state.epoch,Buffer.concat([str(hash),Buffer.from([1])])))
     }
     transfer=undefined
    }
    break
  }
 })
 await until(()=>state.active,25000)
}
async function latest(line,pattern){
 const before=[...trace.matchAll(pattern)].length
 command(line)
 await until(()=>[...trace.matchAll(pattern)].length>before,8000)
 return [...trace.matchAll(pattern)].at(-1)[0]
}
async function stats(){
 const line=await latest('expertbridge animation stats',/\{clipBytes=.*?sentBytes=.*?\}/g)
 return Object.fromEntries([...line.matchAll(/(\w+)=(\d+)/g)].map(([,key,value])=>[key,Number(value)]))
}
async function ticks(){
 const line=await latest('bridgeanimation load-metrics',/ANIM_TICKS samples=\d+ p50=[\d.]+ p95=[\d.]+ p99=[\d.]+/g)
 return Object.fromEntries([...line.matchAll(/(\w+)=([\d.]+)/g)].map(([,key,value])=>[key,Number(value)]))
}
async function animationTicks(){
 const line=await latest('expertbridge animation metrics',/ANIMATION_TICK_NS \{[^\r\n]+\}/g)
 return Object.fromEntries([...line.matchAll(/(\w+)=(\d+)/g)].map(([,key,value])=>[key,Number(value)]))
}
async function launchGraphical(){
 const profile=label+'-fabric', game=path.join('C:/codex-work/expertbridge-clients',profile), cfg=path.join(game,'config','expertbridge')
 fs.mkdirSync(cfg,{recursive:true})
 const token=Buffer.from(`127.0.0.1:${port}\0standalone`).toString('base64url')
 fs.writeFileSync(path.join(cfg,'profiles.properties'),`schema=1\ntrust.${token}=true\n`)
 fs.writeFileSync(path.join(game,'options.txt'),'onboardAccessibility:false\nlang:en_us\ntutorialStep:none\nrenderDistance:3\nmaxFps:60\npauseOnLostFocus:false\n')
 const fabricRoot=path.join(require('node:os').homedir(),'.gradle','caches','modules-2','files-2.1','net.fabricmc.fabric-api','fabric-api','0.141.6+1.21.11')
 const fabricApi=fs.readdirSync(fabricRoot,{recursive:true}).map(p=>path.join(fabricRoot,p)).find(p=>p.endsWith('fabric-api-0.141.6+1.21.11.jar'))
 const jarName='expertbridge-'+version+'-fabric.jar', pin=path.join(lab,jarName)
 fs.copyFileSync(path.join(root,'fabric','build','libs',jarName),pin)
 const command=[path.join(root,'tools','launch-client.py'),'--label',profile,'--username','AnimGraph','--port',String(port),
   '--processors','2','--heap','1G','--bridge-version',version,'--bridge-jar',pin,'--extra-mod',fabricApi]
 if(profileGpu){
  const labName='expertbridge-lab-'+version+'-fabric.jar', labPin=path.join(lab,labName)
  fs.copyFileSync(path.join(root,'lab-fabric','build','libs',labName),labPin)
  result.jars[labName]=crypto.createHash('sha256').update(fs.readFileSync(labPin)).digest('hex')
  command.push('--extra-mod',labPin)
 }
 launcher=spawn('python',command,{cwd:root})
 launcher.stderr.on('data',b=>fs.appendFileSync(path.join(evidence,'launcher.log'),b))
 launcher.stdout.on('data',b=>fs.appendFileSync(path.join(evidence,'launcher.log'),b))
 const info=path.join(root,'evidence',profile+'-process.json')
 await until(()=>fs.existsSync(info),60000)
 graph=JSON.parse(fs.readFileSync(info));graph.profile=profile;graph.game=game;graphicalPid=graph.pid
 result.graphical=graph
 await until(()=>trace.includes('AnimGraph joined the game'),90000)
 if(profileGpu)fs.writeFileSync(path.join(game,'animation-lab-input.txt'),'gpu true\n')
}
function clientRows(prefix){
 const frameLog=path.join(root,'evidence',graph.profile+'.log')
 if(!fs.existsSync(frameLog))return []
 return fs.readFileSync(frameLog,'utf8').split(/\r?\n/).filter(line=>line.includes(prefix))
  .map(line=>Object.fromEntries([...line.matchAll(/(\w+)=(\d+)/g)].map(([,key,value])=>[key,Number(value)])))
}
const gpuFrames=()=>clientRows('ANIMATION_GPU_FRAME')
async function staticBaseline(){
 await ticks()
 await animationTicks()
 const started=gpuFrames().length
 await until(()=>gpuFrames().length>=started+2,35000)
 return {timing:await ticks(),animationTickNs:await animationTicks(),gpuFrameNs:gpuFrames().at(-1)}
}
async function sample(mode,count,baseline){
 const metrics=()=>clientRows('ANIMATION_FRAME_TIME')
  .filter(line=>line.active===count && (customRig ? line.sampled_models : line.sampled_targets)>0)
 const before=await stats()
 const counts=result.clients.map(peer=>({bytes:peer.bytes,poses:peer.poses,plays:peer.plays}))
 await ticks()
 if(profileGpu)await animationTicks()
 const started=Date.now()
 const metricStart=metrics().length
 const gpuStart=profileGpu?gpuFrames().length:0
 await until(()=>metrics().length>=metricStart+2 && (!profileGpu || gpuFrames().length>=gpuStart+2),35000)
 const duration=Date.now()-started
 const timing=await ticks(), after=await stats()
 const extra=profileGpu?{animationTickNs:await animationTicks(),gpuFrameNs:gpuFrames().at(-1),baseline}:{}
 const viewers=result.clients.map((peer,i)=>({username:peer.username,bytes:peer.bytes-counts[i].bytes,poses:peer.poses-counts[i].poses,plays:peer.plays-counts[i].plays}))
 result.phases.push({mode,count,duration,timing,frameMetrics:metrics().at(-1),before,after,viewers,...extra,
  totalProtocolBytes:viewers.reduce((sum,peer)=>sum+peer.bytes,0)})
 if(mode==='pose' && viewers.some(peer=>peer.poses===0))throw Error('One or more protocol viewers did not receive stream frames')
 if(mode==='clip' && viewers.some(peer=>peer.poses!==0))throw Error('Clip mode sent a bone frame')
}
;(async()=>{
 try{
  await until(()=>trace.includes('Done ('))
  for(let index=0;index<30;index+=3)await Promise.all([connect(index),connect(index+1),connect(index+2)])
  await launchGraphical()
  command('tp @a 0 -60 0 0 0')
  await sleep(1200)
  await until(()=>trace.includes('AnimGraph joined the game'))
  command('bridgeanimation setup AnimGraph')
  await until(()=>trace.includes('setup OK (6 targets)'))
  control[0].state.blockReady=true
  command('bridgeanimation scene AnimLoad0')
  await until(()=>control[0].state.withheld)
  const prep=await latest('bridgeanimation scene-state',/ANIM_SCENE (?:PREPARING|RUNNING|VIEWER_TIMEOUT)/g)
  if(!prep.endsWith('PREPARING'))throw Error('Missing ACK failed to keep the scene in readiness')
  await sleep(5200)
  const expired=await latest('bridgeanimation scene-state',/ANIM_SCENE (?:PREPARING|RUNNING|VIEWER_TIMEOUT)/g)
  if(!expired.endsWith('VIEWER_TIMEOUT') || (await stats()).layers!==0)throw Error('Scene did not clean up on readiness timeout')
  result.readiness={heldFrom:control[0].state.username,prep,expired}
  control[0].state.blockReady=false
  control[0].send(frame(23,control[0].state.epoch,Buffer.concat([str(control[0].state.withheld),Buffer.from([1])])))

  const before=await stats()
  const attacker=control[0]
  const bogus=Buffer.alloc(20)
  bogus[0]=22;bogus.writeBigInt64BE(attacker.state.epoch,1);bogus.writeBigInt64BE(1n,9)
  attacker.send(bogus)
  attacker.send(frame(23,attacker.state.epoch-1n,Buffer.concat([str('0'.repeat(64)),Buffer.from([1])])))
  await sleep(350)
  const after=await stats()
  if(after.layers!==before.layers || after.targets!==before.targets || after.viewers!==31)
   throw Error('Unexpected state mutation from client animation frames')
  result.unsolicitedPoseRejected={before,after}
  command('bridgeanimation clear')
  const counts=[1,8,32,64]
  for(const count of counts){
   command('bridgeanimation '+(customRig?'load-rig':'load')+' AnimLoad0 '+count)
   await until(()=>trace.includes((customRig?'load-rig':'load')+' OK ('+count+' targets)'))
   await sleep(500)
   const baseline=profileGpu?await staticBaseline():undefined
   command('bridgeanimation pose')
   await sleep(800)
   await sample('pose',count,baseline)
   if(count===32){
    await new Promise((resolve,reject)=>{
     const p=spawn('python',[path.join(root,'tools','capture-client.py'),'--pid',String(graphicalPid),
       '--game-dir',graph.game,'--out',path.join(evidence,'fabric-32.png')],{cwd:root})
     p.once('exit',code=>code===0?resolve():reject(Error('Graphical capture exited '+code)))
    })
   }
   command('bridgeanimation clip')
   await sleep(1100)
   await sample('clip',count,baseline)
   command('bridgeanimation clear')
   await sleep(350)
  }
  const warmBaseline=await stats()
  const observed=[]
  const previewLog=path.join(root,'evidence',graph.profile+'.log')
  const clientPreviews=()=>[...fs.readFileSync(previewLog,'utf8').matchAll(
   /ANIMATION_PREVIEW_CLOSE total=(\d+) windows=(\d+) layers=(\d+) retained_asset_bytes=(\d+)/g)]
   .map(([,cycles,windows,layers,assetBytes])=>({cycles:+cycles,windows:+windows,layers:+layers,assetBytes:+assetBytes}))
  for(let index=0;index<100;index++){
   await latest('bridgeanimation preview AnimGraph',/ANIM_PREVIEW_READY [0-9a-f-]+/g)
   command('bridgeanimation preview-pose AnimGraph')
   await sleep(120)
   command('bridgeanimation preview-close AnimGraph')
   if((index+1)%20===0){
    const state=await stats()
    if(state.layers!==0 || state.targets!==0)throw Error('Preview left a server layer or target open')
    observed.push({cycle:index+1,targets:state.targets,layers:state.layers})
   }
  }
  await until(()=>clientPreviews().some(row=>row.cycles>=100),12000)
  const clientClosed=clientPreviews()
  if(clientClosed.some(row=>row.windows!==0 || row.layers!==0))throw Error('Closed preview retained client runtime layers')
  result.previewCycles={count:100,warmBaseline,observed,clientClosed}
  result.status=result.errors.length?'FAIL':'MEASURED'
 }catch(error){result.error=error.stack;console.error(error)}
 finally{
  for(const client of clients)try{client.end('Laboratory complete')}catch{}
  if(graphicalPid)spawn('taskkill',['/F','/PID',String(graphicalPid)],{windowsHide:true})
  if(launcher&&launcher.exitCode===null)launcher.kill()
  if(graph){
   const file=path.join(root,'evidence',graph.profile+'.log')
   if(fs.existsSync(file))fs.copyFileSync(file,path.join(evidence,'fabric.log'))
  }
  if(server.exitCode===null){
   command('stop')
   await new Promise(resolve=>{server.once('exit',resolve);setTimeout(resolve,20000).unref()})
  }
  fs.writeFileSync(path.join(evidence,'result.json'),JSON.stringify(result,(_,v)=>typeof v==='bigint'?v.toString():v,2))
  console.log(evidence)
  process.exitCode=result.status==='MEASURED'?0:1
 }
})()
