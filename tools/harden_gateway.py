from pathlib import Path
p=Path('core/src/main/java/dev/expertbridge/core/InternalWire.java');s=p.read_text().replace('INPUT=2,STATE=3;','INPUT=2,STATE=3,CHALLENGE=4;').replace('if(kind>3)','if(kind>4)');p.write_text(s)
p=Path('core/src/main/java/dev/expertbridge/core/RemoteApi.java');s=p.read_text().replace('long sent,received=-1,epoch;','long sent,received=-1,epoch,inputSequence;Set<ActionId> holds=new HashSet<>();')
s=s.replace('private final Map<UUID,UUID> syncTokens=new HashMap<>();','private final Map<UUID,UUID> syncTokens=new HashMap<>();private final Map<UUID,UUID> challenges=new HashMap<>();private final Map<UUID,Long> lastChallenges=new HashMap<>();')
s=s.replace('public void join(UUID p){check();quit(p);}','public void join(UUID p){check();quit(p);challenges.put(p,UUID.randomUUID());challenge(p);}')
s=s.replace('var old=peers.remove(p);syncTokens.remove(p);available.remove(p);if(old!=null)', 'var old=peers.remove(p);syncTokens.remove(p);challenges.remove(p);lastChallenges.remove(p);available.remove(p);if(old!=null){for(var id:List.copyOf(old.holds))endLocal(p,old,id);}if(old!=null)')
s=s.replace('if(f.sequence()!=0||f.payload().length!=0||f.token().equals(syncTokens.get(carrier)))return;', 'if(f.sequence()!=0||f.payload().length!=16||peers.containsKey(carrier))return;var nonce=challenges.get(carrier);if(nonce==null||!java.nio.ByteBuffer.wrap(f.payload()).getLong(0).equals(nonce.getMostSignificantBits()))return;')
# Primitive comparison, and both halves are mandatory.
s=s.replace('!java.nio.ByteBuffer.wrap(f.payload()).getLong(0).equals(nonce.getMostSignificantBits())','(java.nio.ByteBuffer.wrap(f.payload()).getLong(0)!=nonce.getMostSignificantBits()||java.nio.ByteBuffer.wrap(f.payload()).getLong(8)!=nonce.getLeastSignificantBits())')
s=s.replace('var event=new InputEvent(carrier,input.action()', 'peer.epoch=input.epoch();peer.inputSequence=input.sequence();if(input.type()==EventType.HOLD_START&&!peer.holds.add(input.action()))return;if(input.type()==EventType.HOLD_END&&!peer.holds.remove(input.action()))return;\n   var event=new InputEvent(carrier,input.action()')
s=s.replace('private void safe(Runnable task)', '''private void endLocal(UUID p,Peer peer,ActionId id){if(peer.holds.remove(id)){var event=new InputEvent(p,id,EventType.HOLD_END,peer.epoch,peer.inputSequence,true);for(var listener:List.copyOf(inputs))safe(()->listener.accept(event));}}
 public void tick(){check();long now=System.nanoTime()/1_000_000;for(var p:List.copyOf(challenges.keySet()))if(!peers.containsKey(p)&&now-lastChallenges.getOrDefault(p,0L)>=1000)challenge(p);}
 private void challenge(UUID p){UUID token=challenges.get(p);if(token==null)return;lastChallenges.put(p,System.nanoTime()/1_000_000);sender.accept(p,wire.encode(new InternalWire.Frame(InternalWire.CHALLENGE,p,token,0,new byte[0])));}
 private void safe(Runnable task)''')
s=s.replace('public void unregister(ActionId id){check();actions.remove(id);','public void unregister(ActionId id){check();for(var e:peers.entrySet())endLocal(e.getKey(),e.getValue(),id);actions.remove(id);')
s=s.replace('}else set.remove(id);snapshot(p);','}else{var peer=peers.get(p);if(peer!=null)endLocal(p,peer,id);set.remove(id);}snapshot(p);')
# Bound split without first constructing an oversized frame.
s=s.replace('if(Wire.encode(new Wire.Manifest(0,0,first,test,List.of())).length>30000)', 'if(batch.stream().mapToInt(row->Wire.encode(new Wire.Manifest(0,0,false,List.of(row),List.of())).length-24).sum()+Wire.encode(new Wire.Manifest(0,0,false,List.of(a),List.of())).length>30000)')
p.write_text(s)
p=Path('velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java');s=p.read_text().replace('String backend;UUID token=', 'String backend;UUID challenge;UUID token=')
s=s.replace('sendBackend(player.getUniqueId(),peer,InternalWire.SYNC,new byte[0]);','')
old='if(!frame.player().equals(player)||!frame.token().equals(peer.token)||frame.sequence()<=peer.received||frame.kind()!=InternalWire.MANIFEST)return;'
new='''if(!frame.player().equals(player))return;
 if(frame.kind()==InternalWire.CHALLENGE){if(frame.sequence()!=0||frame.payload().length!=0)return;if(peer.challenge!=null&&!peer.challenge.equals(frame.token()))return;peer.challenge=frame.token();byte[] nonce=java.nio.ByteBuffer.allocate(16).putLong(peer.challenge.getMostSignificantBits()).putLong(peer.challenge.getLeastSignificantBits()).array();sendBackend(player,peer,InternalWire.SYNC,nonce);return;}
 if(!frame.token().equals(peer.token)||frame.sequence()<=peer.received||frame.kind()!=InternalWire.MANIFEST)return;'''
s=s.replace(old,new)
p.write_text(s)
p=Path('paper/src/main/java/dev/expertbridge/paper/BridgePlugin.java');s=p.read_text().replace('if(bridge!=null)getServer().getScheduler().runTaskTimer(this,bridge::tick,1,1);','getServer().getScheduler().runTaskTimer(this,()->{if(bridge!=null)bridge.tick();else remote.tick();},1,1);');p.write_text(s)
p=Path('tools/build.ps1');s=p.read_text().replace("'fabric','neoforge'","'fabric','neoforge','velocity'");p.write_text(s)
