exec(open(__file__.replace('create_client.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
put('core/src/main/java/dev/expertbridge/core/Profiles.java',r'''
package dev.expertbridge.core;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.io.*;
import java.util.*;
import dev.expertbridge.api.*;
/** Immutable-copy mutations; atomic replace with forced temporary file. Schema 1 is never overwritten on unsupported schema. */
public final class Profiles {
 private final Path path;private Properties values=new Properties();
 public Profiles(Path path)throws IOException {this.path=path;if(Files.exists(path)){try(var in=Files.newInputStream(path)){values.load(in);}String schema=values.getProperty("schema","0");if(!Set.of("0","1").contains(schema))throw new IOException("Unsupported ExpertBridge profile schema: "+schema);}values.setProperty("schema","1");}
 private static String key(String... parts){return Base64.getUrlEncoder().withoutPadding().encodeToString(String.join("\0",parts).getBytes(java.nio.charset.StandardCharsets.UTF_8));}
 public synchronized boolean trusted(String origin,String network){return "true".equals(values.getProperty("trust."+key(origin,network)));}
 public void trust(String origin,String network,boolean allowed)throws IOException {change("trust."+key(origin,network),Boolean.toString(allowed));}
 private String slot(String origin,String network,String server,ActionDefinition a){return key(origin,network,a.scope()==Scope.NETWORK?"network":"backend:"+server,a.id().value());}
 public synchronized List<Integer> binding(String origin,String network,String server,ActionDefinition a){String s=values.getProperty("bind."+slot(origin,network,server,a));if(s==null)return a.recommendedKeys();if(s.isEmpty())return List.of();try{var keys=Arrays.stream(s.split(",")).map(Integer::parseInt).toList();return keys.size()<=4&&keys.stream().allMatch(ActionDefinition::validKey)?keys:a.recommendedKeys();}catch(RuntimeException e){return a.recommendedKeys();}}
 public void bind(String origin,String network,String server,ActionDefinition a,List<Integer> keys)throws IOException {if(keys.size()>4||keys.stream().distinct().count()!=keys.size()||!keys.stream().allMatch(ActionDefinition::validKey))throw new IllegalArgumentException("Invalid binding");change("bind."+slot(origin,network,server,a),String.join(",",keys.stream().map(Object::toString).toList()));}
 public synchronized boolean hidden(String origin,String network,String server,ActionDefinition a){return Boolean.parseBoolean(values.getProperty("hide."+slot(origin,network,server,a),"false"));}
 public void hide(String o,String n,String s,ActionDefinition a,boolean hidden)throws IOException {change("hide."+slot(o,n,s,a),Boolean.toString(hidden));}
 public void reset(String o,String n,String s,ActionDefinition a)throws IOException {change("bind."+slot(o,n,s,a),null);}
 private synchronized void change(String key,String value)throws IOException {
  var next=new Properties();next.putAll(values);if(value==null)next.remove(key);else next.setProperty(key,value);
  Path parent=path.toAbsolutePath().getParent();Files.createDirectories(parent);Path temp=Files.createTempFile(parent,"expertbridge-",".tmp");
  try{try(var out=Files.newOutputStream(temp)){next.store(out,"ExpertBridge local profiles; no entered text or account credentials");}try(var channel=FileChannel.open(temp,StandardOpenOption.WRITE)){channel.force(true);}Files.move(temp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);values=next;}finally{Files.deleteIfExists(temp);}
 }
}
''')
put('core/src/main/java/dev/expertbridge/core/InputEngine.java',r'''
package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;
/** Clock is monotonic milliseconds. Chords consume their constituent single actions for that press cycle. */
public final class InputEngine {
 public record Bound(ActionDefinition action,List<Integer> keys) {public Bound {keys=List.copyOf(keys);}}
 private static final class Press {long at;boolean hold;Press(long at){this.at=at;}}
 private final Map<ActionId,Bound> bindings=new TreeMap<>();private final Set<Integer> down=new HashSet<>();
 private final Map<ActionId,Press> pressed=new HashMap<>();private final Map<ActionId,Long> taps=new HashMap<>();private final Set<ActionId> suppressed=new HashSet<>();
 private final BiConsumer<ActionId,EventType> sink;private final long doubleMs,holdMs;
 public InputEngine(long doubleMs,long holdMs,BiConsumer<ActionId,EventType> sink){if(doubleMs<1||holdMs<1)throw new IllegalArgumentException();this.doubleMs=doubleMs;this.holdMs=holdMs;this.sink=sink;}
 public void configure(Collection<Bound> next){reset();bindings.clear();for(var b:next)if(!b.keys.isEmpty())bindings.put(b.action.id(),b);}
 private void emit(Bound b,EventType t){if(b.action.events().contains(t))sink.accept(b.action.id(),t);}
 public void key(int key,int action,long now){
  if(action==2)return; // GLFW_REPEAT does not create another press.
  if(action==0){down.remove(key);for(var id:List.copyOf(pressed.keySet())){var b=bindings.get(id);if(b.keys.contains(key)){var p=pressed.remove(id);if(p.hold)emit(b,EventType.HOLD_END);emit(b,EventType.RELEASE);}}suppressed.removeIf(id->bindings.get(id).keys.contains(key));return;}
  if(action!=1||!down.add(key))return;
  var matches=bindings.values().stream().filter(b->b.keys.contains(key)&&down.containsAll(b.keys)).sorted(Comparator.<Bound>comparingInt(b->b.keys.size()).reversed().thenComparing(b->b.action.id())).toList();
  var consumed=new HashSet<Integer>();
  for(var b:matches){var id=b.action.id();if(suppressed.contains(id)||pressed.containsKey(id)||b.keys.stream().anyMatch(consumed::contains))continue;
   if(b.keys.size()>1){for(var active:List.copyOf(pressed.keySet())){var old=bindings.get(active);if(old.keys.size()<b.keys.size()&&b.keys.containsAll(old.keys)){var p=pressed.remove(active);if(p.hold)emit(old,EventType.HOLD_END);emit(old,EventType.RELEASE);suppressed.add(active);}}emit(b,EventType.CHORD);consumed.addAll(b.keys);}
   else emit(b,EventType.PRESS);
   var previous=taps.remove(id);if(previous!=null&&now-previous<=doubleMs){emit(b,EventType.DOUBLE_PRESS);}else taps.put(id,now);
   pressed.put(id,new Press(now));
  }
 }
 public void tick(long now){for(var entry:List.copyOf(pressed.entrySet())){var p=entry.getValue();if(!p.hold&&now-p.at>=holdMs){p.hold=true;emit(bindings.get(entry.getKey()),EventType.HOLD_START);}}taps.entrySet().removeIf(e->now-e.getValue()>doubleMs);}
 public void reset(){for(var entry:List.copyOf(pressed.entrySet())){var b=bindings.get(entry.getKey());if(entry.getValue().hold)emit(b,EventType.HOLD_END);emit(b,EventType.RELEASE);}pressed.clear();down.clear();taps.clear();suppressed.clear();}
 public Set<ActionId> held(){var result=new HashSet<ActionId>();for(var entry:pressed.entrySet())if(entry.getValue().hold&&bindings.get(entry.getKey()).action.events().contains(EventType.HOLD_START))result.add(entry.getKey());return result;}
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/client/ClientBridge.java',r'''
package dev.expertbridge.client;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import java.util.*;
import java.util.function.Consumer;
import java.nio.file.*;
import java.util.concurrent.*;
public final class ClientBridge {
 public static final Map<ActionId,ActionDefinition> actions=new TreeMap<>();
 public static String network="",server="",origin="";public static ClientState state=ClientState.UNKNOWN;
 private static Consumer<byte[]> sender;private static long epoch,seq,revision=-1;private static boolean allowed;
 private static Profiles profiles;private static String error="";
 private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"ExpertBridge profiles");t.setDaemon(true);return t;});
 private static final InputEngine input=new InputEngine(250,300,(id,type)->{if(allowed&&state==ClientState.ACTIVE)send(new Wire.Input(epoch,seq++,id,type));});
 private static long joined,lastHello,lastHeartbeat;private static final Set<Integer> capture=new LinkedHashSet<>();public static ActionId capturing;
 public static void sender(Consumer<byte[]> transport){sender=transport;}
 private static long now(){return System.nanoTime()/1_000_000;}
 public static void join(){disconnect();var mc=Minecraft.getInstance();var data=mc.getCurrentServer();if(data==null)return;origin=data.ip.trim().toLowerCase(Locale.ROOT);state=ClientState.NEGOTIATING;joined=now();lastHello=0;IO.execute(()->{try{var p=new Profiles(mc.gameDirectory.toPath().resolve("config/expertbridge/profiles.properties"));mc.execute(()->profiles=p);}catch(Exception ex){mc.execute(()->error="Profile load: "+ex.getMessage());}});}
 public static void disconnect(){input.reset();actions.clear();state=ClientState.UNKNOWN;allowed=false;capturing=null;capture.clear();epoch=0;revision=-1;seq=0;network="";server="";origin="";profiles=null;}
 private static void send(Wire.Packet p){if(sender!=null&&Minecraft.getInstance().getConnection()!=null)sender.accept(Wire.encode(p));}
 public static void receive(byte[] bytes){
  final Wire.Packet packet;try{packet=Wire.decode(bytes);}catch(IllegalArgumentException ex){return;}
  if(packet instanceof Wire.Welcome p){input.reset();epoch=p.epoch();network=p.network();server=p.server();actions.clear();seq=0;revision=-1;allowed=false;state=ClientState.CONSENT_PENDING;}
  else if(packet instanceof Wire.Manifest p&&p.epoch()==epoch&&p.revision()>revision){
   var next=new TreeMap<>(actions);if(p.snapshot())next.clear();for(var id:p.removes())next.remove(id);for(var a:p.upserts())next.put(a.id(),a);if(next.size()>128)return;
   input.reset();actions.clear();actions.putAll(next);revision=p.revision();if(allowed){state=ClientState.ACTIVE;rebind();send(new Wire.Ack(epoch,revision));}
  }else if(packet instanceof Wire.Reset p&&p.epoch()==epoch){input.reset();}
 }
 public static void consent(int choice){
  if(profiles==null||state==ClientState.UNKNOWN)return;input.reset();allowed=choice!=0;
  send(new Wire.Consent(epoch,allowed));state=allowed?ClientState.CONSENT_PENDING:ClientState.DENIED;
  if(choice!=1)save(()->profiles.trust(origin,network,choice==2));
  Minecraft.getInstance().setScreen(null);
 }
 public static void revoke(){if(profiles==null)return;input.reset();send(new Wire.Consent(epoch,false));allowed=false;state=ClientState.DENIED;save(()->profiles.trust(origin,network,false));}
 public static void tick(){var mc=Minecraft.getInstance();if(mc.getConnection()==null){if(state!=ClientState.UNKNOWN)disconnect();return;}
  long now=now();if(state==ClientState.NEGOTIATING&&now-joined>500&&now-lastHello>1000&&now-joined<5000){lastHello=now;send(new Wire.Hello(1,"1.0.0-dev.1"));}
  if(state==ClientState.CONSENT_PENDING&&!allowed&&profiles!=null&&revision>=0&&mc.screen==null){if(profiles.trusted(origin,network))consent(1);else mc.setScreen(new BridgeScreen(true));}
  if(mc.screen!=null||!mc.isWindowActive()||mc.getOverlay()!=null){input.reset();return;}input.tick(now);
 }
 public static void key(int key,int action){var mc=Minecraft.getInstance();if(mc.getConnection()==null)return;
  if(mc.screen instanceof BridgeScreen screen&&capturing!=null){if(action==1){if(key==GLFW.GLFW_KEY_ESCAPE){capturing=null;capture.clear();screen.refresh();return;}if(ActionDefinition.validKey(key)&&capture.size()<4)capture.add(key);}if(action==0&&!capture.isEmpty()){var definition=actions.get(capturing);if(definition!=null)bind(definition,List.copyOf(capture));capturing=null;capture.clear();screen.refresh();}return;}
  if(key==GLFW.GLFW_KEY_F8&&action==1&&mc.screen==null){input.reset();mc.setScreen(new BridgeScreen(false));return;}
  if(!allowed||state!=ClientState.ACTIVE||mc.screen!=null||mc.getOverlay()!=null||!mc.isWindowActive()){input.reset();return;}input.key(key,action,now());
 }
 public static void rebind(){if(profiles==null)return;input.configure(actions.values().stream().filter(a->!hidden(a)).map(a->new InputEngine.Bound(a,binding(a))).toList());}
 public static List<Integer> binding(ActionDefinition a){return profiles==null?a.recommendedKeys():profiles.binding(origin,network,server,a);}
 public static boolean hidden(ActionDefinition a){return profiles!=null&&profiles.hidden(origin,network,server,a);}
 @FunctionalInterface private interface Change{void run()throws Exception;}
 private static void save(Change change){IO.execute(()->{try{change.run();Minecraft.getInstance().execute(ClientBridge::rebind);}catch(Exception ex){Minecraft.getInstance().execute(()->error="Save failed: "+ex.getMessage());}});}
 public static void bind(ActionDefinition a,List<Integer> keys){if(profiles!=null)save(()->profiles.bind(origin,network,server,a,keys));}
 public static void hide(ActionDefinition a){if(profiles!=null)save(()->profiles.hide(origin,network,server,a,!hidden(a)));}
 public static void reset(ActionDefinition a){if(profiles!=null)save(()->profiles.reset(origin,network,server,a));}
 public static String error(){return error;}
 public static String keyName(int k){if(k<0)return "Mouse "+(-k);String value=GLFW.glfwGetKeyName(k,0);return value==null?switch(k){case 340->"LShift";case 344->"RShift";case 341->"LCtrl";case 345->"RCtrl";case 342->"LAlt";case 346->"RAlt";default->"Key "+k;}:value.toUpperCase(Locale.ROOT);}
 public static Component text(String key,Object... args){return Component.translatable("expertbridge."+key,args);}
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/client/BridgeScreen.java',r'''
package dev.expertbridge.client;
import dev.expertbridge.api.*;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import java.util.*;
public final class BridgeScreen extends Screen {
 private final boolean consent;private long revision;
 public BridgeScreen(boolean consent){super(Component.literal("ExpertBridge"));this.consent=consent;}
 public void refresh(){rebuildWidgets();}
 @Override protected void init(){
  int x=width/2-150;
  if(consent){String[] labels={"once","remember","deny"};for(int i=0;i<3;i++){int choice=i==0?1:i==1?2:0;addRenderableWidget(Button.builder(ClientBridge.text(labels[i]),b->ClientBridge.consent(choice)).bounds(x+i*101,height-55,98,20).build());}}
  else {
   int y=70;
   for(var a:ClientBridge.actions.values()){
    if(y>height-70)break;
    var keys=ClientBridge.binding(a);String label=keys.isEmpty()?"—":String.join(" + ",keys.stream().map(ClientBridge::keyName).toList());
    addRenderableWidget(Button.builder(Component.literal(a.name()+": "+label),b->{ClientBridge.capturing=a.id();refresh();}).bounds(x,y,190,20).build());
    addRenderableWidget(Button.builder(Component.literal(ClientBridge.hidden(a)?"Show":"Hide"),b->{ClientBridge.hide(a);refresh();}).bounds(x+194,y,50,20).build());
    addRenderableWidget(Button.builder(Component.literal("Reset"),b->{ClientBridge.reset(a);refresh();}).bounds(x+248,y,50,20).build());y+=24;
   }
   addRenderableWidget(Button.builder(ClientBridge.text("revoke"),b->{ClientBridge.revoke();onClose();}).bounds(x,height-50,146,20).build());
   addRenderableWidget(Button.builder(ClientBridge.text("close"),b->onClose()).bounds(x+154,height-50,146,20).build());
  }
  revision=ClientBridge.actions.hashCode();
 }
 @Override public void tick(){if(revision!=ClientBridge.actions.hashCode())refresh();}
 @Override public void render(GuiGraphics g,int mx,int my,float dt){super.render(g,mx,my,dt);g.drawCenteredString(font,title,width/2,15,0xff77d8ff);g.drawCenteredString(font,Component.literal(ClientBridge.origin+" / "+ClientBridge.network+" / "+ClientBridge.server),width/2,32,0xffddd0ff);
  if(consent){g.drawCenteredString(font,ClientBridge.text("consent"),width/2,52,0xffffffff);int y=80;for(String cat:ClientBridge.actions.values().stream().map(ActionDefinition::category).distinct().toList()){g.drawCenteredString(font,Component.literal(cat),width/2,y,0xffffa5d6);y+=15;}}
  if(ClientBridge.capturing!=null)g.drawCenteredString(font,ClientBridge.text("capture"),width/2,height-75,0xffffa5d6);
  if(!ClientBridge.error().isEmpty())g.drawCenteredString(font,Component.literal(ClientBridge.error()),width/2,height-15,0xffffa5d6);
 }
 @Override public boolean isPauseScreen(){return false;}
 @Override public boolean shouldCloseOnEsc(){return !consent&&ClientBridge.capturing==null;}
 @Override public void onClose(){ClientBridge.capturing=null;minecraft.setScreen(null);}
}
''')
put('minecraft-common/src/main/resources/assets/expertbridge/lang/en_us.json',r'''
{"expertbridge.once":"Allow once","expertbridge.remember":"Remember","expertbridge.deny":"Deny","expertbridge.consent":"Allow this server to receive the listed actions?","expertbridge.revoke":"Revoke permission","expertbridge.close":"Close","expertbridge.capture":"Press keys or chord. Escape cancels."}
''')
put('minecraft-common/src/main/resources/assets/expertbridge/lang/ru_ru.json',r'''
{"expertbridge.once":"Один раз","expertbridge.remember":"Запомнить","expertbridge.deny":"Отказать","expertbridge.consent":"Разрешить серверу получать перечисленные действия?","expertbridge.revoke":"Отозвать разрешение","expertbridge.close":"Закрыть","expertbridge.capture":"Нажми клавишу или сочетание. Escape — отмена."}
''')
# Correct 1.21.11 mouse callback signature, verified against mapped source.
p=ROOT/'minecraft-common/src/main/java/dev/expertbridge/mixin/MouseMixin.java'
s=p.read_text();s=s.replace('long window,int button,int action,int modifiers','long window,net.minecraft.client.input.MouseButtonInfo info,int action').replace('-1-button','-1-info.button()');p.write_text(s)
p=ROOT/'core/src/main/java/dev/expertbridge/core/BridgeServer.java';s=p.read_text().replace('int rate,frames;ClientState','int rate,frames;boolean consent;ClientState').replace('if(!p.allowed()){resetHolds','if(!p.allowed()){s.consent=false;resetHolds').replace('s.state=ClientState.CONSENT_PENDING;manifest(player,s,true);changed(player,s);','s.consent=true;s.state=ClientState.CONSENT_PENDING;manifest(player,s,true);changed(player,s);').replace('&& s.state==ClientState.CONSENT_PENDING){s.ack','&& s.state==ClientState.CONSENT_PENDING&&s.consent){s.ack');p.write_text(s)
