package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.AvatarContacts;
import dev.expertbridge.api.MutableHumanoidAppearance;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Exercises the actual production ledger with injected clocks and in-memory hook observations. */
class FreeTouchReleasedLedgerTest {
    private enum Op { VALID, ACCEPTS, RENEW, RELEASE_STORAGE, RELEASE, APPEARANCE, STOP }
    private record Event(Op op, FreeTouchReleasedLedger.Identity identity, long value,
                         MutableHumanoidAppearance appearance) {}
    private static final class Fixture implements FreeTouchReleasedLedger.Hooks {
        long now;
        boolean clockThrows, sinkThrows, supports = true, renews = true;
        Runnable acceptSideEffect = () -> {};
        final Set<Op> throwsAt = EnumSet.noneOf(Op.class);
        final Set<UUID> invalid = new HashSet<>();
        final List<Event> events = new ArrayList<>();
        final List<RuntimeException> errors = new ArrayList<>();
        final Set<UUID> queuedStops = new HashSet<>(), releasedStorage = new HashSet<>();
        final FreeTouchReleasedLedger ledger;
        Fixture() {this(64, 4096, 64);}
        Fixture(int perViewer, int total, int work) {
            ledger = new FreeTouchReleasedLedger(() -> {
                if (clockThrows) throw new IllegalStateException("clock");return now;
            }, this, error -> {
                errors.add(error);if (sinkThrows) throw new IllegalStateException("error sink");
            }, perViewer, total, work);
        }
        void event(Op op, FreeTouchReleasedLedger.Identity id, long value, MutableHumanoidAppearance appearance) {
            events.add(new Event(op, id, value, appearance));
            if (throwsAt.contains(op)) throw new IllegalStateException("hook " + op);
        }
        @Override public boolean valid(FreeTouchReleasedLedger.Identity id) {
            event(Op.VALID, id, 0, null);return !invalid.contains(id.token());
        }
        @Override public boolean acceptsAppearance(FreeTouchReleasedLedger.Identity id, MutableHumanoidAppearance a) {
            event(Op.ACCEPTS, id, 0, a);acceptSideEffect.run();return supports;
        }
        @Override public boolean renewStorage(FreeTouchReleasedLedger.Identity id, int lease) {
            event(Op.RENEW, id, lease, null);return renews;
        }
        @Override public void releaseStorage(FreeTouchReleasedLedger.Identity id) {
            releasedStorage.add(id.token());event(Op.RELEASE_STORAGE, id, 0, null);
        }
        @Override public void sendRelease(FreeTouchReleasedLedger.Identity id) {event(Op.RELEASE, id, 0, null);}
        @Override public void sendAppearance(FreeTouchReleasedLedger.Identity id, long revision, MutableHumanoidAppearance a) {
            event(Op.APPEARANCE, id, revision, a);
        }
        @Override public void retireStop(FreeTouchReleasedLedger.Identity id) {
            // Mirrors the required hook contract: queue exact retirement BEFORE uncertain send.
            queuedStops.add(id.token());event(Op.STOP, id, 0, null);
        }
        long count(Op op) {return events.stream().filter(e -> e.op() == op).count();}
        Event last(Op op) {return events.stream().filter(e -> e.op() == op).reduce((a, b) -> b).orElseThrow();}
        FreeTouchReleasedLedger.Status state(FreeTouchReleasedLedger.Identity id) {return ledger.status(id).orElseThrow();}
        void begin(FreeTouchReleasedLedger.Identity id) {assertTrue(ledger.begin(id));}
        void ack(FreeTouchReleasedLedger.Identity id) {assertTrue(ledger.ackReleased(id.viewer(), id.epoch(), id.token()));}
        boolean applied(FreeTouchReleasedLedger.Identity id, long revision) {
            return ledger.ackApplied(id.viewer(), id.epoch(), id.token(), revision);
        }
        boolean retire(FreeTouchReleasedLedger.Identity id) {return ledger.retired(id.viewer(), id.epoch(), id.token());}
    }
    private static FreeTouchReleasedLedger.Identity id(UUID viewer, String owner) {
        return new FreeTouchReleasedLedger.Identity(viewer, 7, UUID.randomUUID(), new ActionId(owner),
                UUID.randomUUID(), new AvatarContacts.BindingRef(UUID.randomUUID(), UUID.randomUUID(), "a".repeat(64), 3));
    }
    private static FreeTouchReleasedLedger.Identity id() {return id(UUID.randomUUID(), "test:tail");}
    private static MutableHumanoidAppearance appearance(int style) {
        return new MutableHumanoidAppearance(true, style, true, 2, -15, 8, 4, .8f);
    }

