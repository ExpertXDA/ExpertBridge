package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Exact format-8 sparse tangent syntax and bounded malicious input, without game/network. */
class SparseScalarCodecTest {
    private static final Rig RIG = new Rig(new ActionId("test:rig"), 1,
            List.of(new Bone("root", null, Transform.rotate(Quaternion.IDENTITY), Set.of(Channel.ROTATION))));
    private static ScalarTrack curve(String name, int count, int mode) {
        double[] packed = new double[count * 3];
        for (int i = 0; i < count; i++) {
            packed[i*3] = i == 0 ? -0.0 : i / 7.0;
            packed[i*3+1] = i == 0 ? -0.0 : mode == 4 ? i / 7.0 : (float)(i / 7.0);
            packed[i*3+2] = switch (mode) {
                case 1 -> i == count/2 ? -0.0 : 0.0;
                case 2, 4 -> i == count/2 ? 1.0 / 7 : 0.0;
                case 3 -> i == 0 ? -0.0 : i / 7.0;
                default -> 0.0;
            };
        }
        return ScalarTrack.fromPacked(name, ScalarUnit.DEGREES, CurveInterpolation.HERMITE, packed);
    }
    private static Clip clip(List<ScalarTrack> curves, boolean sparse, boolean sampled) {
        ScalarProgram program = sampled ? new ScalarProgram(List.of(ScalarNode.time(),
                new ScalarNode(ScalarOp.SAMPLE_TRACK,0,-1,-1,0)),
                List.of(new ScalarOutput("out", ScalarUnit.DEGREES,1)),curves) : null;
        return new Clip(new ActionId("test:sparse"), RIG, MAX_DURATION, List.of(), List.of(),
                sampled ? List.of() : curves, 0, MAX_DURATION, program, true, sparse);
    }
    private static void raw(double a, double b) { assertEquals(Double.doubleToRawLongBits(a),Double.doubleToRawLongBits(b)); }
    @Test void exactZeroRareSignedZeroDenseAndDoubleValuesRoundTrip() {
        for (boolean sampled : List.of(false,true)) for (int mode=0;mode<5;mode++) {
            Clip original=clip(List.of(curve("x",73,mode),curve("y",73,mode)),true,sampled);
            byte[] encoded=AnimationWire.encodeClip(original);assertEquals(8,encoded[0]);
            Clip decoded=AnimationWire.decodeClip(encoded);assertEquals(original,decoded);
            assertArrayEquals(encoded,AnimationWire.encodeClip(decoded));
            var a=sampled?original.scalarProgram().curves():original.scalarTracks();
            var b=sampled?decoded.scalarProgram().curves():decoded.scalarTracks();
            for(int c=0;c<a.size();c++)for(int k=0;k<a.get(c).keyCount();k++){
                raw(a.get(c).keyTime(k),b.get(c).keyTime(k));raw(a.get(c).keyValue(k),b.get(c).keyValue(k));raw(a.get(c).keyTangent(k),b.get(c).keyTangent(k));
            }
            for(double time:List.of(0.,0.1,1.,Math.nextDown(1.),Math.nextUp(1.),9.,100.))
                assertEquals(AnimationMath.sampleScalars(original,time),AnimationMath.sampleScalars(decoded,time));
            assertThrows(UnsupportedOperationException.class,()->b.getFirst().keys().clear());
            byte[] old=AnimationWire.encodeClip(clip(a,false,sampled));
            assertEquals(mode==1||mode==2||mode==4,encoded.length<old.length);
            if(mode==0||mode==3){old[0]=8;assertArrayEquals(old,encoded);}
        }
    }
    @Test void oldConstructorIsFormatSevenAndNewOptInRequiresCompact() {
        var c=clip(List.of(curve("x",100,2)),false,false);
        var old=new Clip(c.id(),c.rig(),c.durationMs(),c.tracks(),c.markers(),c.scalarTracks(),0,c.durationMs(),null,true);
        assertFalse(old.sparseScalarTangents());assertEquals(7,AnimationWire.encodeClip(old)[0]);
        assertEquals(old,AnimationWire.decodeClip(AnimationWire.encodeClip(old)));
        assertThrows(IllegalArgumentException.class,()->new Clip(c.id(),c.rig(),c.durationMs(),c.tracks(),c.markers(),c.scalarTracks(),0,c.durationMs(),null,false,true));
    }
    @FunctionalInterface interface Writer { void write(DataOutputStream out) throws IOException; }
    private static byte[] wire(int format, Writer body) throws IOException {
        var bytes=new ByteArrayOutputStream();var out=new DataOutputStream(bytes);
        out.writeByte(format);out.writeUTF("test:malformed");out.writeInt(MAX_DURATION);
        out.writeUTF("test:rig");out.writeInt(1);out.writeByte(1);
        out.writeUTF("root");out.writeUTF("");out.writeByte(0);out.writeByte(2);
        out.writeByte(0);out.writeInt(0);out.writeInt(MAX_DURATION);body.write(out);
        return bytes.toByteArray();
    }
    private static void vector(DataOutputStream out,int count) throws IOException {
        out.writeShort(1);out.writeShort(count);for(int k=0;k<count;k++)out.writeDouble(k);
    }
    private static void header(DataOutputStream out,int index,int flags) throws IOException {
        out.writeUTF("x");out.writeByte(0);out.writeByte(CurveInterpolation.HERMITE.ordinal());out.writeShort(index);out.writeByte(flags);
    }
    private static void reject(String text, byte[] bytes) {
        var e=assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(bytes));
        assertTrue(e.getMessage().contains(text),e.toString());
    }
    @Test void sparseFlagsAreImpossibleToSmuggleIntoFormatSeven() throws Exception {
        for(int flags:new int[]{4,5,6,7,8,255})reject("curve header",wire(7,out->{vector(out,10);out.writeShort(1);header(out,0,flags);}));
        for(int flags:new int[]{6,7,8,255})reject("curve header",wire(8,out->{vector(out,10);out.writeShort(1);header(out,0,flags);}));
        reject("curve header",wire(8,out->{vector(out,10);out.writeShort(1);header(out,1,5);}));
    }
    @Test void masksRejectTruncationUnusedBitsAndInsufficientSelectedPayloadBeforeKeys() throws Exception {
        reject("tangent mask",wire(8,out->{vector(out,10);out.writeShort(1);header(out,0,5);out.writeByte(0);}));
        reject("tangent mask",wire(8,out->{vector(out,10);out.writeShort(1);header(out,0,5);out.writeByte(0);out.writeByte(4);}));
        reject("key payload",wire(8,out->{vector(out,10);out.writeShort(1);header(out,0,5);out.writeByte(255);out.writeByte(3);for(int k=0;k<10;k++)out.writeFloat(0);}));
        byte[] valid=AnimationWire.encodeClip(clip(List.of(curve("x",17,2)),true,false));
        for(int cut=0;cut<valid.length;cut++){byte[] truncated=Arrays.copyOf(valid,cut);assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(truncated));}
        byte[] extra=Arrays.copyOf(valid,valid.length+8192);reject("Trailing",extra);
    }
    @Test void arbitraryFixedMasksPreserveEverySelectedRawDouble() throws Exception {
        Random random=new Random(731);
        for(int run=0;run<50;run++){
            int n=1+random.nextInt(150);byte[] mask=new byte[(n+7)/8];random.nextBytes(mask);if(n%8!=0)mask[mask.length-1]&=(1<<(n%8))-1;
            double[] values=new double[n],tangents=new double[n];for(int k=0;k<n;k++){values[k]=k/7.;if((mask[k/8]&(1<<(k%8)))!=0)tangents[k]=k%3==0?-0.:k/13.;}
            byte[] data=wire(8,out->{vector(out,n);out.writeShort(1);header(out,0,4);out.write(mask);for(int k=0;k<n;k++){out.writeDouble(values[k]);if((mask[k/8]&(1<<(k%8)))!=0)out.writeDouble(tangents[k]);}out.writeBoolean(false);out.writeByte(0);});
            var track=AnimationWire.decodeClip(data).scalarTracks().getFirst();
            for(int k=0;k<n;k++){raw(values[k],track.keyValue(k));raw(tangents[k],track.keyTangent(k));}
        }
    }
    @Test void countsAndAliasBudgetsAreNotDiscountedBySparseWireBytes() throws Exception {
        reject("time vector count",wire(8,out->out.writeShort(1025)));
        reject("time vector budget",wire(8,out->{out.writeShort(1);out.writeShort(65535);}));
        reject("track count",wire(8,out->{out.writeShort(0);out.writeShort(1025);}));
        reject("decoded key budget",wire(8,out->{vector(out,60000);out.writeShort(6);for(int c=0;c<6;c++){header(out,0,5);if(c<5){out.write(new byte[7500]);for(int k=0;k<60000;k++)out.writeFloat(0);}}}));
        reject("bytes limit",new byte[AnimationWire.ASSET_BYTES+1]);
        var curves=new ArrayList<ScalarTrack>();for(int i=0;i<6;i++)curves.add(curve("x"+i,60000,0));
        assertThrows(IllegalArgumentException.class,()->clip(curves,true,false));
    }
    private static Clip cached(int count,boolean dense) {
        var tracks=new ArrayList<ScalarTrack>();var bones=new ArrayList<>(AvatarRigSchema.BONES);
        for(int i=0;count>0;i++){
            int n=Math.min(count,dense?40000:57500);count-=n;double[] keys=new double[n*3];
            for(int k=0;k<n;k++){keys[k*3]=k;keys[k*3+1]=dense?k/7.:k%2;keys[k*3+2]=dense?1./7:(k==n/2?-0.:0.);}
            tracks.add(ScalarTrack.fromPacked("bone."+bones.get(i)+".rx",ScalarUnit.DEGREES,CurveInterpolation.HERMITE,keys));
        }
        return new Clip(new ActionId("test:cache_000"),AvatarRigSchema.rig(),MAX_DURATION,List.of(),List.of(),tracks,0,MAX_DURATION,null,true,true);
    }
    private static Clip rename(Clip clip,int index){return new Clip(new ActionId("test:cache_"+String.format("%03d",index)),clip.rig(),clip.durationMs(),clip.tracks(),clip.markers(),clip.scalarTracks(),clip.loopStartMs(),clip.loopEndMs(),clip.scalarProgram(),true,true);}
    @Test void sparseAssetsObeyIndependentEncodedDecodedCacheAndOperationBudgets() {
        for(boolean decodedWins:List.of(true,false)){
            Clip template=cached(decodedWins?345000:80000,!decodedWins);
            int encoded=AnimationWire.encodeClip(template).length;
            int byDecoded=(int)(MAX_CACHED_DECODED_BYTES/template.estimatedDecodedBytes()),byEncoded=(32*1024*1024)/encoded;
            assertEquals(decodedWins,byDecoded<byEncoded);int allowed=Math.min(byDecoded,byEncoded);
            var server=new ServerAnimations(()->0,(viewer,packet)->{},actor->null,owner->true,e->{throw e;});var owner=server.owner("test");
            try{for(int i=0;i<allowed;i++)owner.registerClip(rename(template,i));assertThrows(IllegalStateException.class,()->owner.registerClip(rename(template,allowed)));}
            finally{owner.close();server.shutdown();}
            assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleScalars(template,1,new AnimationExpressions.Budget(1)));
        }
    }

}
