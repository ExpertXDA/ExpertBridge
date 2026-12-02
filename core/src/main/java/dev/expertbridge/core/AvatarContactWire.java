package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.io.*;
import java.util.*;
/** Separate bounded transport: a server grant is the only source of local contact authority. */
public final class AvatarContactWire {
 public static final int MAX_PACKET=4096;
 private AvatarContactWire(){}
 public sealed interface Message permits Features,Set,Stop,Intent,Release,State {}
 public record Features(long epoch,int version) implements Message {public Features{if(version<0||version>AvatarContacts.VERSION)throw new IllegalArgumentException("Contact version");}}
 public record Set(long epoch,AvatarContacts.Grant grant) implements Message {public Set{Objects.requireNonNull(grant);}}
 public record State(long epoch,UUID token,AvatarContacts.Snapshot snapshot) implements Message {public State{Objects.requireNonNull(token);Objects.requireNonNull(snapshot);}}
 public record Release(long epoch,UUID token) implements Message {public Release{Objects.requireNonNull(token);}}
 public record Stop(long epoch,UUID token) implements Message {public Stop{Objects.requireNonNull(token);}}
 public record Intent(long epoch,UUID token,long sequence,long frame,float x,float y,float weight,float pressureFade,float pressure,int heldFlags) implements Message {
  public Intent(long epoch,UUID token,long sequence,long frame,float x,float y,float weight,float pressureFade,float pressure){this(epoch,token,sequence,frame,x,y,weight,pressureFade,pressure,0);}
  public Intent{AvatarContacts.held(heldFlags);Objects.requireNonNull(token);AvatarContacts.intent(sequence,frame,x,y,weight,pressureFade,pressure);}
 }
 private static void uuid(DataOutputStream o,UUID id)throws IOException{o.writeLong(id.getMostSignificantBits());o.writeLong(id.getLeastSignificantBits());}
 private static UUID uuid(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
 private static void binding(DataOutputStream o,AvatarContacts.BindingRef b)throws IOException{uuid(o,b.token());uuid(o,b.actor());o.writeUTF(b.hash());o.writeLong(b.revision());}
 private static AvatarContacts.BindingRef binding(DataInputStream i)throws IOException{return new AvatarContacts.BindingRef(uuid(i),uuid(i),i.readUTF(),i.readLong());}
 private static void point(DataOutputStream o,AvatarContacts.Point p)throws IOException{
  o.writeUTF(p.bone());o.writeByte(p.mode());o.writeByte(p.face());o.writeBoolean(p.anchored());o.writeFloat(p.anchorX());o.writeFloat(p.anchorY());o.writeFloat(p.anchorZ());o.writeFloat(p.u());o.writeFloat(p.v());o.writeFloat(p.area());o.writeFloat(p.radius());o.writeFloat(p.depth());o.writeFloat(p.reachLimit());for(var axis:p.headProgram().axes())FreeTouchWire.expression(o,axis);
 }
 private static AvatarContacts.Point point(DataInputStream i)throws IOException{return new AvatarContacts.Point(i.readUTF(),i.readUnsignedByte(),i.readUnsignedByte(),i.readBoolean(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),new ContactHeadProgram(List.of(FreeTouchWire.expression(i),FreeTouchWire.expression(i),FreeTouchWire.expression(i))));}

 private static void snapshot(DataOutputStream o,AvatarContacts.Snapshot s)throws IOException{o.writeLong(s.sequence());o.writeFloat(s.x());o.writeFloat(s.y());o.writeBoolean(s.pressureHeld());}
 private static AvatarContacts.Snapshot snapshot(DataInputStream i)throws IOException{return new AvatarContacts.Snapshot(i.readLong(),i.readFloat(),i.readFloat(),i.readBoolean());}
 public static byte[] encode(Message m){try{var b=new ByteArrayOutputStream();var o=new DataOutputStream(b);
  switch(m){
   case Features f->{o.writeByte(0);o.writeLong(f.epoch());o.writeInt(f.version());}
   case Set s->{o.writeByte(1);o.writeLong(s.epoch());var g=s.grant();uuid(o,g.token());uuid(o,g.scene());o.writeUTF(g.owner().value());binding(o,g.actor());binding(o,g.target());o.writeLong(g.revision());o.writeInt(g.leaseMillis());o.writeFloat(g.range());point(o,g.point());o.writeByte(g.input().pressureButton());o.writeBoolean(g.input().guiScaleAware());o.writeDouble(g.input().pointerGain());o.writeBoolean(g.inputEnabled());snapshot(o,g.snapshot());}
   case State s->{o.writeByte(5);o.writeLong(s.epoch());uuid(o,s.token());snapshot(o,s.snapshot());}
   case Release s->{o.writeByte(4);o.writeLong(s.epoch());uuid(o,s.token());}
   case Stop s->{o.writeByte(2);o.writeLong(s.epoch());uuid(o,s.token());}
   case Intent e->{o.writeByte(3);o.writeLong(e.epoch());uuid(o,e.token());o.writeLong(e.sequence());o.writeLong(e.frame());o.writeFloat(e.x());o.writeFloat(e.y());o.writeFloat(e.weight());o.writeFloat(e.pressureFade());o.writeFloat(e.pressure());o.writeByte(e.heldFlags());}
  }
  byte[] data=b.toByteArray();if(data.length>MAX_PACKET)throw new IllegalArgumentException("Contact packet budget");return data;
 }catch(IOException e){throw new UncheckedIOException(e);}}
 public static Message decode(byte[] data){if(data.length>MAX_PACKET)throw new IllegalArgumentException("Contact packet budget");try{
  var i=new DataInputStream(new ByteArrayInputStream(data));int type=i.readUnsignedByte();long epoch=i.readLong();Message message=switch(type){
   case 0->new Features(epoch,i.readInt());
   case 1->new Set(epoch,new AvatarContacts.Grant(uuid(i),uuid(i),new ActionId(i.readUTF()),binding(i),binding(i),i.readLong(),i.readInt(),i.readFloat(),point(i),new AvatarContacts.InputPolicy(i.readUnsignedByte(),i.readBoolean(),i.readDouble()),i.readBoolean(),snapshot(i)));
   case 2->new Stop(epoch,uuid(i));
   case 3->new Intent(epoch,uuid(i),i.readLong(),i.readLong(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readUnsignedByte());
   case 5->new State(epoch,uuid(i),snapshot(i));
   case 4->new Release(epoch,uuid(i));
   default->throw new IllegalArgumentException("Contact packet type");};
  if(i.available()!=0)throw new IllegalArgumentException("Trailing contact data");return message;
 }catch(IOException e){throw new IllegalArgumentException("Truncated contact data",e);}}
}