    @Test void transportAcceptanceIsNotAReceiptAck() {
        var f = new Fixture();var id = id();f.begin(id);var state = f.state(id);
        assertEquals(FreeTouchReleasedLedger.Phase.RELEASE_SENT, state.phase());assertNull(state.receiptAckAt());
        assertEquals(0, state.releaseSentAt());assertEquals(10_000, state.unackedDeadline());
        assertEquals(30_000, state.absoluteDeadline());assertEquals(1, f.count(Op.RELEASE));
        assertEquals(10_000, f.last(Op.RENEW).value());assertFalse(f.applied(id, 1));
    }

    @Test void duplicateBeginAndReceiptAckCannotResetDeadlinesOrSendAgain() {
        var f = new Fixture();var id = id();f.begin(id);f.now = 500;f.begin(id);
        assertEquals(1, f.count(Op.RELEASE));assertEquals(1, f.count(Op.RENEW));
        f.now = 1000;f.ack(id);f.now = 3000;f.ack(id);f.begin(id);
        var state = f.state(id);assertEquals(1000, state.receiptAckAt());
        assertEquals(0, state.releaseSentAt());assertEquals(10_000, state.unackedDeadline());
        assertEquals(30_000, state.absoluteDeadline());assertEquals(2, f.count(Op.RENEW));
        assertEquals(1, f.count(Op.RELEASE));
    }

