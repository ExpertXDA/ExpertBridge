exec(open(__file__.replace('create_velocity.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
import shutil
p=ROOT/'settings.gradle';p.write_text(p.read_text()+"\ninclude 'velocity'\n")
lib=ROOT/'tools/lib'
for pattern in ['com.velocitypowered/velocity-api/4.2.0/**/*.jar','com.google.inject/guice/7.0.0/**/*.jar','org.slf4j/slf4j-api/2.0.17/**/*.jar','net.kyori/adventure-api/4.26.1/**/*.jar','net.kyori/adventure-key/4.26.1/**/*.jar','org.jetbrains/annotations/26.0.2/**/*.jar']:
 candidates=list((pathlib.Path.home()/'.gradle/caches/modules-2/files-2.1').glob(pattern))
 if candidates:shutil.copy2(candidates[0],lib/candidates[0].name)
put('velocity/build.gradle',r'''
dependencies {implementation project(':core');compileOnly fileTree('../tools/lib') {include '*.jar'}}
base {archivesName='expertbridge-velocity'}
jar {from project(':api').sourceSets.main.output;from project(':core').sourceSets.main.output}
''')
put('velocity/src/main/resources/velocity-plugin.json',r'''
{"id":"expertbridge","name":"ExpertBridge","version":"1.0.0-dev.1","description":"Authenticated dynamic keybind bridge","authors":["ExpertX_DA"],"main":"dev.expertbridge.velocity.VelocityBridge","dependencies":[]}
''')
put('velocity/src/main/java/dev/expertbridge/velocity/VelocityBridge.java',r'''
package dev.expertbridge.velocity;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import com.google.inject.Inject;
import com.velocitypowered.api.proxy.*;
import com.velocitypowered.api.proxy.messages.*;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.*;
import com.velocitypowered.api.event.connection.*;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.player.PlayerChooseInitialServerEvent;
import com.velocitypowered.api.command.*;
import org.slf4j.Logger;
import net.kyori.adventure.text.*;
import net.kyori.adventure.text.event.ClickEvent;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.nio.file.*;
import java.io.*;
import java.net.URI;
/** Proxy owns protocol/session epochs. Backend API messages use HMAC and a fresh connection challenge. */
public final class VelocityBridge {
 private static final MinecraftChannelIdentifier MAIN=MinecraftChannelIdentifier.from(Wire.CHANNEL),INTERNAL=MinecraftChannelIdentifier.from(InternalWire.CHANNEL);
 private final ProxyServer proxy;private final Logger log;private final Path directory;
 private final ScheduledExecutorService executor=Executors.newSingleThreadScheduledExecutor(r->new Thread(r,"ExpertBridge proxy"));
 private BridgeServer bridge;private Properties config;private String secret;private boolean closing;
 private static final class Peer {String backend;UUID token=UUID.randomUUID();long sent,received=-1;Set<ActionId> ids=new HashSet<>();Peer(String backend){this.backend=backend;}}
 private final Map<UUID,Peer> peers=new HashMap<>();private final Map<ActionId,ActionDefinition> registry=new HashMap<>();
 @Inject public VelocityBridge(ProxyServer proxy,Logger log,@DataDirectory Path directory){this.proxy=proxy;this.log=log;this.directory=directory;}
 /** Other proxy plugins must submit API work here; Velocity has no global main thread. */
 public void execute(Consumer<ExpertBridgeApi> task){executor.execute(()->task.accept(bridge));}
 @Subscribe public void initialize(ProxyInitializeEvent event){
  try{Files.createDirectories(directory);Path path=directory.resolve("config.properties");config=new Properties();config.setProperty("identity.network-id","standalone");config.setProperty("client.minimum-version","1.0.0");config.setProperty("protocol.handshake-timeout-ms","5000");config.setProperty("limits.max-actions-per-player","128");config.setProperty("limits.max-input-events-per-second","40");for(var loader:List.of("fabric","forge","neoforge"))config.setProperty("client.download-links."+loader,"");
   if(Files.exists(path))try(var in=Files.newInputStream(path)){config.load(in);}else{byte[] key=new byte[32];new java.security.SecureRandom().nextBytes(key);config.setProperty("proxy.shared-secret",Base64.getEncoder().encodeToString(key));try(var out=Files.newOutputStream(path)){config.store(out,"Copy proxy.shared-secret into trusted backend configs. Never distribute it to clients.");}}
   secret=Objects.requireNonNull(config.getProperty("proxy.shared-secret"),"Configure proxy.shared-secret");new InternalWire(secret,"validation");
  }catch(IOException e){throw new UncheckedIOException(e);}
  executor.submit(()->{
   bridge=new BridgeServer(config.getProperty("identity.network-id"),"proxy",config.getProperty("client.minimum-version"),Integer.parseInt(config.getProperty("limits.max-actions-per-player")),Integer.parseInt(config.getProperty("limits.max-input-events-per-second")),Long.parseLong(config.getProperty("protocol.handshake-timeout-ms")),new BridgeServer.Transport(){public void send(UUID p,byte[] bytes){proxy.getPlayer(p).ifPresent(player->player.sendPluginMessage(MAIN,bytes));}public void warn(UUID p,ClientState state){proxy.getPlayer(p).ifPresent(player->download(player,state));}},()->System.nanoTime()/1_000_000,e->log.error("ExpertBridge API listener failed",e));
   bridge.onInput(this::input);bridge.onSession(this::session);BridgeServices.install(bridge);
  }).join();
  proxy.getChannelRegistrar().register(MAIN,INTERNAL);
  proxy.getCommandManager().register(proxy.getCommandManager().metaBuilder("expertbridge").plugin(this).build(),new SimpleCommand(){public void execute(Invocation invocation){if(invocation.source() instanceof Player p)executor.execute(()->{if(invocation.arguments().length==1&&invocation.arguments()[0].equalsIgnoreCase("download"))download(p,bridge.state(p.getUniqueId()));else p.sendMessage(Component.text("ExpertBridge: "+bridge.state(p.getUniqueId())));});}public List<String> suggest(Invocation i){return List.of("status","download");}});
  executor.scheduleAtFixedRate(()->{try{bridge.tick();}catch(RuntimeException e){log.error("ExpertBridge tick failed",e);}},50,50,TimeUnit.MILLISECONDS);
 }
 @Subscribe public void backend(ServerPostConnectEvent event){var player=event.getPlayer();String backend=player.getCurrentServer().orElseThrow().getServerInfo().getName();executor.execute(()->{var previous=peers.get(player.getUniqueId());if(previous==null)bridge.connect(player.getUniqueId(),backend);else bridge.switchBackend(player.getUniqueId(),backend);var peer=new Peer(backend);peers.put(player.getUniqueId(),peer);sendBackend(player.getUniqueId(),peer,InternalWire.SYNC,new byte[0]);});}
 @Subscribe public void disconnect(DisconnectEvent event){executor.execute(()->{bridge.disconnect(event.getPlayer().getUniqueId());peers.remove(event.getPlayer().getUniqueId());});}
 @Subscribe public void message(PluginMessageEvent event){
  if(!event.getIdentifier().equals(MAIN)&&!event.getIdentifier().equals(INTERNAL))return;event.setResult(PluginMessageEvent.ForwardResult.handled());
  byte[] bytes=event.getData().clone();if(bytes.length>Wire.MAX_BYTES)return;
  if(event.getIdentifier().equals(MAIN)&&event.getSource() instanceof Player p){executor.execute(()->{if(peers.containsKey(p.getUniqueId()))bridge.receive(p.getUniqueId(),bytes);});return;}
  if(event.getIdentifier().equals(INTERNAL)&&event.getSource() instanceof ServerConnection connection){UUID player=connection.getPlayer().getUniqueId();String backend=connection.getServerInfo().getName();executor.execute(()->{var peer=peers.get(player);if(peer==null||!peer.backend.equals(backend)||connection.getPlayer().getCurrentServer().map(c->!c.getServerInfo().equals(connection.getServerInfo())).orElse(true))return;final InternalWire.Frame frame;try{frame=new InternalWire(secret,backend).decode(bytes);}catch(IllegalArgumentException e){return;}if(!frame.player().equals(player)||!frame.token().equals(peer.token)||frame.sequence()<=peer.received||frame.kind()!=InternalWire.MANIFEST)return;peer.received=frame.sequence();manifest(player,peer,frame.payload());});}
 }
 private void manifest(UUID player,Peer peer,byte[] payload){final Wire.Packet packet;try{packet=Wire.decode(payload);}catch(IllegalArgumentException e){return;}if(!(packet instanceof Wire.Manifest m))return;
  Set<ActionId> next=new HashSet<>(peer.ids);if(m.snapshot())next.clear();for(var id:m.removes())next.remove(id);for(var a:m.upserts())next.add(a.id());if(next.size()>128)return;
  for(var a:m.upserts()){var prior=registry.get(a.id());if(prior!=null&&!prior.equals(a)){
   boolean usedElsewhere=peers.values().stream().anyMatch(p->p!=peer&&p.ids.contains(a.id()));if(usedElsewhere){log.warn("Action ID conflict rejected: {} from backend {}",a.id(),peer.backend);return;}
  }}
  try{
   for(var a:m.upserts()){var prior=registry.put(a.id(),a);if(prior==null)bridge.register(a);else if(!prior.equals(a))bridge.update(a);}
   for(var id:new HashSet<>(peer.ids))if(!next.contains(id))bridge.availability(player,id,false);
   for(var id:next)bridge.availability(player,id,true);peer.ids=next;
  }catch(IllegalArgumentException|IllegalStateException e){log.warn("Rejected backend action manifest: {}",e.getMessage());}
 }
 private void sendBackend(UUID player,Peer peer,int kind,byte[] bytes){long seq=kind==InternalWire.SYNC?0:++peer.sent;byte[] data=new InternalWire(secret,peer.backend).encode(new InternalWire.Frame(kind,player,peer.token,seq,bytes));proxy.getPlayer(player).flatMap(Player::getCurrentServer).filter(c->c.getServerInfo().getName().equals(peer.backend)).ifPresent(c->c.sendPluginMessage(INTERNAL,data));}
 private void input(InputEvent event){var peer=peers.get(event.player());if(peer==null)return;byte[] raw=Wire.encode(new Wire.Input(event.epoch(),event.sequence(),event.action(),event.type()));byte[] body=new byte[raw.length+1];body[0]=(byte)(event.synthetic()?1:0);System.arraycopy(raw,0,body,1,raw.length);sendBackend(event.player(),peer,InternalWire.INPUT,body);}
 private void session(ExpertBridgeApi.SessionEvent event){var peer=peers.get(event.player());if(peer==null)return;try{var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);out.writeByte(event.state().ordinal());out.writeLong(event.epoch());sendBackend(event.player(),peer,InternalWire.STATE,bytes.toByteArray());}catch(IOException e){throw new UncheckedIOException(e);}}
 private void download(Player player,ClientState state){boolean ru=player.getEffectiveLocale().getLanguage().equals("ru");String version=config.getProperty("client.minimum-version");player.sendMessage(Component.text(ru?"Для дополнительных возможностей сервера нужен ExpertBridge "+version:"Additional server features require ExpertBridge "+version));
  for(String loader:List.of("fabric","forge","neoforge")){String url=config.getProperty("client.download-links."+loader,"");if(url.isBlank())continue;try{URI uri=URI.create(url);if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)continue;player.sendMessage(Component.text(loader).clickEvent(ClickEvent.openUrl(uri)));}catch(IllegalArgumentException ignored){}}
  player.sendMessage(Component.text(ru?"После установки перезапусти Minecraft. Без мода может быть доступно запасное управление.":"Restart Minecraft after installation. Fallback controls may be available without the mod."));
 }
 @Subscribe public void shutdown(ProxyShutdownEvent event){closing=true;try{executor.submit(()->{for(var p:List.copyOf(peers.keySet()))bridge.disconnect(p);BridgeServices.remove(bridge);}).get(5,TimeUnit.SECONDS);}catch(Exception e){log.warn("ExpertBridge shutdown",e);}executor.shutdownNow();}
}
''')
# Paper proxy API adapter.
p=ROOT/'paper/src/main/java/dev/expertbridge/paper/BridgePlugin.java';s=p.read_text().replace('private BridgeServer bridge;', 'private BridgeServer bridge;private RemoteApi remote;private ExpertBridgeApi api;')
s=s.replace('  bridge=new BridgeServer(','''  if(getConfig().getBoolean("proxy.enabled",false)){
   remote=new RemoteApi(getConfig().getString("identity.server-id","survival"),getConfig().getString("proxy.shared-secret",""),(id,bytes)->{var p=Bukkit.getPlayer(id);if(p!=null)p.sendPluginMessage(this,InternalWire.CHANNEL,bytes);},e->getLogger().log(java.util.logging.Level.SEVERE,"API listener failed",e));api=remote;
  }else{
  bridge=new BridgeServer(''')
s=s.replace('  getServer().getMessenger().registerIncomingPluginChannel(this,Wire.CHANNEL,this);','  api=bridge;\n  }\n  getServer().getMessenger().registerIncomingPluginChannel(this,InternalWire.CHANNEL,this);\n  getServer().getMessenger().registerOutgoingPluginChannel(this,InternalWire.CHANNEL);\n  getServer().getMessenger().registerIncomingPluginChannel(this,Wire.CHANNEL,this);')
s=s.replace('register(ExpertBridgeApi.class,bridge,','register(ExpertBridgeApi.class,api,').replace('  getServer().getScheduler().runTaskTimer(this,bridge::tick,1,1);','  if(bridge!=null)getServer().getScheduler().runTaskTimer(this,bridge::tick,1,1);')
s=s.replace('bridge.connect(p.getUniqueId());','connect(p.getUniqueId());').replace('bridge.connect(e.getPlayer().getUniqueId());','connect(e.getPlayer().getUniqueId());').replace('bridge.disconnect(e.getPlayer().getUniqueId());','disconnect(e.getPlayer().getUniqueId());').replace('if(bridge!=null)for(var p:Bukkit.getOnlinePlayers())bridge.disconnect(p.getUniqueId());','if(api!=null)for(var p:Bukkit.getOnlinePlayers())disconnect(p.getUniqueId());').replace('bridge.state(p.getUniqueId())','api.state(p.getUniqueId())')
s=s.replace('if(channel.equals(Wire.CHANNEL)&&data.length<=Wire.MAX_BYTES)bridge.receive(player.getUniqueId(),data);','if(data.length>Wire.MAX_BYTES)return;if(remote!=null&&channel.equals(InternalWire.CHANNEL))remote.receive(player.getUniqueId(),data);else if(bridge!=null&&channel.equals(Wire.CHANNEL))bridge.receive(player.getUniqueId(),data);')
s=s.replace(' private boolean ru(Player p)', ' private void connect(UUID p){if(remote!=null)remote.join(p);else bridge.connect(p);}\n private void disconnect(UUID p){if(remote!=null)remote.quit(p);else bridge.disconnect(p);}\n private boolean ru(Player p)')
p.write_text(s)
p=ROOT/'paper/src/main/resources/config.yml';p.write_text(p.read_text()+"\nproxy:\n  enabled: false\n  shared-secret: ''\n")
