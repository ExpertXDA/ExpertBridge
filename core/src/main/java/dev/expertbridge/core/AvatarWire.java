package dev.expertbridge.core;
import dev.expertbridge.api.Avatars;
import java.io.*;
import java.util.*;
/** Avatar v1 transport: bounded chunks, sessions/revisions, no full replacement implied. */
public final class AvatarWire {
 /** Existing Features envelope, server-to-client offer only. Profile schema remains7. */
 public static final int INITIAL_SOURCE_OFFER_VERSION=8;
 /** Existing Features envelope;9/10 belong to peer-presentation offers. No capability mask change. */
 public static final int EQUIPMENT_LIGHTING_OFFER_VERSION=11,EQUIPMENT_LIGHTING_ACK_VERSION=12;
 /** Version 13 is reserved by the separately developed follower presentation experiment. */
 public static final int INITIAL_STREAM_OFFER_VERSION=14,INITIAL_STREAM_ACK_VERSION=15;
 // 16/17 and 18/19 identified earlier source-only prototypes. Never negotiate them as this format.
 public static final int PEER_PROGRAM_OFFER_VERSION=20,PEER_PROGRAM_ACK_VERSION=21;
 public static final int ADVANCED_PEER_OFFER_VERSION=22,ADVANCED_PEER_ACK_VERSION=23;
 public static final int ROOTED_PEER_OFFER_VERSION=24,ROOTED_PEER_ACK_VERSION=25;
 public static final int RELATIVE_PROGRAM_OFFER_VERSION=26,RELATIVE_PROGRAM_ACK_VERSION=27;
 public static final int AUTHORED_PEER_BASE_OFFER_VERSION=28,AUTHORED_PEER_BASE_ACK_VERSION=29;
 public static final int MAX_PACKET=25000, CHUNK=24576;
 private AvatarWire(){}
 public sealed interface Message permits Features,Asset,Bind,Stop,Contact,Ready,Prepare,AssetReady,Evicted,GatedBind,InitialSourceFeatures {}
 public record Features(long epoch,Avatars.Support support) implements Message {public Features{Objects.requireNonNull(support);}}
 public record Asset(long epoch,String hash,int total,int offset,byte[] bytes) implements Message {
  public Asset{Avatars.hash(hash);Objects.requireNonNull(bytes);if(total<1||total>Avatars.MAX_PROFILE_BYTES||offset<0||offset>=total||offset%CHUNK!=0||bytes.length!=Math.min(CHUNK,total-offset))throw new IllegalArgumentException("Avatar asset bounds");bytes=bytes.clone();}
  @Override public byte[] bytes(){return bytes.clone();}
 }
 public record Bind(long epoch,Avatars.Binding binding,int leaseMillis) implements Message {public Bind{Objects.requireNonNull(binding);lease(leaseMillis);}}
 /** New opt-in tag; legacy Bind bytes are unchanged. Null source means dormant. */
 public record InitialSourceFeatures(long epoch) implements Message {}
 public record GatedBind(long epoch,Avatars.Binding binding,int leaseMillis,dev.expertbridge.api.ActorControl.Reference source) implements Message {public GatedBind{Objects.requireNonNull(binding);lease(leaseMillis);}}
 public record Prepare(long epoch,String hash,UUID request) implements Message {public Prepare{Avatars.hash(hash);Objects.requireNonNull(request);}}
 public record AssetReady(long epoch,String hash,UUID request) implements Message {public AssetReady{Avatars.hash(hash);Objects.requireNonNull(request);}}
 public record Evicted(long epoch,String hash) implements Message {public Evicted{Avatars.hash(hash);}}
 public record Ready(long epoch,Avatars.Binding binding) implements Message {public Ready{Objects.requireNonNull(binding);}}
 public record Stop(long epoch,UUID token) implements Message {public Stop{Objects.requireNonNull(token);}}
 public record Contact(long epoch,Avatars.Contact intent) implements Message {public Contact{Objects.requireNonNull(intent);}}
 public static void lease(int lease){if(lease<50||lease>30000)throw new IllegalArgumentException("Avatar lease 50..30000ms");}
 private static void uuid(DataOutputStream o,UUID id)throws IOException{o.writeLong(id.getMostSignificantBits());o.writeLong(id.getLeastSignificantBits());}
 private static UUID uuid(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
 private static void placement(DataOutputStream o,Avatars.Placement p)throws IOException{o.writeBoolean(p!=null);if(p!=null){o.writeUTF(p.dimension());o.writeDouble(p.x());o.writeDouble(p.y());o.writeDouble(p.z());o.writeFloat(p.heading());o.writeFloat(p.scale());o.writeBoolean(p.relativeToActor());}}
 private static Avatars.Placement placement(DataInputStream i)throws IOException{return i.readBoolean()?new Avatars.Placement(i.readUTF(),i.readDouble(),i.readDouble(),i.readDouble(),i.readFloat(),i.readFloat(),i.readBoolean()):null;}
 public static byte[] encode(Message message){try{var b=new ByteArrayOutputStream();var o=new DataOutputStream(b);
  switch(message){
   case Features f->{o.writeByte(0);o.writeLong(f.epoch);o.writeByte(f.support.version());o.writeLong(AvatarProfiles.mask(f.support.capabilities()));}
   case Asset a->{o.writeByte(1);o.writeLong(a.epoch);o.writeUTF(a.hash);o.writeInt(a.total);o.writeInt(a.offset);o.writeShort(a.bytes.length);o.write(a.bytes);}
   case Bind s->{o.writeByte(2);o.writeLong(s.epoch);uuid(o,s.binding.token());uuid(o,s.binding.actor());o.writeUTF(s.binding.profileHash());o.writeLong(s.binding.revision());placement(o,s.binding.placement());o.writeInt(s.leaseMillis);}
   case InitialSourceFeatures f->{o.writeByte(10);o.writeLong(f.epoch);}
   case GatedBind s->{o.writeByte(9);o.writeLong(s.epoch);uuid(o,s.binding.token());uuid(o,s.binding.actor());o.writeUTF(s.binding.profileHash());o.writeLong(s.binding.revision());placement(o,s.binding.placement());o.writeInt(s.leaseMillis);o.writeBoolean(s.source!=null);if(s.source!=null){uuid(o,s.source.target());o.writeLong(s.source.generation());uuid(o,s.source.animationSession());}}
   case Prepare p->{o.writeByte(6);o.writeLong(p.epoch);o.writeUTF(p.hash);uuid(o,p.request);}
   case AssetReady a->{o.writeByte(7);o.writeLong(a.epoch);o.writeUTF(a.hash);uuid(o,a.request);}
   case Evicted e->{o.writeByte(8);o.writeLong(e.epoch);o.writeUTF(e.hash);}
   case Ready r->{o.writeByte(5);o.writeLong(r.epoch);uuid(o,r.binding.token());uuid(o,r.binding.actor());o.writeUTF(r.binding.profileHash());o.writeLong(r.binding.revision());placement(o,r.binding.placement());}
   case Stop s->{o.writeByte(3);o.writeLong(s.epoch);uuid(o,s.token);}
   case Contact c->{o.writeByte(4);o.writeLong(c.epoch);var v=c.intent;uuid(o,v.binding());o.writeLong(v.frame());o.writeLong(v.sequence());o.writeUTF(v.surface());o.writeFloat(v.x());o.writeFloat(v.y());o.writeFloat(v.z());o.writeFloat(v.nx());o.writeFloat(v.ny());o.writeFloat(v.nz());o.writeFloat(v.pressure());}
  }if(b.size()>MAX_PACKET)throw new IllegalArgumentException("Avatar packet limit");return b.toByteArray();
 }catch(IOException e){throw new UncheckedIOException(e);}}
 public static Message decode(byte[] bytes){if(bytes.length>MAX_PACKET)throw new IllegalArgumentException("Avatar packet limit");try{var i=new DataInputStream(new ByteArrayInputStream(bytes));int tag=i.readUnsignedByte();long epoch=i.readLong();
  Message result=switch(tag){
   case 0->new Features(epoch,new Avatars.Support(i.readUnsignedByte(),AvatarProfiles.capabilities(i.readLong())));
   case 1->{String hash=i.readUTF();int total=i.readInt(),offset=i.readInt(),len=i.readUnsignedShort();if(len>CHUNK||len>i.available())throw new IllegalArgumentException("Avatar chunk size");yield new Asset(epoch,hash,total,offset,i.readNBytes(len));}
   case 2->new Bind(epoch,new Avatars.Binding(uuid(i),uuid(i),i.readUTF(),i.readLong(),placement(i)),i.readInt());
   case 10->new InitialSourceFeatures(epoch);
   case 9->{var binding=new Avatars.Binding(uuid(i),uuid(i),i.readUTF(),i.readLong(),placement(i));int lease=i.readInt();var source=i.readBoolean()?new dev.expertbridge.api.ActorControl.Reference(uuid(i),i.readLong(),uuid(i)):null;yield new GatedBind(epoch,binding,lease,source);}
   case 6->new Prepare(epoch,i.readUTF(),uuid(i));
   case 7->new AssetReady(epoch,i.readUTF(),uuid(i));
   case 8->new Evicted(epoch,i.readUTF());
   case 5->new Ready(epoch,new Avatars.Binding(uuid(i),uuid(i),i.readUTF(),i.readLong(),placement(i)));
   case 3->new Stop(epoch,uuid(i));
   case 4->new Contact(epoch,new Avatars.Contact(uuid(i),i.readLong(),i.readLong(),i.readUTF(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat()));
   default->throw new IllegalArgumentException("Avatar packet type");};if(i.available()!=0)throw new IllegalArgumentException("Trailing avatar packet");return result;
 }catch(IOException e){throw new IllegalArgumentException("Truncated avatar packet",e);}}
}
