const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto'),{spawn}=require('node:child_process');
const mc=require('C:/codex-work/expertbridge-protocol-load/node_modules/minecraft-protocol');
const bridge=path.resolve(__dirname,'..'),magic=path.resolve(bridge,'../../ExpertMagic');
const resumeFile=process.argv.find(value=>value.startsWith('--resume='))?.slice(9);
const candidateOnly=process.argv.includes('--candidate-only');
const pinnedCandidate=process.argv.find(value=>value.startsWith('--candidate-jar='))?.slice(16);
const stamp=Date.now(),out=resumeFile?path.dirname(resumeFile):path.join(bridge,'evidence','casting-visuals-1.3.0-dev.12','transport-'+stamp);
fs.mkdirSync(out,{recursive:true});
const java='C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe';
const delay=ms=>new Promise(resolve=>setTimeout(resolve,ms));
const str=value=>{const b=Buffer.from(value),n=Buffer.alloc(2);n.writeUInt16BE(b.length);return Buffer.concat([n,b])};
const framed=(op,epoch,tail=Buffer.alloc(0))=>{const head=Buffer.alloc(9);head[0]=op;head.writeBigInt64BE(epoch,1);return Buffer.concat([head,tail])};
const digest=file=>crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');
const report=resumeFile?JSON.parse(fs.readFileSync(resumeFile,'utf8')):{status:'RUNNING',scope:'Real loopback Paper and Minecraft protocol peers. Transport/MSPT only: no renderer, GPU readiness or frame-time proof. One ordinary active channel per mage; no production changes.',port:[25662,25663],sampleMillis:2400,repeats:3,modes:[]};
const save=()=>fs.writeFileSync(path.join(out,'result.json'),JSON.stringify(report,(_,v)=>typeof v==='bigint'?v.toString():v,2));
async function mode(baseline){
 const version=baseline?'1.3.0-dev.11':'1.3.0-dev.12',port=baseline?25662:25663,name=baseline?'baseline':'candidate';
 const lab=path.join('C:/codex-work','magic-casting-transport-'+name+'-'+stamp);fs.mkdirSync(path.join(lab,'plugins'),{recursive:true});
 const prior='C:/codex-work/erp-lab-20261025';for(const folder of ['cache','libraries','versions'])fs.cpSync(path.join(prior,folder),path.join(lab,folder),{recursive:true});fs.copyFileSync(path.join(prior,'paper.jar'),path.join(lab,'paper.jar'));
 const magicJar=baseline?'C:/codex-work/magic-casting-baseline-20261105/magic/build/libs/ExpertMagic-4.6.0-dev.36.jar':(pinnedCandidate||path.join(magic,'build/libs/ExpertMagic-4.7.0-dev.1.jar'));
 const probeRoot=fs.readdirSync('C:/codex-work').filter(n=>n.startsWith('magic-casting-candidate-')).map(n=>path.join('C:/codex-work',n,'plugins','MagicCastProbe.jar')).filter(p=>fs.existsSync(p)).at(-1);
 const jars=[magicJar,path.join(bridge,'paper/build/libs','expertbridge-paper-'+version+'.jar'),probeRoot,path.join(bridge,'animation-example/build/libs/expertbridge-animation-example-1.3.0-dev.12.jar')];
 const data={name,version,lab,artifacts:{},scenarios:[],errors:[]};report.modes.push(data);
 for(const jar of jars){fs.copyFileSync(jar,path.join(lab,'plugins',path.basename(jar)));data.artifacts[path.basename(jar)]=digest(jar)}
 fs.writeFileSync(path.join(lab,'eula.txt'),'eula=true\n');fs.writeFileSync(path.join(lab,'bukkit.yml'),'settings:\n  connection-throttle: -1\n');
 fs.writeFileSync(path.join(lab,'server.properties'),`server-ip=127.0.0.1\nserver-port=${port}\nonline-mode=false\nmax-players=64\nview-distance=3\nsimulation-distance=3\nnetwork-compression-threshold=-1\ngamemode=creative\nforce-gamemode=true\ndifficulty=peaceful\nspawn-protection=0\nlevel-seed=74600017\nlevel-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},{"block":"minecraft:grass_block","height":1}]}\n`);
 const server=spawn(java,['-Xmx2G','-XX:ActiveProcessorCount=4','-Dexpertmagic.castProbe=true','-Dexpertbridge.lab=true','-jar','paper.jar','--nogui'],{cwd:lab,windowsHide:true});let trace='';
 for(const stream of [server.stdout,server.stderr])stream.on('data',b=>{trace+=b.toString();fs.appendFileSync(path.join(out,name+'-paper.log'),b)});
 const peers=[];const command=line=>server.stdin.write(line+'\n');
 async function until(test,timeout=60000){const end=Date.now()+timeout;while(Date.now()<end){if(test())return;if(server.exitCode!==null)throw Error('Paper exited '+server.exitCode);await delay(40)}throw Error('Wait timed out')}
 async function probe(line){const start=trace.length;command('magiccastprobe '+line);await until(()=>trace.slice(start).includes('CAST_PROBE_OK '+line)||trace.slice(start).includes('CAST_PROBE_ERROR '+line),15000);if(trace.slice(start).includes('CAST_PROBE_ERROR'))throw Error('Probe rejected '+line+' '+trace.slice(start).slice(-1000));}
 async function metrics(){const start=trace.length;command('bridgeanimation load-metrics');await until(()=>/ANIM_TICKS samples=\d+/.test(trace.slice(start)),5000);const row=/ANIM_TICKS samples=(\d+) p50=([\d.]+) p95=([\d.]+) p99=([\d.]+)/.exec(trace.slice(start));return {samples:+row[1],p50:+row[2],p95:+row[3],p99:+row[4]}}
 async function connect(username,viewer){
  const state={username,viewer,active:!viewer,consent:false,epoch:0n,raw:{},visualBytes:0,animationBytes:0,bridgeBytes:0,bridgePackets:0,readyAcks:0,poseFrames:0,clipStarts:0,resourceBytes:{},definitionBytes:{}};
  const client=mc.createClient({host:'127.0.0.1',port,username,auth:'offline',version:'1.21.11',hideErrors:true,profilesFolder:path.join(lab,'offline-profiles')});const peer={client,state};peers.push(peer);
  const send=b=>client.write('custom_payload',{channel:'expertbridge:main',data:b});const hello=()=>send(Buffer.concat([Buffer.from([0,0,0,0,1]),str(version)]));
  client.on('error',e=>data.errors.push(username+': '+e.message));client.on('kick_disconnect',p=>data.errors.push(username+': kicked '+JSON.stringify(p)));
  client.on('position',p=>{if(p.teleportId!==undefined)client.write('teleport_confirm',{teleportId:p.teleportId})});
  client.on('raw',(buffer,meta)=>{state.raw[meta.name]=(state.raw[meta.name]||0)+buffer.length});
  client.on('playerJoin',()=>{state.joined=true;if(viewer){client.write('custom_payload',{channel:'minecraft:register',data:Buffer.from('expertbridge:main')});setTimeout(hello,150)}});
  let transfer;
  client.on('custom_payload',({channel,data:b})=>{if(!viewer||channel!=='expertbridge:main')return;state.bridgeBytes+=b.length;state.bridgePackets++;
   switch(b[0]){
    case 8:hello();break;
    case 1:state.epoch=b.readBigInt64BE(1);state.consent=false;state.active=false;break;
    case 3:if(!state.consent){state.consent=true;send(framed(2,state.epoch,Buffer.from([1])));break}send(framed(4,state.epoch,b.subarray(9,17)));if(!state.active){state.active=true;send(framed(21,state.epoch,Buffer.from([3])));const v=Buffer.alloc(4);v.writeInt32BE(baseline?6:7);send(framed(10,state.epoch,v))}break;
    case 11:{state.visualBytes+=b.length;const p=b.subarray(3);if(p[25]===8||p[25]===0){const n=p.readUInt16BE(26),id=p.subarray(28,28+n).toString();const counts=p[25]===8?state.resourceBytes:state.definitionBytes;counts[id]=(counts[id]||0)+b.length;}if(p[25]===13){let at=26;const read=()=>{const n=p.readUInt16BE(at);at+=2;const s=p.subarray(at,at+n).toString();at+=n;return s};const asset=read(),hash=read(),request=p.subarray(at,at+8);send(framed(25,state.epoch,Buffer.concat([str(asset),str(hash),request,Buffer.from([1])])));state.readyAcks++;}break;}
    case 22:state.animationBytes+=b.length;if(b[17]===0)state.poseFrames++;if(b[17]===1)state.clipStarts++;if(b[17]===3){const hash=b.subarray(20,84).toString(),size=b.readInt32BE(84),index=b[88];if(index===0)transfer={hash,size,parts:[]};if(!transfer||transfer.hash!==hash||transfer.parts.length!==index)break;transfer.parts.push(b.subarray(89));if(transfer.parts.length===Math.ceil(size/24576)){const asset=Buffer.concat(transfer.parts);if(asset.length===size&&crypto.createHash('sha256').update(asset).digest('hex')===hash)send(framed(23,state.epoch,Buffer.concat([str(hash),Buffer.from([1])])));transfer=undefined;}}break;
   }
  });
  await until(()=>state.joined&&state.active,25000);return peer;
 }
 function snapshot(watchers){return watchers.map(p=>({name:p.state.username,bridgeBytes:p.state.bridgeBytes,bridgePackets:p.state.bridgePackets,visualBytes:p.state.visualBytes,animationBytes:p.state.animationBytes,raw:{...p.state.raw},readyAcks:p.state.readyAcks,poseFrames:p.state.poseFrames,clipStarts:p.state.clipStarts,resourceBytes:{...p.state.resourceBytes},definitionBytes:{...p.state.definitionBytes}}))}
 function delta(a,b){return b.map((row,i)=>({name:row.name,bridgeBytes:row.bridgeBytes-a[i].bridgeBytes,bridgePackets:row.bridgePackets-a[i].bridgePackets,visualBytes:row.visualBytes-a[i].visualBytes,animationBytes:row.animationBytes-a[i].animationBytes,readyAcks:row.readyAcks-a[i].readyAcks,poseFrames:row.poseFrames-a[i].poseFrames,clipStarts:row.clipStarts-a[i].clipStarts,resourceBytes:Object.fromEntries(Object.entries(row.resourceBytes).map(([key,value])=>[key,value-(a[i].resourceBytes[key]||0)])),definitionBytes:Object.fromEntries(Object.entries(row.definitionBytes).map(([key,value])=>[key,value-(a[i].definitionBytes[key]||0)])),raw:Object.fromEntries(Object.entries(row.raw).map(([key,value])=>[key,value-(a[i].raw[key]||0)]))}))}
 try{
  await until(()=>trace.includes('ExpertMagic ready.'),180000);command('gamerule advance_time false');command('time set noon');command('weather clear');
  for(const count of [1,5,20])for(const viewers of [1,10,30]){
   const casters=[],watchers=[];
   for(let i=0;i<count;i++)casters.push(await connect('CTMage'+i,false));
   for(let i=0;i<viewers;i++)watchers.push(await connect('CTView'+i,true));
   for(let i=0;i<count;i++)command(`tp CTMage${i} ${i*.65} -60 0 0 0`);for(let i=0;i<viewers;i++)command(`tp CTView${i} ${i%5} -60 ${4+Math.floor(i/5)*.3} 180 0`);
   await delay(1400);
   for(let repeat=0;repeat<3;repeat++){
    for(const caster of casters)await probe('fixture '+caster.state.username+' ordinary');
    const coldStart=snapshot(watchers);
    for(const caster of casters)await probe('word '+caster.state.username+' text Ignis');
    await delay(1200);const warmStart=snapshot(watchers);await metrics();const started=Date.now();await delay(2400);const warmEnd=snapshot(watchers);const mspt=await metrics();
    for(const caster of casters)await probe('cancel '+caster.state.username);await delay(250);
    data.scenarios.push({mages:count,bridgeWatchers:viewers,repeat:repeat+1,elapsedMillis:Date.now()-started-250,startup:delta(coldStart,warmStart),warm:delta(warmStart,warmEnd),stop:delta(warmEnd,snapshot(watchers)),mspt});save();
   }
   for(const peer of [...casters,...watchers])peer.client.end('Transport sample complete');await delay(900);
   console.log(name,count,viewers,'complete');
  }
  data.status=data.errors.length?'MEASURED_WITH_PEER_ERRORS':'MEASURED';
 }finally{
  for(const peer of peers)try{peer.client.end('Owned transport benchmark ended')}catch{}
  if(server.exitCode===null){command('stop');await Promise.race([new Promise(resolve=>server.once('exit',resolve)),delay(30000)]);}
  if(server.exitCode===null)server.kill();data.serverExit=server.exitCode;save();
 }
}
(async()=>{try{if(!candidateOnly)await mode(true);await mode(false);report.status='MEASURED';}catch(e){report.status='FAILED';report.error=e.stack;}save();console.log(out);process.exitCode=report.status==='MEASURED'?0:1;})();
