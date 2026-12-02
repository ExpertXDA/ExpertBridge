package dev.expertbridge.core;

import dev.expertbridge.api.Animations.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FloatHermiteEndpointTest {
    private static void bits(double expected,double actual){
        assertEquals(Double.doubleToRawLongBits(expected),Double.doubleToRawLongBits(actual));
    }

    @Test void finalCastPolynomialStillRunsAtClampedEndpoints(){
        var keys=List.of(new ScalarKey(100,-0.0),new ScalarKey(200,-0.0),new ScalarKey(300,-0.0));
        var source=new ScalarTrack("source",ScalarUnit.UNITLESS,CurveInterpolation.FLOAT_HERMITE,keys);
        var unchanged=new ScalarTrack("ordinary",ScalarUnit.UNITLESS,CurveInterpolation.HERMITE,keys);
        for(double time:new double[]{-100,0,100,Math.nextUp(100.),200,Math.nextDown(300.),300,500})
            bits(+0.0,AnimationMath.sampleScalar(source,time));
        bits(-0.0,AnimationMath.sampleScalar(unchanged,0));
        bits(-0.0,AnimationMath.sampleScalar(unchanged,300));
        var nonfloat=new ScalarTrack("cast",ScalarUnit.UNITLESS,CurveInterpolation.FLOAT_HERMITE,
                List.of(new ScalarKey(100,0.1),new ScalarKey(300,0.1)));
        bits((float)0.1,AnimationMath.sampleScalar(nonfloat,0));
        bits((float)0.1,AnimationMath.sampleScalar(nonfloat,300));
    }

    @Test void exactInteriorKeysBelongToThePrecedingPolynomial(){
        var track=new ScalarTrack("preceding",ScalarUnit.UNITLESS,CurveInterpolation.FLOAT_HERMITE,
                List.of(new ScalarKey(100,-1,-1),new ScalarKey(200,-0.0,-1),new ScalarKey(300,1,-1)));
        bits(-0.0,AnimationMath.sampleScalar(track,200));
        assertNotEquals(Double.doubleToRawLongBits(-0.0),
                Double.doubleToRawLongBits(AnimationMath.sampleScalar(track,Math.nextUp(200.))));
        var singleton=new ScalarTrack("singleton",ScalarUnit.UNITLESS,CurveInterpolation.FLOAT_HERMITE,
                List.of(new ScalarKey(100,-0.0)));
        bits(-0.0,AnimationMath.sampleScalar(singleton,100));
    }
}
