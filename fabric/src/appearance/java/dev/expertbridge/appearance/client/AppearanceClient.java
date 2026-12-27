package dev.expertbridge.appearance.client;

import dev.expertbridge.client.ClientSceneExtensions;
import dev.expertbridge.appearance.common.*;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.*;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

public final class AppearanceClient {
 private AppearanceClient() {}
 public record Payload(byte[] bytes) implements CustomPacketPayload {
  static final Type<Payload> TYPE=new Type<>(Identifier.parse(EffectPacket.CHANNEL));
  static final StreamCodec<RegistryFriendlyByteBuf,Payload> CODEC=new StreamCodec<>(){
   @Override public Payload decode(RegistryFriendlyByteBuf b){int n=b.readableBytes();if(n>EffectPacket.MAX_BYTES)throw new IllegalArgumentException("scene payload");byte[] data=new byte[n];b.readBytes(data);return new Payload(data);}
   @Override public void encode(RegistryFriendlyByteBuf b,Payload p){b.writeBytes(p.bytes);}
  };
  @Override public Type<Payload> type(){return TYPE;}
 }
 public record Notice(ArrivalNotice arrival) implements CustomPacketPayload {
  static final Type<Notice> TYPE=new Type<>(Identifier.parse(ArrivalNotice.CHANNEL));
  static final StreamCodec<RegistryFriendlyByteBuf,Notice> CODEC=new StreamCodec<>(){
   @Override public Notice decode(RegistryFriendlyByteBuf b){
    if(b.readableBytes()!=ArrivalNotice.SIZE)throw new IllegalArgumentException("arrival notice");
    byte[] data=new byte[ArrivalNotice.SIZE];b.readBytes(data);return new Notice(ArrivalNotice.decode(data));
   }
   @Override public void encode(RegistryFriendlyByteBuf b,Notice n){b.writeBytes(n.arrival.encode());}
  };
  @Override public Type<Notice> type(){return TYPE;}
 }
 public record CameraPreference(boolean enabled) implements CustomPacketPayload {
  static final Type<CameraPreference> TYPE=new Type<>(Identifier.parse(DeathCameraPreference.CHANNEL));
  static final StreamCodec<RegistryFriendlyByteBuf,CameraPreference> CODEC=new StreamCodec<>(){
   @Override public CameraPreference decode(RegistryFriendlyByteBuf b){if(b.readableBytes()!=1)throw new IllegalArgumentException("camera preference size");return new CameraPreference(DeathCameraPreference.decode(new byte[]{b.readByte()}));}
   @Override public void encode(RegistryFriendlyByteBuf b,CameraPreference p){b.writeBytes(DeathCameraPreference.encode(p.enabled));}
  };
  @Override public Type<CameraPreference> type(){return TYPE;}
 }
 public record ArrivalPayload(byte value) implements CustomPacketPayload {
  static final Type<ArrivalPayload> TYPE=new Type<>(Identifier.parse(ArrivalControl.CHANNEL));
  static final StreamCodec<RegistryFriendlyByteBuf,ArrivalPayload> CODEC=new StreamCodec<>(){
   @Override public ArrivalPayload decode(RegistryFriendlyByteBuf b){if(b.readableBytes()!=1)throw new IllegalArgumentException("arrival packet");byte v=b.readByte();if(v!=0&&v!=1)throw new IllegalArgumentException("arrival flag");return new ArrivalPayload(v);}
   @Override public void encode(RegistryFriendlyByteBuf b,ArrivalPayload p){b.writeByte(p.value);}
  };
  @Override public Type<ArrivalPayload> type(){return TYPE;}
 }
 private static boolean active;
 static boolean active(){return active && ClientSceneExtensions.connected();}

 static void endSession(){
  if(!active)return;
  active=false;
  InscriptionWorld.clear();
  PresetPreview.clear();
 }

 // Receiving a Bridge welcome alone is not consent or evidence of a cosmetics server.
 private static boolean available(){
  var mc=net.minecraft.client.Minecraft.getInstance();
  return mc.player!=null && mc.level!=null && mc.getConnection()!=null
    && ClientSceneExtensions.connected() && ClientPlayNetworking.canSend(Payload.TYPE);
 }

