exec(open(__file__.replace('create_platforms.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
put('paper/src/main/resources/plugin.yml',r'''
name: ExpertBridge
version: 1.0.0-dev.1
main: dev.expertbridge.paper.BridgePlugin
api-version: '1.21.11'
author: ExpertX_DA
commands:
  expertbridge:
    description: ExpertBridge status and download links
    usage: /expertbridge <status|download>
''')
put('paper/src/main/resources/config.yml',r'''
identity:
  network-id: standalone
  server-id: survival
protocol:
  min: 1
  max: 1
  handshake-timeout-ms: 5000
client:
  minimum-version: '1.0.0'
  missing-client-policy: WARN_AND_FALLBACK
  warning-once-per-network-session: true
  download-links:
    fabric: ''
    forge: ''
    neoforge: ''
limits:
  max-actions-per-player: 128
  max-input-events-per-second: 40
  max-manifest-bytes: 65536
''')
put('paper/src/main/java/dev/expertbridge/paper/BridgePlugin.java',r'''
package dev.expertbridge.paper;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.bukkit.command.*;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import net.md_5.bungee.api.chat.*;
import net.md_5.bungee.api.ChatColor;
import java.net.URI;
import java.util.*;
public final class BridgePlugin extends JavaPlugin implements Listener,PluginMessageListener,CommandExecutor,TabCompleter {
 private BridgeServer bridge;
 @Override public void onEnable(){
  saveDefaultConfig();
  if(getConfig().getInt("protocol.min")!=1||getConfig().getInt("protocol.max")!=1)throw new IllegalArgumentException("This build implements only protocol 1");
  bridge=new BridgeServer(getConfig().getString("identity.network-id","standalone"),getConfig().getString("identity.server-id","survival"),getConfig().getString("client.minimum-version","1.0.0"),getConfig().getInt("limits.max-actions-per-player",128),getConfig().getInt("limits.max-input-events-per-second",40),getConfig().getLong("protocol.handshake-timeout-ms",5000),new BridgeServer.Transport(){
   public void send(UUID id,byte[] data){Player p=Bukkit.getPlayer(id);if(p!=null)p.sendPluginMessage(BridgePlugin.this,Wire.CHANNEL,data);}
   public void warn(UUID id,ClientState state){Player p=Bukkit.getPlayer(id);if(p!=null)download(p,state);}
  },()->System.nanoTime()/1_000_000,e->getLogger().log(java.util.logging.Level.SEVERE,"API listener failed",e));
  getServer().getMessenger().registerIncomingPluginChannel(this,Wire.CHANNEL,this);
  getServer().getMessenger().registerOutgoingPluginChannel(this,Wire.CHANNEL);
  getServer().getPluginManager().registerEvents(this,this);
  getServer().getServicesManager().register(ExpertBridgeApi.class,bridge,this,ServicePriority.Normal);
  Objects.requireNonNull(getCommand("expertbridge")).setExecutor(this);getCommand("expertbridge").setTabCompleter(this);
  getServer().getScheduler().runTaskTimer(this,bridge::tick,1,1);
  for(var p:Bukkit.getOnlinePlayers())bridge.connect(p.getUniqueId());
 }
 @EventHandler(priority=EventPriority.LOWEST) public void join(PlayerJoinEvent e){bridge.connect(e.getPlayer().getUniqueId());}
 @EventHandler public void quit(PlayerQuitEvent e){bridge.disconnect(e.getPlayer().getUniqueId());}
 @Override public void onPluginMessageReceived(String channel,Player player,byte[] data){if(channel.equals(Wire.CHANNEL)&&data.length<=Wire.MAX_BYTES)bridge.receive(player.getUniqueId(),data);}
 @Override public void onDisable(){if(bridge!=null)for(var p:Bukkit.getOnlinePlayers())bridge.disconnect(p.getUniqueId());getServer().getServicesManager().unregisterAll(this);}
 private boolean ru(Player p){return p.getLocale().toLowerCase(Locale.ROOT).startsWith("ru");}
 private void download(Player p,ClientState state){
  boolean ru=ru(p);String v=getConfig().getString("client.minimum-version","1.0.0");
  p.sendMessage(ChatColor.AQUA+(state==ClientState.OUTDATED||state==ClientState.INCOMPATIBLE?(ru?"Твоя версия ExpertBridge несовместима; нужна ":"Your ExpertBridge version is incompatible; required: ")+v:(ru?"Для дополнительных возможностей сервера нужен ExpertBridge ":"Additional server features require ExpertBridge ")+v));
  var row=new TextComponent(ru?"Скачай мод под свой загрузчик: ":"Download for your loader: ");row.setColor(ChatColor.WHITE);boolean any=false;
  for(String loader:List.of("fabric","forge","neoforge")){
   String url=getConfig().getString("client.download-links."+loader,"").trim();if(url.isEmpty())continue;
   try{URI uri=URI.create(url);if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)throw new IllegalArgumentException();}catch(IllegalArgumentException ex){getLogger().warning("Invalid HTTPS download URL for "+loader);continue;}
   var link=new TextComponent((any?" · ":"")+switch(loader){case "fabric"->"Fabric";case "forge"->"Forge";default->"NeoForge";});link.setColor(ChatColor.LIGHT_PURPLE);link.setUnderlined(true);link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL,url));row.addExtra(link);any=true;
  }
  if(any)p.spigot().sendMessage(row);else p.sendMessage(ru?"Администратор ещё не настроил ссылки на мод.":"The administrator has not configured download links yet.");
  p.sendMessage(ru?"После установки перезапусти Minecraft. Без мода некоторые действия могут быть доступны через запасное управление.":"Restart Minecraft after installation. Some actions may have fallback controls without the mod.");
 }
 @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){if(!(sender instanceof Player p)){sender.sendMessage("Use this command in game.");return true;}if(args.length==1&&args[0].equalsIgnoreCase("download"))download(p,bridge.state(p.getUniqueId()));else p.sendMessage("ExpertBridge: "+bridge.state(p.getUniqueId()));return true;}
 @Override public List<String> onTabComplete(CommandSender s,Command c,String l,String[] args){return args.length==1?List.of("status","download").stream().filter(v->v.startsWith(args[0].toLowerCase(Locale.ROOT))).toList():List.of();}
}
''')
put('example/src/main/resources/plugin.yml',r'''
name: ExpertBridgeExample
version: 1.0.0-dev.1
main: dev.expertbridge.example.ScarfExample
api-version: '1.21.11'
depend: [ExpertBridge]
commands:
  bridgeexample:
    usage: /bridgeexample <grant|revoke|fallback> [player]
permissions:
  expertbridge.example.admin:
    default: op
''')
put('example/src/main/java/dev/expertbridge/example/ScarfExample.java',r'''
package dev.expertbridge.example;
import dev.expertbridge.api.*;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.command.*;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;
/** Separate example only: no scarf gameplay, ownership inferred only by explicit admin grant. */
public final class ScarfExample extends JavaPlugin implements Listener,CommandExecutor,TabCompleter {
 private ExpertBridgeApi bridge;private AutoCloseable input;private final Set<UUID> owners=new HashSet<>();
 private final ActionId grab=new ActionId("example:scarf/grab");
 public void onEnable(){
  bridge=Objects.requireNonNull(Bukkit.getServicesManager().load(ExpertBridgeApi.class));
  bridge.register(new ActionDefinition(grab,"Scarf","Grab","Integration example: no gameplay effect",Set.of(EventType.values()),List.of(71),Scope.BACKEND));
  input=bridge.onInput(e->{if(e.action().equals(grab)){getLogger().info("BRIDGE_INPUT player="+e.player()+" type="+e.type()+" synthetic="+e.synthetic());var p=Bukkit.getPlayer(e.player());if(p!=null)p.sendMessage("ExpertBridge example: "+e.type());}});
  getServer().getPluginManager().registerEvents(this,this);getCommand("bridgeexample").setExecutor(this);getCommand("bridgeexample").setTabCompleter(this);
  for(String id:getConfig().getStringList("owners"))owners.add(UUID.fromString(id));
  for(var p:Bukkit.getOnlinePlayers())if(owners.contains(p.getUniqueId()))bridge.availability(p.getUniqueId(),grab,true);
 }
 @EventHandler public void join(PlayerJoinEvent e){if(owners.contains(e.getPlayer().getUniqueId()))bridge.availability(e.getPlayer().getUniqueId(),grab,true);}
 public void onDisable(){try{if(input!=null)input.close();}catch(Exception ex){getLogger().warning(ex.toString());}if(bridge!=null)bridge.unregister(grab);}
 public boolean onCommand(CommandSender s,Command c,String l,String[] a){
  if(a.length==1&&a[0].equals("fallback")&&s instanceof Player p){if(owners.contains(p.getUniqueId())&&bridge.fallbackRequired(p.getUniqueId()))p.sendMessage("ExpertBridge fallback example: GRAB");else p.sendMessage("Fallback unavailable");return true;}
  if(!s.hasPermission("expertbridge.example.admin")){s.sendMessage("No permission");return true;}
  if(a.length!=2||!Set.of("grant","revoke").contains(a[0]))return false;
  Player p=Bukkit.getPlayerExact(a[1]);if(p==null){s.sendMessage("Player must be online");return true;}
  boolean grant=a[0].equals("grant");if(grant)owners.add(p.getUniqueId());else owners.remove(p.getUniqueId());bridge.availability(p.getUniqueId(),grab,grant);getConfig().set("owners",owners.stream().map(UUID::toString).toList());saveConfig();s.sendMessage("ExpertBridge "+a[0]+" "+p.getName());getLogger().info("BRIDGE_AVAILABILITY "+a[0]+" "+p.getName());return true;
 }
 public List<String> onTabComplete(CommandSender s,Command c,String l,String[] a){if(a.length==1)return List.of("grant","revoke","fallback").stream().filter(v->v.startsWith(a[0])).toList();if(a.length==2&&s.hasPermission("expertbridge.example.admin"))return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(v->v.startsWith(a[1])).toList();return List.of();}
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/minecraft/BridgePayload.java',r'''
package dev.expertbridge.minecraft;
import dev.expertbridge.core.Wire;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
/** Raw payload bytes match Bukkit plugin messages exactly (no extra byte-array prefix). */
public record BridgePayload(byte[] bytes) implements CustomPacketPayload {
 public static final Type<BridgePayload> TYPE=new Type<>(Identifier.parse(Wire.CHANNEL));
 public static final StreamCodec<FriendlyByteBuf,BridgePayload> CODEC=StreamCodec.of((buf,p)->{if(p.bytes.length>Wire.MAX_BYTES)throw new IllegalArgumentException("Oversized frame");buf.writeBytes(p.bytes);},buf->{int n=buf.readableBytes();if(n>Wire.MAX_BYTES)throw new IllegalArgumentException("Oversized frame");byte[] bytes=new byte[n];buf.readBytes(bytes);return new BridgePayload(bytes);});
 @Override public Type<BridgePayload> type(){return TYPE;}
}
''')
put('fabric/src/main/resources/fabric.mod.json',r'''
{"schemaVersion":1,"id":"expertbridge","version":"1.0.0-dev.1","name":"ExpertBridge","environment":"*","entrypoints":{"main":["dev.expertbridge.fabric.FabricBridge"],"client":["dev.expertbridge.fabric.FabricClient"]},"mixins":["expertbridge.mixins.json"],"depends":{"fabricloader":">=0.19.2","fabric-api":"*","minecraft":"1.21.11","java":">=21"},"license":"All-Rights-Reserved"}
''')
put('fabric/src/main/java/dev/expertbridge/fabric/FabricBridge.java',r'''
package dev.expertbridge.fabric;
import dev.expertbridge.minecraft.BridgePayload;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
public final class FabricBridge implements ModInitializer {
 public void onInitialize(){PayloadTypeRegistry.playC2S().register(BridgePayload.TYPE,BridgePayload.CODEC);PayloadTypeRegistry.playS2C().register(BridgePayload.TYPE,BridgePayload.CODEC);}
}
''')
put('fabric/src/main/java/dev/expertbridge/fabric/FabricClient.java',r'''
package dev.expertbridge.fabric;
import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.minecraft.BridgePayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.*;
public final class FabricClient implements ClientModInitializer {
 public void onInitializeClient(){
  ClientBridge.sender(bytes->ClientPlayNetworking.send(new BridgePayload(bytes)));
  ClientPlayNetworking.registerGlobalReceiver(BridgePayload.TYPE,(payload,ctx)->ctx.client().execute(()->ClientBridge.receive(payload.bytes())));
  ClientPlayConnectionEvents.JOIN.register((handler,sender,client)->ClientBridge.join());
  ClientPlayConnectionEvents.DISCONNECT.register((handler,client)->ClientBridge.disconnect());
 }
}
''')
put('minecraft-common/src/main/resources/expertbridge.mixins.json',r'''
{"required":true,"minVersion":"0.8","package":"dev.expertbridge.mixin","compatibilityLevel":"JAVA_21","client":["ClientTickMixin","KeyboardMixin","MouseMixin"],"injectors":{"defaultRequire":1}}
''')
put('minecraft-common/src/main/java/dev/expertbridge/mixin/ClientTickMixin.java',r'''
package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientBridge;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Minecraft.class)
public class ClientTickMixin {
 @Inject(method="tick",at=@At("TAIL")) private void bridge$tick(CallbackInfo ci){ClientBridge.tick();}
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/mixin/KeyboardMixin.java',r'''
package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientBridge;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(KeyboardHandler.class)
public class KeyboardMixin {
 @Inject(method="keyPress",at=@At("HEAD")) private void bridge$key(long window,int action,KeyEvent event,CallbackInfo ci){ClientBridge.key(event.key(),action);}
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/mixin/MouseMixin.java',r'''
package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientBridge;
import net.minecraft.client.MouseHandler;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(MouseHandler.class)
public class MouseMixin {
 @Inject(method="onButton",at=@At("HEAD")) private void bridge$mouse(long window,int button,int action,int modifiers,CallbackInfo ci){ClientBridge.key(-1-button,action);}
}
''')
