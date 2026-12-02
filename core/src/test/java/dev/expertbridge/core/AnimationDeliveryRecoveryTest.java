package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static dev.expertbridge.api.Animations.*;
import static dev.expertbridge.core.AnimationAdmissionPressureTest.*;
import static org.junit.jupiter.api.Assertions.*;

/** Actual service and in-memory accepted transport messages. No sockets/game/native client. */
class AnimationDeliveryRecoveryTest {
    static final class Harness {
        final AtomicLong now = new AtomicLong(1000);
        final UUID viewer = UUID.randomUUID();
        final Map<UUID, Map<UUID, Binding>> bindings = new HashMap<>();
        final List<Message> messages = new ArrayList<>();
        final List<Stop> stopAttempts = new ArrayList<>();
        final List<RuntimeException> errors = new ArrayList<>();
        final Map<UUID, Long> remote = new HashMap<>();
        boolean failStops, throwReporter;
        final ServerAnimations server = new ServerAnimations(now::get, (v, bytes) -> {
            Message msg = AnimationWire.decode(((Wire.AnimationData) Wire.decode(bytes)).bytes());
            if (msg instanceof Stop stop) {
                stopAttempts.add(stop);
                if (failStops) throw new IllegalStateException("Injected local Stop send failure");
                if (stop.fadeMs() == 0) remote.remove(stop.session());
                else remote.computeIfPresent(stop.session(), (id, until) -> Math.min(until, now.get() + stop.fadeMs()));
            }
            if (msg instanceof Play play) remote.put(play.session(), Long.MAX_VALUE);
            messages.add(msg);
        }, actor -> new ServerAnimations.Tracked(Kind.PLAYER, new TargetProvider() {
            public boolean alive() { return true; }
            public Map<UUID, Binding> viewers() { return bindings.getOrDefault(actor, Map.of()); }
        }), ignored -> true, error -> { errors.add(error); if (throwReporter) throw error; });
        final Owner owner = server.owner("test");
        final Clip clip = scalarClip("test");
        Harness() { server.avatarAdmission((o, a, v) -> true); server.negotiate(viewer, 1); owner.registerClip(clip); }
        Target target(Owner owner) {
            UUID actor = UUID.randomUUID(); bindings.put(actor, Map.of(viewer, new Binding("test:world", actor.hashCode() & 0x7fffffff, actor)));
            return owner.track(actor);
        }
        Playing play(int fade) { return owner.play(target(owner), layer("base", fade), clip.id(), PLAYBACK); }
        void tick(long delta) {
            now.addAndGet(delta); server.tick();
            for (Message message : List.copyOf(messages)) if (message instanceof Chunk c) server.assetReady(viewer, c.hash());
            remote.values().removeIf(until -> now.get() >= until);
        }
        void settle() { for (int i = 0; i < 3; i++) tick(50); }
        List<Playing> sixteen(int fade) { var roles = new ArrayList<Playing>(); for (int i = 0; i < 16; i++) roles.add(play(fade)); settle(); assertEquals(16, remote.size()); return roles; }
        long pending() { return server.diagnostics().get("pendingStops"); }
        List<Play> plays() { return messages.stream().filter(Play.class::isInstance).map(Play.class::cast).toList(); }
    }

    @Test void thirteenAbandonedTransfersExpireAndReleaseTheirRealCacheCharge() {
        var now = new AtomicLong(1000);
        var server = new ServerAnimations(now::get, (v, b) -> {}, a -> null, o -> true, e -> { throw e; });
        var owner = server.owner("retired"); int retained = 0;
        for (int i = 0; i < 30; i++) {
            var clip = heavy("retired:partial" + i);
            try { owner.registerClip(clip); } catch (AnimationCapacityException full) { break; }
            UUID viewer = UUID.randomUUID(); server.negotiate(viewer, 1); server.tick();
            assertFalse(owner.prepareClip(viewer, clip.id())); assertTrue(owner.releaseClip(clip.id())); retained++;
        }
        assertTrue(retained > 1); assertTrue(server.diagnostics().get("decodedClipBytes") > 0);
        owner.close(); now.addAndGet(5000); server.tick();
        assertEquals(0, server.diagnostics().get("pendingTransfers"));
        assertEquals(0, server.diagnostics().get("decodedClipBytes")); assertEquals(0, server.diagnostics().get("clipBytes"));
        assertEquals(retained, server.diagnostics().get("expiredTransfers"));
        Owner replacement = server.owner("replacement"); assertDoesNotThrow(() -> replacement.registerClip(heavy("replacement:valid"))); server.shutdown();
    }

