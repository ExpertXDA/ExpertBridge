package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldRecoveryTest {
    private static final UUID VIEWER=UUID.randomUUID(),SCOPE=UUID.randomUUID();
    private static Frame frame(long tick){return new Frame(SCOPE,1,tick,"minecraft:overworld",true,
            List.of(new Particle(new byte[]{1})),List.of(),List.of(),6000);}

    @Test void sameEpochWorldResetKeepsBothWireSequencesAndTicketIdentityMonotonic() {
        List<byte[]> sent=new ArrayList<>();List<ServerWorldVisuals.Result> results=new ArrayList<>();
        var service=new ServerWorldVisuals(id->true,(id,bytes)->sent.add(bytes),()->1000L);
        service.onResult(results::add);service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);
        assertTrue(service.submit(VIEWER,frame(8)));service.tick();
        var first=WorldWire.decode(((Wire.WorldData)Wire.decode(sent.getLast())).payload());
        long firstTicket=((WorldWire.Fragment)first.message()).ticket();
        service.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,7,1000,new WorldWire.Feedback(firstTicket,null,"",true,""))));
        assertEquals(1,results.size());sent.clear();
        service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);
        assertTrue(service.submit(VIEWER,frame(9)));service.tick();
        var second=WorldWire.decode(((Wire.WorldData)Wire.decode(sent.getLast())).payload());
        long secondTicket=((WorldWire.Fragment)second.message()).ticket();
        assertTrue(second.sequence()>first.sequence());assertTrue(secondTicket>firstTicket);
        service.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,8,1000,new WorldWire.Feedback(firstTicket,null,"",true,""))));
        service.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,7,1000,new WorldWire.Feedback(secondTicket,null,"",true,""))));
        assertEquals(1,results.size(),"Neither an old ticket nor an old client sequence can confirm the new world");
        service.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,9,1000,new WorldWire.Feedback(secondTicket,null,"",true,""))));
        assertEquals(2,results.size());
    }

    @Test void authoritativeRecoveryDoesNotReplayBurstsOrConsumeTheNextSourceFrameTick() {
        List<byte[]> sent=new ArrayList<>();var service=new ServerWorldVisuals(id->true,(id,bytes)->sent.add(bytes),()->1000L);
        service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);assertTrue(service.submit(VIEWER,frame(18)));service.tick();sent.clear();
        assertTrue(service.requestScope(VIEWER,SCOPE));service.tick();
        var assembly=new WorldAssembly();Frame recovered=null;
        for(byte[] bytes:sent){var message=WorldWire.decode(((Wire.WorldData)Wire.decode(bytes)).payload()).message();
            if(message instanceof WorldWire.Fragment fragment){var value=assembly.accept(fragment,1000);if(value!=null)recovered=(Frame)value.value();}}
        assertNotNull(recovered);assertEquals(18,recovered.tick());assertTrue(recovered.replace());assertTrue(recovered.particles().isEmpty());
        assertTrue(service.submit(VIEWER,frame(19)));
    }

    @Test void incrementalFramesCannotCreateAnUnrecoverableOversizeDisplaySnapshot() {
        var service=new ServerWorldVisuals(id->true,(id,bytes)->{},()->1000L);
        service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);
        var template=new DisplayTemplate(DisplayKind.TEXT,new byte[65_536]);
        var displays=new ArrayList<Display>();
        for(int i=0;i<3;i++)displays.add(new Display(UUID.randomUUID(),template,Visuals.Vec.ZERO,0,0,true));
        var initial=new Frame(SCOPE,1,1,"minecraft:overworld",true,List.of(),displays,List.of(),6000);
        assertTrue(service.submit(VIEWER,initial));
        var extra=new Display(UUID.randomUUID(),template,Visuals.Vec.ZERO,0,0,true);
        assertFalse(service.submit(VIEWER,new Frame(SCOPE,1,2,"minecraft:overworld",false,List.of(),List.of(extra),List.of(),6000)));
        assertTrue(service.requestScope(VIEWER,SCOPE));assertTrue(service.lease(VIEWER,List.of(SCOPE),6000));
    }

    @Test void pendingAndSameWindowRecoveryRequestsDoNotAllocateAnotherTicket() {
        var clock=new AtomicLong(1000);var service=new ServerWorldVisuals(id->true,(id,bytes)->{},clock::get);
        service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);assertTrue(service.submit(VIEWER,frame(18)));
        assertTrue(service.requestScope(VIEWER,SCOPE));long recovery=service.lastTicket(VIEWER);
        assertTrue(service.requestScope(VIEWER,SCOPE));assertEquals(recovery,service.lastTicket(VIEWER));
        service.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,1,clock.get(),
                new WorldWire.Feedback(recovery,null,"",true,""))));
        assertFalse(service.requestScope(VIEWER,SCOPE));assertEquals(recovery,service.lastTicket(VIEWER));
        clock.addAndGet(1000);assertTrue(service.requestScope(VIEWER,SCOPE));
        assertEquals(recovery+1,service.lastTicket(VIEWER));
    }

    @Test void recoveryRateRejectionDoesNotRelayAStillKnownScope() {
        var service=new ServerWorldVisuals(id->true,(id,bytes)->{},()->1000L);var relayed=new ArrayList<UUID>();
        service.onRequest((viewer,scope)->relayed.add(scope));service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);
        var known=new ArrayList<UUID>();
        for(int i=0;i<9;i++){UUID scope=UUID.randomUUID();known.add(scope);assertTrue(service.submit(VIEWER,frame(scope,i)));}
        for(int i=0;i<8;i++)service.receive(VIEWER,request(i+1,known.get(i)));
        long admitted=service.lastTicket(VIEWER);service.receive(VIEWER,request(9,known.getLast()));
        assertEquals(admitted,service.lastTicket(VIEWER));assertTrue(relayed.isEmpty());
        UUID unknown=UUID.randomUUID();service.receive(VIEWER,request(10,unknown));assertEquals(List.of(unknown),relayed);
    }

    @Test void exhaustedOutboundBudgetRejectsRecoveryBeforeTicketAllocation() {
        var service=new ServerWorldVisuals(id->true,(id,bytes)->{},()->1000L);
        service.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);var scopes=new ArrayList<UUID>();
        for(int i=0;i<10;i++){UUID scope=UUID.randomUUID();scopes.add(scope);assertTrue(service.submit(VIEWER,largeFrame(scope,i)));}
        long before=service.lastTicket(VIEWER);assertFalse(service.requestScope(VIEWER,scopes.getFirst()));
        assertEquals(before,service.lastTicket(VIEWER),"Recovery admission precedes serialization and ticket allocation");
    }

    private static byte[] request(long sequence,UUID scope) {
        return WorldWire.encode(new WorldWire.Envelope(17,sequence,1000,new WorldWire.Request(scope)));
    }
    private static Frame frame(UUID scope,long tick) {
        return new Frame(scope,1,tick,"minecraft:overworld",true,List.of(),List.of(),List.of(),6000);
    }
    private static Frame largeFrame(UUID scope,long tick) {
        var template=new DisplayTemplate(DisplayKind.TEXT,new byte[65_536]);var displays=new ArrayList<Display>();
        for(int i=0;i<3;i++)displays.add(new Display(UUID.randomUUID(),template,Visuals.Vec.ZERO,0,0,true));
        return new Frame(scope,1,tick,"minecraft:overworld",true,List.of(),displays,List.of(),6000);
    }
}
