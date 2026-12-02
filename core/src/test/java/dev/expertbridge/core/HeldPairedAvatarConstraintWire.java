package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.io.*;
import java.util.*;
public final class HeldPairedAvatarConstraintWire {
 public static final int MAX_PACKET=1024, PRESENTATION_OFFER_VERSION=9;
 private HeldPairedAvatarConstraintWire(){}
 public sealed interface Message permits Features,Set,Stop,Ready,PresentationFeatures,PairedSet{}
 public record Features(long epoch,int version) implements Message {public Features{if(version<0||version>AvatarConstraints.VERSION)throw new IllegalArgumentException("Peer version");}}
 public record Set(long epoch,AvatarConstraints.Grant grant) implements Message {public Set{Objects.requireNonNull(grant);}}
 public record Stop(long epoch,UUID token) implements Message {public Stop{Objects.requireNonNull(token);}}
 public record Ready(long epoch,UUID token,long revision) implements Message {public Ready{Objects.requireNonNull(token);if(revision<1)throw new IllegalArgumentException("Peer revision");}}
 public record PresentationFeatures(long epoch) implements Message {}
 public record PairedSet(long epoch,AvatarConstraints.Grant grant,PeerPresentationPolicy policy,PairedPresentationSnapshot snapshot) implements Message {
  public PairedSet {Objects.requireNonNull(grant);Objects.requireNonNull(policy);Objects.requireNonNull(snapshot);if(policy.mode()!=PeerPresentationPolicy.Mode.OBSERVER_BUFFERED||!snapshot.matches(grant.state()))throw new IllegalArgumentException("Paired presentation mismatch");}
 }
 private static void uuid(DataOutputStream o,UUID id)throws IOException{o.writeLong(id.getMostSignificantBits());o.writeLong(id.getLeastSignificantBits());}
 private static UUID uuid(DataInputStream i)throws IOException{return new UUID(i.readLong(),i.readLong());}
 private static void binding(DataOutputStream o,AvatarContacts.BindingRef b)throws IOException{uuid(o,b.token());uuid(o,b.actor());o.writeUTF(b.hash());o.writeLong(b.revision());}
 private static AvatarContacts.BindingRef binding(DataInputStream i)throws IOException{return new AvatarContacts.BindingRef(uuid(i),uuid(i),i.readUTF(),i.readLong());}
 private static void point(DataOutputStream o,AvatarConstraints.Point p)throws IOException{o.writeDouble(p.x());o.writeDouble(p.y());o.writeDouble(p.z());}
 private static AvatarConstraints.Point point(DataInputStream i)throws IOException{return new AvatarConstraints.Point(i.readDouble(),i.readDouble(),i.readDouble());}
 public static byte[] encode(Message m){try{var b=new ByteArrayOutputStream();var o=new DataOutputStream(b);switch(m){
  case PresentationFeatures f->{o.writeByte(4);o.writeLong(f.epoch());}
  case PairedSet p->{o.writeByte(5);o.writeLong(p.epoch());byte[] grant=encode(new Set(p.epoch(),p.grant()));o.writeShort(grant.length);o.write(grant);o.writeShort(p.policy().maxLagMs());o.writeDouble(p.policy().maxRootOffsetMeters());var r=p.snapshot().roots();point(o,r.leader());o.writeFloat(r.leaderHeading());point(o,r.follower());o.writeFloat(r.followerHeading());o.writeLong(p.snapshot().sampledAtMillis());}
  case Features f->{o.writeByte(0);o.writeLong(f.epoch());o.writeInt(f.version());}
  case Set s->{o.writeByte(1);o.writeLong(s.epoch());var g=s.grant();uuid(o,g.token());uuid(o,g.scene());o.writeUTF(g.owner().value());binding(o,g.leader());binding(o,g.follower());o.writeByte(g.kind().ordinal());point(o,g.from());o.writeFloat(g.fromYaw());o.writeLong(g.revision());o.writeInt(g.leaseMillis());var t=g.state();o.writeDouble(t.elapsed());o.writeFloat(t.heading());o.writeDouble(t.distance());o.writeFloat(t.speed());point(o,t.follower());}
  case Stop s->{o.writeByte(2);o.writeLong(s.epoch());uuid(o,s.token());}
  case Ready s->{o.writeByte(3);o.writeLong(s.epoch());uuid(o,s.token());o.writeLong(s.revision());}
 }byte[] data=b.toByteArray();if(data.length>MAX_PACKET)throw new IllegalArgumentException("Peer packet budget");return data;}catch(IOException e){throw new UncheckedIOException(e);}}
 public static Message decode(byte[] data){if(data.length>MAX_PACKET)throw new IllegalArgumentException("Peer packet budget");try{var i=new DataInputStream(new ByteArrayInputStream(data));int type=i.readUnsignedByte();long epoch=i.readLong();Message m=switch(type){
  case 4->new PresentationFeatures(epoch);
  case 5->{int n=i.readUnsignedShort();if(n<1||n>MAX_PACKET||n>i.available())throw new IllegalArgumentException("Paired embedded size");byte[] nested=i.readNBytes(n);if(nested[0]!=1)throw new IllegalArgumentException("Paired embedded tag");Message raw=decode(nested);if(!(raw instanceof Set g)||g.epoch()!=epoch)throw new IllegalArgumentException("Paired epoch");int lag=i.readUnsignedShort();var policy=new PeerPresentationPolicy(PeerPresentationPolicy.Mode.OBSERVER_BUFFERED,lag,lag,i.readDouble());var roots=new PairedPresentationSnapshot.PointPair(point(i),i.readFloat(),point(i),i.readFloat());yield new PairedSet(epoch,g.grant(),policy,new PairedPresentationSnapshot(roots,i.readLong()));}
  case 0->new Features(epoch,i.readInt());
  case 1->{UUID token=uuid(i),scene=uuid(i);ActionId owner=new ActionId(i.readUTF());var a=binding(i);var b=binding(i);int kind=i.readUnsignedByte();if(kind>=AvatarConstraints.Kind.values().length)throw new IllegalArgumentException("Peer kind");var from=point(i);float yaw=i.readFloat();long rev=i.readLong();int lease=i.readInt();var state=new AvatarConstraints.State(i.readDouble(),i.readFloat(),i.readDouble(),i.readFloat(),point(i));yield new Set(epoch,new AvatarConstraints.Grant(token,scene,owner,a,b,AvatarConstraints.Kind.values()[kind],from,yaw,rev,lease,state));}
  case 2->new Stop(epoch,uuid(i));case 3->new Ready(epoch,uuid(i),i.readLong());default->throw new IllegalArgumentException("Peer packet type");};if(i.available()!=0)throw new IllegalArgumentException("Trailing peer data");return m;}catch(IOException e){throw new IllegalArgumentException("Truncated peer data",e);}}
}
