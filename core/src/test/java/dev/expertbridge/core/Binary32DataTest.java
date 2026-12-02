package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.io.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expertbridge.api.Animations.ScalarOp.*;

final class Binary32DataTest {
    private static Clip clip(ScalarProgram program) {
        return new Clip(new ActionId("test:binary32"),AvatarRigSchema.rig(),1000,List.of(),List.of(),List.of(),0,1000,program,true);
    }
    private static Clip literal(int bits) {
        return clip(new ScalarProgram(List.of(ScalarNode.binary32Bits(bits)),
                List.of(new ScalarOutput("bone.root.height",ScalarUnit.PIXELS,0,ValueType.BINARY32_DATA))));
    }
    private static final class B {
        final List<ScalarNode> nodes=new ArrayList<>();
        int n(ScalarNode node){nodes.add(node);return nodes.size()-1;}
        int c(double v){return n(ScalarNode.constant(v));}
        int f(float v){return n(ScalarNode.binary32(v));}
        int u(ScalarOp op,int a){return n(ScalarNode.unary(op,a));}
        int b(ScalarOp op,int a,int b){return n(ScalarNode.binary(op,a,b));}
        int t(ScalarOp op,int a,int b,int c){return n(ScalarNode.ternary(op,a,b,c));}
        Clip raw(int n){return clip(new ScalarProgram(nodes,List.of(new ScalarOutput("bone.root.height",ScalarUnit.PIXELS,n,ValueType.BINARY32_DATA))));}
        Clip ordinary(int n){return clip(new ScalarProgram(nodes,List.of(new ScalarOutput("face.headYaw",ScalarUnit.DEGREES,n))));}
    }
    @Test void literalBitsAndExactTypedWirePlanner() {
        var bits=new ArrayList<Integer>(List.of(0,0x80000000,1,0x007fffff,0x00800000,0x7f7fffff,0xff7fffff,0x7f800000,0xff800000,0x7fc01234,0x7fa01234));
        Random random=new Random(72);for(int i=0;i<512;i++)bits.add(random.nextInt());
        for(int value:bits){
            Clip c=literal(value);byte[] bytes=AnimationWire.encodeClip(c);
            assertEquals(9,bytes[0]);assertEquals(CompactScalarEncoding.encodedBytes(c),bytes.length);
            Clip copy=AnimationWire.decodeClip(bytes);assertEquals(c,copy);assertArrayEquals(bytes,AnimationWire.encodeClip(copy));
            assertEquals(value,AnimationMath.sampleChannels(copy,0).binary32().get("bone.root.height"));
            assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleScalars(copy,0));
        }
    }
    @Test void typedStepDefensiveOwnershipAndSharedTimes() {
        double[] times={0,100,1000};int[] bits={0x80000000,Float.floatToRawIntBits(1e30f),0x7fc01234};
        var track=new Binary32Track("face_data",times,bits);times[1]=200;bits[1]=0;
        assertEquals(100,track.keyTime(1));assertEquals(Float.floatToRawIntBits(1e30f),track.keyBits(1));
        var program=new ScalarProgram(List.of(ScalarNode.time(),new ScalarNode(BINARY32_SAMPLE_STEP,0,-1,-1,0)),
                List.of(new ScalarOutput("bone.root.height",ScalarUnit.PIXELS,1,ValueType.BINARY32_DATA)),List.of(),List.of(track,track));
        Clip c=clip(program),copy=AnimationWire.decodeClip(AnimationWire.encodeClip(c));
        assertEquals(c,copy);assertEquals(1,Binary32Encoding.layout(program.dataCurves()).timeVectors().size());
        assertEquals(0x80000000,AnimationMath.sampleChannels(copy,99.999).binary32().get("bone.root.height"));
        assertEquals(Float.floatToRawIntBits(1e30f),AnimationMath.sampleChannels(copy,100).binary32().get("bone.root.height"));
        assertEquals(0x7fc01234,AnimationMath.sampleChannels(copy,1000).binary32().get("bone.root.height"));
        assertThrows(UnsupportedOperationException.class,()->copy.scalarProgram().dataCurves().clear());
    }
    private static <T> Map<String,T> hostileMap(Map<String,T> first,Map<String,T> later) {
        return new AbstractMap<>() {
            int reads;
            @Override public int size(){return 0;}
            @Override public Set<Entry<String,T>> entrySet(){return (reads++==0?first:later).entrySet();}
        };
    }
    @Test void snapshotMapsAreBoundedOwnedBeforeValidation() {
        var raw=new Binary32Value(ScalarUnit.PIXELS,Float.floatToRawIntBits(1e30f),CurveInterpolation.STEP);
        var hostile=hostileMap(Map.of("bone.root.height",raw),Map.of("invalid target",raw));
        ScalarPose pose=new ScalarPose(Map.of(),hostile);
        assertEquals(Set.of("bone.root.height"),pose.binary32().keySet());
        var over=new LinkedHashMap<String,Binary32Value>();for(int i=0;i<1025;i++)over.put("x"+i,raw);
        assertThrows(IllegalArgumentException.class,()->new ScalarPose(Map.of(),hostileMap(over,Map.of())));
        var sampled=new SampledChannels(hostileMap(Map.of("x",1.0),Map.of()),hostileMap(Map.of("y",raw.bits()),Map.of("x",0)));
        assertEquals(Map.of("x",1.0),sampled.scalars());assertEquals(Map.of("y",raw.bits()),sampled.binary32());
        assertThrows(IllegalArgumentException.class,()->new SampledChannels(Map.of("x",1.0),hostileMap(Map.of("x",0),Map.of())));
        var tooMany=new LinkedHashMap<String,Integer>();for(int i=0;i<2049;i++)tooMany.put("x"+i,0);
        assertThrows(IllegalArgumentException.class,()->new SampledChannels(Map.of(),hostileMap(tooMany,Map.of())));
    }
    @Test void scalarTypesAndBoundsRemainClosed() {
        assertThrows(IllegalArgumentException.class,()->ScalarNode.constant(1e30));
        assertThrows(IllegalArgumentException.class,()->new ScalarValue(ScalarUnit.PIXELS,1e10,CurveInterpolation.LINEAR));
        assertThrows(IllegalArgumentException.class,()->new ScalarNode(CONSTANT,-1,-1,-1,0,1));
        var mixed=List.of(ScalarNode.binary32(1),ScalarNode.constant(1),ScalarNode.binary(ADD,0,1));
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(mixed,List.of(new ScalarOutput("x",ScalarUnit.PIXELS,2))));
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.binary32(1)),List.of(new ScalarOutput("x",ScalarUnit.PIXELS,0))));
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.constant(1)),List.of(new ScalarOutput("x",ScalarUnit.PIXELS,0,ValueType.BINARY32_DATA))));
        for(float v:new float[]{1e10f,1e30f,Float.POSITIVE_INFINITY,Float.NaN}) {
            B b=new B();int out=b.u(BINARY32_TO_SCALAR,b.f(v));Clip c=b.ordinary(out);
            assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleScalars(c,0));
        }
        Clip raw=literal(Float.floatToRawIntBits(1e30f));
        assertThrows(IllegalArgumentException.class,()->new Clip(raw.id(),raw.rig(),1000,List.of(),List.of(),List.of(),0,1000,raw.scalarProgram()));
        var budget=new AnimationExpressions.Budget(4);assertThrows(IllegalArgumentException.class,()->budget.consume(-1));assertEquals(4,budget.remaining());
    }
    @Test void ieeeOperationsAndDeadNonfiniteBranch() {
        for(float a:new float[]{0f,-0f,Float.MIN_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,1e30f})
            for(float b:new float[]{0f,-0f,Float.MIN_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,1e30f}) {
                int x=Float.floatToRawIntBits(a),y=Float.floatToRawIntBits(b);
                assertEquals(Float.floatToIntBits(a+b),Binary32Data.add(x,y));
                assertEquals(Float.floatToIntBits(a-b),Binary32Data.subtract(x,y));
                assertEquals(Float.floatToIntBits(a*b),Binary32Data.multiply(x,y));
                assertEquals(Float.floatToIntBits(a/b),Binary32Data.divide(x,y));
            }
        B b=new B();int nan=b.b(BINARY32_DIVIDE,b.f(0),b.f(0));int out=b.t(BINARY32_SELECT,b.c(0),nan,b.f(-0f));
        Clip c=b.raw(out);assertEquals(0x80000000,AnimationMath.sampleChannels(c,0).binary32().get("bone.root.height"));
        assertEquals(0x7fc00000,Binary32Data.divide(0,0));
        assertEquals(Float.floatToRawIntBits(-0f),Binary32Data.wrapDegrees(Float.floatToRawIntBits(-0f)));
        assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleChannels(c,0,new AnimationExpressions.Budget(c.scalarOperations()-1)));
    }
    @Test void clampFamiliesAndExactFaceKeyAreDistinct() {
        B b=new B();int left=b.f(Float.MAX_VALUE),right=b.f(-Float.MAX_VALUE),zero=b.f(0);
        int successor=b.b(BINARY32_ADD,left,b.b(BINARY32_MULTIPLY,b.b(BINARY32_SUBTRACT,right,left),zero));
        int self=b.b(BINARY32_ADD,left,b.b(BINARY32_MULTIPLY,b.b(BINARY32_SUBTRACT,left,left),zero));
        int chosen=b.t(BINARY32_SELECT,b.c(1),self,successor);
        int value=b.b(BINARY32_MIN,chosen,b.f(90));
        assertEquals(90,AnimationMath.sampleScalars(b.ordinary(b.u(BINARY32_TO_SCALAR,value)),0).get("face.headYaw"));
        B facial=new B();int inf=facial.f(Float.POSITIVE_INFINITY),lo=facial.f(0),hi=facial.f(1);
        int finite=facial.b(BINARY32_MAX,lo,facial.b(BINARY32_MIN,hi,inf));
        int clamped=facial.t(BINARY32_SELECT,facial.u(BINARY32_IS_FINITE,inf),finite,lo);
        assertEquals(0,AnimationMath.sampleScalars(facial.ordinary(facial.u(BINARY32_TO_SCALAR,clamped)),0).get("face.headYaw"));
        B signed=new B();int minus=signed.f(-0f),minimum=signed.f(0),maximum=signed.f(1);
        int minecraft=signed.t(BINARY32_SELECT,signed.b(BINARY32_LESS,minus,minimum),minimum,signed.b(BINARY32_MIN,minus,maximum));
        assertEquals(0x80000000,AnimationMath.sampleChannels(signed.raw(minecraft),0).binary32().get("bone.root.height"));
    }
    @Test void typedStreamsPreserveBitsAndChargeBothEndpoints() {
        ScalarPose a=new ScalarPose(Map.of(),Map.of("bone.root.height",new Binary32Value(ScalarUnit.PIXELS,Float.floatToRawIntBits(1e30f),CurveInterpolation.LINEAR)));
        ScalarPose b=new ScalarPose(Map.of(),Map.of("bone.root.height",new Binary32Value(ScalarUnit.PIXELS,0,CurveInterpolation.LINEAR)));
        var budget=new AnimationExpressions.Budget(16);
        assertEquals(Float.floatToRawIntBits(5e29f),AnimationMath.sampleChannels(a,b,.5,budget).binary32().get("bone.root.height"));assertEquals(0,budget.remaining());
        assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleChannels(a,b,.5,new AnimationExpressions.Budget(15)));
        var empty=new ScalarPose(Map.of());assertFalse(AnimationMath.sampleChannels(a,empty,.999).binary32().isEmpty());assertTrue(AnimationMath.sampleChannels(a,empty,1).binary32().isEmpty());
        assertEquals(empty,AnimationMath.applyScalars(a,PoseFrame.full(2,Map.of(),empty)));
        assertThrows(IllegalArgumentException.class,()->new ScalarPose(Map.of("x",new ScalarValue(ScalarUnit.PIXELS,0,CurveInterpolation.STEP)),Map.of("x",new Binary32Value(ScalarUnit.PIXELS,0,CurveInterpolation.STEP))));
    }
    @Test void typedPoseAndNestedSceneWireRoundTrip() {
        var data=new ScalarPose(Map.of("face.active",new ScalarValue(ScalarUnit.UNITLESS,1,CurveInterpolation.STEP)),Map.of("bone.root.height",new Binary32Value(ScalarUnit.PIXELS,0x7fc01234,CurveInterpolation.STEP)));
        var actor=new AnimationWire.Actor(UUID.randomUUID(),1,Kind.PLAYER,new Binding("minecraft:overworld",1,UUID.randomUUID()));
        var layer=new Layer("test",0,Blend.REPLACE_REST,1,Map.of(),0,0);
        var pose=new AnimationWire.Pose(actor,UUID.randomUUID(),UUID.randomUUID(),true,layer,0,0,Map.of(),data);
        byte[] encoded=AnimationWire.encode(pose);assertEquals(10,encoded[0]);assertEquals(pose,AnimationWire.decode(encoded));
        var scene=new AnimationWire.SceneStart(List.of(pose));assertEquals(scene,AnimationWire.decodeScene(AnimationWire.encode(scene)));
        for(int i=0;i<encoded.length;i++){byte[] cut=Arrays.copyOf(encoded,i);assertThrows(IllegalArgumentException.class,()->AnimationWire.decode(cut));}
    }
    @Test void legacyFormatRejectsNewOpcodeAndTypedTruncation() {
        Clip old=clip(new ScalarProgram(List.of(ScalarNode.constant(0)),List.of(new ScalarOutput("face.active",ScalarUnit.UNITLESS,0))));
        byte[] bytes=AnimationWire.encodeClip(old);assertEquals(7,bytes[0]);
        byte[] pattern={0,-1,-1,-1,-1,-1,-1,0,0,0,0,0,0,0,0};int index=find(bytes,pattern);assertTrue(index>=0);
        bytes[index]=(byte)BINARY32_CONSTANT.ordinal();
        assertTrue(assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(bytes)).getMessage().contains("typed format"));
        byte[] typed=AnimationWire.encodeClip(literal(0x7fc01234));
        for(int i=0;i<typed.length;i++){byte[] cut=Arrays.copyOf(typed,i);assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(cut));}
    }
    private static int find(byte[] bytes,byte[] pattern){outer:for(int i=0;i<=bytes.length-pattern.length;i++){for(int j=0;j<pattern.length;j++)if(bytes[i+j]!=pattern[j])continue outer;return i;}return -1;}
    @Test void aliasedTypedDecodeCannotBypassAggregateMemoryBudget() throws Exception {
        int n=50000;double[] times=new double[n];int[] bits=new int[n];for(int i=0;i<n;i++)times[i]=i*.01;
        var track=new Binary32Track("data_0",times,bits);
        var program=new ScalarProgram(List.of(ScalarNode.time(),new ScalarNode(BINARY32_SAMPLE_STEP,0,-1,-1,0)),
                List.of(new ScalarOutput("bone.root.height",ScalarUnit.PIXELS,1,ValueType.BINARY32_DATA)),List.of(),List.of(track,track,track));
        byte[] normal=AnimationWire.encodeClip(clip(program));int record=2+6+2+4*n,offset=normal.length-1-3*record-2;
        assertEquals(3,((normal[offset]&255)<<8)|(normal[offset+1]&255));
        var out=new ByteArrayOutputStream();out.write(normal,0,offset);var data=new DataOutputStream(out);data.writeShort(8);
        for(int i=0;i<8;i++)out.write(normal,offset+2,record);data.writeByte(0);
        byte[] attack=out.toByteArray();assertTrue(attack.length<AnimationWire.ASSET_BYTES);
        IllegalArgumentException error=assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(attack));
        assertTrue(error.getMessage().contains("budget"),error.getMessage());
    }
    private static <T> List<T> hostile(List<T> first,List<T> later) {
        return new AbstractList<>() {
            int traversals;
            @Override public int size(){return 0;}
            @Override public T get(int index){throw new AssertionError("get must not be trusted");}
            @Override public Iterator<T> iterator(){return (++traversals==1?first:later).iterator();}
            @Override public Object[] toArray(){throw new AssertionError("caller toArray must not run");}
        };
    }
    @Test void typedCollectionOwnershipUsesOneBoundedSnapshot() {
        var key=new Binary32Track("data",new double[]{0},new int[]{0});
        var curves=hostile(List.of(key),Collections.nCopies(129,key));
        assertEquals(1,Binary32Encoding.layout(curves).curves().size());
        assertThrows(IllegalArgumentException.class,()->Binary32Encoding.layout(hostile(Collections.nCopies(129,key),List.of())));
        var encodedCurve=new Binary32Encoding.Curve(key,0);
        assertThrows(IllegalArgumentException.class,()->new Binary32Encoding.Layout(List.of(key),hostile(Collections.nCopies(129,encodedCurve),List.of()),4));
        var nodes=hostile(List.of(ScalarNode.binary32(1)),List.of(ScalarNode.constant(1)));
        var outputs=hostile(List.of(new ScalarOutput("bone.root.height",ScalarUnit.PIXELS,0,ValueType.BINARY32_DATA)),List.of());
        var program=new ScalarProgram(nodes,outputs,List.of(),hostile(List.of(key),Collections.nCopies(129,key)));
        assertEquals(ValueType.BINARY32_DATA,program.nodes().getFirst().resultType());assertEquals(1,program.dataCurves().size());
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(hostile(Collections.nCopies(4097,ScalarNode.constant(0)),List.of()),List.of(new ScalarOutput("x",ScalarUnit.PIXELS,0))));
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.binary32(0)),List.of(new ScalarOutput("bone.root.height",ScalarUnit.PIXELS,0,ValueType.BINARY32_DATA)),List.of(),hostile(Collections.nCopies(129,key),List.of())));
    }
    @Test void typedStreamsAndScenesAreGatedBeforeAnyPackets() {
        var sent=new ArrayList<byte[]>();
        var delivery=new AnimationDelivery(()->0L,(viewer,bytes)->sent.add(bytes),error->{throw error;});
        UUID old=UUID.randomUUID(),fresh=UUID.randomUUID();
        delivery.negotiate(old,1,10);delivery.negotiate(fresh,1,Animations.BINARY32_SCHEMA);
        var actor=new AnimationWire.Actor(UUID.randomUUID(),1,Kind.PLAYER,new Binding("minecraft:overworld",1,UUID.randomUUID()));
        var pose=new AnimationWire.Pose(actor,UUID.randomUUID(),UUID.randomUUID(),true,
                new Layer("test",0,Blend.REPLACE_REST,1,Map.of(),0,0),0,0,Map.of(),
                new ScalarPose(Map.of(),Map.of("bone.root.height",new Binary32Value(ScalarUnit.PIXELS,0,CurveInterpolation.STEP))));
        assertFalse(delivery.transmit(old,pose));
        assertFalse(delivery.transmitScene(old,new AnimationWire.SceneStart(List.of(pose))));assertTrue(sent.isEmpty());
        assertTrue(delivery.transmit(fresh,pose));assertTrue(delivery.transmitScene(fresh,new AnimationWire.SceneStart(List.of(pose))));assertEquals(2,sent.size());
    }
    @Test void typedNegotiationDoesNotAdvertiseAtSchema10() {
        var delivery=new AnimationDelivery(()->0L,(v,b)->{},e->{throw e;});UUID old=UUID.randomUUID(),fresh=UUID.randomUUID();
        delivery.negotiate(old,1,10);delivery.negotiate(fresh,1,Animations.BINARY32_SCHEMA);
        assertFalse(delivery.capabilities(old).contains(Capability.BINARY32_DATA));
        assertTrue(delivery.capabilities(fresh).contains(Capability.BINARY32_DATA));
        assertFalse(delivery.supports(old,literal(0)));assertTrue(delivery.supports(fresh,literal(0)));
        assertEquals(11,Animations.SCHEMA,"matching preview2 advertises typed capability explicitly");
    }
}
