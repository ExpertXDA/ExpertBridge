package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.io.*;
import java.util.*;

/** Fixed-size bounded extension; unknown clients never receive it before negotiation. */
public final class CameraWire {
    private CameraWire() {}
    public sealed interface Message permits Features, Set, Stop, Pointer {}
    public record Features(long epoch, int version) implements Message {}
    public record Set(long epoch, UUID session, long revision, Cameras.Pose pose,
                      boolean capture, int leaseMillis) implements Message {
        public Set { Objects.requireNonNull(session); Objects.requireNonNull(pose);
            if(revision<1 || leaseMillis<50 || leaseMillis>30000) throw new IllegalArgumentException("Camera lease/revision"); }
    }
    public record Stop(long epoch, UUID session) implements Message { public Stop { Objects.requireNonNull(session); } }
    public record Pointer(long epoch, UUID session, long sequence, double dx, double dy) implements Message {
        public Pointer { Objects.requireNonNull(session);
            if(sequence<1 || !Double.isFinite(dx) || !Double.isFinite(dy) || Math.abs(dx)>32768 || Math.abs(dy)>32768)
                throw new IllegalArgumentException("Pointer bounds"); }
    }
    static void uuid(DataOutputStream o, UUID id) throws IOException { o.writeLong(id.getMostSignificantBits());o.writeLong(id.getLeastSignificantBits()); }
    static UUID uuid(DataInputStream i) throws IOException { return new UUID(i.readLong(),i.readLong()); }
    public static byte[] encode(Message m) {
        try { var b=new ByteArrayOutputStream();var o=new DataOutputStream(b);
            switch(m) {
                case Features f -> { o.writeByte(0);o.writeLong(f.epoch());o.writeInt(f.version()); }
                case Set s -> {o.writeByte(s.pose().nameplateAlignment()!=Cameras.NameplateAlignment.SCREEN_ALIGNED?6:s.pose().perspective()!=Cameras.Perspective.ALL?5:s.pose().control()==null?1:4);o.writeLong(s.epoch());uuid(o,s.session());o.writeLong(s.revision());
                    var p=s.pose();o.writeBoolean(p.actor()!=null);if(p.actor()!=null)uuid(o,p.actor());
                    o.writeInt(p.bone()==null?-1:p.bone().ordinal());o.writeDouble(p.x());o.writeDouble(p.y());o.writeDouble(p.z());
                    o.writeFloat(p.yaw());o.writeFloat(p.pitch());o.writeFloat(p.roll());o.writeBoolean(p.constraints()!=null);if(p.constraints()!=null)constraints(o,p.constraints());o.writeBoolean(p.orbit()!=null);if(p.orbit()!=null){o.writeFloat(p.orbit().sensitivity());o.writeFloat(p.orbit().minimumPitch());o.writeFloat(p.orbit().maximumPitch());o.writeBoolean(p.orbit().seed()!=null);if(p.orbit().seed()!=null){o.writeFloat(p.orbit().seed().yaw());o.writeFloat(p.orbit().seed().pitch());}}o.writeBoolean(p.fov()!=null);if(p.fov()!=null){o.writeFloat(p.fov().minimum());o.writeUTF(p.fov().weightChannel());}o.writeBoolean(s.capture());o.writeInt(s.leaseMillis());if(p.perspective()!=Cameras.Perspective.ALL||p.nameplateAlignment()!=Cameras.NameplateAlignment.SCREEN_ALIGNED){o.writeByte(p.perspective().ordinal());o.writeBoolean(p.control()!=null);}if(p.control()!=null){var c=p.control();o.writeByte(c.authority().ordinal());uuid(o,c.token());o.writeBoolean(c.firstPersonOnly());o.writeBoolean(c.suppressLook());}if(p.perspective()!=Cameras.Perspective.ALL||p.nameplateAlignment()!=Cameras.NameplateAlignment.SCREEN_ALIGNED){o.writeBoolean(p.localLook()!=null);if(p.localLook()!=null){var l=p.localLook();o.writeFloat(l.sensitivity());o.writeFloat(l.minimumYaw());o.writeFloat(l.maximumYaw());o.writeFloat(l.minimumPitch());o.writeFloat(l.maximumPitch());o.writeByte(l.inputPerspective().ordinal());}}if(p.nameplateAlignment()!=Cameras.NameplateAlignment.SCREEN_ALIGNED)o.writeByte(p.nameplateAlignment().ordinal());}
                case Stop s -> {o.writeByte(2);o.writeLong(s.epoch());uuid(o,s.session());}
                case Pointer s -> {o.writeByte(3);o.writeLong(s.epoch());uuid(o,s.session());o.writeLong(s.sequence());o.writeDouble(s.dx());o.writeDouble(s.dy());}
            } return b.toByteArray();
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    public static Message decode(byte[] b) {
        if(b.length>768)throw new IllegalArgumentException("Camera packet limit");
        try {var i=new DataInputStream(new ByteArrayInputStream(b));int type=i.readUnsignedByte();long epoch=i.readLong();
            Message m=switch(type){
                case 0 -> new Features(epoch,i.readInt());
                case 1,4,5,6 -> {UUID token=uuid(i);long revision=i.readLong();UUID actor=i.readBoolean()?uuid(i):null;int bone=i.readInt();
                    if(bone < -1 || bone>=Visuals.Bone.values().length)throw new IllegalArgumentException("Bone");
                    double x=i.readDouble(),y=i.readDouble(),z=i.readDouble();float yaw=i.readFloat(),pitch=i.readFloat(),roll=i.readFloat();CameraConstraints constraints=i.readBoolean()?constraints(i):null;Cameras.Orbit orbit=null;if(i.readBoolean()){float sensitivity=i.readFloat(),minPitch=i.readFloat(),maxPitch=i.readFloat();Cameras.OrbitSeed seed=i.readBoolean()?new Cameras.OrbitSeed(i.readFloat(),i.readFloat()):null;orbit=new Cameras.Orbit(sensitivity,minPitch,maxPitch,seed);}Cameras.Fov fov=i.readBoolean()?new Cameras.Fov(i.readFloat(),i.readUTF()):null;
                    boolean capture=i.readBoolean();int lease=i.readInt();Cameras.Control control=null;
                    Cameras.Perspective perspective=Cameras.Perspective.ALL;boolean controlled=type==4;if(type==5||type==6){int scope=i.readUnsignedByte();if(scope<0||(type==5&&scope==0)||scope>=Cameras.Perspective.values().length)throw new IllegalArgumentException("Camera perspective");perspective=Cameras.Perspective.values()[scope];controlled=i.readBoolean();}
                    if(controlled){int authority=i.readUnsignedByte();if(authority>=Cameras.Authority.values().length)throw new IllegalArgumentException("Camera control authority");control=new Cameras.Control(Cameras.Authority.values()[authority],uuid(i),i.readBoolean(),i.readBoolean());}
                    Cameras.LocalLook look=null;if((type==5||type==6)&&i.readBoolean()){float gain=i.readFloat(),minYaw=i.readFloat(),maxYaw=i.readFloat(),minPitch=i.readFloat(),maxPitch=i.readFloat();int scope=i.readUnsignedByte();if(scope>=Cameras.Perspective.values().length)throw new IllegalArgumentException("Local look input perspective");look=new Cameras.LocalLook(gain,minYaw,maxYaw,minPitch,maxPitch,Cameras.Perspective.values()[scope]);}
                    Cameras.NameplateAlignment alignment=Cameras.NameplateAlignment.SCREEN_ALIGNED;if(type==6){int value=i.readUnsignedByte();if(value<=0||value>=Cameras.NameplateAlignment.values().length)throw new IllegalArgumentException("Camera nameplate alignment");alignment=Cameras.NameplateAlignment.values()[value];}
                    yield new Set(epoch,token,revision,new Cameras.Pose(actor,bone==-1?null:Visuals.Bone.values()[bone],x,y,z,yaw,pitch,roll,constraints,orbit,fov,control,perspective,look,alignment),capture,lease);}
                case 2 -> new Stop(epoch,uuid(i));
                case 3 -> new Pointer(epoch,uuid(i),i.readLong(),i.readDouble(),i.readDouble());
                default -> throw new IllegalArgumentException("Camera packet type");};
            if(i.available()!=0)throw new IllegalArgumentException("Trailing camera data");return m;
        }catch(IOException e){throw new IllegalArgumentException("Truncated camera data",e);}
    }
    private static void constraints(DataOutputStream o,CameraConstraints c)throws IOException{
        o.writeUTF(c.weightChannel());o.writeFloat(c.offsetX());o.writeFloat(c.offsetY());o.writeFloat(c.offsetZ());o.writeFloat(c.rayMargin());o.writeBoolean(c.partner()!=null);
        if(c.partner()!=null){uuid(o,c.partner());o.writeByte(c.partnerBone().ordinal());}
        o.writeFloat(c.centerX());o.writeFloat(c.centerY());o.writeFloat(c.centerZ());o.writeFloat(c.halfX());o.writeFloat(c.halfY());o.writeFloat(c.halfZ());o.writeFloat(c.margin());o.writeFloat(c.maximum());
    }
    private static CameraConstraints constraints(DataInputStream i)throws IOException{
        String channel=i.readUTF();float x=i.readFloat(),y=i.readFloat(),z=i.readFloat(),ray=i.readFloat();UUID partner=null;Visuals.Bone bone=null;
        if(i.readBoolean()){partner=uuid(i);int ordinal=i.readUnsignedByte();if(ordinal>=Visuals.Bone.values().length)throw new IllegalArgumentException("Camera partner bone");bone=Visuals.Bone.values()[ordinal];}
        return new CameraConstraints(channel,x,y,z,ray,partner,bone,i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat());
    }
}
