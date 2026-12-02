package dev.expertbridge.core;

import dev.expertbridge.api.WorldVisuals;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldCameraTest {
    @Test void proxyRelaysOnlyChangesAndSeedsTheNextBackendWithTheCurrentCamera() {
        var viewer=UUID.randomUUID();
        var service=new ServerWorldVisuals(id->true,(id,bytes)->{},()->1000L);
        service.negotiate(viewer,7,1,WorldVisuals.NATIVE_FORMAT);
        var sent=new java.util.ArrayList<WorldWire.Envelope>();
        var relay=new BackendWorldRelay(service,()->1000L,(id,bytes)->sent.add(WorldWire.decode(bytes)));
        relay.session(viewer,"paper-a",40,true);
        relay.tick();assertTrue(sent.isEmpty());
        report(service,viewer,7,1,false);relay.tick();
        assertEquals(new WorldWire.Camera(false),sent.getLast().message());
        assertEquals(40,sent.getLast().epoch());
        relay.tick();assertEquals(1,sent.size());
        relay.session(viewer,"paper-b",41,true);relay.tick();
        assertEquals(2,sent.size());assertEquals(41,sent.getLast().epoch());
        assertEquals(new WorldWire.Camera(false),sent.getLast().message());
        report(service,viewer,7,2,true);relay.tick();
        assertEquals(new WorldWire.Camera(true),sent.getLast().message());
        relay.close();
    }
    @Test void cameraIsSessionScopedAndRejectsOldEpochAndReorderedReports() {
        var viewer=UUID.randomUUID();
        var service=new ServerWorldVisuals(id->true,(id,bytes)->{},()->1000L);
        assertTrue(service.firstPerson(viewer));
        service.negotiate(viewer,7,1,WorldVisuals.NATIVE_FORMAT);
        report(service,viewer,7,1,false);assertFalse(service.firstPerson(viewer));
        report(service,viewer,6,2,true);assertFalse(service.firstPerson(viewer));
        report(service,viewer,7,1,true);assertFalse(service.firstPerson(viewer));
        service.negotiate(viewer,7,1,WorldVisuals.NATIVE_FORMAT);
        assertFalse(service.firstPerson(viewer));
        report(service,viewer,7,2,true);assertTrue(service.firstPerson(viewer));
        report(service,viewer,7,3,false);assertFalse(service.firstPerson(viewer));
        service.disconnect(viewer);assertTrue(service.firstPerson(viewer));
        service.negotiate(viewer,8,1,WorldVisuals.NATIVE_FORMAT);
        assertTrue(service.firstPerson(viewer));
        report(service,viewer,7,4,false);assertTrue(service.firstPerson(viewer));
    }
    private static void report(ServerWorldVisuals service,UUID viewer,long epoch,long sequence,boolean first) {
        var envelope=new WorldWire.Envelope(epoch,sequence,1000,new WorldWire.Camera(first));
        assertEquals(envelope,WorldWire.decode(WorldWire.encode(envelope)));
        service.receive(viewer,WorldWire.encode(envelope));
    }
}
