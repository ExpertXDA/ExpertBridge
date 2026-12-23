exec(open(__file__.replace('create_native.py','create_project.py'),encoding='utf-8-sig').read().split("put('api/build.gradle'")[0])
put('api/src/main/java/dev/expertbridge/api/BridgeServices.java',r'''
package dev.expertbridge.api;
import java.util.Optional;
/** Native-loader service access. Lifecycle belongs to the server adapter. Use on server thread only. */
public final class BridgeServices {
 private static ExpertBridgeApi service;
 private BridgeServices(){}
 public static Optional<ExpertBridgeApi> current(){return Optional.ofNullable(service);}
 public static void install(ExpertBridgeApi api){if(service!=null)throw new IllegalStateException("ExpertBridge service already installed");service=java.util.Objects.requireNonNull(api);}
 public static void remove(ExpertBridgeApi api){if(service==api)service=null;}
}
''')
put('minecraft-common/src/main/java/dev/expertbridge/minecraft/NativeServer.java',r'''
package dev.expertbridge.minecraft;
import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.chat.*;
import java.nio.file.*;
import java.util.*;
/** Shared dedicated/integrated server adapter; all entry points require the Minecraft server thread. */
public final class NativeServer {
 private static BridgeServer bridge;private static MinecraftServer server;private static Properties config;
 public static void start(MinecraftServer mc){server=mc;config=new Properties();Path path=mc.getServerDirectory().resolve("config/expertbridge-server.properties");
  config.setProperty("identity.network-id","standalone");config.setProperty("identity.server-id","survival");config.setProperty("client.minimum-version","1.0.0");config.setProperty("protocol.handshake-timeout-ms","5000");config.setProperty("limits.max-actions-per-player","128");config.setProperty("limits.max-input-events-per-second","40");for(var l:List.of("fabric","forge","neoforge"))config.setProperty("client.download-links."+l,"");
  try{if(Files.exists(path))try(var in=Files.newInputStream(path)){config.load(in);}else{Files.createDirectories(path.getParent());try(var out=Files.newOutputStream(path)){config.store(out,"ExpertBridge server configuration");}}}catch(java.io.IOException ex){throw new java.io.UncheckedIOException(ex);}
  bridge=new BridgeServer(config.getProperty("identity.network-id"),config.getProperty("identity.server-id"),config.getProperty("client.minimum-version"),Integer.parseInt(config.getProperty("limits.max-actions-per-player")),Integer.parseInt(config.getProperty("limits.max-input-events-per-second")),Long.parseLong(config.getProperty("protocol.handshake-timeout-ms")),new BridgeServer.Transport(){public void send(UUID p,byte[] bytes){var player=mc.getPlayerList().getPlayer(p);if(player!=null)player.connection.send(new ClientboundCustomPayloadPacket(new BridgePayload(bytes)));}public void warn(UUID p,ClientState state){var player=mc.getPlayerList().getPlayer(p);if(player!=null)download(player);}},()->System.nanoTime()/1_000_000,e->com.mojang.logging.LogUtils.getLogger().error("ExpertBridge listener failed",e));BridgeServices.install(bridge);
 }
 public static void join(ServerPlayer player){if(bridge!=null)bridge.connect(player.getUUID());}
 public static void quit(ServerPlayer player){if(bridge!=null)bridge.disconnect(player.getUUID());}
 public static void receive(ServerPlayer player,byte[] bytes){if(bridge!=null)bridge.receive(player.getUUID(),bytes);}
 public static void tick(){if(bridge!=null)bridge.tick();}
 public static void stop(){if(bridge!=null){for(var p:server.getPlayerList().getPlayers())bridge.disconnect(p.getUUID());BridgeServices.remove(bridge);bridge=null;}server=null;}
 public static ClientState state(ServerPlayer p){return bridge==null?ClientState.UNKNOWN:bridge.state(p.getUUID());}
 public static void download(ServerPlayer p){
  p.sendSystemMessage(Component.literal("ExpertBridge "+config.getProperty("client.minimum-version")+" — Fabric / Forge / NeoForge. Install the mod, then restart Minecraft."));
  for(String loader:List.of("fabric","forge","neoforge")){String link=config.getProperty("client.download-links."+loader,"");if(link.isBlank())continue;try{var uri=java.net.URI.create(link);if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getUserInfo()!=null)continue;p.sendSystemMessage(Component.literal(loader).withStyle(s->s.withColor(0x77d8ff).withUnderlined(true).withClickEvent(new ClickEvent.OpenUrl(uri))));}catch(IllegalArgumentException ignored){}}
 }
}
''')
p=ROOT/'fabric/src/main/java/dev/expertbridge/fabric/FabricBridge.java';s=p.read_text().replace('import net.fabricmc.api.ModInitializer;','''import net.fabricmc.api.ModInitializer;
import dev.expertbridge.minecraft.NativeServer;
import net.fabricmc.fabric.api.networking.v1.*;
import net.fabricmc.fabric.api.event.lifecycle.v1.*;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;''').replace('BridgePayload.CODEC);}', '''BridgePayload.CODEC);
 ServerLifecycleEvents.SERVER_STARTED.register(NativeServer::start);
 ServerLifecycleEvents.SERVER_STOPPING.register(s->NativeServer.stop());
 ServerTickEvents.END_SERVER_TICK.register(s->NativeServer.tick());
 ServerPlayConnectionEvents.JOIN.register((h,sender,s)->NativeServer.join(h.player));
 ServerPlayConnectionEvents.DISCONNECT.register((h,s)->NativeServer.quit(h.player));
 ServerPlayNetworking.registerGlobalReceiver(BridgePayload.TYPE,(p,c)->c.server().execute(()->NativeServer.receive(c.player(),p.bytes())));
 CommandRegistrationCallback.EVENT.register((d,context,selection)->d.register(Commands.literal("expertbridge")
  .then(Commands.literal("status").executes(c->{c.getSource().sendSuccess(()->Component.literal("ExpertBridge: "+NativeServer.state(c.getSource().getPlayerOrException())),false);return 1;}))
  .then(Commands.literal("download").executes(c->{NativeServer.download(c.getSource().getPlayerOrException());return 1;}))));
 }''');p.write_text(s)