    @Test void staleTransferRestartsAtZeroWithoutReleasingPausedPlaybackPin() {
        var h = new Harness(); Clip heavy = heavy("test:paused-heavy"); h.owner.registerClip(heavy);
        Playing playing = h.owner.play(h.target(h.owner), layer("heavy", 0), heavy.id(), PLAYBACK); playing.pause();
        h.tick(50); assertEquals(4, h.messages.stream().filter(Chunk.class::isInstance).count());
        long charged = h.server.diagnostics().get("decodedClipBytes"); h.messages.clear();
        h.tick(5000);
        Chunk first = h.messages.stream().filter(Chunk.class::isInstance).map(Chunk.class::cast).findFirst().orElseThrow();
        assertEquals(0, first.index()); assertEquals(1, h.server.diagnostics().get("expiredTransfers"));
        assertTrue(playing.active()); assertFalse(h.owner.releaseClipsIfUnused(Set.of(heavy.id())));
        assertEquals(charged, h.server.diagnostics().get("decodedClipBytes"));
        for (int i = 0; i < 20; i++) h.tick(50);
        assertEquals(1, h.plays().size()); assertTrue(playing.active()); h.server.shutdown();
    }

    @Test void transferExpiryKeepsAnUnregisteredVersionPinnedByActivePlayback() {
        var h = new Harness(); Clip heavy = heavy("test:retired-active"); h.owner.registerClip(heavy);
        Playing playing = h.owner.play(h.target(h.owner), layer("held", 0), heavy.id(), PLAYBACK); playing.pause();
        h.tick(50); long charged = h.server.diagnostics().get("decodedClipBytes");
        assertTrue(h.owner.releaseClip(heavy.id())); h.tick(5000);
        assertTrue(playing.active()); assertEquals(charged, h.server.diagnostics().get("decodedClipBytes"));
        assertTrue(h.server.validateAsset(heavy.id()).isEmpty());
        playing.close(); h.tick(5000);
        assertEquals(h.clip.estimatedDecodedBytes(), h.server.diagnostics().get("decodedClipBytes")); h.server.shutdown();
    }

    @Test void detachedRetryAlsoRestartsExpiredAssemblyAtZeroButRetainsRegistration() {
        var h = new Harness(); Clip heavy = heavy("test:detached"); h.owner.registerClip(heavy);
        h.server.tick(); assertFalse(h.owner.prepareClip(h.viewer, heavy.id())); h.messages.clear();
        h.now.addAndGet(5000); h.server.tick();
        assertTrue(h.server.validateAsset(heavy.id()).isPresent());
        assertFalse(h.owner.prepareClip(h.viewer, heavy.id()));
        assertEquals(0, ((Chunk) h.messages.stream().filter(Chunk.class::isInstance).findFirst().orElseThrow()).index());
        h.server.shutdown();
    }

    @Test void failedZeroFadeStopKeepsWorkReservedAndRetriesExactDeliveryBeforeReplacement() {
        var h = new Harness(); var roles = h.sixteen(0);
        Set<UUID> prior = new HashSet<>(h.remote.keySet()); h.failStops = true; roles.getFirst().close();
        assertEquals(1, h.pending()); assertEquals(16, h.remote.size());
        Stop exact = h.stopAttempts.getLast();
        assertThrows(AnimationCapacityException.class, () -> h.play(0));
        h.tick(50); assertEquals(1, h.stopAttempts.size()); // bounded retry interval
        h.failStops = false; h.tick(200);
        assertEquals(0, h.pending()); assertEquals(15, h.remote.size()); assertEquals(exact, h.stopAttempts.getLast());
        h.play(0); h.settle(); for (int i = 0; i < 11; i++) h.tick(1000);
        assertEquals(16, h.remote.size()); assertFalse(h.remote.containsKey(exact.session()));
        assertEquals(15, prior.stream().filter(h.remote::containsKey).count()); assertFalse(roles.getFirst().active());
        assertTrue(h.remote.size() * h.clip.scalarOperations() <= MAX_ACTIVE_SCALAR_OPS); h.server.shutdown();
    }

