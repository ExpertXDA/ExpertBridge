package dev.expertbridge.appearance.common;

import java.util.UUID;
import static dev.expertbridge.appearance.common.FamiliarEvent.*;
import static dev.expertbridge.appearance.common.Accessories.*;

public record AccessoryEvent(UUID owner,long sequence,Gear gear,Look look,long seed,int age,int change,int elapsed,
 int scene,int code,int sceneAge,int mood,int moodAge,int duration,boolean manual,boolean combat,boolean clear,int pair,int pairAge) {
 public static final byte VERSION=6;
 public AccessoryEvent{
  if(pair<0||pair>20||pairAge<0||pairAge>5000||sequence<=0||age<0||(change&~63)!=0||elapsed<0||elapsed>10000||scene< -1||scene>=Kind.values().length||
    (scene<0?code!=0:code==0||sceneAge<0||sceneAge>Kind.values()[scene].duration(code))||
    mood< -1||mood>=Mood.values().length||moodAge<0||moodAge>duration||duration>5000)throw new IllegalArgumentException("Accessory event");
 }
 public byte[] encode(){
  return write(o->{o.writeByte(VERSION);uuid(o,owner);o.writeLong(sequence);o.writeShort(gear.packed());o.writeLong(gear.revision());
   o.writeByte(look.quality().ordinal());o.writeByte(look.range());o.writeByte(look.intensity());o.writeShort(look.flags());
   o.writeLong(seed);o.writeInt(age);o.writeByte(change);o.writeShort(elapsed);o.writeByte(scene);o.writeByte(code);o.writeShort(sceneAge);
   o.writeByte(mood);o.writeShort(moodAge);o.writeShort(duration);o.writeBoolean(manual);o.writeBoolean(combat);o.writeBoolean(clear);o.writeByte(pair);o.writeShort(pairAge);});
 }
 public static AccessoryEvent decode(byte[] b){
  return read(b,VERSION,i->new AccessoryEvent(uuid(i),i.readLong(),Gear.unpack(i.readUnsignedShort(),i.readLong()),
   new Look(Preferences.Quality.values()[i.readUnsignedByte()],i.readUnsignedByte(),i.readUnsignedByte(),i.readUnsignedShort()),
   i.readLong(),i.readInt(),i.readUnsignedByte(),i.readShort(),i.readByte(),i.readByte(),i.readShort(),i.readByte(),i.readShort(),i.readShort(),i.readBoolean(),i.readBoolean(),i.readBoolean(),i.readUnsignedByte(),i.readUnsignedShort()));
 }
}
