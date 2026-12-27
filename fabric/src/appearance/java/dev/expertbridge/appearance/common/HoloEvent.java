package dev.expertbridge.appearance.common;

import java.util.UUID;
import static dev.expertbridge.appearance.common.FamiliarEvent.*;
import static dev.expertbridge.appearance.common.Holograms.*;

public record HoloEvent(UUID id,UUID owner,Kind kind,long seed,long sequence,long revision,double x,double y,double z,float yaw,
                        long age,State state,int forced,int elapsed,int pairs,Look look) {
 public enum State{PREVIEW,INVALID,SHOW,EXIT,CLEAR}
 public static final byte VERSION=5;
 public HoloEvent{
  if(sequence<=0||revision<0||!Double.isFinite(x+y+z+yaw)||Math.abs(yaw)>360||age< -5000||forced< -1||forced>2||elapsed<0||elapsed>15000||pairs<0||pairs>15)throw new IllegalArgumentException("Hologram");
 }
 public byte[] encode(){
  return write(o->{o.writeByte(VERSION);uuid(o,id);uuid(o,owner);o.writeByte(kind.ordinal());o.writeLong(seed);o.writeLong(sequence);o.writeLong(revision);
   o.writeDouble(x);o.writeDouble(y);o.writeDouble(z);o.writeFloat(yaw);o.writeLong(age);o.writeByte(state.ordinal());o.writeByte(forced);o.writeShort(elapsed);
   o.writeByte(pairs);o.writeByte(look.quality().ordinal());o.writeByte(look.range());o.writeByte(look.glow());o.writeByte(look.flags());});
 }
 public static HoloEvent decode(byte[] bytes){
  return read(bytes,VERSION,i->new HoloEvent(uuid(i),uuid(i),Kind.values()[i.readUnsignedByte()],i.readLong(),i.readLong(),i.readLong(),
   i.readDouble(),i.readDouble(),i.readDouble(),i.readFloat(),i.readLong(),State.values()[i.readUnsignedByte()],i.readByte(),i.readUnsignedShort(),
   i.readUnsignedByte(),Look.of(i.readUnsignedByte(),i.readUnsignedByte(),i.readUnsignedByte(),i.readUnsignedByte())));
 }
 public record Input(UUID session,long step,int key){
  public Input{if(step<1||key<1||key>7)throw new IllegalArgumentException("Placement input");}
  public byte[] encode(){return write(o->{o.writeByte(VERSION);uuid(o,session);o.writeLong(step);o.writeByte(key);});}
  public static Input decode(byte[] bytes){return read(bytes,VERSION,i->new Input(uuid(i),i.readLong(),i.readUnsignedByte()));}
 }
}
