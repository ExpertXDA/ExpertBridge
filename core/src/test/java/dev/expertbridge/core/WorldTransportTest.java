package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.*;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import org.junit.jupiter.api.Test;

class WorldTransportTest {

    @Test void carrierDeltasShareABoundedBurstAndKeepControlMessagesInOrder() {
        var fixture = new BlockBurstTransport();
        var scopes = new ArrayList<UUID>();
        for (int i = 0; i < 7; i++) scopes.add(UUID.randomUUID());
        fixture.publish(scopes.subList(0, 6));
        var closed = UUID.randomUUID();
        fixture.world.clear(VIEWER, closed);
        fixture.publish(scopes.subList(6, 7));

        fixture.world.tick();
        assertEquals(4, fixture.inFlight.size());
        fixture.world.tick();
        assertEquals(4, fixture.inFlight.size());
        fixture.assertFrames(1, scopes.subList(0, 4));
        fixture.world.tick();
        fixture.assertFrames(5, scopes.subList(4, 6));
        fixture.world.tick();
        assertEquals(1, fixture.inFlight.size());
        var clear = fixture.inFlight.removeFirst();
        assertEquals(7, clear.envelope().sequence());
        assertEquals(new WorldWire.Clear(closed), clear.envelope().message());
        clear.done().accept(1000);
        fixture.world.tick();
        fixture.assertFrames(8, scopes.subList(6, 7));
        assertEquals(7L, fixture.world.diagnostics().get("applied").longValue());
    }

    @Test void aPartiallyAdmittedCarrierBurstResumesAtTheNextSequence() {
        var fixture = new BlockBurstTransport();
        var scopes = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        fixture.publish(scopes);
        fixture.capacity = 2;
        fixture.world.tick();
        fixture.assertFrames(1, scopes.subList(0, 2));
        fixture.world.tick();
        fixture.assertFrames(3, scopes.subList(2, 3));
        assertEquals(3L, fixture.world.diagnostics().get("applied").longValue());
    }

    @Test void blockPreparationAfterTheRegularTickKeepsTheClockAndPendingOrder() {
        var fixture = new BlockBurstTransport();
        fixture.world.tick();
        long tick = fixture.world.serverTickMillis();
        var first = UUID.randomUUID();
        var closed = UUID.randomUUID();
        var later = UUID.randomUUID();
        fixture.publish(List.of(first));
        fixture.world.clear(VIEWER, closed);
        fixture.publish(List.of(later));

        assertTrue(fixture.world.prepareBlockDeltas());
        assertEquals(tick, fixture.world.serverTickMillis());
        assertFalse(fixture.world.prepareBlockDeltas());
        fixture.assertFrames(1, List.of(first));
        assertFalse(fixture.world.prepareBlockDeltas());
        assertTrue(fixture.inFlight.isEmpty());

        fixture.world.tick();
        var clear = fixture.inFlight.removeFirst();
        assertEquals(2, clear.envelope().sequence());
        assertEquals(new WorldWire.Clear(closed), clear.envelope().message());
        clear.done().accept(1000);
        assertTrue(fixture.world.prepareBlockDeltas());
        fixture.assertFrames(3, List.of(later));
    }

    private static final class BlockBurstTransport implements ProtectedDispatch {
        private record Pending(WorldWire.Envelope envelope, LongConsumer done) {}

        private final ArrayDeque<Pending> inFlight = new ArrayDeque<>();
        private final ServerWorldVisuals world = new ServerWorldVisuals(id -> true, () -> 1000L, this);
        private final WorldAssembly assembly = new WorldAssembly();
        private int capacity = 8;
        private long receivedSequence;

        BlockBurstTransport() {
            world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
            world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.BLOCK_MODELS);
        }

        @Override public boolean submit(UUID viewer, byte[] bytes, LongConsumer done, Consumer<String> failed) {
            if (inFlight.size() >= capacity) return false;
            inFlight.addLast(new Pending(WorldWire.decode(((Wire.WorldData) Wire.decode(bytes)).payload()), done));
            return true;
        }

        @Override public Retirement captureRetirement(UUID viewer, long epoch) {
            return reason -> fail(reason);
        }

        void publish(List<UUID> scopes) {
            var mesh = new CustomBlocks.Model(new ActionId("minecraft:copper_block"), Visuals.Transform.IDENTITY, true);
            var template = BlockModelCodec.encodeStatic(new BlockModelCodec.Presentation("minecraft:smooth_stone", mesh));
            var display = new Display(UUID.randomUUID(), template, new Visuals.Vec(.5, 65.5, .5), 0, 0, false);
            for (var scope : scopes) assertTrue(world.submit(VIEWER, new Frame(scope, 1, 1, "minecraft:overworld",
                    false, List.of(), List.of(display), List.of(), 5000)));
        }