    @Test void identityAndBudgetValidationRejectMalformedValues() {
        var good = id();
        assertThrows(IllegalArgumentException.class, () -> new FreeTouchReleasedLedger.Identity(good.viewer(), 0,
                good.token(), good.owner(), good.scene(), good.target()));
        assertThrows(NullPointerException.class, () -> new FreeTouchReleasedLedger.Identity(good.viewer(), 7,
                good.token(), good.owner(), good.scene(), null));
        assertThrows(IllegalArgumentException.class, () -> new Fixture(0, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new Fixture(65, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> new Fixture(1, 4097, 1));
        assertThrows(IllegalArgumentException.class, () -> new Fixture(1, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new Fixture(1, 1, 65));
    }

    @Test void mismatchedOwnerSceneTargetViewerEpochOrTokenCannotReachRetainedState() {
        var f = new Fixture();var a = id();f.begin(a);
        var alternatives = List.of(
                new FreeTouchReleasedLedger.Identity(a.viewer(), a.epoch(), a.token(), new ActionId("other:owner"), a.scene(), a.target()),
                new FreeTouchReleasedLedger.Identity(a.viewer(), a.epoch(), a.token(), a.owner(), UUID.randomUUID(), a.target()),
                new FreeTouchReleasedLedger.Identity(a.viewer(), a.epoch(), a.token(), a.owner(), a.scene(), id().target()));
        for (var wrong : alternatives) {
            assertFalse(f.ledger.begin(wrong));assertFalse(f.ledger.desired(wrong, 1, appearance(1)));
            assertTrue(f.ledger.status(wrong).isEmpty());
        }
        assertFalse(f.ledger.ackReleased(UUID.randomUUID(), a.epoch(), a.token()));
        assertFalse(f.ledger.ackReleased(a.viewer(), 8, a.token()));
        assertFalse(f.ledger.ackReleased(a.viewer(), a.epoch(), UUID.randomUUID()));
        assertFalse(f.ledger.retired(a.viewer(), 8, a.token()));
        assertTrue(f.ledger.get(a.viewer(), 8, a.token()).isEmpty());
        assertEquals(a, f.ledger.get(a.viewer(), 7, a.token()).orElseThrow().identity());
        assertEquals(0, f.count(Op.STOP));assertEquals(1, f.ledger.size());
    }

    @Test void receiptAt9999IsAcceptedButAt10000FailsClosed() {
        var f = new Fixture();var a = id();f.begin(a);f.now = 9999;f.ack(a);
        f.now = 10_000;f.ledger.tick();assertEquals(1, f.ledger.size());
        assertEquals(30_000, f.state(a).absoluteDeadline());
        var late = new Fixture();var b = id();late.begin(b);late.now = 10_000;
        assertFalse(late.ledger.ackReleased(b.viewer(), b.epoch(), b.token()));
        assertEquals(0, late.ledger.size());assertTrue(late.queuedStops.contains(b.token()));
        assertTrue(late.releasedStorage.contains(b.token()));
        late.now = 10_001;assertFalse(late.ledger.ackReleased(b.viewer(), b.epoch(), b.token()));
    }

    @Test void terminalBeforeReceiptAckWinsWithoutExtraStop() {
        var f = new Fixture();var a = id();f.begin(a);assertTrue(f.retire(a));
        assertEquals(0, f.ledger.size());assertEquals(0, f.count(Op.STOP));
        assertEquals(1, f.count(Op.RELEASE_STORAGE));assertFalse(f.retire(a));
        assertFalse(f.ledger.ackReleased(a.viewer(), a.epoch(), a.token()));assertFalse(f.applied(a, 1));
    }

    @Test void delayedReceiptIsNotTruncatedAtServerSendOrAckPlus90Ticks() {
        var f = new Fixture();var a = id();f.begin(a);
        f.now = 4000;f.ack(a); // Client's release starts now, not at server send.
        f.now = 4550;f.ledger.tick();assertEquals(1, f.ledger.size()); // Server send +91 ticks.
        f.now = 8550;f.ledger.tick();assertEquals(1, f.ledger.size()); // Server ACK +91 ticks.
        f.now = 12_000;f.ledger.tick();assertEquals(1, f.ledger.size());
        // The client's world advanced more slowly and only now reports its own terminal sample.
        assertTrue(f.retire(a));assertEquals(0, f.ledger.size());
    }

    @Test void absoluteDeadlineNeverMovesWithReceiptAppearanceAckOrDuplicateBegin() {
        var f = new Fixture();var a = id();f.begin(a);f.now = 9000;f.ack(a);
        assertTrue(f.ledger.desired(a, 1, appearance(1)));f.ledger.tick();assertTrue(f.applied(a, 1));
        f.now = 29_000;f.begin(a);f.ack(a);f.ledger.tick();assertTrue(f.applied(a, 1));
        assertEquals(30_000, f.state(a).absoluteDeadline());f.now = 30_000;f.ledger.tick();
        assertEquals(0, f.ledger.size());assertFalse(f.applied(a, 1));
        assertEquals(1, f.count(Op.STOP));assertEquals(1, f.count(Op.RELEASE_STORAGE));
    }

    @Test void renewalIsStorageOnlyAndClippedToApplicableDeadline() {
        var f = new Fixture();var a = id();f.begin(a);
        f.now = 4000;f.ledger.tick();assertEquals(6000, f.last(Op.RENEW).value());
        f.now = 8000;f.ledger.tick();assertEquals(2000, f.last(Op.RENEW).value());
        f.now = 8001;f.ack(a);assertEquals(10_000, f.last(Op.RENEW).value());
        f.now = 28_000;f.ledger.tick();assertEquals(2000, f.last(Op.RENEW).value());
        assertTrue(f.events.stream().filter(e -> e.op() == Op.RENEW).allMatch(e -> e.identity().target().equals(a.target())));
        assertEquals(3, f.state(a).identity().target().revision());
    }

    @Test void minimumLeaseBoundaryAccepts50ButDoesNotInventAnInvalid49MillisecondLease() {
        var fifty = new Fixture();var a = id();fifty.begin(a);fifty.ack(a);fifty.now = 29_950;fifty.ledger.tick();
        assertEquals(50, fifty.last(Op.RENEW).value());assertEquals(1, fifty.ledger.size());
        var shortLease = new Fixture();var b = id();shortLease.begin(b);shortLease.ack(b);
        shortLease.now = 29_951;shortLease.ledger.tick();assertEquals(0, shortLease.ledger.size());
        assertTrue(shortLease.events.stream().filter(e -> e.op() == Op.RENEW).allMatch(e -> e.value() >= 50));
    }

    @Test void releaseRetryIsAtMostOnceAndNeverChangesCreationTime() {
        var f = new Fixture();var a = id();f.begin(a);f.now = 999;f.ledger.tick();assertEquals(1, f.count(Op.RELEASE));
        f.now = 1000;f.ledger.tick();assertEquals(2, f.count(Op.RELEASE));
        for (int time : new int[]{1000, 2000, 5000, 9900}) {f.now = time;f.ledger.tick();}
        assertEquals(2, f.count(Op.RELEASE));assertEquals(0, f.state(a).releaseSentAt());
        f.now = 10_000;f.ledger.tick();assertEquals(0, f.ledger.size());
        assertEquals(2, f.count(Op.RELEASE));
    }

    @Test void receiptAckSuppressesAnyFurtherReleaseRetry() {
        var f = new Fixture();var a = id();f.begin(a);f.now = 500;f.ack(a);
        f.now = 5000;f.ledger.tick();assertEquals(1, f.count(Op.RELEASE));
    }

    @Test void latestDesiredSnapshotCoalescesBeforeReceiptAndBeforeTick() {
        var f = new Fixture();var a = id();f.begin(a);
        assertTrue(f.ledger.desired(a, 1, appearance(0)));assertTrue(f.ledger.desired(a, 2, appearance(1)));
        assertTrue(f.ledger.desired(a, 3, appearance(2)));f.now = 1000;f.ledger.tick();
        assertEquals(0, f.count(Op.APPEARANCE));f.ack(a);assertEquals(0, f.count(Op.APPEARANCE));
        f.ledger.tick();assertEquals(1, f.count(Op.APPEARANCE));assertEquals(3, f.last(Op.APPEARANCE).value());
        assertEquals(appearance(2), f.last(Op.APPEARANCE).appearance());
    }

    @Test void desiredAcceptanceIsNotDeliveryAndRejectsOldOrConflictingRevisions() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);
        assertTrue(f.ledger.desired(a, 5, appearance(1)));assertTrue(f.ledger.desired(a, 5, appearance(1)));
        assertFalse(f.ledger.desired(a, 4, appearance(0)));
        assertThrows(IllegalArgumentException.class, () -> f.ledger.desired(a, 5, appearance(2)));
        assertThrows(IllegalArgumentException.class, () -> f.ledger.desired(a, 0, appearance(2)));
        assertFalse(f.applied(a, 5));assertEquals(0, f.state(a).sentRevision());
        f.ledger.tick();assertEquals(5, f.state(a).sentRevision());assertEquals(0, f.state(a).appliedRevision());
        assertTrue(f.applied(a, 5));assertEquals(5, f.state(a).appliedRevision());
    }

    @Test void appliedAckMustMatchSentRevisionViewerEpochAndReleasePhase() {
        var f = new Fixture();var a = id();f.begin(a);f.ledger.desired(a, 5, appearance(1));
        assertFalse(f.applied(a, 5));assertFalse(f.applied(a, 0));f.ack(a);f.ledger.tick();
        assertFalse(f.ledger.ackApplied(UUID.randomUUID(), 7, a.token(), 5));
        assertFalse(f.ledger.ackApplied(a.viewer(), 8, a.token(), 5));
        assertFalse(f.applied(a, 4));assertFalse(f.applied(a, 6));assertTrue(f.applied(a, 5));
        assertTrue(f.applied(a, 5));assertEquals(5, f.state(a).appliedRevision());
    }

    @Test void currentAppearanceRetriesOnceAndAppliedAckPreventsRetry() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);f.ledger.desired(a, 1, appearance(1));f.ledger.tick();
        f.now = 999;f.ledger.tick();assertEquals(1, f.count(Op.APPEARANCE));
        f.now = 1000;f.ledger.tick();assertEquals(2, f.count(Op.APPEARANCE));
        f.now = 5000;f.ledger.tick();assertEquals(2, f.count(Op.APPEARANCE));
        f.ledger.desired(a, 2, appearance(2));f.ledger.tick();assertEquals(3, f.count(Op.APPEARANCE));
        assertTrue(f.applied(a, 2));f.now = 6000;f.ledger.tick();assertEquals(3, f.count(Op.APPEARANCE));
    }

    @Test void supersededRevisionIsNotRetriedAndOldAckCannotRollBackNewerSend() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);f.ledger.desired(a, 1, appearance(0));f.ledger.tick();
        f.now = 500;f.ledger.desired(a, 2, appearance(1));f.ledger.desired(a, 3, appearance(2));
        f.now = 1000;f.ledger.tick();assertEquals(2, f.count(Op.APPEARANCE));
        assertEquals(List.of(1L, 3L), f.events.stream().filter(e -> e.op() == Op.APPEARANCE).map(Event::value).toList());
        assertFalse(f.applied(a, 1));assertTrue(f.applied(a, 3));assertEquals(3, f.state(a).appliedRevision());
    }

    @Test void unsupportedAppearanceDoesNotEraseTailOrLastValidDesiredAndIsRecheckedBeforeSend() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);f.ledger.desired(a, 1, appearance(0));
        f.supports = false;assertFalse(f.ledger.desired(a, 2, appearance(1)));f.ledger.tick();
        assertEquals(1, f.ledger.size());assertEquals(1, f.state(a).desiredRevision());assertEquals(0, f.count(Op.APPEARANCE));
        f.supports = true;f.ledger.tick();assertEquals(1, f.last(Op.APPEARANCE).value());
    }

    @Test void perViewerAndGlobalAdmissionAreBoundedAndFailureCleansOnlyRejectedIdentity() {
        var f = new Fixture(1, 2, 1);UUID viewer = UUID.randomUUID();var a = id(viewer, "test:one");f.begin(a);
        var rejected = id(viewer, "test:two");assertFalse(f.ledger.begin(rejected));
        assertEquals(1, f.ledger.size());assertTrue(f.queuedStops.contains(rejected.token()));
        assertFalse(f.queuedStops.contains(a.token()));var b = id();f.begin(b);
        var global = id();assertFalse(f.ledger.begin(global));assertEquals(2, f.ledger.size());
        assertTrue(f.releasedStorage.contains(global.token()));assertEquals(1, f.ledger.size(viewer));
    }

    @Test void ownedQueryIsExactImmutableAndDoesNotConfuseSamePluginNamespaces() {
        var f = new Fixture();var a = id(UUID.randomUUID(), "plugin:one");var b = id(UUID.randomUUID(), "plugin:two");
        f.begin(a);f.begin(b);assertEquals(List.of(a), f.ledger.owned(a.owner()));
        assertThrows(UnsupportedOperationException.class, () -> f.ledger.owned(a.owner()).add(b));
        f.invalid.add(a.token());assertTrue(f.ledger.owned(a.owner()).isEmpty());
        assertEquals(List.of(b), f.ledger.owned(b.owner()));assertTrue(f.releasedStorage.contains(a.token()));
    }

    @Test void oneViewerRetiresWithoutEndingAnotherViewersSameOwnerTail() {
        var f = new Fixture();var a = id();var b = id(UUID.randomUUID(), a.owner().value());f.begin(a);f.begin(b);
        f.now = 500;f.ack(a);f.now = 3000;f.ack(b);f.now = 5050;assertTrue(f.retire(a));
        assertEquals(List.of(b), f.ledger.owned(a.owner()));assertFalse(f.releasedStorage.contains(b.token()));
        f.now = 7550;assertTrue(f.retire(b));assertTrue(f.ledger.owned(a.owner()).isEmpty());
    }

    @Test void exactStopDisconnectAndOwnerCleanupAreIndependentAndIdempotent() {
        var f = new Fixture();UUID viewer = UUID.randomUUID();var a = id(viewer, "test:one");
        var b = id(viewer, "test:two");var c = id(UUID.randomUUID(), "test:one");f.begin(a);f.begin(b);f.begin(c);
        f.ledger.stop(UUID.randomUUID(), a.token());assertEquals(3, f.ledger.size());
        f.ledger.stop(viewer, a.token());assertEquals(2, f.ledger.size());
        f.ledger.disconnect(viewer);assertEquals(1, f.ledger.size());assertEquals(List.of(c), f.ledger.owned(c.owner()));
        f.ledger.stopOwner(c.owner());f.ledger.close();assertEquals(0, f.ledger.size());
        assertEquals(3, f.count(Op.STOP));assertEquals(3, f.count(Op.RELEASE_STORAGE));
    }

    @Test void unknownAndLateAcksNeverCreateLedgerEntriesOrEmitAnything() {
        var f = new Fixture();var a = id();
        assertFalse(f.ledger.ackReleased(a.viewer(), 7, a.token()));assertFalse(f.applied(a, 1));assertFalse(f.retire(a));
        assertEquals(0, f.ledger.size());assertEquals(0, f.events.size());
        f.begin(a);f.ledger.disconnect(a.viewer());long events = f.events.size();
        assertFalse(f.ledger.ackReleased(a.viewer(), 7, a.token()));assertFalse(f.retire(a));
        assertEquals(events, f.events.size());assertEquals(0, f.ledger.size());
    }

    @Test void beginValidationRenewOrReleaseExceptionClosesLocallyAndQueuesExactCleanup() {
        for (Op failure : List.of(Op.VALID, Op.RENEW, Op.RELEASE)) {
            var f = new Fixture();var a = id();f.throwsAt.add(failure);
            assertFalse(f.ledger.begin(a));assertEquals(0, f.ledger.size(), failure.name());
            assertTrue(f.queuedStops.contains(a.token()));assertTrue(f.releasedStorage.contains(a.token()));
            assertFalse(f.errors.isEmpty());assertFalse(f.ledger.ackReleased(a.viewer(), 7, a.token()));
        }
    }

    @Test void booleanInvalidityOrLostStorageAlsoFailsClosed() {
        var f = new Fixture();var a = id();f.invalid.add(a.token());assertFalse(f.ledger.begin(a));
        var g = new Fixture();var b = id();g.renews = false;assertFalse(g.ledger.begin(b));
        assertEquals(0, g.ledger.size());assertEquals(0, g.count(Op.RELEASE));
        var h = new Fixture();var c = id();h.begin(c);h.ack(c);h.renews = false;
        h.now = 4000;h.ledger.tick();assertEquals(0, h.ledger.size());assertTrue(h.queuedStops.contains(c.token()));
    }

    @Test void appearanceValidationAndUncertainEmissionExceptionsDoNotLeaveUpdateableEntry() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);f.throwsAt.add(Op.ACCEPTS);
        assertFalse(f.ledger.desired(a, 1, appearance(1)));assertEquals(0, f.ledger.size());
        var g = new Fixture();var b = id();g.begin(b);g.ack(b);g.ledger.desired(b, 1, appearance(1));
        g.throwsAt.add(Op.APPEARANCE);g.ledger.tick();assertEquals(1, g.count(Op.APPEARANCE));
        assertEquals(0, g.ledger.size());assertTrue(g.queuedStops.contains(b.token()));assertTrue(g.releasedStorage.contains(b.token()));
        assertFalse(g.applied(b, 1));g.now = 1000;g.ledger.tick();assertEquals(1, g.count(Op.APPEARANCE));
    }

    @Test void uncertainReleaseRetryClosesInsteadOfResettingOrStartingAnotherLifetime() {
        var f = new Fixture();var a = id();f.begin(a);f.throwsAt.add(Op.RELEASE);f.now = 1000;f.ledger.tick();
        assertEquals(2, f.count(Op.RELEASE));assertEquals(0, f.ledger.size());
        f.now = 2000;f.ledger.tick();assertEquals(2, f.count(Op.RELEASE));assertFalse(f.ledger.ackReleased(a.viewer(), 7, a.token()));
    }

    @Test void bothCleanupCallbacksAndEveryEntryAreProcessedDespiteReportingFailures() {
        var f = new Fixture();var a = id();var b = id();f.begin(a);f.begin(b);
        f.throwsAt.add(Op.STOP);f.throwsAt.add(Op.RELEASE_STORAGE);f.sinkThrows = true;f.ledger.close();
        assertEquals(0, f.ledger.size());assertEquals(2, f.count(Op.STOP));assertEquals(2, f.count(Op.RELEASE_STORAGE));
        assertEquals(2, f.queuedStops.size());assertEquals(2, f.releasedStorage.size());
        assertTrue(f.errors.stream().allMatch(e -> e.getSuppressed().length == 2));
        assertTrue(f.ledger.lastFailure().isPresent());f.ledger.close();assertEquals(2, f.count(Op.STOP));
    }

    @Test void clockFailureOrRegressionClearsAllEntriesWithoutDependingOnErrorSinkSuccess() {
        for (boolean throwClock : new boolean[]{false, true}) {
            var f = new Fixture();var a = id();var b = id();f.now = 100;f.begin(a);f.begin(b);
            f.sinkThrows = true;f.clockThrows = throwClock;if (!throwClock) f.now = 99;
            f.ledger.tick();assertEquals(0, f.ledger.size());assertEquals(2, f.count(Op.STOP));
            assertEquals(2, f.count(Op.RELEASE_STORAGE));assertTrue(f.ledger.lastFailure().isPresent());
        }
    }

    @Test void deadlineArithmeticOverflowFailsClosedRatherThanWrappingToANewLifetime() {
        var f = new Fixture();var a = id();f.now = Long.MAX_VALUE - 29_999;
        assertFalse(f.ledger.begin(a));assertEquals(0, f.ledger.size());assertEquals(0, f.count(Op.RELEASE));
        assertTrue(f.queuedStops.contains(a.token()));assertTrue(f.releasedStorage.contains(a.token()));
    }

    @Test void tickWorkIsBoundedAndRoundRobinFairForRetries() {
        var f = new Fixture(64, 4096, 1);var a = id();var b = id();var c = id();f.begin(a);f.begin(b);f.begin(c);
        f.now = 1000;f.ledger.tick();assertEquals(4, f.count(Op.RELEASE));
        f.ledger.tick();assertEquals(5, f.count(Op.RELEASE));f.ledger.tick();assertEquals(6, f.count(Op.RELEASE));
        f.ledger.tick();assertEquals(6, f.count(Op.RELEASE));
    }

    @Test void allHardExpiriesAreProcessedEvenWhenNormalTickDispatchBudgetIsOne() {
        var f = new Fixture(64, 4096, 1);f.begin(id());f.begin(id());f.begin(id());
        f.now = 10_000;f.ledger.tick();assertEquals(0, f.ledger.size());
        assertEquals(3, f.count(Op.STOP));assertEquals(3, f.count(Op.RELEASE_STORAGE));
    }

    @Test void tenThousandUnsentEditsKeepOneLatestSnapshotAndNoPerRevisionHistory() {
        var f = new Fixture();var a = id();f.begin(a);
        for (int revision = 1; revision <= 10_000; revision++)
            assertTrue(f.ledger.desired(a, revision, appearance(revision % 3)));
        assertEquals(1, f.ledger.size());assertEquals(10_000, f.state(a).desiredRevision());
        assertEquals(0, f.count(Op.APPEARANCE));f.ack(a);f.ledger.tick();
        assertEquals(1, f.count(Op.APPEARANCE));assertEquals(10_000, f.last(Op.APPEARANCE).value());
        assertEquals(appearance(1), f.last(Op.APPEARANCE).appearance());
    }

    @Test void queriesObserveDeadlineAndRemoveExpiredStorageInsteadOfReportingReadiness() {
        var f = new Fixture();var a = id();f.begin(a);f.now = 10_000;
        assertTrue(f.ledger.get(a.viewer(), a.epoch(), a.token()).isEmpty());
        assertEquals(0, f.ledger.size());assertTrue(f.ledger.owned(a.owner()).isEmpty());
        assertEquals(1, f.count(Op.STOP));
    }

    @Test void clockFailureDuringDuplicateBeginDoesNotRetireSameIdentityTwice() {
        var f = new Fixture();var a = id();f.begin(a);f.clockThrows = true;
        assertFalse(f.ledger.begin(a));assertEquals(0, f.ledger.size());
        assertEquals(1, f.count(Op.STOP));assertEquals(1, f.count(Op.RELEASE_STORAGE));
    }

    @Test void callbackRetirementCannotReturnFalseReadinessOrSendAfterEntryWasRemoved() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);
        f.acceptSideEffect = () -> f.ledger.stop(a.viewer(), a.token());
        assertFalse(f.ledger.desired(a, 1, appearance(1)));assertEquals(0, f.ledger.size());
        var g = new Fixture();var b = id();g.begin(b);g.ack(b);assertTrue(g.ledger.desired(b, 1, appearance(1)));
        g.acceptSideEffect = () -> g.ledger.stop(b.viewer(), b.token());g.ledger.tick();
        assertEquals(0, g.count(Op.APPEARANCE));assertEquals(0, g.ledger.size());
    }

    @Test void maximumRevisionHasNoIncrementOverflowAndCannotBeReplacedByAnOlderSnapshot() {
        var f = new Fixture();var a = id();f.begin(a);f.ack(a);
        assertTrue(f.ledger.desired(a, Long.MAX_VALUE, appearance(2)));f.ledger.tick();
        assertEquals(Long.MAX_VALUE, f.last(Op.APPEARANCE).value());assertTrue(f.applied(a, Long.MAX_VALUE));
        assertFalse(f.ledger.desired(a, 1, appearance(0)));assertEquals(Long.MAX_VALUE, f.state(a).desiredRevision());
    }

    @Test void reconnectUsesFreshIdentityAndCannotApplyOldEpochReceiptOrAppearanceAck() {
        var f = new Fixture();var old = id();f.begin(old);f.ack(old);f.ledger.disconnect(old.viewer());
        var next = new FreeTouchReleasedLedger.Identity(old.viewer(), 8, UUID.randomUUID(), old.owner(),
                UUID.randomUUID(), id().target());f.begin(next);
        assertFalse(f.ledger.ackReleased(old.viewer(), old.epoch(), old.token()));assertFalse(f.applied(old, 1));
        assertEquals(FreeTouchReleasedLedger.Phase.RELEASE_SENT, f.state(next).phase());
        assertEquals(List.of(next), f.ledger.owned(next.owner()));
    }
}
