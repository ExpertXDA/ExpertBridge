package dev.expertbridge.appearance.common;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Bounded binary sidecar: control data only. Meshes and timeline are local to the client. */
public record EffectPacket(Kind kind, UUID instance, UUID subject, String effect, long seed, boolean death, int ageMs,
                           float yaw,float pitch,float clearance,Preferences preferences) {
 public static final String CHANNEL=dev.expertbridge.api.AppearancePack.SCENE;
 public static final int VERSION=1,MAX_BYTES=256;
 public enum Kind { PLAY,PREVIEW,PAUSE,RESUME,RESET,STOP,SETTINGS,VIEW_RESET }
 public EffectPacket {
  Objects.requireNonNull(kind);Objects.requireNonNull(instance);Objects.requireNonNull(subject);Objects.requireNonNull(effect);Objects.requireNonNull(preferences);
  if(!effect.matches("[a-z0-9_.-]{0,64}")||ageMs<0||ageMs>((effect.startsWith("aura.")||effect.startsWith("trail.")||effect.startsWith("hologram."))?30000:15000)||!Float.isFinite(yaw)||!Float.isFinite(pitch)||!Float.isFinite(clearance)||clearance<0||clearance>8)throw new IllegalArgumentException("invalid scene");
 }
 public byte[] encode(){
  try {var b=new ByteArrayOutputStream();try(var out=new DataOutputStream(b)){out.writeByte(VERSION);out.writeByte(kind.ordinal());uuid(out,instance);uuid(out,subject);out.writeUTF(effect);out.writeLong(seed);out.writeBoolean(death);out.writeInt(ageMs);out.writeFloat(yaw);out.writeFloat(pitch);out.writeFloat(clearance);out.writeByte(preferences.quality().ordinal());out.writeBoolean(preferences.sound());out.writeBoolean(preferences.reducedFlicker());out.writeBoolean(preferences.equipment());}return b.toByteArray();}
  catch(IOException e){throw new UncheckedIOException(e);}
 }
 public static EffectPacket decode(byte[] data){
  if(data.length>MAX_BYTES)throw new IllegalArgumentException("scene too large");
  try(var i=new DataInputStream(new ByteArrayInputStream(data))){
   if(i.readUnsignedByte()!=VERSION)throw new IllegalArgumentException("scene version");
   var result=new EffectPacket(Kind.values()[i.readUnsignedByte()],uuid(i),uuid(i),i.readUTF(),i.readLong(),i.readBoolean(),i.readInt(),i.readFloat(),i.readFloat(),i.readFloat(),new Preferences(Preferences.Quality.values()[i.readUnsignedByte()],i.readBoolean(),i.readBoolean(),i.readBoolean()));
   if(i.available()!=0)throw new IllegalArgumentException("trailing scene bytes");
   return result;
  }catch(IOException|IndexOutOfBoundsException e){throw new IllegalArgumentException("invalid scene",e);}
 }
 /** Bridge scopes native node identity by scope AND display ID before resolving the session anchor. */
 public static UUID logicalAnchor(UUID instance){return UUID.nameUUIDFromBytes((instance+"/"+instance).getBytes(StandardCharsets.UTF_8));}
 public static UUID anchorId(long epoch,UUID instance){return UUID.nameUUIDFromBytes(("expertbridge/world-local/"+epoch+"/"+logicalAnchor(instance)).getBytes(StandardCharsets.UTF_8));}
 private static void uuid(DataOutputStream o,UUID u)throws IOException{o.writeLong(u.getMostSignificantBits());o.writeLong(u.getLeastSignificantBits());}
 private static UUID uuid(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
}