        void assertFrames(long firstSequence, List<UUID> scopes) {
            assertEquals(scopes.size(), inFlight.size());
            for (var scope : scopes) {
                var pending = inFlight.removeFirst();
                assertEquals(firstSequence++, pending.envelope().sequence());
                var fragment = assertInstanceOf(WorldWire.Fragment.class, pending.envelope().message());
                var complete = assembly.accept(fragment, 1000);
                assertEquals(scope, assertInstanceOf(Frame.class, complete.value()).scope());
                // A transport may receive feedback during the send, before its owner completion is committed.
                var ack = new WorldWire.Feedback(fragment.ticket(), null, "", true, "");
                world.receive(VIEWER, WorldWire.encode(new WorldWire.Envelope(17, ++receivedSequence, 1000, ack)));
                pending.done().accept(1000);
            }
        }
    }

    @Test void renewingAnInFlightLeaseDoesNotStarveProgramRetirement() {
        var sent = new ArrayList<WorldWire.Message>();
        var completions = new ArrayDeque<LongConsumer>();
        var transport = new ProtectedDispatch() {
            @Override public boolean submit(UUID viewer, byte[] bytes, LongConsumer done, Consumer<String> failed) {
                sent.add(WorldWire.decode(((Wire.WorldData) Wire.decode(bytes)).payload()).message());
                completions.add(done);
                return true;
            }
            @Override public Retirement captureRetirement(UUID viewer, long epoch) {
                return reason -> fail(reason);
            }
        };
        var world = new ServerWorldVisuals(id -> true, () -> 1000L, transport);
        world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.PROGRAM_RETIREMENT);
        assertTrue(world.submit(VIEWER, frame(1, 10)));
        world.tick();
        completions.removeFirst().accept(1000);
        assertTrue(world.register(program()));
        assertTrue(world.prepare(VIEWER, PROGRAM));
        world.tick();
        completions.removeFirst().accept(1000);

        assertTrue(world.lease(VIEWER, List.of(SCOPE), 6000));
        world.unregister(PROGRAM);
        world.tick();
        assertInstanceOf(WorldWire.Lease.class, sent.getLast());
        assertTrue(world.lease(VIEWER, List.of(SCOPE), 6000));
        completions.removeFirst().accept(1000);
        world.tick();
        assertInstanceOf(WorldWire.ForgetProgram.class, sent.getLast());
    }

    @Test void aDispatchedScopeRenewsBeforeAContentBacklogWhenItsDeadlineApproaches() {
        var fixture = new AsyncTransport();
        var scope = UUID.randomUUID();
        assertTrue(fixture.world.submit(VIEWER, emptyFrame(scope, 1)));
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        for (int i = 0; i < 8; i++)
            assertTrue(fixture.world.submit(VIEWER, emptyFrame(UUID.randomUUID(), 1)));
        assertTrue(fixture.world.lease(VIEWER, List.of(scope), 5000));

        fixture.clock.set(2000);
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        fixture.clock.set(4200);
        assertEquals(new WorldWire.Lease(List.of(scope), 5000), fixture.deliver());
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        fixture.clock.set(6100);
        assertTrue(fixture.world.lease(VIEWER, List.of(scope), 5000));
    }

    @Test void aLeaseCannotOvertakeAnUndispatchedReplacementOfItsScope() {
        var fixture = new AsyncTransport();
        var scope = UUID.randomUUID();
        assertTrue(fixture.world.submit(VIEWER, emptyFrame(scope, 1)));
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertTrue(fixture.world.lease(VIEWER, List.of(scope), 5000));
        assertTrue(fixture.world.submit(VIEWER, emptyFrame(scope, 2)));
        assertTrue(fixture.world.lease(VIEWER, List.of(scope), 5000));

        fixture.clock.set(4200);
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertEquals(new WorldWire.Lease(List.of(scope), 5000), fixture.deliver());
    }

    @Test void urgentRenewalsShareOnePacketAfterRejectionAndLeaveTheReplacementInOrder() {
        var fixture = new AsyncTransport();
        var scopes = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        for (var scope : scopes) {
            assertTrue(fixture.world.submit(VIEWER, emptyFrame(scope, 1)));
            fixture.deliverFragment();
        }
        var replacement = scopes.getLast();
        assertTrue(fixture.world.submit(VIEWER, emptyFrame(replacement, 2)));
        for (var scope : scopes) assertTrue(fixture.world.lease(VIEWER, List.of(scope), 5000));

        fixture.clock.set(5900);
        fixture.rejectNext = true;
        fixture.world.tick();
        assertTrue(fixture.inFlight.isEmpty());
        var survivors = scopes.subList(0, scopes.size() - 1);
        var renewal = assertInstanceOf(WorldWire.Lease.class, fixture.deliver());
        assertEquals(Set.copyOf(survivors), Set.copyOf(renewal.scopes()));
        assertEquals(5000, renewal.timeoutMillis());
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertEquals(new WorldWire.Lease(List.of(replacement), 5000), fixture.deliver());

        fixture.clock.set(6100);
        for (var scope : scopes) assertTrue(fixture.world.lease(VIEWER, List.of(scope), 5000));
    }

    @Test void profileWorkYieldsToActiveContentAndStillReachesTheViewer() {
        var fixture = new AsyncTransport();
        assertTrue(fixture.world.register(program()));
        assertTrue(fixture.world.prepare(VIEWER, PROGRAM));
        fixture.deliver();
        assertTrue(fixture.world.ready(VIEWER, PROGRAM));

        var catalogProgram = new ActionId("test:profile-program");
        var nextProgram = new ActionId("test:next-profile-program");
        fixture.registerProfileProgram(catalogProgram, 10);
        fixture.registerProfileProgram(nextProgram, 10);
        fixture.prepareInBackground(catalogProgram);
        long profileTicket = fixture.world.lastTicket(VIEWER);
        fixture.prepareInBackground(nextProgram);
        long nextTicket = fixture.world.lastTicket(VIEWER);
        assertTrue(nextTicket > profileTicket);

        assertTrue(fixture.world.state(VIEWER, state(0)));
        long stateTicket = fixture.world.lastTicket(VIEWER);
        for (int i = 0; i < 5; i++)
            assertTrue(fixture.world.submit(VIEWER, emptyFrame(UUID.randomUUID(), 1)));
        var state = fixture.deliverFragment();
        assertEquals(stateTicket, state.ticket());
        assertEquals(WorldWire.Kind.STATE, state.kind());
        for (int i = 0; i < 2; i++)
            assertEquals(WorldWire.Kind.FRAME, fixture.deliverFragment().kind());
        assertEquals(profileTicket, fixture.deliverFragment().ticket());
        assertTrue(fixture.world.ready(VIEWER, catalogProgram));
        fixture.prepareInBackground(nextProgram);
        assertEquals(stateTicket + 5, fixture.world.lastTicket(VIEWER));
        assertFalse(fixture.world.ready(VIEWER, nextProgram));
    }

    @Test void profileBurstKeepsReceiptsForEveryProgramUntilItsDispatchCompletes() {
        var fixture = new AsyncTransport();
        var programs = new ArrayList<ActionId>();
        for (int i = 0; i < 5; i++) {
            var id = new ActionId("test:profile-burst/" + i);
            fixture.registerProfileProgram(id, 10);
            fixture.prepareInBackground(id);
            programs.add(id);
        }
        fixture.world.tick();
        assertEquals(4, fixture.inFlight.size());
        int i = 0;
        for (var dispatch : fixture.inFlight) {
            var fragment = assertInstanceOf(WorldWire.Fragment.class, dispatch.envelope().message());
            var id = programs.get(i++);
            assertEquals(i, dispatch.envelope().sequence());
            fixture.receive(new WorldWire.Feedback(fragment.ticket(), id, fragment.hash(), true, ""));
            assertFalse(fixture.world.ready(VIEWER, id));
        }
        for (i = 0; i < 4; i++) {
            fixture.inFlight.removeFirst().done().accept(fixture.clock.get());
            assertTrue(fixture.world.ready(VIEWER, programs.get(i)));
        }
        var last = programs.getLast();
        assertFalse(fixture.world.ready(VIEWER, last));
        fixture.prepareInBackground(last);
        assertEquals(5, fixture.deliverFragment().ticket());
        assertTrue(fixture.world.ready(VIEWER, last));
    }

    @Test void negotiatedFragmentsCarryDueClocksWithoutTakingAnotherDispatchSlot() {
        var fixture = new AsyncTransport();
        fixture.world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.FRAGMENT_CLOCK);
        assertTrue(fixture.world.register(program()));
        assertTrue(fixture.world.prepare(VIEWER, PROGRAM));
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertEquals(-1, fixture.envelope.sourceTickMillis());

        assertTrue(fixture.world.state(VIEWER, state(0)));
        var active = assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertEquals(WorldWire.Kind.STATE, active.kind());
        assertEquals(100, fixture.envelope.sourceTickMillis());

        assertTrue(fixture.world.submit(VIEWER, emptyFrame(UUID.randomUUID(), 1)));
        assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertEquals(-1, fixture.envelope.sourceTickMillis());
        var background = new ActionId("test:clocked-profile");
        fixture.registerProfileProgram(background, WorldWire.CHUNK_BYTES);
        fixture.prepareInBackground(background);
        assertEquals(WorldWire.Kind.PROGRAM, assertInstanceOf(WorldWire.Fragment.class, fixture.deliver()).kind());
        assertEquals(200, fixture.envelope.sourceTickMillis());
        assertFalse(fixture.world.ready(VIEWER, background));
        assertEquals(WorldWire.Kind.PROGRAM, assertInstanceOf(WorldWire.Fragment.class, fixture.deliver()).kind());
        assertEquals(-1, fixture.envelope.sourceTickMillis());
        assertTrue(fixture.world.ready(VIEWER, background));
        assertEquals(new WorldWire.Clock(300), fixture.deliver());
        assertEquals(2L, fixture.world.diagnostics().get("clocksInFragments"));
        assertEquals(1L, fixture.world.diagnostics().get("clockPackets"));
    }

    @Test void oldViewersStillGetAStandaloneClockAndUnchangedFragments() {
        var fixture = new AsyncTransport();
        assertTrue(fixture.world.register(program()));
        assertTrue(fixture.world.prepare(VIEWER, PROGRAM));
        fixture.deliverFragment();
        assertTrue(fixture.world.state(VIEWER, state(0)));
        assertEquals(new WorldWire.Clock(100), fixture.deliver());
        assertEquals(WorldWire.Kind.STATE, fixture.deliverFragment().kind());
        assertEquals(-1, fixture.envelope.sourceTickMillis());
    }

    @Test void completingAStartedProfileProgramKeepsItsReassemblyDeadline() {
        var fixture = new AsyncTransport();
        var id = new ActionId("test:large-profile-program");
        fixture.registerProfileProgram(id, WorldWire.CHUNK_BYTES * 2);
        fixture.prepareInBackground(id);
        var first = assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
        assertTrue(first.count() > 1);

        assertTrue(fixture.world.submit(VIEWER, emptyFrame(UUID.randomUUID(), 1)));
        for (int index = 1; index < first.count(); index++) {
            fixture.clock.addAndGet(50);
            var chunk = assertInstanceOf(WorldWire.Fragment.class, fixture.deliver());
            assertEquals(first.ticket(), chunk.ticket());
            assertEquals(index, chunk.index());
        }
        assertTrue(fixture.world.ready(VIEWER, id));
        assertEquals(WorldWire.Kind.FRAME, assertInstanceOf(WorldWire.Fragment.class, fixture.deliver()).kind());
    }

    @Test void requestingAQueuedProfileProgramDirectlyPromotesItsExistingTransfer() {
        var fixture = new AsyncTransport();
        var id = new ActionId("test:demanded-profile-program");
        fixture.registerProfileProgram(id, 10);
        fixture.prepareInBackground(id);
        long ticket = fixture.world.lastTicket(VIEWER);
        assertTrue(fixture.world.submit(VIEWER, emptyFrame(UUID.randomUUID(), 1)));
        assertTrue(fixture.world.prepare(VIEWER, id));
        assertEquals(ticket, assertInstanceOf(WorldWire.Fragment.class, fixture.deliver()).ticket());
        assertTrue(fixture.world.ready(VIEWER, id));
    }

    @Test void aWarmClientAcknowledgesMatchingProgramsInOnePlanAndDownloadsCacheMisses() {
        var fixture = new AsyncTransport();
        var cached = new ActionId("test:cached-program");
        var missing = new ActionId("test:missing-cache-program");
        fixture.registerProfileProgram(cached, 20);
        fixture.registerProfileProgram(missing, 10);
        String cachedHash = fixture.world.programDigest(cached).orElseThrow();
        String missingHash = fixture.world.programDigest(missing).orElseThrow();
        String unknown = "f".repeat(64);
        fixture.world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.PROGRAM_CACHE);
        fixture.receive(new WorldWire.ProgramInventory(List.of(cachedHash, missingHash, unknown)));
        fixture.prepareInBackground(missing);

        assertFalse(fixture.world.ready(VIEWER, cached));
        var plan = assertInstanceOf(WorldWire.ProgramCachePlan.class, fixture.deliver());
        assertEquals(List.of(cachedHash, missingHash), plan.hashes());
        fixture.receive(new WorldWire.ProgramCacheAck(plan.ticket() + 1, List.of(missingHash)));
        assertFalse(fixture.world.ready(VIEWER, missing));
        fixture.receive(new WorldWire.ProgramCacheAck(plan.ticket(), List.of(cachedHash)));
        assertTrue(fixture.world.ready(VIEWER, cached));
        assertFalse(fixture.world.ready(VIEWER, missing));

        fixture.prepareInBackground(missing);
        assertEquals(missingHash, fixture.deliverFragment().hash());
        assertTrue(fixture.world.ready(VIEWER, missing));
    }

    @Test void cacheAcknowledgementsDoNotAuthorizeAnUnsentOrReplacedProgram() {
        var fixture = new AsyncTransport();
        fixture.registerProfileProgram(PROGRAM, 20);
        String hash = fixture.world.programDigest(PROGRAM).orElseThrow();
        fixture.world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.PROGRAM_CACHE);
        fixture.receive(new WorldWire.ProgramInventory(List.of(hash)));
        long ticket = fixture.world.lastTicket(VIEWER);
        fixture.receive(new WorldWire.ProgramCacheAck(ticket, List.of(hash)));
        assertFalse(fixture.world.ready(VIEWER, PROGRAM));
        var plan = assertInstanceOf(WorldWire.ProgramCachePlan.class, fixture.deliver());
        assertEquals(ticket, plan.ticket());

        fixture.world.unregister(PROGRAM);
        fixture.registerProfileProgram(PROGRAM, 50);
        fixture.receive(new WorldWire.ProgramCacheAck(ticket, List.of(hash)));
        assertFalse(fixture.world.ready(VIEWER, PROGRAM));
        fixture.prepareInBackground(PROGRAM);
        assertNotEquals(hash, fixture.deliverFragment().hash());
        assertTrue(fixture.world.ready(VIEWER, PROGRAM));
    }

    @Test void anUnacknowledgedCachePlanFallsBackToSendingTheProgram() {
        var fixture = new AsyncTransport();
        fixture.registerProfileProgram(PROGRAM, 20);
        String hash = fixture.world.programDigest(PROGRAM).orElseThrow();
        fixture.world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.PROGRAM_CACHE);
        fixture.receive(new WorldWire.ProgramInventory(List.of(hash)));
        var plan = assertInstanceOf(WorldWire.ProgramCachePlan.class, fixture.deliver());

        fixture.clock.addAndGet(5001);
        fixture.receive(new WorldWire.ProgramCacheAck(plan.ticket(), List.of(hash)));
        assertFalse(fixture.world.ready(VIEWER, PROGRAM));
        fixture.prepareInBackground(PROGRAM);
        assertEquals(hash, fixture.deliverFragment().hash());
        assertTrue(fixture.world.ready(VIEWER, PROGRAM));
    }

    private static Frame emptyFrame(UUID scope, long generation) {
        return new Frame(scope, generation, 1, "minecraft:overworld", true,
                List.of(), List.of(), List.of(), 5000);
    }

    private static final class AsyncTransport implements ProtectedDispatch {
        private record Pending(WorldWire.Envelope envelope, LongConsumer done) {}

        final AtomicLong clock = new AtomicLong(1000);
        final ServerWorldVisuals world = new ServerWorldVisuals(id -> true, clock::get, this);
        private final ArrayDeque<Pending> inFlight = new ArrayDeque<>();
        private WorldWire.Envelope envelope;
        private long receiptSequence;
        private boolean rejectNext;
        private final WorldAssembly assembly = new WorldAssembly();

        AsyncTransport() {
            world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldVisuals.NATIVE_FORMAT);
        }

        @Override public boolean submit(UUID viewer, byte[] bytes, LongConsumer done, Consumer<String> failed) {
            if (rejectNext) {
                rejectNext = false;
                return false;
            }
            inFlight.addLast(new Pending(WorldWire.decode(((Wire.WorldData) Wire.decode(bytes)).payload()), done));
            return true;
        }

        @Override public Retirement captureRetirement(UUID viewer, long epoch) {
            return reason -> fail(reason);
        }

        void registerProfileProgram(ActionId id, int displayBytes) {
            var model = new DisplayTemplate(DisplayKind.TEXT, new byte[displayBytes]);
            assertTrue(world.register(new Program(id, program().particles(), List.of(model), program().emitters())));
        }

        void prepareInBackground(ActionId id) {
            world.prepareProfileProgram(VIEWER, id, world.programDigest(id).orElseThrow());
        }

        void receive(WorldWire.Message message) {
            world.receive(VIEWER, WorldWire.encode(new WorldWire.Envelope(17, ++receiptSequence, clock.get(), message)));
        }

        WorldWire.Fragment deliverFragment() {
            var next = deliver();
            return assertInstanceOf(WorldWire.Fragment.class, next instanceof WorldWire.Clock ? deliver() : next);
        }

        WorldWire.Message deliver() {
            world.tick();
            assertFalse(inFlight.isEmpty());
            var pending = inFlight.removeFirst();
            envelope = pending.envelope();
            pending.done().accept(clock.get());
            var message = envelope.message();
            if (message instanceof WorldWire.Fragment fragment) {
                var complete = assembly.accept(fragment, clock.get());
                if (complete != null) {
                    var programId = complete.value() instanceof Program program ? program.id() : null;
                    var receipt = new WorldWire.Feedback(complete.ticket(), programId, programId == null ? "" : complete.hash(), true, "");
                    receive(receipt);
                }
            }
            return message;
        }
    }

    @Test void retirementFollowsTheLastStopAndPrecedesANewDefinitionOfTheSameId() {
        var f = new Fixture();
        f.negotiate();
        f.world.negotiate(VIEWER, 17, WorldVisuals.VERSION, WorldWire.PROGRAM_RETIREMENT);
        var original = program();
        assertTrue(f.world.register(original));
        assertTrue(f.world.prepare(VIEWER, PROGRAM));
        f.world.tick();
        var prepared = f.complete().getFirst();
        f.reply(prepared.ticket(), PROGRAM, prepared.hash(), true);
        assertTrue(f.world.state(VIEWER, state(0)));
        f.world.tick();
        f.sent.clear();

        f.world.unregister(PROGRAM);
        var replacement = new Program(PROGRAM, List.of(new Particle(new byte[] {3})),
                original.displays(), original.emitters());
        assertTrue(f.world.register(replacement));
        assertTrue(f.world.prepare(VIEWER, PROGRAM));
        f.world.tick();

        var messages = f.sent.stream()
                .map(bytes -> WorldWire.decode(((Wire.WorldData) Wire.decode(bytes)).payload()).message())
                .toList();
        assertEquals(new WorldWire.Stop(INSTANCE), messages.get(0));
        assertEquals(new WorldWire.ForgetProgram(PROGRAM, prepared.hash()), messages.get(1));
        assertNotEquals(prepared.hash(), f.complete().getFirst().hash());
    }
    @Test void replacingAProgramKeepsTheNewReceiptAndAccountsOnlyForTheCurrentDefinition() {
        var f=new Fixture(); f.negotiate();
        var old=program();
        var replacement=new Program(PROGRAM,List.of(new Particle(new byte[]{4,2})),old.displays(),old.emitters());
        assertTrue(f.world.register(old));assertTrue(f.world.prepare(VIEWER,PROGRAM));f.world.tick();
        var first=f.complete().getFirst();f.sent.clear();
        f.world.unregister(PROGRAM);
        assertEquals(0L,f.world.diagnostics().get("programBytes"));
        assertTrue(f.world.register(replacement));assertTrue(f.world.prepare(VIEWER,PROGRAM));f.world.tick();
        var current=f.complete().getFirst();var bytes=WorldCodec.encode(replacement);
        assertArrayEquals(bytes,WorldCodec.encode(current.value()));
        assertEquals(WorldCodec.hash(bytes),current.hash());
        assertEquals((long)bytes.length,f.world.diagnostics().get("programBytes"));
        f.reply(current.ticket(),PROGRAM,current.hash(),true);
        f.reply(first.ticket(),PROGRAM,first.hash(),true);
        f.reply(first.ticket(),PROGRAM,first.hash(),false);
        assertTrue(f.world.ready(VIEWER,PROGRAM));
    }

    @Test void cachedCanonicalBytesPreserveFragmentHeadersAndBodiesIncludingChunkBoundaries() {
        for(int size:new int[]{1,WorldWire.CHUNK_BYTES,WorldWire.CHUNK_BYTES+1,WorldVisuals.MAX_FRAME_BYTES}){
            var bytes=new byte[size];new Random(size).nextBytes(bytes);String hash=WorldCodec.hash(bytes);
            var fragments=WorldWire.fragments(7,WorldWire.Kind.PROGRAM,bytes,hash);
            for(int i=0;i<fragments.size();i++){
                var fragment=fragments.get(i);
                assertEquals(7,fragment.ticket());assertEquals(WorldWire.Kind.PROGRAM,fragment.kind());
                assertEquals(i,fragment.index());assertEquals(fragments.size(),fragment.count());assertEquals(size,fragment.totalBytes());
                assertEquals(hash,fragment.hash());
                assertArrayEquals(Arrays.copyOfRange(bytes,i*WorldWire.CHUNK_BYTES,Math.min(size,(i+1)*WorldWire.CHUNK_BYTES)),fragment.bytes());
            }
        }
        assertThrows(IllegalArgumentException.class,()->WorldWire.fragments(1,WorldWire.Kind.PROGRAM,new byte[0],"0".repeat(64)));
        assertThrows(IllegalArgumentException.class,()->WorldWire.fragments(1,WorldWire.Kind.PROGRAM,new byte[WorldVisuals.MAX_FRAME_BYTES+1],"0".repeat(64)));
    }
    @Test void repeatedImmutableProgramIsAcceptedButConflictingDefinitionIsRejected() {
        var f=new Fixture();var original=program();
        assertTrue(f.world.register(original));
        assertTrue(f.world.register(original));
        assertEquals(1L,f.world.diagnostics().get("programEncodes"));
        assertTrue(f.world.register(program()));
        var changed=new Program(original.id(),List.of(new Particle(new byte[]{8})),
                original.displays(),original.emitters());
        assertFalse(f.world.register(changed));
        f.world.unregister(original.id());
        assertTrue(f.world.register(changed));
    }
    private static final UUID VIEWER=new UUID(12,1),SCOPE=new UUID(12,2),INSTANCE=new UUID(12,3);
    private static final ActionId PROGRAM=new ActionId("test:world-program");
    private static Program program() {
        Expr index=new Expr(List.of(Term.operation(Op.INDEX)));
        var particle=new ParticleEmitter(7,3,Expr.constant(1),Expr.constant(0),new Point(index,Expr.parameter(0),Expr.constant(0)),
                Point.fixed(.1,.2,.3),Expr.constant(0),Expr.constant(.4));
        Pose pose=new Pose(Point.fixed(1,2,3),Quaternion.identity(),Point.fixed(.2,.3,.4),Quaternion.identity(),true);
        return new Program(PROGRAM,List.of(new Particle(new byte[]{1,2,3,4})),
                List.of(new DisplayTemplate(DisplayKind.TEXT,new byte[]{9,8,7,6})),
                List.of(particle,new DisplayEmitter(2,Expr.constant(1),Expr.constant(0),Point.fixed(0,1,0),pose),
                        new LineEmitter(5,Expr.constant(1),Expr.constant(0),Point.fixed(0,0,0),Point.fixed(1,2,3),Expr.constant(.04),.025)));
    }
    private static State state(long elapsed) {
        return new State(INSTANCE,2,PROGRAM,"minecraft:overworld",new Visuals.Vec(3,4,5),Visuals.Rotation.IDENTITY,
                elapsed,.5,Clock.SERVER_TICKS,99,List.of(4d,8d),6000,
                Visuals.Attachment.entity("minecraft:overworld",new UUID(4,8),Visuals.Bone.BODY_ROOT,Visuals.Vec.ZERO));
    }
    private static Frame frame(int parts,int metadataBytes) {
        List<Display> displays=new ArrayList<>();for(int i=0;i<parts;i++)
            displays.add(new Display(new UUID(0,i),new DisplayTemplate(DisplayKind.BLOCK,new byte[metadataBytes]),new Visuals.Vec(i,1,2),13,25,true));
        return new Frame(SCOPE,1,73,"minecraft:overworld",false,List.of(new Particle(new byte[]{4,3,2,1})),displays,List.of(new UUID(0,999)),6000);
    }

    @Test void allowlistedRecordsAndOpaqueNativeOptionsRoundTripWithoutDataLossOrAliasing() {
        for(Object source:List.of(program(),state(1400),frame(3,40))) {
            byte[] encoded=WorldCodec.encode(source);Object decoded=WorldCodec.decode(encoded);
            assertEquals(source.getClass(),decoded.getClass());assertArrayEquals(encoded,WorldCodec.encode(decoded));
        }
        byte[] source={1,2,3};var particle=new Particle(source);source[0]=9;
        assertArrayEquals(new byte[]{1,2,3},particle.payload());byte[] exposed=particle.payload();exposed[0]=8;
        assertArrayEquals(new byte[]{1,2,3},particle.payload());
        Frame decoded=(Frame)WorldCodec.decode(WorldCodec.encode(frame(1,20)));
        assertThrows(UnsupportedOperationException.class,()->decoded.displays().clear());
        assertThrows(IllegalArgumentException.class,()->WorldCodec.encode(new Object()));
        byte[] encoded=WorldCodec.encode(program());assertThrows(IllegalArgumentException.class,()->WorldCodec.decode(Arrays.copyOf(encoded,encoded.length+1)));
        assertThrows(IllegalArgumentException.class,()->WorldCodec.decode(new byte[WorldVisuals.MAX_FRAME_BYTES+1]));
    }

    @Test void fragmentsCommitOnlyAfterEveryMatchingPieceAndRemainAtomicOnConflictsAndBadHashes() {
        var source=frame(3,45_000);var pieces=WorldWire.fragments(8,WorldWire.Kind.FRAME,source);
        assertTrue(pieces.size()>1);var assembly=new WorldAssembly();
        assertNull(assembly.accept(pieces.getFirst(),0));assertNull(assembly.accept(pieces.getFirst(),0));
        WorldAssembly.Completed complete=null;for(int i=pieces.size()-1;i>0;i--)complete=assembly.accept(pieces.get(i),0);
        assertNotNull(complete);assertArrayEquals(WorldCodec.encode(source),WorldCodec.encode(complete.value()));assertEquals(0,assembly.pending());
        var first=pieces.getFirst();byte[] bad=first.bytes();bad[0]^=1;
        var poisoned=new WorldWire.Fragment(first.ticket(),first.kind(),first.index(),first.count(),first.totalBytes(),first.hash(),bad);
        assembly.accept(first,0);assertThrows(IllegalArgumentException.class,()->assembly.accept(poisoned,0));assembly.clear();
        assembly.accept(poisoned,0);
        assertThrows(IllegalArgumentException.class,()->{for(int i=1;i<pieces.size();i++)assembly.accept(pieces.get(i),0);});
        assertEquals(0,assembly.pending());
        assembly.accept(first,0);assembly.expire(2001);assertEquals(0,assembly.pending());
        var envelope=new WorldWire.Envelope(17,9,1000,first);assertEquals(envelope.epoch(),WorldWire.decode(WorldWire.encode(envelope)).epoch());
        assertArrayEquals(first.bytes(),((WorldWire.Fragment)WorldWire.decode(WorldWire.encode(envelope)).message()).bytes());
        assertThrows(IllegalArgumentException.class,()->new WorldWire.Fragment(1,WorldWire.Kind.FRAME,0,2,1,first.hash(),new byte[]{1}));
        assertThrows(IllegalArgumentException.class,()->new WorldWire.Lease(List.of(SCOPE,SCOPE),6000));
        assertThrows(IllegalArgumentException.class,()->new WorldWire.Lease(List.of(SCOPE),999));
    }

    @Test void incompleteTransfersHaveBoundedResidencyAndExpiryDoesNotExtendTheirOriginalDeadline() {
        var source=frame(2,30_000);var assembly=new WorldAssembly();
        for(int i=1;i<=8;i++)assertNull(assembly.accept(WorldWire.fragments(i,WorldWire.Kind.FRAME,source).getFirst(),0));
        assertEquals(8,assembly.pending());
        assertThrows(IllegalArgumentException.class,()->assembly.accept(WorldWire.fragments(9,WorldWire.Kind.FRAME,source).getFirst(),1000));
        assembly.accept(WorldWire.fragments(1,WorldWire.Kind.FRAME,source).getFirst(),1500);
        assembly.expire(2001);assertEquals(0,assembly.pending());
    }

    @Test void wholeFrameRefusalKeepsTheAlreadyAcceptedFrameAndNeverCreatesAPartialScope() {
        var f=new Fixture();assertFalse(f.world.submit(VIEWER,frame(1,10)));
        f.negotiate();assertTrue(f.world.submit(VIEWER,frame(1,10)));
        UUID rejected=UUID.randomUUID();Frame huge=new Frame(rejected,1,1,"minecraft:overworld",true,List.of(),frame(4,65_536).displays(),List.of(),6000);
        assertFalse(f.world.submit(VIEWER,huge));assertFalse(f.world.lease(VIEWER,List.of(rejected),6000));
        f.world.tick();List<WorldAssembly.Completed> values=f.complete();
        assertEquals(1,values.stream().filter(value->value.kind()==WorldWire.Kind.FRAME).count());
        Frame accepted=(Frame)values.stream().filter(value->value.kind()==WorldWire.Kind.FRAME).findFirst().orElseThrow().value();
        assertEquals(SCOPE,accepted.scope());assertEquals(1,accepted.displays().size());
    }

    @Test void programWaitsForItsExactHashReceiptAndStableStateCoalescesUsingItsSourceClock() {
        var f=new Fixture();f.negotiate();assertTrue(f.world.register(program()));
        assertFalse(f.world.state(VIEWER,state(100)));
        assertTrue(f.world.prepare(VIEWER,PROGRAM));assertFalse(f.world.ready(VIEWER,PROGRAM));f.world.tick();
        var definition=f.complete().stream().filter(value->value.kind()==WorldWire.Kind.PROGRAM).findFirst().orElseThrow();
        f.reply(definition.ticket(),PROGRAM,"0".repeat(64),true);assertFalse(f.world.ready(VIEWER,PROGRAM));
        // Wrong-hash feedback must not steal the in-flight transfer's valid receipt.
        f.reply(definition.ticket(),PROGRAM,WorldCodec.hash(WorldCodec.encode(program())),true);assertTrue(f.world.ready(VIEWER,PROGRAM));
        f.world.sourceClock(VIEWER,1000);f.sent.clear();assertTrue(f.world.state(VIEWER,state(100)));f.world.tick();
        assertEquals(1,f.complete().stream().filter(value->value.kind()==WorldWire.Kind.STATE).count());
        f.sent.clear();assertTrue(f.world.state(VIEWER,state(100)));f.world.tick();
        assertTrue(f.complete().stream().noneMatch(value->value.kind()==WorldWire.Kind.STATE));
        f.sent.clear();assertTrue(f.world.state(VIEWER,state(126)));f.world.tick();
        assertEquals(1,f.complete().stream().filter(value->value.kind()==WorldWire.Kind.STATE).count());
    }

    @Test void nackReportsTheOriginalScopeIdentityOnceAndScopeLeasesExpireIndependently() {
        var f=new Fixture();f.negotiate();List<Failure> failures=new ArrayList<>();f.world.onFailure(failures::add);
        assertTrue(f.world.submit(VIEWER,frame(1,20)));f.world.tick();
        var sent=f.complete().stream().filter(value->value.kind()==WorldWire.Kind.FRAME).findFirst().orElseThrow();
        f.reply(sent.ticket(),null,"",false);f.reply(sent.ticket(),null,"",false);
        assertEquals(1,failures.size());assertEquals(SCOPE,failures.getFirst().scope());assertEquals(73,failures.getFirst().ticket());
        assertFalse(f.world.lease(VIEWER,List.of(SCOPE),6000));
        UUID second=UUID.randomUUID();assertTrue(f.world.submit(VIEWER,new Frame(second,1,1,"minecraft:overworld",true,List.of(),List.of(),List.of(),1000)));
        assertTrue(f.world.submit(VIEWER,new Frame(SCOPE,2,74,"minecraft:overworld",true,List.of(),List.of(),List.of(),6000)));
        f.clock.addAndGet(1000);f.world.tick();assertFalse(f.world.lease(VIEWER,List.of(second),6000));assertTrue(f.world.lease(VIEWER,List.of(SCOPE),6000));
        f.world.disconnect(VIEWER);assertFalse(f.world.ready(VIEWER));
    }

    @Test void anUnacknowledgedFrameReportsTimeoutOnceAndNeverReplaysItsParticlesEarly() {
        var f=new Fixture();f.negotiate();List<Failure> failures=new ArrayList<>();f.world.onFailure(failures::add);
        assertTrue(f.world.submit(VIEWER,frame(1,20)));f.world.tick();
        var transfer=f.complete().stream().filter(value->value.kind()==WorldWire.Kind.FRAME).findFirst().orElseThrow();
        f.sent.clear();f.clock.set(3499);f.world.tick();assertTrue(failures.isEmpty());assertTrue(f.complete().isEmpty());
        f.sent.clear();f.clock.set(3500);f.world.tick();assertEquals(1,failures.size());
        assertEquals(SCOPE,failures.getFirst().scope());assertEquals(73,failures.getFirst().ticket());
        assertFalse(f.world.lease(VIEWER,List.of(SCOPE),6000));assertTrue(f.complete().isEmpty());
        f.reply(transfer.ticket(),null,"",true);f.clock.set(4000);f.world.tick();assertEquals(1,failures.size());
    }

    @Test void aProgramResourceTimeoutAllowsAFreshPrepareInsteadOfRemainingPermanentlyPending() {
        var f=new Fixture();f.negotiate();assertTrue(f.world.register(program()));assertTrue(f.world.prepare(VIEWER,PROGRAM));
        f.world.tick();long first=f.complete().stream().filter(value->value.kind()==WorldWire.Kind.PROGRAM).findFirst().orElseThrow().ticket();
        f.clock.set(6000);f.sent.clear();f.world.tick();assertFalse(f.world.ready(VIEWER,PROGRAM));
        assertTrue(f.world.prepare(VIEWER,PROGRAM));f.world.tick();
        var repeated=f.complete().stream().filter(value->value.kind()==WorldWire.Kind.PROGRAM).findFirst().orElseThrow();
        assertTrue(repeated.ticket()>first);
        f.reply(first,PROGRAM,WorldCodec.hash(WorldCodec.encode(program())),true);assertFalse(f.world.ready(VIEWER,PROGRAM));
        f.reply(repeated.ticket(),PROGRAM,WorldCodec.hash(WorldCodec.encode(program())),true);assertTrue(f.world.ready(VIEWER,PROGRAM));
    }

    @Test void frameScopesAndProgramInstancesCannotOverwriteEachOtherWithTheSameUuid() {
        var f=new Fixture();f.negotiate();assertTrue(f.world.register(program()));assertTrue(f.world.prepare(VIEWER,PROGRAM));f.world.tick();
        var definition=f.complete().stream().filter(value->value.kind()==WorldWire.Kind.PROGRAM).findFirst().orElseThrow();
        f.reply(definition.ticket(),PROGRAM,WorldCodec.hash(WorldCodec.encode(program())),true);
        Frame collision=new Frame(INSTANCE,1,1,"minecraft:overworld",true,List.of(),List.of(),List.of(),6000);
        assertTrue(f.world.submit(VIEWER,collision));assertFalse(f.world.state(VIEWER,state(0)));
        assertTrue(f.world.lease(VIEWER,List.of(INSTANCE),6000));f.world.clear(VIEWER,INSTANCE);
        assertTrue(f.world.state(VIEWER,state(0)));assertFalse(f.world.submit(VIEWER,collision));
        assertTrue(f.world.lease(VIEWER,List.of(INSTANCE),6000));
    }

    private static final class Fixture {
        final AtomicLong clock=new AtomicLong(1000);final List<byte[]> sent=new ArrayList<>();
        final ServerWorldVisuals world=new ServerWorldVisuals(id->true,(id,bytes)->sent.add(bytes),clock::get);
        long received;
        void negotiate(){world.negotiate(VIEWER,17,1,WorldVisuals.NATIVE_FORMAT);received=0;}
        List<WorldAssembly.Completed> complete(){var assembly=new WorldAssembly();List<WorldAssembly.Completed> result=new ArrayList<>();
            for(byte[] bytes:sent){var message=WorldWire.decode(((Wire.WorldData)Wire.decode(bytes)).payload()).message();
                if(message instanceof WorldWire.Fragment fragment){var value=assembly.accept(fragment,clock.get());if(value!=null)result.add(value);}}
            return result;}
        void reply(long ticket,ActionId program,String hash,boolean accepted){world.receive(VIEWER,WorldWire.encode(new WorldWire.Envelope(17,++received,clock.get(),new WorldWire.Feedback(ticket,program,hash,accepted,accepted?"":"native-rejected"))));}
    }
}
