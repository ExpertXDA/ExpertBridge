package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import java.util.*;
import java.util.function.*;

/** Exact-token, transport-acceptance cleanup, not a receipt acknowledgement.
 * Admission reserves each uncertain delivery until its Stop is accepted or the connection/epoch
 * is reset. A client lease begins on receipt, so the server cannot invent a safe expiry for it.
 * All access is confined to the enclosing service's owning thread. */
final class ExactRetirements {
    static final int MAX_IDENTITIES = 4096, RETRIES_PER_TICK = 64;
    static final long FIRST_RETRY_MILLIS = 250, MAX_RETRY_MILLIS = 30_000;
    private record Key(UUID viewer, long epoch, UUID token) {}
    private static final class Pending {
        final Key key;
        final ActionId owner;
        final byte[] packet;
        long retryAt, delay = FIRST_RETRY_MILLIS;
        boolean inFlight;
        Pending(Key key, ActionId owner, byte[] packet) {
            this.key = key; this.owner = owner; this.packet = packet;
        }
    }
    private final BiConsumer<UUID, byte[]> send;
    private final LongSupplier clock;
    private final Map<Key, Pending> pending = new HashMap<>();
    private final Map<UUID, Integer> viewers = new HashMap<>();
    private final ArrayDeque<Pending> retries = new ArrayDeque<>();
    private int sendDeferrals;
    private boolean ticking;

    ExactRetirements(BiConsumer<UUID, byte[]> send, LongSupplier clock) {
        this.send = Objects.requireNonNull(send); this.clock = Objects.requireNonNull(clock);
    }
    int size() { return pending.size(); }
    boolean contains(UUID viewer) { return viewers.containsKey(viewer); }
    void requireAdmission(UUID viewer, int liveCount) {
        if (contains(viewer)) throw new IllegalStateException("Exact cleanup pending for viewer");
        if (liveCount + size() >= MAX_IDENTITIES) throw new IllegalStateException("Live and retiring identity budget");
    }
    void deferSends(boolean defer) {
        if (defer) sendDeferrals++;
        else if (sendDeferrals > 0) sendDeferrals--;
        else throw new IllegalStateException("Unbalanced cleanup send deferral");
    }
    void retire(UUID viewer, long epoch, UUID token, ActionId owner, byte[] packet) { retire(viewer,epoch,token,owner,packet,false); }
    /** Same exact cleanup queue, but the first send obeys its normal tick quota too. */
    void queuedRetire(UUID viewer,long epoch,UUID token,ActionId owner,byte[] packet){retire(viewer,epoch,token,owner,packet,true);}
    private void retire(UUID viewer,long epoch,UUID token,ActionId owner,byte[] packet,boolean queued) {
        Key key = new Key(viewer, epoch, token);
        if (pending.containsKey(key)) return; // Public cleanup is idempotent, not a retry loop.
        Pending p = new Pending(key, owner, packet);
        pending.put(key, p);
        viewers.merge(viewer, 1, Integer::sum);
        // Enqueue before transport: even a throwing clock/error reporter cannot lose the identity.
        retries.addLast(p);
        if (sendDeferrals == 0 && !queued && !ticking) attempt(p);
    }
    private void attempt(Pending p) {
        if (pending.get(p.key) != p || p.inFlight) return;
        p.inFlight = true;
        try {
            send.accept(p.key.viewer, p.packet);
        } catch (RuntimeException failure) {
            // A transport callback may disconnect/re-epoch this viewer and replace the key.
            if (pending.get(p.key) == p) {
                p.retryAt = clock.getAsLong() + p.delay;
                p.delay = Math.min(MAX_RETRY_MILLIS, p.delay * 2);
            }
            throw failure;
        } finally { p.inFlight = false; }
        if (pending.remove(p.key, p))
            viewers.computeIfPresent(p.key.viewer, (v, n) -> n == 1 ? null : n - 1);
        retries.remove(p);
    }
    void tick(long now, Failures failures) {
        if (ticking) return; // Reentrant service ticks share the outer tick's send budget.
        ticking = true;
        try {
            int remaining = Math.min(RETRIES_PER_TICK, retries.size());
            while (remaining-- > 0 && !retries.isEmpty()) {
                Pending p = retries.removeFirst();
                if (pending.get(p.key) != p) continue;
                if (now >= p.retryAt) failures.run(() -> attempt(p));
                // Never resurrect an old identity after a callback reset/replacement.
                if (pending.get(p.key) == p) retries.addLast(p);
            }
        } finally { ticking = false; }
    }
    void newEpoch(UUID viewer, long epoch) {
        removeIf(p -> p.key.viewer.equals(viewer) && p.key.epoch != epoch);
    }
    void disconnect(UUID viewer) { removeIf(p -> p.key.viewer.equals(viewer)); }
    private void removeIf(Predicate<Pending> predicate) {
        for (Pending p : List.copyOf(pending.values())) if (predicate.test(p)) {
            pending.remove(p.key);
            viewers.computeIfPresent(p.key.viewer, (v, n) -> n == 1 ? null : n - 1);
        }
        retries.removeIf(predicate);
    }

    /** Cleanup attempts every target. Keep a bounded diagnostic, including reporter failures. */
    static final class Failures {
        private RuntimeException first;
        void add(RuntimeException failure) {
            if (first == null) first = failure;
            else if (first != failure && first.getSuppressed().length < 16) first.addSuppressed(failure);
        }
        void run(Runnable action) { try { action.run(); } catch (RuntimeException failure) { add(failure); } }
        void report(Consumer<RuntimeException> reporter) {
            if (first != null) {
                RuntimeException original = first;
                try { reporter.accept(original); }
                catch (RuntimeException reportingFailure) { add(reportingFailure); throw original; }
            }
        }
        void throwIfAny() { if (first != null) throw first; }
    }
}
