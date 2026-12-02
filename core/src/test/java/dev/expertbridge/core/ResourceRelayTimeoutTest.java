package dev.expertbridge.core;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceRelayTimeoutTest {
    private static List<VisualWire.ResourceChunk> chunks() {
        byte[] data = new byte[40_000]; new Random(20).nextBytes(data);
        String hash = VisualMeshAssembly.sha256(data);
        var result = new ArrayList<VisualWire.ResourceChunk>();
        for (int i=0;i<3;i++) result.add(new VisualWire.ResourceChunk("example",hash,i,3,data.length,
                Arrays.copyOfRange(data,i*16384,Math.min(data.length,(i+1)*16384))));
        return result;
    }
    @Test void expiredViewerIsNotifiedAndReleasedWhileOtherViewerCompletesSharedArchive() {
        var clock=new AtomicLong(); var service=new ServerVisuals(v->true,(v,b)->{},clock::get);
        var first=UUID.randomUUID(); var second=UUID.randomUUID();
        service.negotiate(first,1,13); service.negotiate(second,2,13);
        var relay=new BackendVisualRelay(service,clock::get); var timedOut=new ArrayList<UUID>();
        relay.onResourceTimeout((viewer,ref)->timedOut.add(viewer)); var chunks=chunks();
        relay.accept(first,"one",chunks.get(0)); relay.accept(second,"one",chunks.get(0));
        clock.set(9000); relay.accept(second,"one",chunks.get(1));
        clock.set(10001); relay.tick();
        assertEquals(List.of(first),timedOut); assertEquals(40_000,relay.pendingResourceBytes());
        clock.set(11000); relay.accept(second,"one",chunks.get(2));
        assertEquals(0,relay.pendingResourceBytes()); assertEquals(List.of(first),timedOut);
        assertTrue(service.installResourceBundle(second,"example",join(chunks)));
    }
    @Test void completedSharedArchiveReleasesIdleFollowerWithoutFalseFailure() {
        var clock=new AtomicLong(); var service=new ServerVisuals(v->true,(v,b)->{},clock::get);
        var slow=UUID.randomUUID(); var fast=UUID.randomUUID(); service.negotiate(slow,1,13); service.negotiate(fast,2,13);
        var relay=new BackendVisualRelay(service,clock::get); var timedOut=new ArrayList<UUID>();
        relay.onResourceTimeout((viewer,ref)->timedOut.add(viewer)); var chunks=chunks();
        relay.accept(slow,"one",chunks.get(0)); for(var chunk:chunks) relay.accept(fast,"one",chunk);
        assertEquals(40_000,relay.pendingResourceBytes()); clock.set(10001); relay.tick();
        assertEquals(0,relay.pendingResourceBytes()); assertTrue(timedOut.isEmpty());
    }
    @Test void maximumDurationExpiresEvenIfAStreamMakesSlowProgress() {
        var clock=new AtomicLong(); var service=new ServerVisuals(v->true,(v,b)->{},clock::get);
        UUID slow=UUID.randomUUID(), follower=UUID.randomUUID(); service.negotiate(slow,1,13); service.negotiate(follower,2,13);
        var relay=new BackendVisualRelay(service,clock::get); var timedOut=new ArrayList<UUID>();
        relay.onResourceTimeout((viewer,ref)->timedOut.add(viewer));
        byte[] data=new byte[16*16384]; String hash=VisualMeshAssembly.sha256(data);
        for(int i=0;i<=13;i++) {
            clock.set(i*9000L);
            relay.accept(slow,"one",new VisualWire.ResourceChunk("example",hash,i,16,data.length,new byte[16384]));
        }
        relay.accept(follower,"one",new VisualWire.ResourceChunk("example",hash,0,16,data.length,new byte[16384]));
        clock.set(120001); relay.tick();
        assertEquals(List.of(slow),timedOut); assertEquals(data.length,relay.pendingResourceBytes());
        relay.disconnect(follower); assertEquals(0,relay.pendingResourceBytes());
    }
    private static byte[] join(List<VisualWire.ResourceChunk> chunks) {
        var out=new java.io.ByteArrayOutputStream(); for(var c:chunks) out.writeBytes(c.bytes()); return out.toByteArray();
    }
}
