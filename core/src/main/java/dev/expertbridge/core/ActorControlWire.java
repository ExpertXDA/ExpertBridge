package dev.expertbridge.core;
import dev.expertbridge.api.ActorControl;
import java.io.*;
import java.util.*;
/** Bounded extension. No client-provided movement coordinates are accepted by the server. */
public final class ActorControlWire {
 private ActorControlWire(){}public static final int MAX_PACKET=512,INPUT_FREEZE_OFFER=4,INPUT_FREEZE_ACK=5,PEER_SYNC_OFFER=6,PEER_SYNC_ACK=7,PEER_SYNC_NOCLIP_OFFER=8,PEER_SYNC_NOCLIP_ACK=9;
 public sealed interface Message permits Features,Set,Stop,Ready{}
 public record Features(long epoch,int version)implements Message{}
 public record Set(long epoch,long sequence,UUID token,UUID actor,UUID scene,ActorControl.Trajectory trajectory,int lease)implements Message{
  public Set {Objects.requireNonNull(token);Objects.requireNonNull(actor);Objects.requireNonNull(scene);Objects.requireNonNull(trajectory);if(sequence<1||lease<50||lease>30000)throw new IllegalArgumentException("Actor lease/sequence");}
 }
 public record Stop(long epoch,long sequence,UUID token)implements Message{public Stop{Objects.requireNonNull(token);if(sequence<1)throw new IllegalArgumentException("Actor stop sequence");}}
 public record Ready(long epoch,long sequence,UUID token,UUID scene)implements Message{public Ready{Objects.requireNonNull(token);Objects.requireNonNull(scene);if(sequence<1)throw new IllegalArgumentException("Actor ACK sequence");}}
 private static void id(DataOutputStream out,UUID u)throws IOException{out.writeLong(u.getMostSignificantBits());out.writeLong(u.getLeastSignificantBits());}
 private static UUID id(DataInputStream in)throws IOException{return new UUID(in.readLong(),in.readLong());}
 public static byte[] encode(Message m){try{var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);switch(m){
  case Features f->{out.writeByte(0);out.writeLong(f.epoch);out.writeInt(f.version);}
  case Set s->{out.writeByte(1);out.writeLong(s.epoch);out.writeLong(s.sequence);id(out,s.token);id(out,s.actor);id(out,s.scene);var r=s.trajectory.reference();id(out,r.target());out.writeLong(r.generation());id(out,r.animationSession());var p=s.trajectory.origin();out.writeUTF(p.world());out.writeDouble(p.x());out.writeDouble(p.y());out.writeDouble(p.z());out.writeFloat(p.yaw());out.writeByte(s.trajectory.mode().ordinal());out.writeFloat(s.trajectory.inputScale());out.writeInt(s.lease);}
  case Stop s->{out.writeByte(2);out.writeLong(s.epoch);out.writeLong(s.sequence);id(out,s.token);}
  case Ready r->{out.writeByte(3);out.writeLong(r.epoch);out.writeLong(r.sequence);id(out,r.token);id(out,r.scene);}
 }if(bytes.size()>MAX_PACKET)throw new IllegalArgumentException("Actor packet budget");return bytes.toByteArray();}catch(IOException e){throw new UncheckedIOException(e);}}
 public static Message decode(byte[] data){if(data.length>MAX_PACKET)throw new IllegalArgumentException("Actor packet budget");try{var in=new DataInputStream(new ByteArrayInputStream(data));int type=in.readUnsignedByte();long epoch=in.readLong();Message m=switch(type){
 case 0->new Features(epoch,in.readInt());
 case 1->{long seq=in.readLong();UUID token=id(in),actor=id(in),scene=id(in);var reference=new ActorControl.Reference(id(in),in.readLong(),id(in));var origin=new ActorControl.Origin(in.readUTF(),in.readDouble(),in.readDouble(),in.readDouble(),in.readFloat());int mode=in.readUnsignedByte();if(mode>=ActorControl.RootMode.values().length)throw new IllegalArgumentException("Actor root mode");yield new Set(epoch,seq,token,actor,scene,new ActorControl.Trajectory(reference,origin,ActorControl.RootMode.values()[mode],in.readFloat()),in.readInt());}
 case 2->new Stop(epoch,in.readLong(),id(in));case 3->new Ready(epoch,in.readLong(),id(in),id(in));default->throw new IllegalArgumentException("Actor packet type");};if(in.available()!=0)throw new IllegalArgumentException("Trailing actor packet");return m;}catch(IOException e){throw new IllegalArgumentException("Truncated actor packet",e);}}
}
