exec(open(__file__.replace('create_gateway.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
put('core/src/main/java/dev/expertbridge/core/InternalWire.java',r'''
package dev.expertbridge.core;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
/** Authenticated proxy/backend envelope. A fresh random token per backend connection plus monotonic sequence rejects replay. */
public final class InternalWire {
 public static final String CHANNEL="expertbridge:internal";
 public static final int SYNC=0,MANIFEST=1,INPUT=2,STATE=3;
 public record Frame(int kind,UUID player,UUID token,long sequence,byte[] payload) {public Frame {payload=payload.clone();}public byte[] payload(){return payload.clone();}}
 private final byte[] key;private final String backend;
 public InternalWire(String base64Key,String backend){key=Base64.getDecoder().decode(base64Key);if(key.length<32||key.length>64||backend.isBlank()||backend.length()>128)throw new IllegalArgumentException("Require 32..64 byte shared secret and backend ID");this.backend=backend;}
 public byte[] encode(Frame f){try{var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);out.writeByte(1);out.writeByte(f.kind);out.writeLong(f.player.getMostSignificantBits());out.writeLong(f.player.getLeastSignificantBits());out.writeLong(f.token.getMostSignificantBits());out.writeLong(f.token.getLeastSignificantBits());out.writeLong(f.sequence);out.write(f.payload);out.flush();byte[] body=bytes.toByteArray();if(body.length+32>Wire.MAX_BYTES)throw new IllegalArgumentException("Internal frame too large");bytes.write(mac(body));return bytes.toByteArray();}catch(IOException e){throw new UncheckedIOException(e);}}
 public Frame decode(byte[] bytes){if(bytes.length<74||bytes.length>Wire.MAX_BYTES)throw new IllegalArgumentException("Invalid internal length");byte[] body=Arrays.copyOf(bytes,bytes.length-32);if(!MessageDigest.isEqual(mac(body),Arrays.copyOfRange(bytes,bytes.length-32,bytes.length)))throw new IllegalArgumentException("Internal authentication failed");try{var in=new DataInputStream(new ByteArrayInputStream(body));if(in.readUnsignedByte()!=1)throw new IllegalArgumentException("Internal version");int kind=in.readUnsignedByte();if(kind>3)throw new IllegalArgumentException("Internal kind");var p=new UUID(in.readLong(),in.readLong());var token=new UUID(in.readLong(),in.readLong());long seq=in.readLong();if(seq<0)throw new IllegalArgumentException("Internal sequence");return new Frame(kind,p,token,seq,in.readAllBytes());}catch(IOException e){throw new IllegalArgumentException(e);}}
 private byte[] mac(byte[] body){try{Mac m=Mac.getInstance("HmacSHA256");m.init(new SecretKeySpec(key,"HmacSHA256"));m.update(backend.getBytes(StandardCharsets.UTF_8));m.update((byte)0);return m.doFinal(body);}catch(GeneralSecurityException e){throw new IllegalStateException(e);}}
}
''')
put('core/src/main/java/dev/expertbridge/core/RemoteApi.java',r'''
package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** Backend API in explicit proxy mode. Calls/listeners are confined to the platform server thread. */
public final class RemoteApi implements ExpertBridgeApi {
 private static final class Peer {UUID token;long sent,received=-1,epoch;ClientState state=ClientState.UNKNOWN;Peer(UUID t){token=t;}}
 private final Thread thread=Thread.currentThread();private final String backend;private final InternalWire wire;private final BiConsumer<UUID,byte[]> sender;
 private final Map<ActionId,ActionDefinition> actions=new TreeMap<>();private final Map<UUID,Set<ActionId>> available=new HashMap<>();private final Map<UUID,Peer> peers=new HashMap<>();private final Map<UUID,UUID> syncTokens=new HashMap<>();
 private final List<Consumer<InputEvent>> inputs=new ArrayList<>();private final List<Consumer<SessionEvent>> sessions=new ArrayList<>();private final Consumer<RuntimeException> errors;
 public RemoteApi(String backend,String secret,BiConsumer<UUID,byte[]> sender,Consumer<RuntimeException> errors){this.backend=backend;wire=new InternalWire(secret,backend);this.sender=sender;this.errors=errors;}
 private void check(){if(Thread.currentThread()!=thread)throw new IllegalStateException("ExpertBridge backend API requires server thread");}
 public void join(UUID p){check();quit(p);}
 public void quit(UUID p){check();var old=peers.remove(p);syncTokens.remove(p);available.remove(p);if(old!=null)for(var l:List.copyOf(sessions))safe(()->l.accept(new SessionEvent(p,ClientState.UNKNOWN,old.epoch,backend)));}
 public void receive(UUID carrier,byte[] bytes){check();final InternalWire.Frame f;try{f=wire.decode(bytes);}catch(IllegalArgumentException e){return;}if(!f.player().equals(carrier))return;
  if(f.kind()==InternalWire.SYNC){if(f.sequence()!=0||f.payload().length!=0||f.token().equals(syncTokens.get(carrier)))return;syncTokens.put(carrier,f.token());peers.put(carrier,new Peer(f.token()));snapshot(carrier);return;}
  var peer=peers.get(carrier);if(peer==null||!peer.token.equals(f.token())||f.sequence()<=peer.received)return;peer.received=f.sequence();
  if(f.kind()==InternalWire.INPUT){if(f.payload().length<2)return;boolean synthetic=f.payload()[0]==1;byte[] body=Arrays.copyOfRange(f.payload(),1,f.payload().length);final Wire.Packet decoded;try{decoded=Wire.decode(body);}catch(IllegalArgumentException e){return;}if(!(decoded instanceof Wire.Input input))return;
   // Proxy authenticated this event; backend still enforces currently available action.
   var def=actions.get(input.action());if(def==null||!def.events().contains(input.type())||(!synthetic&&!available.getOrDefault(carrier,Set.of()).contains(input.action())))return;
   var event=new InputEvent(carrier,input.action(),input.type(),input.epoch(),input.sequence(),synthetic);for(var l:List.copyOf(inputs))safe(()->l.accept(event));
  }else if(f.kind()==InternalWire.STATE&&f.payload().length==9){try{var in=new java.io.DataInputStream(new java.io.ByteArrayInputStream(f.payload()));int ordinal=in.readUnsignedByte();if(ordinal>=ClientState.values().length)return;peer.state=ClientState.values()[ordinal];peer.epoch=in.readLong();for(var l:List.copyOf(sessions))safe(()->l.accept(new SessionEvent(carrier,peer.state,peer.epoch,backend)));}catch(java.io.IOException e){throw new java.io.UncheckedIOException(e);}}
 }
 private void safe(Runnable task){try{task.run();}catch(RuntimeException e){errors.accept(e);}}
 private void snapshot(UUID p){var peer=peers.get(p);if(peer==null)return;var rows=available.getOrDefault(p,Set.of()).stream().map(actions::get).filter(Objects::nonNull).toList();var batch=new ArrayList<ActionDefinition>();boolean first=true;
  for(var a:rows){var test=new ArrayList<>(batch);test.add(a);if(Wire.encode(new Wire.Manifest(0,0,first,test,List.of())).length>30000){sendManifest(p,peer,first,batch);first=false;batch.clear();}batch.add(a);}sendManifest(p,peer,first,batch);
 }
 private void sendManifest(UUID p,Peer peer,boolean first,List<ActionDefinition> batch){sender.accept(p,wire.encode(new InternalWire.Frame(InternalWire.MANIFEST,p,peer.token,++peer.sent,Wire.encode(new Wire.Manifest(0,peer.sent,first,batch,List.of())))));}
 public void register(ActionDefinition a){check();if(actions.putIfAbsent(a.id(),a)!=null)throw new IllegalArgumentException("Already registered: "+a.id());}
 public void update(ActionDefinition a){check();if(!actions.containsKey(a.id()))throw new IllegalArgumentException("Unknown action");actions.put(a.id(),a);for(var p:peers.keySet())if(available.getOrDefault(p,Set.of()).contains(a.id()))snapshot(p);}
 public void unregister(ActionId id){check();actions.remove(id);for(var v:available.values())v.remove(id);for(var p:peers.keySet())snapshot(p);}
 public void availability(UUID p,ActionId id,boolean value){check();if(!actions.containsKey(id))throw new IllegalArgumentException("Unknown action");var set=available.computeIfAbsent(p,k->new HashSet<>());if(value){if(set.size()>=128&&!set.contains(id))throw new IllegalStateException("Action limit");set.add(id);}else set.remove(id);snapshot(p);}
 public ClientState state(UUID p){check();var peer=peers.get(p);return peer==null?ClientState.UNKNOWN:peer.state;}
 public Set<EventType> capabilities(UUID p){return state(p)==ClientState.ACTIVE?Set.of(EventType.values()):Set.of();}
 public boolean fallbackRequired(UUID p){return state(p)!=ClientState.ACTIVE;}
 public AutoCloseable onInput(Consumer<InputEvent> l){check();inputs.add(l);return ()->{check();inputs.remove(l);};}
 public AutoCloseable onSession(Consumer<SessionEvent> l){check();sessions.add(l);return ()->{check();sessions.remove(l);};}
}
''')
# Backend identity and warning history are per network session on the proxy.
p=ROOT/'core/src/main/java/dev/expertbridge/core/BridgeServer.java';s=p.read_text().replace('boolean consent;ClientState','boolean consent,warned;String backend;ClientState')
s=s.replace('public void connect(UUID player){thread();disconnect(player);var s=new Session();','public void connect(UUID player){connect(player,backend);}\n public void connect(UUID player,String backendId){thread();disconnect(player);var s=new Session();s.backend=backendId;')
s=s.replace('new Wire.Welcome(s.epoch,network,backend)','new Wire.Welcome(s.epoch,network,s.backend)').replace('s.epoch,backend))','s.epoch,s.backend))')
s=s.replace('public void disconnect(UUID player)',r'''public void switchBackend(UUID player,String backendId){thread();var s=sessions.get(player);if(s==null){connect(player,backendId);return;}resetHolds(player,s);var available=availability.get(player);if(available!=null)available.removeIf(id->actions.get(id)==null||actions.get(id).scope()==Scope.BACKEND);s.visible.clear();s.backend=backendId;s.epoch=++epochCounter;s.seq=-1;s.revision=0;s.ack=-1;s.state=ClientState.UNKNOWN;s.consent=false;s.joined=clock.getAsLong();s.lastProbe=0;changed(player,s);transport.send(player,Wire.encode(new Wire.Probe()));}
 public void disconnect(UUID player)''')
s=s.replace('transport.warn(player,s.state);','warn(player,s);').replace('transport.warn(p,s.state);','warn(p,s);')
s=s.replace('private void changed(UUID p,Session s)', 'private void warn(UUID p,Session s){if(!s.warned){s.warned=true;transport.warn(p,s.state);}}\n private void changed(UUID p,Session s)')
p.write_text(s)
