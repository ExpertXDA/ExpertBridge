package dev.expertbridge.core;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ScalarStreamTest {
    ScalarPose pose(double x, double flag) {
        return new ScalarPose(Map.of("bone.head.rx", new ScalarValue(ScalarUnit.DEGREES,x,CurveInterpolation.LINEAR),
                "face.aimHead", new ScalarValue(ScalarUnit.UNITLESS,flag,CurveInterpolation.STEP)));
    }
    Pose packet(ScalarPose scalar) {
        UUID id=UUID.randomUUID();
        return new Pose(new Actor(id,1,Kind.PLAYER,new Binding("minecraft:overworld",1,id)),
                UUID.randomUUID(),UUID.randomUUID(),true,
                new Layer("capture",0,Blend.REPLACE_REST,1,Map.of(),0,0),0,50,Map.of(),scalar);
    }
    @Test void scalarPoseWireAndAtomicSceneRoundTrip() {
        Pose scalar=packet(pose(12.5,1));
        byte[] bytes=AnimationWire.encode(scalar);
        assertEquals(9,bytes[0]);assertEquals(scalar,AnimationWire.decode(bytes));
        var scene=new SceneStart(List.of(scalar,packet(null)));
        assertEquals(scene,AnimationWire.decodeScene(AnimationWire.encode(scene)));
        Pose legacy=packet(null);
        assertEquals(0,AnimationWire.encode(legacy)[0]);
        assertEquals(legacy,AnimationWire.decode(AnimationWire.encode(legacy)));
        Pose clear=packet(new ScalarPose(Map.of()));
        assertEquals(9,AnimationWire.encode(clear)[0]);
        assertEquals(clear,AnimationWire.decode(AnimationWire.encode(clear)));
    }
    @Test void legacyPeersNeverReceiveScalarFramesOrScalarSceneFragments() {
        var sent=new ArrayList<byte[]>();
        var d=new AnimationDelivery(()->0L,(id,data)->sent.add(data),error->{throw error;});
        UUID v=UUID.randomUUID();
        for(int schema:new int[]{2,3}) {
            d.negotiate(v,1,schema);
            assertFalse(d.transmit(v,packet(pose(1,1))));
            assertFalse(d.transmitScene(v,new SceneStart(List.of(packet(pose(1,1))))));
            assertTrue(sent.isEmpty());
        }
        d.negotiate(v,1,4);
        assertTrue(d.transmit(v,packet(pose(1,1))));
        assertTrue(d.transmitScene(v,new SceneStart(List.of(packet(pose(1,1))))));
        assertEquals(2,sent.size());
    }
    @Test void continuousChannelsInterpolateButDiscreteValuesStepAtBoundary() {
        var a=pose(0,0);var b=pose(100,1);
        var mid=AnimationMath.sampleScalars(a,b,.5);
        assertEquals(50,mid.get("bone.head.rx"));assertEquals(0,mid.get("face.aimHead"));
        assertEquals(1,AnimationMath.sampleScalars(a,b,1).get("face.aimHead"));
        assertThrows(UnsupportedOperationException.class,()->mid.put("x",2.0));
        assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleScalars(a,b,Double.NaN));
    }
    @Test void fullAndDeltaSnapshotsClearAndPreserveAtomically() {
        var original=pose(45,1);
        assertSame(original,AnimationMath.applyScalars(original,new PoseFrame(2,1,Map.of(),Map.of())));
        assertTrue(AnimationMath.applyScalars(original,PoseFrame.full(2,Map.of())).values().isEmpty());
        var replacement=pose(90,0);
        assertSame(replacement,AnimationMath.applyScalars(original,new PoseFrame(2,1,Map.of(),Map.of(),replacement)));
        assertTrue(AnimationMath.sampleScalars(original,new ScalarPose(Map.of()),.999).containsKey("bone.head.rx"));
        assertTrue(AnimationMath.sampleScalars(original,new ScalarPose(Map.of()),1).isEmpty());
    }
    @Test void snapshotLimitsRejectInvalidNumericDataAndCurveModes() {
        assertThrows(IllegalArgumentException.class,()->new ScalarValue(ScalarUnit.DEGREES,Double.NaN,CurveInterpolation.LINEAR));
        assertThrows(IllegalArgumentException.class,()->new ScalarValue(ScalarUnit.DEGREES,0,CurveInterpolation.HERMITE));
        assertThrows(IllegalArgumentException.class,()->new ScalarValue(ScalarUnit.DEGREES,0,CurveInterpolation.MONOTONE_CUBIC));
        assertThrows(IllegalArgumentException.class,()->new ScalarPose(Map.of("!bad",new ScalarValue(ScalarUnit.UNITLESS,0,CurveInterpolation.STEP))));
        var map=new HashMap<String,ScalarValue>();for(int i=0;i<1025;i++)map.put("channel"+i,new ScalarValue(ScalarUnit.UNITLESS,0,CurveInterpolation.STEP));
        assertThrows(IllegalArgumentException.class,()->new ScalarPose(map));
    }
    @Test void unitsDoNotBlendAcrossAUnitChange() {
        var a=new ScalarPose(Map.of("value",new ScalarValue(ScalarUnit.PIXELS,16,CurveInterpolation.LINEAR)));
        var b=new ScalarPose(Map.of("value",new ScalarValue(ScalarUnit.BLOCKS,1,CurveInterpolation.LINEAR)));
        assertEquals(16,AnimationMath.sampleScalars(a,b,.5).get("value"));
        assertEquals(1,AnimationMath.sampleScalars(a,b,1).get("value"));
    }
}