    @Test void ownerCloseRetainsPendingStopsAndNoStoppedSessionIsResurrected() {
        var h = new Harness(); h.sixteen(0); h.failStops = true; h.owner.close();
        assertEquals(16, h.pending()); assertEquals(0, h.server.diagnostics().get("layers"));
        Owner replacement = h.server.owner("newowner"); Clip clip = scalarClip("newowner"); replacement.registerClip(clip);
        assertThrows(AnimationCapacityException.class, () -> replacement.play(h.target(replacement), layer("new", 0), clip.id(), PLAYBACK));
        for (int i = 0; i < 11; i++) h.tick(1000);
        assertEquals(16, h.pending()); assertEquals(16, h.plays().size());
        h.failStops = false; h.tick(250); assertEquals(0, h.pending()); assertTrue(h.remote.isEmpty());
        replacement.play(h.target(replacement), layer("new", 0), clip.id(), PLAYBACK); h.settle();
        assertEquals(1, h.remote.size()); assertEquals(17, h.plays().size()); h.server.shutdown();
    }

    @Test void throwingTransportErrorReporterCannotDropPendingCleanupForOtherDeliveries() {
        var h = new Harness(); h.sixteen(0); h.failStops = true; h.throwReporter = true;
        assertDoesNotThrow(h.owner::close); assertEquals(16, h.pending());
        assertEquals(16, h.errors.size()); h.tick(1000); assertEquals(16, h.pending());
        h.failStops = false; h.throwReporter = false; h.tick(250);
        assertEquals(0, h.pending()); assertTrue(h.remote.isEmpty()); h.server.shutdown();
    }

    @Test void fadeReservationStartsWhenTheDelayedStopIsActuallyAccepted() {
        var h = new Harness(); var roles = h.sixteen(500);
        h.failStops = true; roles.getFirst().close(); h.tick(2000);
        assertThrows(AnimationCapacityException.class, () -> h.play(0));
        h.failStops = false; h.tick(250); assertEquals(0, h.pending()); assertEquals(16, h.remote.size());
        assertThrows(AnimationCapacityException.class, () -> h.play(0));
        h.tick(499); assertThrows(AnimationCapacityException.class, () -> h.play(0));
        h.tick(1); assertDoesNotThrow(() -> h.play(0)); h.settle(); assertEquals(16, h.remote.size()); h.server.shutdown();
    }

    @Test void rebindCannotCreateDuplicateSessionUntilOldBindingStopIsAccepted() {
        var h = new Harness(); Target target = h.target(h.owner);
        Playing role = h.owner.play(target, layer("base", 0), h.clip.id(), PLAYBACK); h.settle();
        UUID old = h.plays().getFirst().session(); h.failStops = true;
        h.bindings.put(target.id(), Map.of(h.viewer, new Binding("test:other_world", 456, target.id())));
        for (int i = 0; i < 10; i++) h.tick(1000);
        assertEquals(1, h.pending()); assertEquals(1, h.plays().size()); assertEquals(Set.of(old), h.remote.keySet());
        h.failStops = false; h.tick(250); h.settle();
        assertEquals(0, h.pending()); assertEquals(2, h.plays().size()); assertEquals(1, h.remote.size());
        assertNotEquals(old, h.plays().getLast().session()); assertEquals(role.id(), h.plays().getLast().source());
        assertEquals("test:other_world", h.plays().getLast().actor().binding().world()); h.server.shutdown();
    }

    @Test void audienceReturnWaitsForFailedWithdrawalStop() {
        var h = new Harness(); boolean[] allowed = {true};
        Playing role = h.owner.playTo(h.target(h.owner), layer("base", 0), h.clip.id(), PLAYBACK, v -> allowed[0]); h.settle();
        h.failStops = true; allowed[0] = false; h.tick(50); allowed[0] = true; h.settle();
        assertEquals(1, h.pending()); assertEquals(1, h.plays().size());
        h.failStops = false; h.tick(250); h.settle();
        assertEquals(2, h.plays().size()); assertEquals(1, h.remote.size()); assertTrue(role.active()); h.server.shutdown();
    }

