import pathlib
ROOT=pathlib.Path(__file__).resolve().parents[1]
def put(path,text):
 p=ROOT/path;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(text.strip()+'\n',encoding='utf-8')
put('api/build.gradle',"base { archivesName='expertbridge-api' }")
put('core/build.gradle',"dependencies { api project(':api') }\nbase { archivesName='expertbridge-core' }")
put('paper/build.gradle',"""repositories { maven { url='https://hub.spigotmc.org/nexus/content/repositories/snapshots/' } }
dependencies { implementation project(':core'); compileOnly 'org.spigotmc:spigot-api:1.21.11-R0.1-SNAPSHOT' }
base { archivesName='expertbridge-paper' }
jar { from project(':api').sourceSets.main.output; from project(':core').sourceSets.main.output }
""")
put('example/build.gradle',"""repositories { maven { url='https://hub.spigotmc.org/nexus/content/repositories/snapshots/' } }
dependencies { compileOnly project(':api'); compileOnly 'org.spigotmc:spigot-api:1.21.11-R0.1-SNAPSHOT' }
base { archivesName='expertbridge-example' }
""")
put('fabric/build.gradle',"""plugins { id 'fabric-loom' }
base { archivesName='expertbridge' }
dependencies {
 minecraft 'com.mojang:minecraft:1.21.11'
 mappings loom.officialMojangMappings()
 modImplementation 'net.fabricmc:fabric-loader:0.19.2'
 modImplementation 'net.fabricmc.fabric-api:fabric-api:0.141.6+1.21.11'
 implementation project(':core'); include project(':core'); include project(':api')
}
sourceSets.main.java.srcDir '../minecraft-common/src/main/java'
sourceSets.main.resources.srcDir '../minecraft-common/src/main/resources'
loom { runs { client { client(); runDir '../run/fabric' }; server { server(); runDir '../run/fabric-server' } } }
tasks.named('remapJar') { archiveClassifier='fabric' }
""")
put('neoforge/build.gradle',"""plugins { id 'net.neoforged.moddev' }
base { archivesName='expertbridge' }
neoForge { version='21.11.48'; runs { client { client(); gameDirectory=file('../run/neoforge') }; server { server(); gameDirectory=file('../run/neoforge-server') } }; mods { expertbridge { sourceSet sourceSets.main } } }
dependencies { implementation project(':core') }
sourceSets.main.java.srcDir '../minecraft-common/src/main/java'
sourceSets.main.resources.srcDir '../minecraft-common/src/main/resources'
jar { archiveClassifier='neoforge'; from project(':api').sourceSets.main.output; from project(':core').sourceSets.main.output }
""")
put('api/src/main/java/dev/expertbridge/api/ActionId.java',r'''
package dev.expertbridge.api;
import java.util.Objects;
public record ActionId(String value) implements Comparable<ActionId> {
 public ActionId { Objects.requireNonNull(value); if(value.length()>128 || !value.matches("[a-z0-9_.-]+:[a-z0-9/._-]+")) throw new IllegalArgumentException("Invalid ActionId: "+value); }
 public int compareTo(ActionId other){return value.compareTo(other.value);}
 @Override public String toString(){return value;}
}
''')
put('api/src/main/java/dev/expertbridge/api/EventType.java','package dev.expertbridge.api;\npublic enum EventType { PRESS, RELEASE, HOLD_START, HOLD_END, DOUBLE_PRESS, CHORD }')
put('api/src/main/java/dev/expertbridge/api/Scope.java','package dev.expertbridge.api;\npublic enum Scope { BACKEND, NETWORK }')
put('api/src/main/java/dev/expertbridge/api/ClientState.java','package dev.expertbridge.api;\npublic enum ClientState { UNKNOWN, NEGOTIATING, CONSENT_PENDING, ACTIVE, DENIED, INCOMPATIBLE, OUTDATED, NOT_DETECTED }')
put('api/src/main/java/dev/expertbridge/api/ActionDefinition.java',r'''
package dev.expertbridge.api;
import java.util.*;
public record ActionDefinition(ActionId id, String category, String name, String description, Set<EventType> events, List<Integer> recommendedKeys, Scope scope) {
 public ActionDefinition {
  Objects.requireNonNull(id); Objects.requireNonNull(scope);
  category=check(category,96);name=check(name,160);description=check(description,512);
  events=Set.copyOf(events); recommendedKeys=List.copyOf(recommendedKeys);
  if(events.isEmpty() || recommendedKeys.size()>4 || recommendedKeys.stream().distinct().count()!=recommendedKeys.size() || recommendedKeys.stream().anyMatch(k->!validKey(k)))throw new IllegalArgumentException("Invalid action events/keys");
 }
 private static String check(String s,int max){Objects.requireNonNull(s);if(s.isBlank()||s.length()>max||s.chars().anyMatch(c->c<32))throw new IllegalArgumentException("Invalid action text");return s;}
 // Positive GLFW key codes; mouse buttons are -1..-8. No character text is transported.
 public static boolean validKey(int key){return (key>=32&&key<=348)||(key>=-8&&key<=-1);}
}
''')
put('api/src/main/java/dev/expertbridge/api/InputEvent.java',r'''
package dev.expertbridge.api;
import java.util.UUID;
public record InputEvent(UUID player, ActionId action, EventType type, long epoch, long sequence, boolean synthetic) {}
''')
put('api/src/main/java/dev/expertbridge/api/ExpertBridgeApi.java',r'''
package dev.expertbridge.api;
import java.util.*;
import java.util.function.Consumer;
/** API 1.0.0. All methods and listeners run on the platform server thread.
 * Subscribers must close their registrations on disable. Never call Bukkit/MC from worker threads. */
public interface ExpertBridgeApi {
 void register(ActionDefinition action);
 void update(ActionDefinition action);
 void unregister(ActionId id);
 void availability(UUID player, ActionId id, boolean available);
 ClientState state(UUID player);
 Set<EventType> capabilities(UUID player);
 boolean fallbackRequired(UUID player);
 AutoCloseable onInput(Consumer<InputEvent> listener);
 AutoCloseable onSession(Consumer<SessionEvent> listener);
 record SessionEvent(UUID player, ClientState state, long epoch, String backend) {}
}
''')
put('core/src/main/java/dev/expertbridge/core/Wire.java',r'''
package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
/** Bounded binary v1. One frame per plugin/custom payload; no commands or key/text stream. */
public final class Wire {
 public static final String CHANNEL="expertbridge:main";
 public static final int PROTOCOL=1, MAX_BYTES=32700, MAX_ACTIONS=128;
 public sealed interface Packet permits Hello,Welcome,Consent,Manifest,Ack,Input,Reset {}
 public record Hello(int protocol,String version) implements Packet {}
 public record Welcome(long epoch,String network,String server) implements Packet {}
 public record Consent(long epoch,boolean allowed) implements Packet {}
 public record Manifest(long epoch,long revision,boolean snapshot,List<ActionDefinition> upserts,List<ActionId> removes) implements Packet { public Manifest { upserts=List.copyOf(upserts);removes=List.copyOf(removes); } }
 public record Ack(long epoch,long revision) implements Packet {}
 public record Input(long epoch,long sequence,ActionId action,EventType type) implements Packet {}
 public record Reset(long epoch) implements Packet {}
 public static byte[] encode(Packet packet) {
  try {
   var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
   if(packet instanceof Hello p){out.writeByte(0);out.writeInt(p.protocol);str(out,p.version,64);}
   else if(packet instanceof Welcome p){out.writeByte(1);out.writeLong(p.epoch);str(out,p.network,128);str(out,p.server,128);}
   else if(packet instanceof Consent p){out.writeByte(2);out.writeLong(p.epoch);out.writeBoolean(p.allowed);}
   else if(packet instanceof Manifest p){out.writeByte(3);out.writeLong(p.epoch);out.writeLong(p.revision);out.writeBoolean(p.snapshot);count(out,p.upserts.size());for(var a:p.upserts)action(out,a);count(out,p.removes.size());for(var id:p.removes)str(out,id.value(),128);}
   else if(packet instanceof Ack p){out.writeByte(4);out.writeLong(p.epoch);out.writeLong(p.revision);}
   else if(packet instanceof Input p){out.writeByte(5);out.writeLong(p.epoch);out.writeLong(p.sequence);str(out,p.action.value(),128);out.writeByte(p.type.ordinal());}
   else if(packet instanceof Reset p){out.writeByte(6);out.writeLong(p.epoch);}
   out.flush();if(bytes.size()>MAX_BYTES)throw new IllegalArgumentException("Oversized frame");return bytes.toByteArray();
  }catch(IOException e){throw new UncheckedIOException(e);}
 }
 public static Packet decode(byte[] bytes) {
  if(bytes.length>MAX_BYTES)throw new IllegalArgumentException("Oversized frame");
  try {
   var in=new DataInputStream(new ByteArrayInputStream(bytes));
   Packet p=switch(in.readUnsignedByte()) {
    case 0->new Hello(in.readInt(),str(in,64));
    case 1->new Welcome(in.readLong(),str(in,128),str(in,128));
    case 2->new Consent(in.readLong(),bool(in));
    case 3->{long e=in.readLong(),r=in.readLong();boolean snap=bool(in);int n=count(in);var list=new ArrayList<ActionDefinition>();for(int i=0;i<n;i++)list.add(action(in));n=count(in);var remove=new ArrayList<ActionId>();for(int i=0;i<n;i++)remove.add(new ActionId(str(in,128)));if(list.stream().map(ActionDefinition::id).distinct().count()!=list.size()||new HashSet<>(remove).size()!=remove.size()||list.stream().anyMatch(a->remove.contains(a.id())))throw new IllegalArgumentException("Duplicate manifest ID");yield new Manifest(e,r,snap,list,remove);}
    case 4->new Ack(in.readLong(),in.readLong());
    case 5->new Input(in.readLong(),in.readLong(),new ActionId(str(in,128)),event(in.readUnsignedByte()));
    case 6->new Reset(in.readLong());
    default->throw new IllegalArgumentException("Unknown frame");
   };if(in.available()!=0)throw new IllegalArgumentException("Trailing frame bytes");return p;
  }catch(IOException|IndexOutOfBoundsException e){throw new IllegalArgumentException("Malformed frame",e);}
 }
 private static boolean bool(DataInputStream in)throws IOException {int b=in.readUnsignedByte();if(b>1)throw new IllegalArgumentException("Invalid boolean");return b==1;}
 private static EventType event(int ordinal){if(ordinal>=EventType.values().length)throw new IllegalArgumentException("Unknown event");return EventType.values()[ordinal];}
 private static void action(DataOutputStream out,ActionDefinition a)throws IOException {
  str(out,a.id().value(),128);str(out,a.category(),96);str(out,a.name(),160);str(out,a.description(),512);int bits=0;for(var t:a.events())bits|=1<<t.ordinal();out.writeByte(bits);out.writeByte(a.recommendedKeys().size());for(int k:a.recommendedKeys())out.writeInt(k);out.writeByte(a.scope().ordinal());
 }
 private static ActionDefinition action(DataInputStream in)throws IOException {
  var id=new ActionId(str(in,128));var cat=str(in,96);var name=str(in,160);var desc=str(in,512);int bits=in.readUnsignedByte();if(bits==0||(bits&~63)!=0)throw new IllegalArgumentException("Unknown capability");var events=EnumSet.noneOf(EventType.class);for(var t:EventType.values())if((bits&(1<<t.ordinal()))!=0)events.add(t);
  int n=in.readUnsignedByte();if(n>4)throw new IllegalArgumentException("Too many keys");var keys=new ArrayList<Integer>();for(int i=0;i<n;i++)keys.add(in.readInt());int scope=in.readUnsignedByte();if(scope>1)throw new IllegalArgumentException("Unknown scope");return new ActionDefinition(id,cat,name,desc,events,keys,Scope.values()[scope]);
 }
 private static int count(DataInputStream in)throws IOException {int n=in.readUnsignedShort();if(n>MAX_ACTIONS)throw new IllegalArgumentException("Too many actions");return n;}
 private static void count(DataOutputStream out,int n)throws IOException {if(n>MAX_ACTIONS)throw new IllegalArgumentException("Too many actions");out.writeShort(n);}
 private static void str(DataOutputStream out,String s,int max)throws IOException {if(s.length()>max)throw new IllegalArgumentException("String too long");byte[] b=s.getBytes(StandardCharsets.UTF_8);out.writeShort(b.length);out.write(b);}
 private static String str(DataInputStream in,int max)throws IOException {int n=in.readUnsignedShort();if(n>max*4)throw new IllegalArgumentException("String too long");byte[] b=in.readNBytes(n);if(b.length!=n)throw new EOFException();String s=new String(b,StandardCharsets.UTF_8);if(s.length()>max||!Arrays.equals(b,s.getBytes(StandardCharsets.UTF_8)))throw new IllegalArgumentException("Invalid UTF-8");return s;}
}
''')
put('core/src/main/java/dev/expertbridge/core/BridgeServer.java',r'''
package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** Confined to the owning platform thread. Transport UUID comes from authenticated connection, never a packet. */
public final class BridgeServer implements ExpertBridgeApi {
 public interface Transport { void send(UUID player,byte[] data); void warn(UUID player,ClientState state); }
 private static final class Session {
  long epoch,seq=-1,revision,ack=-1,joined,rateWindow;int rate,frames;ClientState state=ClientState.UNKNOWN;
  final Map<ActionId,Long> holds=new HashMap<>();final Set<ActionId> visible=new HashSet<>();
 }
 private final Map<ActionId,ActionDefinition> actions=new TreeMap<>();
 private final Map<UUID,Set<ActionId>> availability=new HashMap<>();
 private final Map<UUID,Session> sessions=new HashMap<>();
 private final List<Consumer<InputEvent>> inputs=new ArrayList<>();private final List<Consumer<SessionEvent>> changes=new ArrayList<>();
 private final String network,backend,minimum;private final Transport transport;private final LongSupplier clock;private final Thread owner=Thread.currentThread();
 private final int maxActions,rateLimit;private final long timeout;private long epochCounter=new java.security.SecureRandom().nextLong()&Long.MAX_VALUE;
 private final Consumer<RuntimeException> errors;
 public BridgeServer(String network,String backend,String minimum,int maxActions,int rateLimit,long timeout,Transport transport,LongSupplier clock,Consumer<RuntimeException> errors){
  if(network.isBlank()||backend.isBlank()||network.length()>128||backend.length()>128||maxActions<1||maxActions>128||rateLimit<1||rateLimit>1000||timeout<100||timeout>60000)throw new IllegalArgumentException("Invalid bridge configuration");
  this.network=network;this.backend=backend;this.minimum=minimum;this.maxActions=maxActions;this.rateLimit=rateLimit;this.timeout=timeout;this.transport=transport;this.clock=clock;this.errors=errors;
 }
 private void thread(){if(Thread.currentThread()!=owner)throw new IllegalStateException("ExpertBridge API must run on the owning server thread");}
 public void connect(UUID player){thread();disconnect(player);var s=new Session();s.epoch=++epochCounter;s.joined=s.rateWindow=clock.getAsLong();sessions.put(player,s);changed(player,s);}
 public void disconnect(UUID player){thread();var s=sessions.remove(player);if(s!=null){resetHolds(player,s);s.state=ClientState.UNKNOWN;changed(player,s);}availability.remove(player);}
 public void receive(UUID player,byte[] data){thread();var s=sessions.get(player);if(s==null)return;long now=clock.getAsLong();if(now-s.rateWindow>=1000){s.rateWindow=now;s.rate=0;s.frames=0;}if(++s.frames>rateLimit*3)return;
  final Wire.Packet packet;try{packet=Wire.decode(data);}catch(IllegalArgumentException e){return;}
  if(packet instanceof Wire.Hello p){
   if(s.state!=ClientState.UNKNOWN&&s.state!=ClientState.NOT_DETECTED)return;
   if(p.protocol()!=Wire.PROTOCOL){s.state=ClientState.INCOMPATIBLE;changed(player,s);transport.warn(player,s.state);return;}
   if(!compatible(p.version(),minimum)){s.state=ClientState.OUTDATED;changed(player,s);transport.warn(player,s.state);return;}
   s.state=ClientState.CONSENT_PENDING;transport.send(player,Wire.encode(new Wire.Welcome(s.epoch,network,backend)));manifest(player,s,true);changed(player,s);
  } else if(packet instanceof Wire.Consent p && p.epoch()==s.epoch){
   if(!p.allowed()){resetHolds(player,s);s.state=ClientState.DENIED;changed(player,s);}
   else if(s.state==ClientState.CONSENT_PENDING||s.state==ClientState.DENIED){s.state=ClientState.CONSENT_PENDING;manifest(player,s,true);changed(player,s);}
  } else if(packet instanceof Wire.Ack p && p.epoch()==s.epoch && p.revision()==s.revision && s.state==ClientState.CONSENT_PENDING){s.ack=p.revision();s.state=ClientState.ACTIVE;changed(player,s);}
  else if(packet instanceof Wire.Ack p && p.epoch()==s.epoch && p.revision()==s.revision && s.state==ClientState.ACTIVE){s.ack=p.revision();}
  else if(packet instanceof Wire.Reset p && p.epoch()==s.epoch){resetHolds(player,s);}
  else if(packet instanceof Wire.Input p){
   if(s.state!=ClientState.ACTIVE||p.epoch()!=s.epoch||p.sequence()<=s.seq||p.sequence()<0||s.ack!=s.revision)return;
   s.seq=p.sequence();if(++s.rate>rateLimit)return;
   var a=actions.get(p.action());if(a==null||!s.visible.contains(p.action())||!a.events().contains(p.type()))return;
   if(p.type()==EventType.HOLD_START){if(s.holds.containsKey(p.action()))return;s.holds.put(p.action(),now);}
   if(p.type()==EventType.HOLD_END&&s.holds.remove(p.action())==null)return;
   emit(new InputEvent(player,p.action(),p.type(),s.epoch,p.sequence(),false));
  }
 }
 private static boolean compatible(String actual,String minimum){try{String[] a=actual.split("[-+]",2)[0].split("\\."),b=minimum.split("[-+]",2)[0].split("\\.");if(a.length!=3||b.length!=3||Integer.parseInt(a[0])!=Integer.parseInt(b[0]))return false;for(int i=0;i<3;i++){int d=Integer.compare(Integer.parseInt(a[i]),Integer.parseInt(b[i]));if(d!=0)return d>0;}return true;}catch(RuntimeException e){return false;}}
 private void changed(UUID p,Session s){for(var listener:List.copyOf(changes))try{listener.accept(new SessionEvent(p,s.state,s.epoch,backend));}catch(RuntimeException e){errors.accept(e);}}
 private void emit(InputEvent e){for(var listener:List.copyOf(inputs))try{listener.accept(e);}catch(RuntimeException ex){errors.accept(ex);}}
 private void resetHolds(UUID p,Session s){for(var id:List.copyOf(s.holds.keySet()))end(p,s,id);}
 private void end(UUID p,Session s,ActionId id){if(s.holds.remove(id)!=null)emit(new InputEvent(p,id,EventType.HOLD_END,s.epoch,s.seq,true));}
 public void tick(){thread();long now=clock.getAsLong();for(var entry:List.copyOf(sessions.entrySet())){var p=entry.getKey();var s=entry.getValue();if(s.state==ClientState.UNKNOWN&&now-s.joined>=timeout){s.state=ClientState.NOT_DETECTED;changed(p,s);transport.warn(p,s.state);}for(var id:List.copyOf(s.holds.keySet()))if(now-s.holds.get(id)>=3000)end(p,s,id);}}
 private void manifest(UUID player,Session s,boolean snapshot){
  if(s.state!=ClientState.ACTIVE&&s.state!=ClientState.CONSENT_PENDING)return;
  var next=new TreeSet<ActionId>(availability.getOrDefault(player,Set.of()));next.retainAll(actions.keySet());
  if(next.size()>maxActions)throw new IllegalStateException("Action limit exceeded");
  var remove=s.visible.stream().filter(id->!next.contains(id)).toList();for(var id:remove)end(player,s,id);
  // Upsert only changed definitions via update(); availability sends newly granted actions.
  var upserts=next.stream().filter(id->snapshot||!s.visible.contains(id)).map(actions::get).toList();
  sendManifest(player,s,snapshot,upserts,remove);s.visible.clear();s.visible.addAll(next);
 }
 private void sendManifest(UUID player,Session s,boolean snapshot,List<ActionDefinition> upserts,List<ActionId> removes){
  if(!snapshot&&upserts.isEmpty()&&removes.isEmpty())return;
  // Spigot limits outgoing payload to 32766 bytes. Split manifests into bounded ordered revisions.
  var batch=new ArrayList<ActionDefinition>();boolean first=true;
  for(var a:upserts){var candidate=new ArrayList<>(batch);candidate.add(a);try{Wire.encode(new Wire.Manifest(s.epoch,s.revision+1,snapshot&&first,candidate,first?removes:List.of()));batch=candidate;}catch(IllegalArgumentException ex){if(batch.isEmpty())throw ex;transport.send(player,Wire.encode(new Wire.Manifest(s.epoch,++s.revision,snapshot&&first,batch,first?removes:List.of())));first=false;batch=new ArrayList<>();batch.add(a);}}
  transport.send(player,Wire.encode(new Wire.Manifest(s.epoch,++s.revision,snapshot&&first,batch,first?removes:List.of())));
 }
 @Override public void register(ActionDefinition a){thread();if(actions.putIfAbsent(a.id(),a)!=null)throw new IllegalArgumentException("Action already owned: "+a.id());}
 @Override public void update(ActionDefinition a){thread();if(!actions.containsKey(a.id()))throw new IllegalArgumentException("Unknown action");actions.put(a.id(),a);for(var e:sessions.entrySet())if(e.getValue().visible.contains(a.id())){end(e.getKey(),e.getValue(),a.id());sendManifest(e.getKey(),e.getValue(),false,List.of(a),List.of());}}
 @Override public void unregister(ActionId id){thread();actions.remove(id);for(var available:availability.values())available.remove(id);for(var e:sessions.entrySet())manifest(e.getKey(),e.getValue(),false);}
 @Override public void availability(UUID p,ActionId id,boolean value){thread();if(!actions.containsKey(id))throw new IllegalArgumentException("Unregistered action: "+id);var set=availability.computeIfAbsent(p,k->new HashSet<>());if(value){if(!set.contains(id)&&set.size()>=maxActions)throw new IllegalStateException("Action limit exceeded");set.add(id);}else set.remove(id);var s=sessions.get(p);if(s!=null)manifest(p,s,false);}
 @Override public ClientState state(UUID p){thread();var s=sessions.get(p);return s==null?ClientState.UNKNOWN:s.state;}
 @Override public Set<EventType> capabilities(UUID p){return state(p)==ClientState.ACTIVE?Set.of(EventType.values()):Set.of();}
 @Override public boolean fallbackRequired(UUID p){return state(p)!=ClientState.ACTIVE;}
 @Override public AutoCloseable onInput(Consumer<InputEvent> l){thread();inputs.add(Objects.requireNonNull(l));return ()->{thread();inputs.remove(l);};}
 @Override public AutoCloseable onSession(Consumer<SessionEvent> l){thread();changes.add(Objects.requireNonNull(l));return ()->{thread();changes.remove(l);};}
}
''')