put('neoforge/src/main/resources/META-INF/neoforge.mods.toml',r'''
modLoader="javafml"
loaderVersion="[4,)"
license="All Rights Reserved"
[[mods]]
modId="expertbridge"
version="1.0.0-dev.1"
displayName="ExpertBridge"
description="Dynamic server-declared keybinds. Development build."
[[mixins]]
config="expertbridge.mixins.json"
[[dependencies.expertbridge]]
modId="minecraft"
type="required"
versionRange="[1.21.11]"
side="BOTH"
''')
put('neoforge/src/main/java/dev/expertbridge/neoforge/NeoBridge.java',r'''
package dev.expertbridge.neoforge;
import dev.expertbridge.minecraft.*;
import net.neoforged.fml.common.Mod;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.event.server.*;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.minecraft.server.level.ServerPlayer;
@Mod("expertbridge")
public final class NeoBridge {
 public NeoBridge(IEventBus bus){bus.addListener(this::packets);
  NeoForge.EVENT_BUS.addListener((ServerStartedEvent e)->NativeServer.start(e.getServer()));
  NeoForge.EVENT_BUS.addListener((ServerStoppingEvent e)->NativeServer.stop());
  NeoForge.EVENT_BUS.addListener((ServerTickEvent.Post e)->NativeServer.tick());
  NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent e)->{if(e.getEntity() instanceof ServerPlayer p)NativeServer.join(p);});
  NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent e)->{if(e.getEntity() instanceof ServerPlayer p)NativeServer.quit(p);});
 }
 private void packets(RegisterPayloadHandlersEvent e){e.registrar("1").optional().playBidirectional(BridgePayload.TYPE,BridgePayload.CODEC,(p,c)->NativeServer.receive((ServerPlayer)c.player(),p.bytes()));}
}
''')
put('neoforge/src/main/java/dev/expertbridge/neoforge/NeoClient.java',r'''
package dev.expertbridge.neoforge;
import dev.expertbridge.minecraft.BridgePayload;
import dev.expertbridge.client.ClientBridge;
import net.neoforged.fml.common.Mod;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterClientPayloadHandlersEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
@Mod(value="expertbridge",dist=Dist.CLIENT)
public final class NeoClient {
 public NeoClient(IEventBus bus){
  bus.addListener((RegisterClientPayloadHandlersEvent e)->e.register(BridgePayload.TYPE,(p,c)->ClientBridge.receive(p.bytes())));
  ClientBridge.sender(bytes->PacketDistributor.sendToServer(new BridgePayload(bytes)));
  NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn e)->ClientBridge.join());
  NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->ClientBridge.disconnect());
 }
}
''')