    @Test void assetMissingDropRetainsStopsAndBlocksReplacementDeliveriesUntilAccepted() {
        var h = new Harness(); h.sixteen(0); String hash = h.plays().getFirst().hash();
        h.failStops = true; h.server.assetMissing(h.viewer, hash); h.settle();
        assertEquals(16, h.pending()); assertEquals(16, h.plays().size()); assertEquals(16, h.remote.size());
        h.failStops = false; h.tick(250); h.settle();
        assertEquals(0, h.pending()); assertEquals(32, h.plays().size()); assertEquals(16, h.remote.size()); h.server.shutdown();
    }

    @Test void refreshCannotReleaseWorkOnAnUnacceptedStopOrDuplicateOldDeliveries() {
        var h = new Harness(); h.sixteen(0); h.failStops = true;
        h.server.refresh(h.viewer); h.settle();
        assertEquals(16, h.pending()); assertEquals(16, h.plays().size()); assertEquals(16, h.remote.size());
        h.failStops = false; h.tick(250); h.settle();
        assertEquals(0, h.pending()); assertEquals(32, h.plays().size()); assertEquals(16, h.remote.size()); h.server.shutdown();
    }

    @Test void reconnectInvalidatesOldStopsAndReservationsWithoutRetryingThemInNewEpoch() {
        var h = new Harness(); var roles = h.sixteen(1000); h.failStops = true; roles.getFirst().close();
        assertEquals(1, h.pending()); int attempts = h.stopAttempts.size();
        h.server.negotiate(h.viewer, 2); h.remote.clear(); h.messages.clear(); h.failStops = false;
        assertEquals(0, h.pending()); assertDoesNotThrow(() -> h.play(0)); h.settle(); h.tick(1000);
        assertEquals(attempts, h.stopAttempts.size()); assertEquals(16, h.remote.size()); h.server.shutdown();
    }

    @Test void pendingStopsDoNotBlockAnotherViewerAndShutdownClearsAllRetainedState() {
        var h = new Harness(); h.sixteen(0); h.failStops = true; h.owner.close();
        UUID otherViewer = UUID.randomUUID(); h.server.negotiate(otherViewer, 1);
        Owner other = h.server.owner("other"); Clip clip = scalarClip("other"); other.registerClip(clip);
        UUID actor = UUID.randomUUID(); h.bindings.put(actor, Map.of(otherViewer, new Binding("test:other", 999, actor)));
        Playing independent = other.play(other.track(actor), layer("base", 0), clip.id(), PLAYBACK);
        h.server.tick();
        for (Message message : List.copyOf(h.messages)) if (message instanceof Chunk c) h.server.assetReady(otherViewer, c.hash());
        h.server.tick();
        assertEquals(1, h.server.sessions(actor).getFirst().viewers()); assertTrue(independent.active()); assertEquals(16, h.pending());
        h.server.shutdown();
        assertEquals(0, h.pending()); assertEquals(0, h.server.diagnostics().get("decodedClipBytes"));
        assertEquals(0, h.server.diagnostics().get("clipBytes"));
    }

    @Test void zeroCostChurnCannotGrowAnUnboundedStopQueueAndRetriesAreTickBounded() {
        var h = new Harness(); Clip plain = new Clip(new ActionId("test:plain"), HUMANOID, 1000,
                List.of(new Track("head", Interpolation.STEP, List.of(new Key(0, Transform.rotate(Quaternion.IDENTITY))))));
        h.owner.registerClip(plain);
        for (int i = 0; i < 100; i++) h.owner.play(h.target(h.owner), layer("plain", 0), plain.id(), PLAYBACK);
        h.settle(); assertEquals(100, h.remote.size()); h.failStops = true; h.owner.close();
        assertEquals(100, h.pending());
        for (int i = 0; i < 30; i++) {
            Owner next = h.server.owner("churn"); var tiny = new Clip(new ActionId("churn:plain"), plain.rig(), plain.durationMs(), plain.tracks());
            next.registerClip(tiny); next.play(h.target(next), layer("base", 0), tiny.id(), PLAYBACK); h.tick(50); next.close();
        }
        assertEquals(100, h.pending()); assertEquals(100, h.plays().size());
        h.failStops = false; int before = h.stopAttempts.size(); h.tick(250);
        assertEquals(40, h.stopAttempts.size() - before); assertEquals(60, h.pending());
        h.tick(50); assertEquals(20, h.pending()); h.tick(50); assertEquals(0, h.pending());
        assertTrue(h.remote.isEmpty()); h.server.shutdown();
    }
}
