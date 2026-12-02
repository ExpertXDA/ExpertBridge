package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.io.*;
import java.util.*;
public final class SceneMediaWire {
 public static final int MAX_PACKET=32000;
 private SceneMediaWire(){}
 public sealed interface Message permits Features,Set,Stop,Ready,Chunk,Prepared,Use,Forget{}
 public record Features(long epoch,int version)implements Message{}
 public record Set(long epoch,long sequence,UUID token,ActionId owner,SceneMedia.Program program,int lease)implements Message{public Set{Objects.requireNonNull(token);Objects.requireNonNull(owner);Objects.requireNonNull(program);bounds(sequence,lease);}}
 public record Stop(long epoch,long sequence,UUID token)implements Message{public Stop{Objects.requireNonNull(token);if(sequence<1)throw new IllegalArgumentException("Media stop sequence");}}
 public record Ready(long epoch,long sequence,UUID token)implements Message{public Ready{Objects.requireNonNull(token);if(sequence<1)throw new IllegalArgumentException("Media ready sequence");}}
 public record Chunk(long epoch,String hash,int total,int index,byte[] bytes)implements Message{
  public Chunk{digest(hash);Objects.requireNonNull(bytes);if(total<9||total>SceneMediaTimeline.MAX_BYTES||index<0||index>=(total+SceneMediaTimeline.CHUNK_BYTES-1)/SceneMediaTimeline.CHUNK_BYTES||bytes.length!=Math.min(SceneMediaTimeline.CHUNK_BYTES,total-index*SceneMediaTimeline.CHUNK_BYTES))throw new IllegalArgumentException("Media definition chunk");bytes=bytes.clone();}
  @Override public byte[] bytes(){return bytes.clone();}
 }
 public record Prepared(long epoch,String hash,boolean success)implements Message{public Prepared{digest(hash);}}
 public record Forget(long epoch,String hash)implements Message{public Forget{digest(hash);}}
 /** Compact live binding; the immutable timeline must already exist in the session resource cache. */
 public record Use(long epoch,long sequence,UUID token,ActionId owner,UUID scene,UUID actor,ActorControl.Reference reference,SceneMedia.Resource resource,String hash,double offsetTicks,long pass,boolean audioEnabled,int lease)implements Message{
  public Use{bounds(sequence,lease);digest(hash);Objects.requireNonNull(token);Objects.requireNonNull(owner);Objects.requireNonNull(scene);Objects.requireNonNull(actor);Objects.requireNonNull(reference);if(!Double.isFinite(offsetTicks)||Math.abs(offsetTicks)>72000||pass<0)throw new IllegalArgumentException("Media binding bounds");}
  public Use(long epoch,long sequence,UUID token,ActionId owner,SceneMedia.Program p,String hash,int lease){this(epoch,sequence,token,owner,p.scene(),p.actor(),p.reference(),p.resource(),hash,p.offsetTicks(),p.pass(),p.audioEnabled(),lease);}
  public Set resolve(List<SceneMedia.Cue> cues){return new Set(epoch,sequence,token,owner,new SceneMedia.Program(scene,actor,reference,resource,cues,offsetTicks,pass,audioEnabled),lease);}
 }
 private static void bounds(long sequence,int lease){if(sequence<1||lease<50||lease>30000)throw new IllegalArgumentException("Media lease/sequence");}
 private static void digest(String hash){if(hash==null||!hash.matches("[a-f0-9]{64}"))throw new IllegalArgumentException("Media definition digest");}
 private static void id(DataOutputStream o,UUID v)throws IOException{o.writeLong(v.getMostSignificantBits());o.writeLong(v.getLeastSignificantBits());}
 private static UUID id(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
 private static void resource(DataOutputStream o,SceneMedia.Resource r)throws IOException{o.writeBoolean(r!=null);if(r!=null){o.writeUTF(r.namespace());o.writeUTF(r.hash());}}
 private static SceneMedia.Resource resource(DataInputStream i)throws IOException{return i.readBoolean()?new SceneMedia.Resource(i.readUTF(),i.readUTF()):null;}
 private static void reference(DataOutputStream o,ActorControl.Reference r)throws IOException{id(o,r.target());o.writeLong(r.generation());id(o,r.animationSession());}
 private static ActorControl.Reference reference(DataInputStream i)throws IOException{return new ActorControl.Reference(id(i),i.readLong(),id(i));}
 public static byte[] encode(Message m){try{var b=new ByteArrayOutputStream();var o=new DataOutputStream(b);switch(m){
 case Features f->{o.writeByte(0);o.writeLong(f.epoch());o.writeInt(f.version());}
 case Set s->{if(!SceneMedia.inline(s.program().cues()))throw new IllegalArgumentException("Prepare large media timeline first");o.writeByte(1);o.writeLong(s.epoch());o.writeLong(s.sequence());id(o,s.token());o.writeUTF(s.owner().value());var p=s.program();id(o,p.scene());id(o,p.actor());reference(o,p.reference());resource(o,p.resource());o.writeDouble(p.offsetTicks());o.writeLong(p.pass());o.writeBoolean(p.audioEnabled());o.writeByte(p.cues().size());for(var c:p.cues())SceneMediaTimeline.writeCue(o,c);o.writeInt(s.lease());}
 case Stop s->{o.writeByte(2);o.writeLong(s.epoch());o.writeLong(s.sequence());id(o,s.token());}
 case Ready r->{o.writeByte(3);o.writeLong(r.epoch());o.writeLong(r.sequence());id(o,r.token());}
 case Chunk c->{o.writeByte(4);o.writeLong(c.epoch());o.writeUTF(c.hash());o.writeInt(c.total());o.writeInt(c.index());o.writeShort(c.bytes.length);o.write(c.bytes);}
 case Prepared p->{o.writeByte(5);o.writeLong(p.epoch());o.writeUTF(p.hash());o.writeBoolean(p.success());}
 case Use u->{o.writeByte(6);o.writeLong(u.epoch());o.writeLong(u.sequence());id(o,u.token());o.writeUTF(u.owner().value());id(o,u.scene());id(o,u.actor());reference(o,u.reference());resource(o,u.resource());o.writeUTF(u.hash());o.writeDouble(u.offsetTicks());o.writeLong(u.pass());o.writeBoolean(u.audioEnabled());o.writeInt(u.lease());}
 case Forget f->{o.writeByte(7);o.writeLong(f.epoch());o.writeUTF(f.hash());}}
 if(b.size()>MAX_PACKET)throw new IllegalArgumentException("Media packet budget");return b.toByteArray();}catch(IOException e){throw new IllegalArgumentException("Media encoding",e);}}
 public static Message decode(byte[] b){if(b==null||b.length>MAX_PACKET)throw new IllegalArgumentException("Media packet budget");try{var i=new DataInputStream(new ByteArrayInputStream(b));int type=i.readUnsignedByte();long epoch=i.readLong();Message m=switch(type){
 case 0->new Features(epoch,i.readInt());
 case 1->{long seq=i.readLong();UUID token=id(i);ActionId owner=new ActionId(i.readUTF());UUID scene=id(i),actor=id(i);var ref=reference(i);var resource=resource(i);double offset=i.readDouble();long pass=i.readLong();boolean enabled=i.readBoolean();int n=i.readUnsignedByte();if(n<1||n>SceneMedia.MAX_INLINE_CUES)throw new IllegalArgumentException("Media cue count");var cues=new ArrayList<SceneMedia.Cue>();for(int x=0;x<n;x++)cues.add(SceneMediaTimeline.readCue(i));if(!SceneMedia.inline(cues))throw new IllegalArgumentException("Media inline text budget");yield new Set(epoch,seq,token,owner,new SceneMedia.Program(scene,actor,ref,resource,cues,offset,pass,enabled),i.readInt());}
 case 2->new Stop(epoch,i.readLong(),id(i));case 3->new Ready(epoch,i.readLong(),id(i));
 case 4->{String hash=i.readUTF();int total=i.readInt(),index=i.readInt(),length=i.readUnsignedShort();if(length>SceneMediaTimeline.CHUNK_BYTES||length>i.available())throw new IllegalArgumentException("Media chunk budget");yield new Chunk(epoch,hash,total,index,i.readNBytes(length));}
 case 5->new Prepared(epoch,i.readUTF(),i.readBoolean());
 case 6->new Use(epoch,i.readLong(),id(i),new ActionId(i.readUTF()),id(i),id(i),reference(i),resource(i),i.readUTF(),i.readDouble(),i.readLong(),i.readBoolean(),i.readInt());
 case 7->new Forget(epoch,i.readUTF());default->throw new IllegalArgumentException("Media message type");};if(i.available()!=0)throw new IllegalArgumentException("Trailing media packet");return m;}catch(IOException e){throw new IllegalArgumentException("Truncated media packet",e);}}
}
