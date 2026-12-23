from pathlib import Path
p=Path('tools/protocol_load.cjs');s=p.read_text(encoding='utf-8')
s=s.replace("result.status=result.errors.length?'FAIL':'PASS'",r'''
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
''')
p.write_text(s,encoding='utf-8')
p=Path('tools/install_protocol_lab.py');s=p.read_text(encoding='utf-8').replace("'minecraft-protocol']","'minecraft-protocol@1.68.0']");p.write_text(s,encoding='utf-8')
