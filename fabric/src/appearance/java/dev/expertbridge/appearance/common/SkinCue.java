package dev.expertbridge.appearance.common;

import java.nio.ByteBuffer;
import java.util.UUID;
import static dev.expertbridge.appearance.common.EquipmentSkins.*;
/** Optional visual accent bound to one accepted world scene and its viewer. */
public record SkinCue(UUID instance,Theme theme,int intensity){
 public static final byte VERSION=8;
 public SkinCue{if(intensity<1||intensity>100)throw new IllegalArgumentException("intensity");}
 public byte[] encode(){
  return ByteBuffer.allocate(19).put(VERSION).putLong(instance.getMostSignificantBits()).putLong(instance.getLeastSignificantBits()).put((byte)theme.ordinal()).put((byte)intensity).array();
 }
 public static SkinCue decode(byte[] bytes){
  if(bytes.length!=19||bytes[0]!=VERSION||Byte.toUnsignedInt(bytes[17])>=Theme.values().length)throw new IllegalArgumentException("cue");
  var b=ByteBuffer.wrap(bytes,1,16);return new SkinCue(new UUID(b.getLong(),b.getLong()),Theme.values()[bytes[17]],bytes[18]);
 }
}
