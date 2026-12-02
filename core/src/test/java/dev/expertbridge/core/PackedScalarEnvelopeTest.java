package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real constructors, decoder and server-cache admission; no game, sockets or native code. */
class PackedScalarEnvelopeTest {
    private static final Rig RIG = new Rig(new ActionId("test:rig"), 1,
            List.of(new Bone("root", null, Transform.rotate(Quaternion.IDENTITY), Set.of(Channel.ROTATION))));
    private static List<ScalarTrack> curves(int count, String prefix, boolean wide) {
        return curves(count,prefix,wide,MAX_COMPACT_TRACK_KEYS);
    }
    private static List<ScalarTrack> curves(int count,String prefix,boolean wide,int perTrack) {
        var result = new ArrayList<ScalarTrack>();
        for (int i = 0; count > 0; i++) {
            int n = Math.min(count, perTrack); count -= n;
            double[] keys = new double[n * 3];
            for (int k = 0; k < n; k++) {
                keys[3*k] = k;
                keys[3*k+1] = wide ? k / 7.0 : k % 2;
                keys[3*k+2] = wide ? 1.0/3 : 0;
            }
            result.add(ScalarTrack.fromPacked(prefix + i, ScalarUnit.UNITLESS, CurveInterpolation.STEP, keys));
        }
        return result;
    }
    private static ScalarProgram program(List<ScalarTrack> curves) {
        return new ScalarProgram(List.of(ScalarNode.time(), new ScalarNode(ScalarOp.SAMPLE_TRACK,0,-1,-1,0)),
                List.of(new ScalarOutput("sampled", ScalarUnit.UNITLESS, 1)), curves);
    }
    private static Clip clip(List<ScalarTrack> direct, ScalarProgram program) {
        return new Clip(new ActionId("test:envelope"), RIG, MAX_COMPACT_TRACK_KEYS,
                List.of(), List.of(), direct, 0, MAX_COMPACT_TRACK_KEYS, program, true);
    }
    @Test void packedCeilingComesFromPayloadAndMandatoryMetadataStillWins() {
        assertEquals(200000, MAX_COMPACT_KEYS); assertEquals(349525, MAX_PACKED_SCALAR_KEYS);
        assertEquals(MAX_CLIP_DECODED_BYTES / 24, MAX_PACKED_SCALAR_KEYS);
        // Six track headers and one rig bone are mandatory, not extra free space.
        int last = (int)((MAX_CLIP_DECODED_BYTES - 4096 - 1024 - 6*512) / 24);
        assertEquals(349184, last);
        Clip accepted = clip(curves(last,"d",false),null);
        assertEquals(MAX_CLIP_DECODED_BYTES, accepted.estimatedDecodedBytes());
        byte[] full=AnimationWire.encodeClip(accepted);
        assertEquals(accepted, AnimationWire.decodeClip(full));
        // Trailing markers reserve their metadata before reading/allocating marker bodies.
        byte[] marker=full.clone();marker[marker.length-1]=1;
        rejects("decoded memory budget",marker);
        assertThrows(IllegalArgumentException.class, () -> clip(curves(last+1,"d",false),null));
        assertThrows(IllegalArgumentException.class, () -> clip(curves(MAX_PACKED_SCALAR_KEYS,"d",false),null));
        assertDoesNotThrow(() -> program(curves(MAX_PACKED_SCALAR_KEYS,"p",false)));
        assertThrows(IllegalArgumentException.class, () -> program(curves(MAX_PACKED_SCALAR_KEYS+1,"p",false)));
        // Ordinary clips keep their 20k contract even when storage fits easily.
        assertThrows(IllegalArgumentException.class, () -> new Clip(accepted.id(),RIG,accepted.durationMs(),
                List.of(),List.of(),curves(MAX_KEYS+1,"ordinary",false),0,accepted.durationMs()));
        assertThrows(IllegalArgumentException.class, () -> ScalarTrack.fromPacked("oversized",ScalarUnit.UNITLESS,
                CurveInterpolation.STEP,new double[(MAX_COMPACT_TRACK_KEYS+1)*3]));
    }
    @Test void exactDirectAndSampledAggregateBoundaryChargesAllMetadata() {
        int directKeys = 180000;
        // Six direct + six sampled tracks; two nodes and one output.
        // Shorter shared vectors keep this exact decoded boundary within2MiB wire.
        int last = (int)((MAX_CLIP_DECODED_BYTES - 4096 - 1024 - 12*512 - 2*80 - 384) / 24);
        Clip accepted = clip(curves(directKeys,"d",false,30000),program(curves(last-directKeys,"p",false,30000)));
        assertTrue(accepted.estimatedDecodedBytes() <= MAX_CLIP_DECODED_BYTES);
        assertTrue(MAX_CLIP_DECODED_BYTES - accepted.estimatedDecodedBytes() < 24);
        assertEquals(accepted,AnimationWire.decodeClip(AnimationWire.encodeClip(accepted)));
        assertThrows(IllegalArgumentException.class, () -> clip(curves(directKeys,"d",false,30000),
                program(curves(last-directKeys+1,"p",false,30000))));
        assertThrows(IllegalArgumentException.class, () -> new ScalarProgram(List.of(ScalarNode.time()),
                List.of(new ScalarOutput("x",ScalarUnit.UNITLESS,0)),Collections.nCopies(129,curves(1,"x",false).getFirst())));
    }
    @Test void bothHistoricalCountEdgesRequireExplicitSchemaNineAndSendNoOldChunks() {
        var messages = new HashMap<UUID,List<byte[]>>();
        var delivery = new AnimationDelivery(()->0,(viewer,packet)->messages.computeIfAbsent(viewer,k->new ArrayList<>()).add(packet),e->{throw e;});
        UUID old = UUID.randomUUID(), modern = UUID.randomUUID();
        delivery.negotiate(old,1,8);delivery.negotiate(modern,1,9);
        for (int count : new int[]{MAX_COMPACT_KEYS, MAX_COMPACT_KEYS+1, 287936}) {
            Clip clip = clip(curves(count,"d",false),null);
            assertTrue(clip.requiresPackedScalarStorage()); // Old estimator already fails before200k.
            assertFalse(delivery.supports(old,clip)); assertTrue(delivery.supports(modern,clip));
            var asset = new AnimationAsset(clip,AnimationWire.encodeClip(clip));
            delivery.beginTick();assertFalse(delivery.deliver(old,asset));
            assertTrue(messages.getOrDefault(old,List.of()).isEmpty());
            delivery.assetReady(old,asset.hash);assertFalse(delivery.verified(old,asset.hash));
            assertEquals(7,asset.data[0]);
        }
    }
    @FunctionalInterface private interface Writer { void write(DataOutputStream out) throws IOException; }
    private static byte[] wire(int transformKeys, Writer sections) throws IOException {
        var bytes = new ByteArrayOutputStream();var out = new DataOutputStream(bytes);
        out.writeByte(7);out.writeUTF("test:bad");out.writeInt(MAX_DURATION);
        out.writeUTF("test:rig");out.writeInt(1);out.writeByte(1);
        out.writeUTF("root");out.writeUTF("");out.writeByte(0);out.writeByte(2);
        out.writeByte(transformKeys == 0 ? 0 : 1);
        if (transformKeys != 0) {
            out.writeUTF("root");out.writeByte(0);out.writeShort(transformKeys);
            for (int i=0;i<transformKeys;i++) { out.writeInt(i);out.writeByte(2);out.writeFloat(0);out.writeFloat(0);out.writeFloat(0);out.writeFloat(1); }
        }
        out.writeInt(0);out.writeInt(MAX_DURATION);sections.write(out);return bytes.toByteArray();
    }
    private static void vector(DataOutputStream out,int count) throws IOException {
        out.writeShort(count);for(int i=0;i<count;i++)out.writeDouble(i);
    }
    private static void aliases(DataOutputStream out,int length,int tracks,boolean omitFinal) throws IOException {
        out.writeShort(1);vector(out,length);out.writeShort(tracks);
        for(int i=0;i<tracks;i++){
            out.writeUTF("v"+i);out.writeByte(0);out.writeByte(0);out.writeShort(0);out.writeByte(1);
            if(!omitFinal||i<tracks-1)for(int k=0;k<length;k++)out.writeFloat(k%2);
        }
    }
    private static void programHeader(DataOutputStream out,int nodes,int outputs) throws IOException {
        out.writeBoolean(true);out.writeShort(nodes);
        for(int i=0;i<nodes;i++){out.writeByte(0);out.writeShort(-1);out.writeShort(-1);out.writeShort(-1);out.writeDouble(0);}
        out.writeShort(outputs);for(int i=0;i<outputs;i++){out.writeUTF("o"+i);out.writeByte(0);out.writeShort(0);}
    }
    private static void rejects(String message,byte[] bytes) {
        var error=assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(bytes));
        assertTrue(error.getMessage().contains(message),error.toString());
    }
    @Test void malformedCountsRejectBeforeMissingPayloadCanAllocate() throws Exception {
        rejects("time vector count",wire(0,out->out.writeShort(1025)));
        rejects("time vector budget",wire(0,out->{out.writeShort(1);out.writeShort(65535);}));
        rejects("track count",wire(0,out->{out.writeShort(0);out.writeShort(1025);}));
        rejects("time vector count",wire(0,out->{out.writeShort(0);out.writeShort(0);programHeader(out,1,1);out.writeShort(129);}));
        rejects("track count",wire(0,out->{out.writeShort(0);out.writeShort(0);programHeader(out,1,1);out.writeShort(0);out.writeShort(129);}));
        rejects("Scalar node count",wire(0,out->{out.writeShort(0);out.writeShort(0);out.writeBoolean(true);out.writeShort(MAX_SCALAR_NODES+1);}));
        rejects("Scalar output count",wire(0,out->{out.writeShort(0);out.writeShort(0);programHeader(out,1,1025);}));
        // One short vector is valid but a reference outside its table cannot allocate a key array.
        rejects("curve header",wire(0,out->{out.writeShort(1);vector(out,1);out.writeShort(1);out.writeUTF("bad");out.writeByte(0);out.writeByte(0);out.writeShort(1);out.writeByte(1);}));
    }
    @Test void reusedVectorsCannotBypassDirectSampledOrTransformLedger() throws Exception {
        // 160k direct + 200k sampled logical keys, although each block stores only40k times.
        // No final payload: budget must reject before a payload/truncation check or array allocation.
        rejects("decoded key budget",wire(0,out->{aliases(out,40000,4,false);programHeader(out,1,1);aliases(out,40000,5,true);}));
        // Existing transform keys cost256B each, not24B, before scalar aliases begin.
        rejects("decoded key budget",wire(20000,out->aliases(out,50000,3,true)));
        // Large metadata is charged before sampled time vectors, even with tiny scalar payload.
        rejects("decoded memory budget",wire(20000,out->{aliases(out,55000,2,false);programHeader(out,4096,1024);}));
    }
    @Test void encodedAndBothServerCacheBudgetsStayIndependent() {
        Clip wireHeavy = clip(curves(100000,"wide",true),null);
        assertTrue(wireHeavy.estimatedDecodedBytes() < MAX_CLIP_DECODED_BYTES);
        assertThrows(IllegalArgumentException.class,()->AnimationWire.encodeClip(wireHeavy));
        rejects("bytes limit",new byte[AnimationWire.ASSET_BYTES+1]);
        cacheBoundary(cacheTemplate(345000,false),true);
        cacheBoundary(cacheTemplate(80000,true),false);
    }
    private static Clip cacheTemplate(int count,boolean wide) {
        var source=curves(count,"d",wide);var tracks=new ArrayList<ScalarTrack>();
        for(int i=0;i<source.size();i++)tracks.add(new ScalarTrack("bone."+new ArrayList<>(AvatarRigSchema.BONES).get(i)+".rx",
                ScalarUnit.DEGREES,CurveInterpolation.STEP,source.get(i).keys()));
        return new Clip(new ActionId("test:cache_000"),AvatarRigSchema.rig(),MAX_COMPACT_TRACK_KEYS,
                List.of(),List.of(),tracks,0,MAX_COMPACT_TRACK_KEYS,null,true);
    }
    private static void cacheBoundary(Clip template,boolean decodedWins) {
        int encoded=AnimationWire.encodeClip(template).length;
        int byDecoded=(int)(MAX_CACHED_DECODED_BYTES/template.estimatedDecodedBytes());
        int byEncoded=(32*1024*1024)/encoded;
        assertEquals(decodedWins,byDecoded<byEncoded);
        int allowed=Math.min(byDecoded,byEncoded);
        var server=new ServerAnimations(()->0,(viewer,packet)->{},actor->null,owner->true,e->{throw e;});
        var owner=server.owner("test");
        try {
            for(int i=0;i<allowed;i++) owner.registerClip(copy(template,i));
            assertThrows(IllegalStateException.class,()->owner.registerClip(copy(template,allowed)));
        } finally {owner.close();server.shutdown();}
    }
    private static Clip copy(Clip clip,int index) {
        return new Clip(new ActionId("test:cache_"+String.format("%03d",index)),clip.rig(),clip.durationMs(),clip.tracks(),
                clip.markers(),clip.scalarTracks(),clip.loopStartMs(),clip.loopEndMs(),clip.scalarProgram(),true);
    }
}
