package dev.expertbridge.appearance.common;

import java.io.*;
import java.util.*;

/** Version 2 on the existing scene channel. Only clients that opted in get these events. */
public record FamiliarEvent(UUID id,UUID owner,String type,String name,String clip,long seed,long revision,int age,
                            double x,double y,double z,Preferences.Quality quality,boolean sound,boolean dim) {
 public static final byte VERSION=2;
 public static final UUID NONE=new UUID(0,0);
 public FamiliarEvent {
  if(Familiars.get(type)==null||!Familiars.name(name).equals(name)||!clip.matches("[a-z_]{1,16}")||
    revision<=0||age<0||!Double.isFinite(x+y+z)||Math.abs(x)>31e6||Math.abs(z)>31e6||Math.abs(y)>31e6||
    clip.equals("awakening")&&!type.equals(Familiars.SHARD))throw new IllegalArgumentException("Invalid familiar event");
 }
 public byte[] encode(){
  return write(o->{o.writeByte(VERSION);uuid(o,id);uuid(o,owner);o.writeUTF(type);o.writeUTF(name);o.writeUTF(clip);
   o.writeLong(seed);o.writeLong(revision);o.writeInt(age);o.writeDouble(x);o.writeDouble(y);o.writeDouble(z);
   o.writeByte(quality.ordinal());o.writeBoolean(sound);o.writeBoolean(dim);});
 }
 public static FamiliarEvent decode(byte[] bytes){
  return read(bytes,i->new FamiliarEvent(uuid(i),uuid(i),i.readUTF(),i.readUTF(),i.readUTF(),i.readLong(),i.readLong(),i.readInt(),
    i.readDouble(),i.readDouble(),i.readDouble(),Preferences.Quality.values()[i.readUnsignedByte()],i.readBoolean(),i.readBoolean()));
 }
 public record Request(UUID instance,long revision,String action,float distance){
  public Request {
   if(!action.matches("[a-z_]{1,12}")||!Float.isFinite(distance)||distance<0||distance>4||
      (action.equals("ready")?(!instance.equals(NONE)||revision!=0):(instance.equals(NONE)||revision<1)))throw new IllegalArgumentException("Familiar gesture");
  }
  public byte[] encode(){return write(o->{o.writeByte(VERSION);uuid(o,instance);o.writeLong(revision);o.writeUTF(action);o.writeFloat(distance);});}
  public static Request decode(byte[] bytes){return read(bytes,i->new Request(uuid(i),i.readLong(),i.readUTF(),i.readFloat()));}
 }
 static void uuid(DataOutputStream o,UUID u)throws IOException{o.writeLong(u.getMostSignificantBits());o.writeLong(u.getLeastSignificantBits());}
 static UUID uuid(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
 interface Writer {void accept(DataOutputStream o)throws IOException;}
 interface Reader<T> {T apply(DataInputStream i)throws IOException;}
 static byte[] write(Writer writer){
  try(var b=new ByteArrayOutputStream();var o=new DataOutputStream(b)){
   writer.accept(o);return b.toByteArray();
  }catch(IOException ex){throw new UncheckedIOException(ex);}
 }
 private static <T>T read(byte[] data,Reader<T> decoder){return read(data,VERSION,decoder);}
 static <T>T read(byte[] data,int version,Reader<T> decoder){
  if(data.length>EffectPacket.MAX_BYTES)throw new IllegalArgumentException("Familiar bounds");
  try(var i=new DataInputStream(new ByteArrayInputStream(data))){
   if(i.readUnsignedByte()!=version)throw new IllegalArgumentException("Familiar version");
   T result=decoder.apply(i);if(i.available()!=0)throw new IllegalArgumentException("Trailing bytes");return result;
  }catch(IOException|IndexOutOfBoundsException ex){throw new IllegalArgumentException("Malformed familiar event",ex);}
 }
}
