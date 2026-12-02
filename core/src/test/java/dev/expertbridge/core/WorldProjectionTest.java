package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldProjectionTest {
    @Test void explicitCosmeticProjectionRetainsItsIdentityPoseAndNativeDataInAnExactFrame() {
        UUID id=UUID.randomUUID();byte[] metadata={0,1,2,3};
        var display=new Display(id,new DisplayTemplate(DisplayKind.WIND_CHARGE,metadata),new Visuals.Vec(-12.25,70,.5),0,0,false);
        var frame=new Frame(UUID.randomUUID(),2,77,"minecraft:overworld",false,List.of(),List.of(display),List.of(),6000);
        var decoded=(Frame)WorldCodec.decode(WorldCodec.encode(frame));var actual=decoded.displays().getFirst();
        assertEquals(id,actual.id());assertEquals(display.position(),actual.position());assertFalse(actual.interpolate());
        assertEquals(DisplayKind.WIND_CHARGE,actual.template().kind());assertArrayEquals(metadata,actual.template().metadata());
        assertEquals(0,DisplayKind.BLOCK.ordinal());assertEquals(1,DisplayKind.ITEM.ordinal());assertEquals(2,DisplayKind.TEXT.ordinal());
    }
    @Test void CosmeticProjectileProjectionsCannotEnterTransformPrograms() {
        var template=new DisplayTemplate(DisplayKind.WIND_CHARGE,new byte[]{0});
        var emitter=new DisplayEmitter(1,Expr.constant(1),Expr.constant(0),Point.fixed(0,0,0),Pose.identity());
        assertThrows(IllegalArgumentException.class,()->new Program(new ActionId("test:projection"),List.of(),List.of(template),List.of(emitter)));
    }
}
