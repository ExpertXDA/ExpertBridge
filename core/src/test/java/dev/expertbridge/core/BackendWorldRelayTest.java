package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class BackendWorldRelayTest {
    @Test void retirementOnlyRemovesTheMatchingScopedProgram() {
        var f = new Fixture();
        f.world.negotiate(f.viewer, f.epoch, WorldVisuals.VERSION, WorldWire.PROGRAM_RETIREMENT);
        Program source = program();
        f.prepare(source);
        String sourceHash = WorldCodec.hash(WorldCodec.encode(source));
        ActionId scoped = BackendWorldRelay.scoped(f.backend, source.id(), sourceHash);
        f.sent.clear();
        f.relay.accept(f.viewer, f.backend, new WorldWire.Envelope(f.epoch, ++f.sequence,
                f.clock.get(), new WorldWire.ForgetProgram(source.id(), "0".repeat(64))));
        assertTrue(f.world.ready(f.viewer, scoped));
        assertTrue(f.sent.isEmpty());

        f.relay.accept(f.viewer, f.backend, new WorldWire.Envelope(f.epoch, ++f.sequence,
                f.clock.get(), new WorldWire.ForgetProgram(source.id(), sourceHash)));
        assertFalse(f.world.ready(f.viewer, scoped));
        assertTrue(f.world.programDigest(scoped).isEmpty());
        var message = WorldWire.decode(((Wire.WorldData) Wire.decode(f.sent.getFirst())).payload()).message();
        assertInstanceOf(WorldWire.ForgetProgram.class, message);
        assertEquals(scoped, ((WorldWire.ForgetProgram) message).program());
    }

    @Test void clearingAfterTheFirstPipelinedNackPreservesTheSecondFramesOwnFailureReceipt() {
        var f=new Fixture();UUID scope=UUID.randomUUID(),display=UUID.randomUUID();
        f.accept(101,WorldWire.Kind.FRAME,frame(scope,display,1));
        f.flush(WorldWire.Kind.FRAME);long first=f.lastProxyTicket;
        f.accept(102,WorldWire.Kind.FRAME,frame(scope,display,1));
        f.flush(WorldWire.Kind.FRAME);long second=f.lastProxyTicket;
        assertNotEquals(first,second);
        f.ack(first,null,"",false,"first native frame failed");
        f.relay.accept(f.viewer,f.backend,new WorldWire.Envelope(f.epoch,++f.sequence,f.clock.get(),new WorldWire.Clear(scope)));
        assertEquals(0,f.relay.scopes(f.viewer));
        f.ack(second,null,"",false,"second native frame failed");
        assertEquals(1,f.replies.stream().filter(reply->reply.ticket()==101&&!reply.accepted()).count());
        assertEquals(1,f.replies.stream().filter(reply->reply.ticket()==102&&!reply.accepted()).count());
        f.ack(second,null,"",false,"duplicate");
        assertEquals(2,f.replies.size());
        assertEquals(0,f.relay.scopes(f.viewer));
    }

    @Test void latePipelinedAcksAfterSourceClearNeverRecreateSceneOwnership() {
        var f=new Fixture();UUID scope=UUID.randomUUID(),display=UUID.randomUUID();
        f.accept(111,WorldWire.Kind.FRAME,frame(scope,display,1));
        f.flush(WorldWire.Kind.FRAME);long first=f.lastProxyTicket;
        f.accept(112,WorldWire.Kind.FRAME,frame(scope,display,1));
        f.flush(WorldWire.Kind.FRAME);long second=f.lastProxyTicket;
        f.relay.accept(f.viewer,f.backend,new WorldWire.Envelope(f.epoch,++f.sequence,f.clock.get(),new WorldWire.Clear(scope)));
        f.ack(second,null,"",true,"");f.ack(first,null,"",true,"");
        assertEquals(1,f.replies.stream().filter(reply->reply.ticket()==111&&reply.accepted()).count());
        assertEquals(1,f.replies.stream().filter(reply->reply.ticket()==112&&reply.accepted()).count());
        assertEquals(0,f.relay.scopes(f.viewer));
        assertFalse(f.world.lease(f.viewer,List.of(BackendWorldRelay.mapped(f.backend,"frame/"+scope)),6000));
    }

    @Test void frameIdsAreScopedAndSourceReceiptWaitsForTheRealClientOutcome() {
        var f = new Fixture();
        UUID scope=UUID.randomUUID(),display=UUID.randomUUID();
        Frame source=frame(scope,display,7);
        f.accept(80,WorldWire.Kind.FRAME,source);
        assertTrue(f.replies.isEmpty());
        Frame expanded=(Frame)f.flush(WorldWire.Kind.FRAME).value();
        assertNotEquals(scope,expanded.scope());
        assertNotEquals(display,expanded.displays().getFirst().id());
        assertEquals(source.displays().getFirst().position(),expanded.displays().getFirst().position());
        assertArrayEquals(source.displays().getFirst().template().metadata(),expanded.displays().getFirst().template().metadata());
        f.ack(f.lastProxyTicket,null,"",false,"gpu-limit");
        assertEquals(1,f.replies.size());
        assertEquals(80,f.replies.getFirst().ticket());
        assertFalse(f.replies.getFirst().accepted());
        assertEquals("gpu-limit",f.replies.getFirst().reason());
        f.ack(f.lastProxyTicket,null,"",false,"duplicate");
        assertEquals(1,f.replies.size());
    }

    @Test void compactBackendFrameIsTranscodedForAClientWithoutPaletteSupport() {
        var fixture = new Fixture();
        fixture.world.negotiate(fixture.viewer, fixture.epoch, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        var source = new Frame(UUID.randomUUID(), 1, 21, "minecraft:overworld", true, List.of(),
                List.of(new Display(UUID.randomUUID(), new DisplayTemplate(DisplayKind.CUSTOM_BLOCK, new byte[]{1, 2, 3}),
                        new Visuals.Vec(-1.5, 65.5, .5), 0, 0, false)), List.of(), 6000);
        for (var fragment : WorldWire.blockFrameFragments(81, source)) {
            assertTrue(BlockFrameCodec.encoded(fragment.bytes()));
            fixture.relay.accept(fixture.viewer, fixture.backend, new WorldWire.Envelope(fixture.epoch, ++fixture.sequence,
                    fixture.clock.get(), fragment));
        }

        var relayed = assertInstanceOf(Frame.class, fixture.flush(WorldWire.Kind.FRAME).value());
        assertNotEquals(source.scope(), relayed.scope());
        assertEquals(source.displays().getFirst().position(), relayed.displays().getFirst().position());
        assertArrayEquals(source.displays().getFirst().template().metadata(), relayed.displays().getFirst().template().metadata());
        for (var packet : fixture.sent) {
            var message = WorldWire.decode(assertInstanceOf(Wire.WorldData.class, Wire.decode(packet)).payload()).message();
            if (message instanceof WorldWire.Fragment fragment) assertFalse(BlockFrameCodec.encoded(fragment.bytes()));
        }
        fixture.ack(fixture.lastProxyTicket, null, "", true, "");
        assertTrue(fixture.replies.stream().anyMatch(reply -> reply.ticket() == 81 && reply.accepted()));
    }

    @Test void programHashReceiptIsMappedBackAndAttachmentsKeepTheRealEntityIdentity() {
        var f=new Fixture();
        Program source=program();
        f.accept(10,WorldWire.Kind.PROGRAM,source);
        Program scoped=(Program)f.flush(WorldWire.Kind.PROGRAM).value();
        assertNotEquals(source.id(),scoped.id());
        f.ack(f.lastProxyTicket,scoped.id(),WorldCodec.hash(WorldCodec.encode(scoped)),true,"");
        assertEquals(source.id(),f.replies.getFirst().program());
        assertEquals(WorldCodec.hash(WorldCodec.encode(source)),f.replies.getFirst().hash());
        UUID entity=UUID.randomUUID(),instance=UUID.randomUUID();
        var attachment=Visuals.Attachment.entity("minecraft:overworld",entity,
                Visuals.Bone.BODY_CENTER,Visuals.Vec.ZERO);
        State state=new State(instance,4,source.id(),"minecraft:overworld",Visuals.Vec.ZERO,
                Visuals.Rotation.IDENTITY,0,1,Clock.SERVER_TICKS,9,List.of(),6000,attachment);
        f.accept(11,WorldWire.Kind.STATE,state);
        State mapped=(State)f.flush(WorldWire.Kind.STATE).value();
        assertNotEquals(instance,mapped.instance());
        assertEquals(scoped.id(),mapped.program());
        assertEquals(attachment,mapped.attachment());
        f.ack(f.lastProxyTicket,null,"",true,"");
        assertTrue(f.replies.stream().anyMatch(reply->reply.ticket()==11&&reply.accepted()));
    }

    @Test void aCoalescedStateCannotBeAcknowledgedByAnUnrelatedLaterFrameTicket() {
        var f=new Fixture();
        Program source=program();
        f.prepare(source);
        UUID instance=UUID.randomUUID();
        State first=state(instance,source.id(),0,List.of(1d));
        f.accept(20,WorldWire.Kind.STATE,first);
        f.flush(WorldWire.Kind.STATE);
        long stateTicket=f.lastProxyTicket;
        f.ack(stateTicket,null,"",true,"");
        f.accept(21,WorldWire.Kind.FRAME,frame(UUID.randomUUID(),UUID.randomUUID(),1));
        long unrelated=f.world.lastTicket(f.viewer);
        f.accept(22,WorldWire.Kind.STATE,state(instance,source.id(),50,List.of(1d)));
        assertTrue(f.replies.stream().anyMatch(reply->reply.ticket()==22&&reply.accepted()));
        assertFalse(f.replies.stream().anyMatch(reply->reply.ticket()==21));
        f.ack(unrelated,null,"",false,"unrelated-frame-refused");
        assertTrue(f.replies.stream().anyMatch(reply->reply.ticket()==21&&!reply.accepted()));
        assertEquals(1,f.replies.stream().filter(reply->reply.ticket()==22).count());
    }

    @Test void backendSwitchRevokesOwnedScopesAndIgnoresStaleEpochAndBackendCallbacks() {
        var f=new Fixture();
        UUID source=UUID.randomUUID();
        f.accept(30,WorldWire.Kind.FRAME,frame(source,UUID.randomUUID(),1));
        Frame old=(Frame)f.flush(WorldWire.Kind.FRAME).value();
        f.relay.clear(f.viewer);
        assertEquals(0,f.relay.scopes(f.viewer));
        f.world.negotiate(f.viewer,8,1,WorldVisuals.NATIVE_FORMAT);
        f.relay.session(f.viewer,"two",8,true);
        int before=f.replies.size();
        for(var part:WorldWire.fragments(31,WorldWire.Kind.FRAME,frame(source,UUID.randomUUID(),1)))
            f.relay.accept(f.viewer,"one",new WorldWire.Envelope(7,++f.sequence,1000,part));
        assertEquals(0,f.relay.scopes(f.viewer));
        f.backend="two";f.epoch=8;f.sequence=0;
        f.accept(32,WorldWire.Kind.FRAME,frame(source,UUID.randomUUID(),1));
        Frame next=(Frame)f.flush(WorldWire.Kind.FRAME).value();
        assertNotEquals(old.scope(),next.scope());
        f.world.receive(f.viewer,WorldWire.encode(new WorldWire.Envelope(7,999,1000,
                new WorldWire.Feedback(f.lastProxyTicket,null,"",false,"old-epoch"))));
        assertEquals(before,f.replies.size());
        assertEquals(1,f.relay.scopes(f.viewer));
    }

    @Test void anUnacknowledgedTransferTimesOutToFallbackAndCannotTouchProxyOwnedScopes() {
        var f=new Fixture();
        UUID proxyScope=UUID.randomUUID(),sourceScope=UUID.randomUUID();
        assertTrue(f.world.submit(f.viewer,frame(proxyScope,UUID.randomUUID(),1)));
        f.accept(40,WorldWire.Kind.FRAME,frame(sourceScope,UUID.randomUUID(),1));
        f.clock.addAndGet(2001);
        f.relay.tick();
        assertEquals(0,f.relay.scopes(f.viewer));
        assertTrue(f.replies.stream().anyMatch(reply->reply.ticket()==40&&!reply.accepted()));
        assertEquals("Acknowledgement timeout",f.replies.stream().filter(reply->reply.ticket()==40).findFirst().orElseThrow().reason());
        assertTrue(f.world.lease(f.viewer,List.of(proxyScope),6000));
        f.relay.accept(f.viewer,f.backend,new WorldWire.Envelope(f.epoch,++f.sequence,3001,
                new WorldWire.Clear(proxyScope)));
        assertTrue(f.world.lease(f.viewer,List.of(proxyScope),6000));
    }

    @Test void replayedAndWrongEpochFragmentsDoNotCreateAnotherScopeOrAnotherReceipt() {
        var f=new Fixture();
        var part=WorldWire.fragments(50,WorldWire.Kind.FRAME,frame(UUID.randomUUID(),UUID.randomUUID(),1)).getFirst();
        var envelope=new WorldWire.Envelope(7,1,1000,part);
        f.relay.accept(f.viewer,"one",envelope);
        f.relay.accept(f.viewer,"one",envelope);
        f.relay.accept(f.viewer,"one",new WorldWire.Envelope(6,2,1000,part));
        assertEquals(1,f.relay.scopes(f.viewer));
        f.flush(WorldWire.Kind.FRAME);
        f.ack(f.lastProxyTicket,null,"",true,"");
        assertEquals(1,f.replies.size());
    }

    @Test void proxyTicksCannotAdvanceTheBackendServerClockDuringBackendLag() {
        var f=new Fixture();Program source=program();f.prepare(source);
        f.relay.accept(f.viewer,f.backend,new WorldWire.Envelope(f.epoch,++f.sequence,f.clock.get(),new WorldWire.Clock(800)));
        f.accept(60,WorldWire.Kind.STATE,state(UUID.randomUUID(),source.id(),300,List.of()));
        State mapped=(State)f.flush(WorldWire.Kind.STATE).value();
        assertEquals(300,mapped.elapsedMillis());
        f.sent.clear();f.clock.addAndGet(1000);f.world.tick();
        var clocks=f.sent.stream().map(bytes->WorldWire.decode(((Wire.WorldData)Wire.decode(bytes)).payload()).message())
                .filter(WorldWire.Clock.class::isInstance).map(WorldWire.Clock.class::cast).toList();
        assertFalse(clocks.isEmpty());
        assertTrue(clocks.stream().allMatch(value->value.tickMillis()==800));
        f.relay.accept(f.viewer,f.backend,new WorldWire.Envelope(f.epoch,++f.sequence,f.clock.get(),new WorldWire.Clock(850)));
        f.sent.clear();f.world.tick();
        assertTrue(f.sent.stream().map(bytes->WorldWire.decode(((Wire.WorldData)Wire.decode(bytes)).payload()).message())
                .anyMatch(value->value instanceof WorldWire.Clock sourceClock&&sourceClock.tickMillis()==850));
    }

    @Test void aLateRuntimeFaultUsesCurrentOwnershipAndTheOriginalBackendGenerationAfterInitialAck() {
        var f=new Fixture();Program source=program();f.prepare(source);UUID instance=UUID.randomUUID();
        f.accept(70,WorldWire.Kind.STATE,state(instance,source.id(),0,List.of()));
        State mapped=(State)f.flush(WorldWire.Kind.STATE).value();f.ack(f.lastProxyTicket,null,"",true,"");
        int before=f.messages.size();
        f.world.receive(f.viewer,WorldWire.encode(new WorldWire.Envelope(f.epoch,++f.received,f.clock.get(),
                new WorldWire.Fault(mapped.instance(),mapped.generation()+1,"stale renderer"))));
        assertEquals(before,f.messages.size());assertEquals(1,f.relay.scopes(f.viewer));
        f.world.receive(f.viewer,WorldWire.encode(new WorldWire.Envelope(f.epoch,++f.received,f.clock.get(),
                new WorldWire.Fault(mapped.instance(),mapped.generation(),"native decoder rejected"))));
        var fault=(WorldWire.Fault)f.messages.getLast();assertEquals(instance,fault.scope());assertEquals(1,fault.generation());
        assertEquals("native decoder rejected",fault.reason());assertEquals(0,f.relay.scopes(f.viewer));
    }

    @Test void cachedRequestsNeverRepeatParticleBurstsAndUnknownOwnedScopesRequestBackendTruth() {
        var f=new Fixture();UUID scope=UUID.randomUUID();
        Frame basic=frame(scope,UUID.randomUUID(),1);
        Frame source=new Frame(scope,1,1,basic.dimension(),false,List.of(new Particle(new byte[]{1})),basic.displays(),List.of(),6000);
        f.accept(80,WorldWire.Kind.FRAME,source);Frame mapped=(Frame)f.flush(WorldWire.Kind.FRAME).value();f.ack(f.lastProxyTicket,null,"",true,"");
        int before=f.messages.size();
        f.world.receive(f.viewer,WorldWire.encode(new WorldWire.Envelope(f.epoch,++f.received,f.clock.get(),new WorldWire.Request(mapped.scope()))));
        Frame snapshot=(Frame)f.flush(WorldWire.Kind.FRAME).value();assertTrue(snapshot.replace());assertTrue(snapshot.particles().isEmpty());
        assertEquals(before,f.messages.size(),"Proxy cache answers without requesting backend replay");
        f.world.clear(f.viewer,mapped.scope());
        f.world.receive(f.viewer,WorldWire.encode(new WorldWire.Envelope(f.epoch,++f.received,f.clock.get(),new WorldWire.Request(mapped.scope()))));
        var request=(WorldWire.Request)f.messages.getLast();assertEquals(scope,request.scope());
        int after=f.messages.size();
        f.world.receive(f.viewer,WorldWire.encode(new WorldWire.Envelope(f.epoch,++f.received,f.clock.get(),new WorldWire.Request(UUID.randomUUID()))));
        assertEquals(after,f.messages.size(),"An unowned UUID cannot ask a backend for another scope");
    }

    static Frame frame(UUID scope,UUID display,long generation) {
        return new Frame(scope,generation,91,"minecraft:overworld",false,List.of(),
                List.of(new Display(display,new DisplayTemplate(DisplayKind.BLOCK,new byte[]{1,2}),
                        new Visuals.Vec(1,2,3),0,0,true)),List.of(),6000);
    }
    static Program program() {
        return new Program(new ActionId("demo:world"),List.of(new Particle(new byte[]{1})),List.of(),
                List.of(new ParticleEmitter(1,1,Expr.constant(1),Expr.constant(0),Point.fixed(0,0,0),null,null,null)));
    }
    static State state(UUID instance,ActionId program,long elapsed,List<Double> parameters) {
        return new State(instance,1,program,"minecraft:overworld",Visuals.Vec.ZERO,
                Visuals.Rotation.IDENTITY,elapsed,1,Clock.SERVER_TICKS,1,parameters,6000);
    }

    private static final class Fixture {
        final UUID viewer=UUID.randomUUID();
        final AtomicLong clock=new AtomicLong(1000);
        final List<byte[]> sent=new ArrayList<>();
        final List<WorldWire.Feedback> replies=new ArrayList<>();
        final List<WorldWire.Message> messages=new ArrayList<>();
        final ServerWorldVisuals world=new ServerWorldVisuals(id->true,(id,bytes)->sent.add(bytes),clock::get);
        final BackendWorldRelay relay=new BackendWorldRelay(world,clock::get,
                (id,bytes)->{var message=WorldWire.decode(bytes).message();messages.add(message);if(message instanceof WorldWire.Feedback reply)replies.add(reply);});
        String backend="one";
        long epoch=7,sequence,received,lastProxyTicket;
        Fixture(){world.negotiate(viewer,7,1,WorldVisuals.NATIVE_FORMAT);relay.session(viewer,backend,epoch,true);}
        void accept(long ticket,WorldWire.Kind kind,Object value) {
            for(var fragment:WorldWire.fragments(ticket,kind,value))
                relay.accept(viewer,backend,new WorldWire.Envelope(epoch,++sequence,clock.get(),fragment));
        }
        WorldAssembly.Completed flush(WorldWire.Kind kind) {
            sent.clear();world.tick();var assembly=new WorldAssembly();
            for(byte[] packet:sent) {
                var wire=(Wire.WorldData)Wire.decode(packet);
                if(WorldWire.decode(wire.payload()).message() instanceof WorldWire.Fragment fragment && fragment.kind()==kind) {
                    var complete=assembly.accept(fragment,clock.get());
                    if(complete!=null){lastProxyTicket=complete.ticket();return complete;}
                }
            }
            throw new AssertionError("No "+kind+" transfer");
        }
        void ack(long ticket,ActionId program,String hash,boolean accepted,String reason) {
            world.receive(viewer,WorldWire.encode(new WorldWire.Envelope(epoch,++received,clock.get(),
                    new WorldWire.Feedback(ticket,program,hash,accepted,reason))));
        }
        void prepare(Program program) {
            accept(1,WorldWire.Kind.PROGRAM,program);
            Program scoped=(Program)flush(WorldWire.Kind.PROGRAM).value();
            ack(lastProxyTicket,scoped.id(),WorldCodec.hash(WorldCodec.encode(scoped)),true,"");
        }
    }
}
