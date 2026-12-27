package dev.expertbridge.appearance.common;

import java.util.*;
import static dev.expertbridge.appearance.common.FamiliarEvent.*;

public record TrailEvent(UUID id,UUID owner,String type,long seed,long revision,long age,int phase,boolean combat,
                        State state,Trails.Look look,String aura,String pet,Trails.Mode mode){
 public static final byte VERSION=4;
 public enum State {ACTIVE,EXIT,CLEAR,PREVIEW}
 public TrailEvent{
  if(Trails.get(type)==null||age<0||phase< -1||phase>Trails.get(type).duration()||revision<=0||
    !aura.isEmpty()&&Auras.get(aura)==null||!pet.isEmpty()&&Familiars.get(pet)==null)throw new IllegalArgumentException("Invalid trail");
 }
 public byte[] encode(){
  return write(o->{o.writeByte(VERSION);uuid(o,id);uuid(o,owner);o.writeUTF(type);o.writeLong(seed);o.writeLong(revision);
   o.writeLong(age);o.writeInt(phase);o.writeBoolean(combat);o.writeByte(state.ordinal());o.writeByte(look.quality().ordinal());
   o.writeByte(look.intensity());o.writeBoolean(look.dim());o.writeBoolean(look.echoes());o.writeBoolean(look.synergy());
   o.writeBoolean(look.finale());o.writeUTF(aura);o.writeUTF(pet);o.writeByte(mode.ordinal());});
 }
 public static TrailEvent decode(byte[] bytes){
  return read(bytes,VERSION,i->new TrailEvent(uuid(i),uuid(i),i.readUTF(),i.readLong(),i.readLong(),i.readLong(),i.readInt(),
    i.readBoolean(),State.values()[i.readUnsignedByte()],new Trails.Look(Preferences.Quality.values()[i.readUnsignedByte()],
    i.readUnsignedByte(),i.readBoolean(),i.readBoolean(),i.readBoolean(),i.readBoolean()),i.readUTF(),i.readUTF(),Trails.Mode.values()[i.readUnsignedByte()]));
 }
}
