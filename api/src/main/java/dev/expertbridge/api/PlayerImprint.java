package dev.expertbridge.api;

import java.io.*;
import java.util.*;

/** A captured skin and a short, locally interpolated, absolute pose track for a cosmetic player. */
public final class PlayerImprint {
    public static final String FEATURE = "expertbridge:player_imprint_v1";
    public static final List<String> BONES = List.of("head","torso","upper_arm_r","forearm_r","hand_r",
            "upper_arm_l","forearm_l","hand_l","thigh_r","shin_r","foot_r","thigh_l","shin_l","foot_l");
    public static final int ROW = 1 + 10 * BONES.size();
    public record Skin(UUID owner, String name, String value, String signature, int parts) {
        public Skin {
            Objects.requireNonNull(owner); Objects.requireNonNull(name); Objects.requireNonNull(value); Objects.requireNonNull(signature);
            if (name.length()>64 || value.length()>16384 || signature.length()>4096 || (parts & ~127)!=0)
                throw new IllegalArgumentException("Player imprint skin bounds");
        }
    }
    private final Skin skin;
    private final int rgb, phase, duration, trailCount, phaseAge;
    private final float alpha, trailDelay;
    private final float[][] keys;

    private PlayerImprint(Skin skin,int rgb,float alpha,int phase,int duration,int trailCount,float trailDelay,List<float[]> source,int phaseAge) {
        if (phaseAge<0 || phaseAge>1200 || (rgb & ~0xffffff)!=0 || !Float.isFinite(alpha)||alpha<0||alpha>1||phase<0||phase>4||duration<0||duration>1200
                ||trailCount<0||trailCount>3||!Float.isFinite(trailDelay)||trailDelay<0||trailDelay>20||source.isEmpty()||source.size()>90)
            throw new IllegalArgumentException("Player imprint clip bounds");
        this.phaseAge=phaseAge;this.skin=skin;this.rgb=rgb;this.alpha=alpha;this.phase=phase;this.duration=duration;this.trailCount=trailCount;this.trailDelay=trailDelay;
        keys=new float[source.size()][];
        float previous=-1;
        for(int i=0;i<keys.length;i++) {
            float[] row=source.get(i).clone();
            if(row.length!=ROW || !Float.isFinite(row[0]) || row[0]<=previous || row[0]>duration || (i==0&&row[0]!=0))
                throw new IllegalArgumentException("Player imprint key time");
            for(int j=1;j<ROW;j+=10) {
                for(int k=0;k<10;k++) if(!Float.isFinite(row[j+k])) throw new IllegalArgumentException("Nonfinite player pose");
                for(int k=0;k<3;k++) if(Math.abs(row[j+k])>128||row[j+k+7]<0||row[j+k+7]>32)throw new IllegalArgumentException("Player pose bounds");
                double q=0;for(int k=3;k<7;k++) q+=row[j+k]*row[j+k];
                if(Math.abs(q-1)>.02)throw new IllegalArgumentException("Player joint rotation");
            }
            previous=row[0];keys[i]=row;
        }
    }
    public Skin skin(){return skin;}
    public int rgb(){return rgb;} public float alpha(){return alpha;} public int phase(){return phase;}
    public int phaseAge(){return phaseAge;} public int duration(){return duration;} public int trailCount(){return trailCount;} public float trailDelay(){return trailDelay;}
    public int count(){return keys.length;} public float time(int i){return keys[i][0];}
    public float value(int i,int bone,int component){return keys[i][1+10*bone+component];}

    public static WorldVisuals.DisplayTemplate template(UUID owner,String playerName,String texturesValue,String texturesSignature,
            int skinParts,int rgb,float alpha,int phase,int duration,int trailCount,float trailDelay,List<float[]> keys) {
        return template(owner,playerName,texturesValue,texturesSignature,skinParts,rgb,alpha,phase,duration,trailCount,trailDelay,keys,0);
    }
    public static WorldVisuals.DisplayTemplate template(UUID owner,String playerName,String texturesValue,String texturesSignature,
            int skinParts,int rgb,float alpha,int phase,int duration,int trailCount,float trailDelay,List<float[]> keys,int phaseAge) {
        var clip=new PlayerImprint(new Skin(owner,playerName,texturesValue,texturesSignature,skinParts),rgb,alpha,phase,duration,trailCount,trailDelay,keys,phaseAge);
        try {
            var bytes=new ByteArrayOutputStream();
            try(var out=new DataOutputStream(bytes)) {
                out.writeByte(1);out.writeLong(owner.getMostSignificantBits());out.writeLong(owner.getLeastSignificantBits());
                out.writeUTF(playerName);out.writeUTF(texturesValue);out.writeUTF(texturesSignature);
                out.writeByte(skinParts);out.writeInt(rgb);out.writeFloat(alpha);out.writeByte(phase);out.writeShort(duration);out.writeShort(phaseAge);
                out.writeByte(trailCount);out.writeFloat(trailDelay);out.writeByte(clip.keys.length);
                for(float[] row:clip.keys)for(float f:row)out.writeFloat(f);
            }
            return new WorldVisuals.DisplayTemplate(WorldVisuals.DisplayKind.PLAYER_IMPRINT,bytes.toByteArray());
        } catch(IOException ex){throw new IllegalArgumentException("Player imprint encoding",ex);}
    }
    public static PlayerImprint decode(byte[] bytes) {
        if(bytes.length>65536)throw new IllegalArgumentException("Player imprint bytes");
        try(var in=new DataInputStream(new ByteArrayInputStream(bytes))) {
            if(in.readUnsignedByte()!=1)throw new IllegalArgumentException("Player imprint version");
            var skin=new Skin(new UUID(in.readLong(),in.readLong()),in.readUTF(),in.readUTF(),in.readUTF(),in.readUnsignedByte());
            int rgb=in.readInt();float alpha=in.readFloat();int phase=in.readUnsignedByte(),duration=in.readUnsignedShort(),phaseAge=in.readUnsignedShort(),trails=in.readUnsignedByte();
            float delay=in.readFloat();int count=in.readUnsignedByte();
            if(count<1||count>90||in.available()!=count*ROW*Float.BYTES)throw new IllegalArgumentException("Player imprint key length");
            var keys=new ArrayList<float[]>(count);
            for(int i=0;i<count;i++){var row=new float[ROW];for(int j=0;j<ROW;j++)row[j]=in.readFloat();keys.add(row);}
            return new PlayerImprint(skin,rgb,alpha,phase,duration,trails,delay,keys,phaseAge);
        }catch(IOException ex){throw new IllegalArgumentException("Malformed player imprint",ex);}
    }
}
