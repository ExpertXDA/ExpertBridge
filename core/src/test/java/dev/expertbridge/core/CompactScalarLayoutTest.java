package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.io.*;
import java.lang.reflect.Method;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

class CompactScalarLayoutTest {
    private static Transform transform(int mask) {
        return new Transform((mask&1)==0?null:new Animations.Vector(.1f,.2f,.3f),
                (mask&2)==0?null:Quaternion.IDENTITY,(mask&4)==0?null:new Animations.Vector(1,1,1),
                (mask&8)==0?null:true,(mask&16)==0?null:.125f);
    }
    private static ScalarTrack curve(String name,int count,int mode,int timeVariant) {
        double[] keys=new double[count*3];
        for(int k=0;k<count;k++) {
            keys[k*3]=k==0&&timeVariant%2==0?-0.:k/7.+timeVariant;
            keys[k*3+1]=mode%2==0?(double)(float)(k/7.):k/7.;
            keys[k*3+2]=mode%3==0?0:mode%3==1?(k==count/2?-0.:0.):(k%5==0?-0.:k/17.);
        }
        return ScalarTrack.fromPacked(name,ScalarUnit.DEGREES,CurveInterpolation.HERMITE,keys);
    }
    @Test void randomizedExactPlannerMatchesBothFormatsAndEveryOptionalHeader() {
        Random random=new Random(81931);var seenFlags=new HashSet<Integer>();
        for(int iteration=0;iteration<128;iteration++) {
            int mask=iteration%32;
            Rig rig=new Rig(new ActionId("test:layout"),1,List.of(new Bone("root",null,transform(mask),EnumSet.allOf(Channel.class)),new Bone("child","root",transform(31-mask),EnumSet.allOf(Channel.class))));
            var direct=new ArrayList<ScalarTrack>();var sampled=new ArrayList<ScalarTrack>();
            for(int i=0;i<1+iteration%9;i++)direct.add(curve("d"+i,13+iteration%19,i,random.nextInt(3)));
            for(int i=0;i<iteration%7;i++)sampled.add(curve("p"+i,13+iteration%19,i,random.nextInt(3)));
            ScalarProgram program=iteration%2==0?new ScalarProgram(List.of(ScalarNode.time()),List.of(new ScalarOutput("out",ScalarUnit.DEGREES,0)),sampled):null;
            var transforms=iteration%3==0?List.of(new Track("root",Interpolation.LINEAR,List.of(new Key(0,transform(mask)),new Key(200,transform(mask))))):List.<Track>of();
            var markers=new ArrayList<Marker>();for(int i=0;i<iteration%5;i++)markers.add(new Marker("m"+i,i*20,MarkerEffect.values()[i%MarkerEffect.values().length]));
            for(boolean sparse:List.of(false,true)) {
                var clip=new Clip(new ActionId("test:layout_"+iteration),rig,MAX_DURATION,transforms,markers,direct,10,MAX_DURATION,program,true,sparse);
                byte[] bytes=AnimationWire.encodeClip(clip);
                assertEquals(bytes.length,CompactScalarEncoding.encodedBytes(clip));assertEquals(clip,AnimationWire.decodeClip(bytes));
                assertSame(clip,clip.withSparseTangentsIfNeeded()); // Small files and explicit opt-ins never silently change.
                var layout=CompactScalarEncoding.layout(direct,sparse);for(var entry:layout.curves())seenFlags.add(entry.flags());
                assertThrows(UnsupportedOperationException.class,()->layout.timeVectors().clear());
                assertThrows(UnsupportedOperationException.class,()->layout.curves().clear());
            }
        }
        assertEquals(Set.of(0,1,2,3,4,5),seenFlags);
    }
    @Test void modifiedUtfAccountingMatchesJavaIncludingNulSurrogatesAndUnicode() throws Exception {
        // Public clip identifiers deliberately reject Unicode. Exercise the sizing primitive
        // itself against writeUTF, without weakening those existing identifier contracts.
        Method method=CompactScalarEncoding.class.getDeclaredMethod("utfBytes",String.class);method.setAccessible(true);
        Random random=new Random(123);
        var strings=new ArrayList<>(List.of("","ascii","\0","\u007f\u0080\u07ff\u0800","Жорик","日本語","\ud83d\ude00","\ud800","\udfff"));
        for(int test=0;test<150;test++){var text=new StringBuilder();for(int k=0;k<random.nextInt(100);k++)text.append((char)random.nextInt(65536));strings.add(text.toString());}
        for(String value:strings){var bytes=new ByteArrayOutputStream();new DataOutputStream(bytes).writeUTF(value);assertEquals(bytes.size(),method.invoke(null,value));}
        assertThrows(IllegalArgumentException.class,()->new ActionId("test:Жорик"));
    }
    private static Clip boundary(int count,String suffix,int tangentMode) {
        var curves=new ArrayList<ScalarTrack>();
        for(int i=0;i<2;i++) {
            double[] keys=new double[count*3];for(int k=0;k<count;k++){keys[k*3]=k;keys[k*3+1]=k%2;keys[k*3+2]=tangentMode==0?(k==5?1./7:0.):1./7;}
            curves.add(ScalarTrack.fromPacked("v"+i,ScalarUnit.UNITLESS,CurveInterpolation.HERMITE,keys));
        }
        Rig rig=new Rig(new ActionId("test:r"),1,List.of(new Bone("root",null,transform(0),Set.of(Channel.ROTATION))));
        return new Clip(new ActionId("test:boundary"+suffix),rig,MAX_DURATION,List.of(),List.of(),curves,0,MAX_DURATION,null,true);
    }
    @Test void exactTwoMiBBoundarySelectsSparseOnlyOneByteOverAndNeverRaisesCap() {
        int n=65535;Clip base=boundary(n,"",0);
        while(CompactScalarEncoding.encodedBytes(base)>MAX_CLIP_ENCODED_BYTES)base=boundary(--n,"",0);
        int pad=(int)(MAX_CLIP_ENCODED_BYTES-CompactScalarEncoding.encodedBytes(base));assertTrue(pad<32);
        Clip exact=boundary(n,"a".repeat(pad),0);assertEquals(MAX_CLIP_ENCODED_BYTES,CompactScalarEncoding.encodedBytes(exact));
        assertEquals(MAX_CLIP_ENCODED_BYTES,AnimationWire.encodeClip(exact).length);assertSame(exact,exact.withSparseTangentsIfNeeded());
        Clip over=boundary(n,"a".repeat(pad+1),0);assertEquals(MAX_CLIP_ENCODED_BYTES+1L,CompactScalarEncoding.encodedBytes(over));
        assertThrows(IllegalArgumentException.class,()->AnimationWire.encodeClip(over));
        Clip selected=over.withSparseTangentsIfNeeded();assertTrue(selected.sparseScalarTangents());assertEquals(8,AnimationWire.encodeClip(selected)[0]);
        assertEquals(over.scalarTracks(),selected.scalarTracks());assertSame(selected,selected.withSparseTangentsIfNeeded());
        Clip unsavable=boundary(n,"a".repeat(pad+1),1);assertThrows(IllegalArgumentException.class,unsavable::withSparseTangentsIfNeeded);
    }
    @Test void publicPlanningRejectsOversizedCountsBeforeTraversingOrAllocating() {
        var poison=new AbstractList<ScalarTrack>(){public int size(){return Integer.MAX_VALUE;}public ScalarTrack get(int index){throw new AssertionError("must not traverse oversized layout");}};
        assertThrows(IllegalArgumentException.class,()->CompactScalarEncoding.layout(poison,true));
        ScalarTrack curve=curve("x",65535,1,0);assertThrows(IllegalArgumentException.class,()->CompactScalarEncoding.layout(Collections.nCopies(6,curve),true));
    }
}