 private static boolean accept(Scenes scenes){
  if(!available() || !AppearanceSession.ready())return false;
  active=true;
  scenes.prepareLevel();
  return true;
 }

 static void arrivalSignal(boolean ready){
  if(active() && ClientPlayNetworking.canSend(ArrivalPayload.TYPE))
   ClientPlayNetworking.send(new ArrivalPayload((byte)(ready?1:0)));
 }

 public static void initialize(){
  var scenes=new Scenes();
  FamiliarWorld.init();
  InscriptionWorld.init();
  AppearanceSession.initialize(scenes);
  PayloadTypeRegistry.playC2S().register(Payload.TYPE,Payload.CODEC);
  PayloadTypeRegistry.playS2C().register(Payload.TYPE,Payload.CODEC);
  PayloadTypeRegistry.playS2C().register(Notice.TYPE,Notice.CODEC);
  PayloadTypeRegistry.playS2C().register(ArrivalPayload.TYPE,ArrivalPayload.CODEC);
  PayloadTypeRegistry.playC2S().register(ArrivalPayload.TYPE,ArrivalPayload.CODEC);
  PayloadTypeRegistry.playS2C().register(CameraPreference.TYPE,CameraPreference.CODEC);
  ClientPlayNetworking.registerGlobalReceiver(Notice.TYPE,(packet,ctx)->{
   if(accept(scenes))scenes.notice(packet.arrival());
  });
  ClientPlayNetworking.registerGlobalReceiver(ArrivalPayload.TYPE,(packet,ctx)->{
   if(accept(scenes) && ClientPlayNetworking.canSend(ArrivalPayload.TYPE))ArrivalCamera.enabled(packet.value()==1);
  });
  ClientPlayNetworking.registerGlobalReceiver(CameraPreference.TYPE,(packet,ctx)->{
   if(accept(scenes))DeathCamera.enabled(packet.enabled());
  });
  ClientPlayNetworking.registerGlobalReceiver(Payload.TYPE,(packet,ctx)->{
   if(!accept(scenes))return;
   try {
      if(packet.bytes().length>0&&packet.bytes()[0]==FamiliarEvent.VERSION)FamiliarWorld.accept(FamiliarEvent.decode(packet.bytes()));
      else if(packet.bytes().length>0&&packet.bytes()[0]==SkinCue.VERSION)scenes.cue(SkinCue.decode(packet.bytes()));
      else if(packet.bytes().length>0&&packet.bytes()[0]==SkinEvent.VERSION)SkinWorld.accept(SkinEvent.decode(packet.bytes()));
      else if(packet.bytes().length>0&&packet.bytes()[0]==AccessoryEvent.VERSION)AccessoryWorld.accept(AccessoryEvent.decode(packet.bytes()));
      else if(packet.bytes().length>0&&packet.bytes()[0]==HoloEvent.VERSION)HoloWorld.accept(HoloEvent.decode(packet.bytes()));
      else if(packet.bytes().length>0&&packet.bytes()[0]==TrailEvent.VERSION)TrailWorld.accept(TrailEvent.decode(packet.bytes()));
      else if(packet.bytes().length>0&&packet.bytes()[0]==AuraEvent.VERSION)AuraWorld.accept(AuraEvent.decode(packet.bytes()));
      else scenes.receive(EffectPacket.decode(packet.bytes()));
   } catch(IllegalArgumentException ex){
    com.mojang.logging.LogUtils.getLogger().warn("Cosmetic scene rejected");
   }
  });
  ClientTickEvents.END_CLIENT_TICK.register(client->{
   AppearanceSession.tick(available());
   if(!accept(scenes)){
    if(active && !AppearanceSession.ready())scenes.disconnect();
    return;
   }
   scenes.tick();
   FamiliarWorld.tick();
   HoloWorld.tick();
   AccessoryWorld.tick();
   SkinWorld.tick();
   ArrivalCamera.readyTick();
   AuraWorld.tick();
   TrailWorld.tick();
   InscriptionWorld.tick();
  });
 }
}
