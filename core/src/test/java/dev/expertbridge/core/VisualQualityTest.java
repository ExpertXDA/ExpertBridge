package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualQualityTest {
    @Test void castingIsNeverOptedIn() {
        assertFalse(VisualQuality.applies(new ActionId("example:casting/test")));
        assertFalse(VisualQuality.applies(new ActionId("example:seal")));
        assertTrue(VisualQuality.applies(new ActionId("example:effects/projectile/test")));
    }
    @Test void lowAndZeroDecorationKeepReadableCoreAndBody() {
        for (var p : VisualQuality.Profile.values()) {
            assertTrue(VisualQuality.visible(p,"core",10,10000,0));
            assertTrue(VisualQuality.visible(p,"body",10,10000,0));
            assertFalse(VisualQuality.visible(p,"detail_ribbon",10,0,0));
        }
        assertFalse(VisualQuality.visible(VisualQuality.Profile.LOW,"mote_ember",1,0,1));
    }
    @Test void largeEssentialBoundaryRemainsVisibleNearItsSurface() {
        var low=VisualQuality.Profile.LOW;
        assertFalse(VisualQuality.visible(low,"core",80,0,1));
        assertTrue(VisualQuality.visible(low,"core",VisualQuality.surfaceDistance(80,60),0,1));
        assertEquals(0,VisualQuality.surfaceDistance(80,256));
        assertFalse(VisualQuality.visible(low,"core",VisualQuality.surfaceDistance(310,256),0,1));
        assertFalse(VisualQuality.visible(low,"core",VisualQuality.surfaceDistance(0,Double.NaN),0,1));
    }
    @Test void distanceAndBudgetAreBounded() {
        var p = VisualQuality.Profile.HIGH;
        assertFalse(VisualQuality.visible(p,"core",65,0,1));
        assertFalse(VisualQuality.visible(p,"detail_ribbon",41,0,1));
        assertFalse(VisualQuality.visible(p,"mote_ember",25,0,1));
        assertFalse(VisualQuality.visible(p,"detail_ribbon",2,p.secondaryNodes,1));
        assertFalse(VisualQuality.visible(p,"core",Double.NaN,0,1));
        assertEquals(VisualQuality.Profile.HIGH,VisualQuality.Profile.parse("invalid"));
        assertEquals(VisualQuality.Profile.LOW,VisualQuality.Profile.parse("low"));
    }
}
