package dev.expertbridge.appearance.common;

import java.util.UUID;
import static dev.expertbridge.appearance.common.FamiliarEvent.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.*;
public record SkinEvent(UUID owner,long serial,Outfit outfit,Look look,long clock,int hand,int type,int elapsed,boolean combat,boolean clear) {
 public static final byte VERSION=7;
 public SkinEvent {
  if(serial<=0||hand< -1||hand>1||type< -1||type>=12||clock<0||elapsed<0||elapsed>9000||
    (hand==-1)!=(type==-1)||type>=0&&outfit.skin(TYPES[type])==null)throw new IllegalArgumentException("Invalid equipment state");
 }
 public byte[] encode(){
  return write(o->{o.writeByte(VERSION);uuid(o,owner);o.writeLong(serial);o.writeLong(outfit.bits());o.writeLong(outfit.revision());
   o.writeByte(look.quality().ordinal());o.writeByte(look.intensity());o.writeShort(look.flags());o.writeLong(clock);
   o.writeByte(hand);o.writeByte(type);o.writeShort(elapsed);o.writeBoolean(combat);o.writeBoolean(clear);});
 }
 public static SkinEvent decode(byte[] b){
  return read(b,VERSION,i->new SkinEvent(uuid(i),i.readLong(),new Outfit(i.readLong(),i.readLong()),
   new Look(Preferences.Quality.values()[i.readUnsignedByte()],i.readUnsignedByte(),i.readUnsignedShort()),
   i.readLong(),i.readByte(),i.readByte(),i.readUnsignedShort(),i.readBoolean(),i.readBoolean()));
 }
}
