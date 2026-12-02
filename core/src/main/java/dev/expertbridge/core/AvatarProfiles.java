package dev.expertbridge.core;
import dev.expertbridge.api.Avatars;
import java.io.*;
import java.security.*;
import java.util.*;
/** Deterministic bounded profile codec; no external texture URLs or executable recipe payloads. */
public final class AvatarProfiles {
    private AvatarProfiles(){}
    public static long mask(Set<Avatars.Capability> values){long m=0;for(var c:values)m|=1L<<c.ordinal();return m;}
    public static Set<Avatars.Capability> capabilities(long mask){
        long valid=(1L<<Avatars.Capability.values().length)-1;if((mask&~valid)!=0)throw new IllegalArgumentException("Unknown avatar capabilities");
        var s=EnumSet.noneOf(Avatars.Capability.class);for(var c:Avatars.Capability.values())if((mask&(1L<<c.ordinal()))!=0)s.add(c);return Set.copyOf(s);
    }
    public static byte[] encode(Avatars.Profile p){try{var bytes=new ByteArrayOutputStream();var o=new DataOutputStream(bytes);
        o.writeByte(Avatars.VERSION);o.writeUTF(p.id());o.writeByte(p.mode().ordinal());o.writeLong(mask(p.required()));o.writeBoolean(p.humanoid()!=null);
        if(p.humanoid()!=null){var h=p.humanoid();o.writeByte(h.rootAnchor().ordinal());o.writeByte(h.parameters().size());for(var key:Avatars.Parameter.values())if(h.parameters().containsKey(key)){o.writeByte(key.ordinal());o.writeDouble(h.parameters().get(key));}o.writeLong(h.volumeMask());o.writeUTF(h.volumePixels());o.writeByte(h.volumeScale());}
        o.writeByte(p.passes().size());
        for(var pass:p.passes()){o.writeUTF(pass.id());o.writeByte(pass.anchor().ordinal());o.writeInt(pass.vertices().size());
            for(var v:pass.vertices()){o.writeFloat(v.x());o.writeFloat(v.y());o.writeFloat(v.z());o.writeFloat(v.u());o.writeFloat(v.v());o.writeFloat(v.nx());o.writeFloat(v.ny());o.writeFloat(v.nz());o.writeInt(v.argb());}}
        o.writeByte(p.glyphs().size());for(var g:p.glyphs()){o.writeByte(g.slot());o.writeByte(g.anchor().ordinal());o.writeFloat(g.anchorX());o.writeFloat(g.anchorY());o.writeFloat(g.anchorZ());o.writeUTF(g.text());o.writeBoolean(g.hideFirstPerson());o.writeBoolean(g.hideWithHud());o.writeBoolean(g.requireDistortion());}
        if(bytes.size()>Avatars.MAX_PROFILE_BYTES)throw new IllegalArgumentException("Avatar profile bytes");return bytes.toByteArray();
    }catch(IOException e){throw new UncheckedIOException(e);}}
    public static Avatars.Profile decode(byte[] bytes){if(bytes.length>Avatars.MAX_PROFILE_BYTES)throw new IllegalArgumentException("Avatar profile bytes");
        try{var i=new DataInputStream(new ByteArrayInputStream(bytes));if(i.readUnsignedByte()!=Avatars.VERSION)throw new IllegalArgumentException("Avatar schema");
            String id=i.readUTF();int mode=i.readUnsignedByte();if(mode>=Avatars.Mode.values().length)throw new IllegalArgumentException("Avatar mode");
            var caps=capabilities(i.readLong());Avatars.HumanoidRecipe recipe=null;
            if(i.readBoolean()){int anchor=i.readUnsignedByte(),n=i.readUnsignedByte();if(anchor>=Avatars.RootAnchor.values().length||n>Avatars.Parameter.values().length)throw new IllegalArgumentException("Avatar recipe declaration");var params=new EnumMap<Avatars.Parameter,Double>(Avatars.Parameter.class);for(int k=0;k<n;k++){int key=i.readUnsignedByte();if(key>=Avatars.Parameter.values().length)throw new IllegalArgumentException("Avatar parameter");if(params.put(Avatars.Parameter.values()[key],i.readDouble())!=null)throw new IllegalArgumentException("Duplicate avatar parameter");}recipe=new Avatars.HumanoidRecipe(params,Avatars.RootAnchor.values()[anchor],i.readLong(),i.readUTF(),i.readUnsignedByte());}
            int count=i.readUnsignedByte();if(recipe==null&&count<1||count>Avatars.MAX_PASSES)throw new IllegalArgumentException("Avatar passes");
            var passes=new ArrayList<Avatars.Pass>();int total=0;
            for(int p=0;p<count;p++){String key=i.readUTF();int anchor=i.readUnsignedByte();int n=i.readInt();
                if(anchor>=Avatars.Anchor.values().length||n<4||n%4!=0||n>Avatars.MAX_STATIC_VERTICES||n>(i.available()/36))throw new IllegalArgumentException("Avatar vertex declaration");
                total+=n;if(total>Avatars.MAX_STATIC_VERTICES)throw new IllegalArgumentException("Avatar aggregate vertex budget");
                var vertices=new ArrayList<Avatars.Vertex>(n);for(int v=0;v<n;v++)vertices.add(new Avatars.Vertex(i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readFloat(),i.readInt()));
                passes.add(new Avatars.Pass(key,Avatars.Anchor.values()[anchor],vertices));}
            int glyphCount=i.readUnsignedByte();if(glyphCount>dev.expertbridge.api.AttachedText.MAX_GLYPHS)throw new IllegalArgumentException("Attached text budget");var glyphs=new ArrayList<dev.expertbridge.api.AttachedText.Glyph>();
            for(int g=0;g<glyphCount;g++){int slot=i.readUnsignedByte(),anchor=i.readUnsignedByte();if(anchor>=Avatars.Anchor.values().length)throw new IllegalArgumentException("Attached text anchor");glyphs.add(new dev.expertbridge.api.AttachedText.Glyph(slot,Avatars.Anchor.values()[anchor],i.readFloat(),i.readFloat(),i.readFloat(),i.readUTF(),i.readBoolean(),i.readBoolean(),i.readBoolean()));}
            if(i.available()!=0)throw new IllegalArgumentException("Trailing avatar profile data");return new Avatars.Profile(id,Avatars.Mode.values()[mode],caps,passes,recipe,glyphs);
        }catch(IOException e){throw new IllegalArgumentException("Truncated avatar profile",e);}}
    public static String hash(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new AssertionError(e);}}
}
