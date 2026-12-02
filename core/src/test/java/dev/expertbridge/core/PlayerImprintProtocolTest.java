package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PlayerImprintProtocolTest {
    private final UUID caster=UUID.randomUUID(),viewer=UUID.randomUUID(),scope=UUID.randomUUID();
    private static float[] key(int tick) {
        float[] row=new float[PlayerImprint.ROW];row[0]=tick;
        for(int j=1;j<row.length;j+=10){row[j+6]=1;row[j+7]=row[j+8]=row[j+9]=1;}
        return row;
    }
    private DisplayTemplate template(List<float[]> keys) {
        return PlayerImprint.template(caster,"caster","original skin","original signature",123,0x335589,.73f,2,18,2,2.25f,keys,6);
    }
    @Test void immutableSkinAndWholePoseSurviveActualWorldFrameCodec() {
        var end=key(18);end[1]=.47f;var t=template(List.of(key(0),end));end[1]=10;
        var d=new Display(scope,t,new Visuals.Vec(25,67,-12),-90,7,false);
        var frame=new Frame(scope,4,92,"minecraft:overworld",true,List.of(),List.of(d),List.of(),6000);
        var recovered=(Frame)WorldCodec.decode(WorldCodec.encode(frame));
        var value=PlayerImprint.decode(recovered.displays().getFirst().template().metadata());
        assertEquals(caster,value.skin().owner());assertEquals("original signature",value.skin().signature());assertEquals(123,value.skin().parts());
        assertEquals(6,value.phaseAge());assertEquals(2,value.trailCount());assertEquals(2.25f,value.trailDelay());assertEquals(.47f,value.value(1,0,0));
        assertEquals(3,DisplayKind.WIND_CHARGE.ordinal());assertEquals(4,DisplayKind.PLAYER_IMPRINT.ordinal());
    }
    @Test void malformedAndExcessiveTracksDoNotReachRenderer() {
        var q=key(0);q[7]=Float.NaN;
        assertThrows(IllegalArgumentException.class,()->template(List.of(q)));
        assertThrows(IllegalArgumentException.class,()->template(List.of(key(0),key(0))));
        var bytes=template(List.of(key(0))).metadata();
        assertThrows(IllegalArgumentException.class,()->PlayerImprint.decode(Arrays.copyOf(bytes,bytes.length-3)));
        assertThrows(IllegalArgumentException.class,()->PlayerImprint.decode(Arrays.copyOf(bytes,bytes.length+1)));
    }
    @Test void advertisedSupportIsScopedToViewerAndEpochAndActuallyDeliversTheWorldFrame() {
        List<byte[]> out=new ArrayList<>();
        var server=new ServerWorldVisuals(id->true,(id,bytes)->out.add(bytes),()->100L);
        var display=new Display(scope,template(List.of(key(0))),new Visuals.Vec(1,70,2),30,0,false);
        var frame=new Frame(scope,1,7,"minecraft:overworld",true,List.of(),List.of(display),List.of(),6000);
        server.negotiate(viewer,17,1,WorldVisuals.NATIVE_FORMAT);
        assertTrue(server.ready(viewer));assertFalse(server.playerImprints(viewer));assertFalse(server.submit(viewer,frame));
        server.negotiate(viewer,16,1,PlayerImprint.FEATURE);assertFalse(server.playerImprints(viewer));
        server.negotiate(viewer,17,1,PlayerImprint.FEATURE);assertTrue(server.playerImprints(viewer));
        assertTrue(server.submit(viewer,frame));server.tick();
        var message=(WorldWire.Fragment)WorldWire.decode(((Wire.WorldData)Wire.decode(out.getLast())).payload()).message();
        assertEquals(WorldWire.Kind.FRAME,message.kind());server.clear(viewer,scope);
        assertFalse(server.lease(viewer,List.of(scope),6000));
        server.negotiate(viewer,18,1,WorldVisuals.NATIVE_FORMAT);assertFalse(server.playerImprints(viewer));
    }
}
