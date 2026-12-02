package dev.expertbridge.velocity;

import dev.expertbridge.core.ServerVisuals;
import dev.expertbridge.core.Wire;
import dev.expertbridge.api.Visuals;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class BackendVisualVersionsTest {
    private int negotiate(int receiverMaximum, int proxySelected) {
        var viewer=UUID.randomUUID();
        var server=new ServerVisuals(v->true,(v,b)->{},()->1000L);
        server.negotiate(viewer,17);
        for(var offered:BackendVisualVersions.announcements(17,proxySelected)) {
            var received=(Wire.VisualFeatures)Wire.decode(Wire.encode(offered));
            // Existing RemoteApi SDKs ignore unknown versions before calling ServerVisuals.
            if(received.version()>=1 && received.version()<=receiverMaximum)
                server.negotiate(viewer,received.epoch(),received.version());
        }
        return server.version(viewer);
    }
    @Test void newBackendKeepsHighestVersionDespiteLaterDescendingAnnouncements() {
        assertEquals(9,negotiate(9,9));
        assertEquals(8,negotiate(8,8));
        assertEquals(7,negotiate(8,7));
    }
    @Test void oldBackendRejectsEightButNegotiatesSevenInsteadOfRemainingAtOne() {
        assertEquals(8,negotiate(8,9));
        assertEquals(7,negotiate(7,8));
        assertEquals(6,negotiate(6,8));
        assertEquals(3,negotiate(7,3));
    }
    @Test void unsupportedSessionAnnouncesNothingAndEpochIsPreserved() {
        assertTrue(BackendVisualVersions.announcements(17,0).isEmpty());
        var announcements=BackendVisualVersions.announcements(123,8);
        assertEquals(8,announcements.getFirst().version());assertEquals(1,announcements.getLast().version());
        assertTrue(announcements.stream().allMatch(features->features.epoch()==123));
        assertThrows(IllegalArgumentException.class,()->BackendVisualVersions.announcements(17,Visuals.VERSION+1));
    }
}
