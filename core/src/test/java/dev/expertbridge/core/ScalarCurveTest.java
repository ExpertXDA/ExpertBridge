package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations.*;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import java.util.*;

class ScalarCurveTest {
    private ScalarTrack curve(CurveInterpolation interpolation) {
        return new ScalarTrack("bone.head.rx", ScalarUnit.DEGREES, interpolation,
                List.of(new ScalarKey(0,0), new ScalarKey(50,10), new ScalarKey(150,20)));
    }
    private Clip clip(ScalarTrack track) {
        return new Clip(new ActionId("test:scalar"), HUMANOID, 200, List.of(), List.of(), List.of(track), 50,150);
    }
    @Test void hermiteAndMonotoneHaveExactTangents() {
        var m=curve(CurveInterpolation.MONOTONE_CUBIC);
        double tangent=450.0/(250.0/.2+200.0/.1);
        assertEquals(5 - 6.25*tangent, AnimationMath.sampleScalar(m,25),1e-14);
        assertEquals(15 + 12.5*tangent, AnimationMath.sampleScalar(m,100),1e-14);
        assertEquals(0,AnimationMath.sampleScalar(m,-1));
        assertEquals(20,AnimationMath.sampleScalar(m,300));
        var h=new ScalarTrack(m.target(),m.unit(),CurveInterpolation.HERMITE,
                List.of(new ScalarKey(0,0,0), new ScalarKey(50,10,tangent), new ScalarKey(150,20,0)));
        for(double t=0;t<=150;t+=.125) assertEquals(AnimationMath.sampleScalar(m,t),AnimationMath.sampleScalar(h,t),0);
    }
    @Test void boundedMonotoneAndEndpointClamp() {
        var m=curve(CurveInterpolation.MONOTONE_CUBIC);
        double before=-1;
        for(double t=0;t<=150;t+=.125) {
            double v=AnimationMath.sampleScalar(m,t); assertTrue(v>=before && v>=0 && v<=20); before=v;
        }
        assertThrows(IllegalArgumentException.class,()->AnimationMath.sampleScalar(m,Double.NaN));
        assertThrows(IllegalArgumentException.class,()->new ScalarKey(0,Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,()->new ScalarTrack(m.target(),m.unit(),m.interpolation(),List.of(new ScalarKey(1,0),new ScalarKey(1,1))));
    }
    @Test void formatNegotiationRetainsLegacyBytesAndConstructors() {
        Clip legacy=new Clip(new ActionId("test:legacy"), HUMANOID,100,
                List.of(new Track("head",Interpolation.LINEAR,List.of(new Key(0,Transform.rotate(Quaternion.IDENTITY))))));
        assertEquals(2,AnimationWire.encodeClip(legacy)[0]);
        assertEquals(legacy,AnimationWire.decodeClip(AnimationWire.encodeClip(legacy)));
        Clip scalar=clip(curve(CurveInterpolation.MONOTONE_CUBIC));
        assertEquals(3,AnimationWire.encodeClip(scalar)[0]);
        assertEquals(scalar,AnimationWire.decodeClip(AnimationWire.encodeClip(scalar)));
        var d=new AnimationDelivery(()->0L,(id,data)->{},error->{throw error;});
        UUID old=UUID.randomUUID(),held=UUID.randomUUID(),current=UUID.randomUUID();
        d.negotiate(old,1,2);d.negotiate(held,1,3);d.negotiate(current,1,4);
        assertTrue(d.supports(old,legacy)); assertFalse(d.supports(old,scalar)); assertFalse(d.supports(held,scalar)); assertTrue(d.supports(current,scalar));
        assertFalse(d.capabilities(old).contains(Capability.HELD_ITEM_SOCKETS));
        assertTrue(d.capabilities(held).contains(Capability.HELD_ITEM_SOCKETS));
        assertFalse(d.capabilities(held).contains(Capability.SCALAR_CURVES));
        assertTrue(d.capabilities(current).contains(Capability.SCALAR_CURVES));
    }
    @Test void loopSubrangeUsesSharedPhaseAndFiniteLifetime() {
        Clip c=clip(curve(CurveInterpolation.LINEAR));
        assertEquals(350,AnimationMath.end(c,Loop.LOOP,3));
        assertEquals(149.5,AnimationMath.phase(c,Loop.LOOP,3,149.5));
        assertEquals(50,AnimationMath.phase(c,Loop.LOOP,3,150));
        assertEquals(50,AnimationMath.phase(c,Loop.LOOP,3,250));
        assertEquals(150,AnimationMath.phase(c,Loop.LOOP,3,350));
        assertEquals(200,AnimationMath.phase(c,Loop.HOLD,1,900));
        assertThrows(UnsupportedOperationException.class,()->AnimationMath.sampleScalars(c,30).put("x",1.0));
    }
}
