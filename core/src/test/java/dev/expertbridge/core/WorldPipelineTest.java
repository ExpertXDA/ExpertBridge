package dev.expertbridge.core;

import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class WorldPipelineTest {
    private static final UUID VIEWER=UUID.randomUUID(),SCOPE=UUID.randomUUID();
    private static Frame frame(long tick){return new Frame(SCOPE,1,tick,"minecraft:overworld",false,
            List.of(new Particle(new byte[]{1})),List.of(),List.of(),6000);}

    @Test void EachSentFrameRetainsItsOwnNackAfterANeighborAndExplicitClearInEitherReceiptOrder() {
        for(boolean reverse:List.of(false,true)) {
            var f=new Fixture();long a=f.send(10),b=f.send(11);
            f.reply(reverse?b:a,false);f.world.clear(VIEWER,SCOPE);f.reply(reverse?a:b,false);
            assertEquals(2,f.failures.size());assertEquals(Set.of(10L,11L),new HashSet<>(f.failures.stream().map(Failure::ticket).toList()));
            f.reply(a,false);f.reply(b,false);assertEquals(2,f.failures.size());assertFalse(f.world.lease(VIEWER,List.of(SCOPE),6000));
        }
    }
    @Test void ALateNeighborAckSettlesOnlyItsReceiptAndNeverRecreatesClearedModels() {
        var f=new Fixture();long a=f.send(10),b=f.send(11);f.reply(a,false);f.sent.clear();f.reply(b,true);f.world.tick();
        assertEquals(1,f.failures.size());assertFalse(f.world.lease(VIEWER,List.of(SCOPE),6000));
        assertTrue(f.sent.stream().map(bytes->WorldWire.decode(((Wire.WorldData)Wire.decode(bytes)).payload()).message())
                .noneMatch(message->message instanceof WorldWire.Fragment));
    }
    @Test void AnUnsentCanceledBurstReportsKnownUnappliedOnceWithoutReentrantCallbacks() {
        var f=new Fixture();long a=f.send(10);assertTrue(f.world.submit(VIEWER,frame(11)));
        f.reply(a,false);assertEquals(1,f.failures.size());
        f.world.tick();assertEquals(2,f.failures.size());
        var canceled=f.failures.stream().filter(failure->failure.ticket()==11).findFirst().orElseThrow();
        assertEquals("Frame canceled before delivery",canceled.reason());f.world.tick();assertEquals(2,f.failures.size());
    }
    private static final class Fixture {
        final List<byte[]> sent=new ArrayList<>();final List<Failure> failures=new ArrayList<>();
        final ServerWorldVisuals world=new ServerWorldVisuals(id->true,(id,bytes)->sent.add(bytes),()->1000L);long received;
        Fixture(){world.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);world.onFailure(failures::add);}
        long send(long tick){assertTrue(world.submit(VIEWER,frame(tick)));world.tick();
            return ((WorldWire.Fragment)WorldWire.decode(((Wire.WorldData)Wire.decode(sent.getLast())).payload()).message()).ticket();}
        void reply(long ticket,boolean accepted){world.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,++received,1000,
                new WorldWire.Feedback(ticket,null,"",accepted,accepted?"":"native rejected"))));}
    }
}
