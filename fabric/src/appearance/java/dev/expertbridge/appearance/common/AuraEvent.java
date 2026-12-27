package dev.expertbridge.appearance.common;

import java.util.*;
import static dev.expertbridge.appearance.common.FamiliarEvent.*;

/** Scene channel v3, opt-in. Time values are elapsed server milliseconds at the estimated reception time. */
public record AuraEvent(UUID id,UUID owner,String type,long seed,long revision,long age,int sceneAge,String rule,long pairAge,
                        boolean combat,State state,Auras.Look look,String companion){
 public static final byte VERSION=3;
 public enum State {ACTIVE,EXIT,CLEAR,PREVIEW}
 public AuraEvent {
  if(Auras.get(type)==null||revision<=0||age<0||sceneAge< -1||sceneAge>13000||pairAge< -1||
     !rule.isEmpty()&&CosmeticSynergyRegistry.DEFAULT.get(rule)==null||
     !companion.isEmpty()&&Familiars.get(companion)==null)throw new IllegalArgumentException("Invalid aura");
 }
 public byte[] encode(){
  return write(o->{o.writeByte(VERSION);uuid(o,id);uuid(o,owner);o.writeUTF(type);o.writeLong(seed);o.writeLong(revision);
   o.writeLong(age);o.writeInt(sceneAge);o.writeUTF(rule);o.writeLong(pairAge);o.writeBoolean(combat);o.writeByte(state.ordinal());
   o.writeByte(look.quality().ordinal());o.writeByte(look.intensity());o.writeBoolean(look.sound());o.writeBoolean(look.dim());
   o.writeBoolean(look.echoes());o.writeBoolean(look.synergy());o.writeUTF(companion);});
 }
 public static AuraEvent decode(byte[] data){
  return read(data,VERSION,i->new AuraEvent(uuid(i),uuid(i),i.readUTF(),i.readLong(),i.readLong(),i.readLong(),
   i.readInt(),i.readUTF(),i.readLong(),i.readBoolean(),State.values()[i.readUnsignedByte()],
   new Auras.Look(Preferences.Quality.values()[i.readUnsignedByte()],i.readUnsignedByte(),i.readBoolean(),
    i.readBoolean(),i.readBoolean(),i.readBoolean()),i.readUTF()));
 }
}
