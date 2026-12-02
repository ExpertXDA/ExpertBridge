package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.AvatarContacts;
import dev.expertbridge.api.MutableHumanoidAppearance;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Bounded production storage ledger for already-released free-touch visuals.
 *
 * <p>The caller revokes live input/camera authority BEFORE {@link #begin}. This class never
 * creates or renews that authority and never runs the client's reaction clock. The client owns
 * its strict >90-world-tick visual expiry; storage remains until terminal acknowledgement or
 * a fixed failure deadline, not server send/receipt +90 ticks.
 *
 * <p>All methods run on the construction thread. Hooks use the existing service clock and
 * transport. Wire negotiation/routing and epoch-long client terminal fences are external.
 */
public final class FreeTouchReleasedLedger implements AutoCloseable {
    public static final int UNACKED_MILLIS = 10_000;
    public static final int ABSOLUTE_MILLIS = 30_000;
    public static final int STORAGE_LEASE_MILLIS = 10_000;
    public static final int RENEW_MILLIS = 4_000;
    public static final int RETRY_MILLIS = 1_000;
    public static final int DEFAULT_PER_VIEWER = 64;
    public static final int DEFAULT_TOTAL = 4096;
    public static final int DEFAULT_TICK_WORK = 64;

    /** Original immutable identity; avatar lease revision may increase without replacing it. */
    public record Identity(UUID viewer, long epoch, UUID token, ActionId owner, UUID scene,
                           AvatarContacts.BindingRef target) {
        public Identity {
            Objects.requireNonNull(viewer, "viewer");Objects.requireNonNull(token, "token");
            Objects.requireNonNull(owner, "owner");Objects.requireNonNull(scene, "scene");
            Objects.requireNonNull(target, "target");
            if (epoch < 1) throw new IllegalArgumentException("Released visual epoch");
        }
    }

    public enum Phase { RELEASE_SENT, RELEASE_ACKED }

    /** Diagnostic/query snapshot. A successful transport call alone never sets receiptAckAt. */
    public record Status(Identity identity, Phase phase, long releaseSentAt, long unackedDeadline,
                         long absoluteDeadline, Long receiptAckAt, long desiredRevision,
                         long sentRevision, long appliedRevision) {}

    public interface Hooks {
        /** Exact current epoch/world/owner/target validity, NOT the ended session's consent. */
        boolean valid(Identity identity);
        /** Check the merged recipe against the original owned profile and peer capabilities. */
        boolean acceptsAppearance(Identity identity, MutableHumanoidAppearance appearance);
        /** Renew only exact owned target storage; false means it is no longer retainable. */
        boolean renewStorage(Identity identity, int leaseMillis);
        /** Retire only exact owned target storage through the avatar service's cleanup queue. */
        void releaseStorage(Identity identity);
        /** Transport acceptance is not a receipt ACK. A throw is an uncertain send outcome. */
        void sendRelease(Identity identity);
        void sendAppearance(Identity identity, long revision, MutableHumanoidAppearance appearance);
        /** Register exact Stop with the service's bounded retirement queue before attempting send. */
        void retireStop(Identity identity);
    }

    private static final class Entry {
        final Identity identity;
        final long sentAt, unackedDeadline, absoluteDeadline;
        Phase phase = Phase.RELEASE_SENT;
        Long receiptAckAt;
        long nextRenew, desiredRevision, sentRevision, appliedRevision, appearanceRetryAt;
        MutableHumanoidAppearance desired;
        boolean releaseRetried, appearanceRetried;
        Entry(Identity identity, long now) {
            this.identity = identity;sentAt = now;
            unackedDeadline = Math.addExact(now, UNACKED_MILLIS);
            absoluteDeadline = Math.addExact(now, ABSOLUTE_MILLIS);
        }
        long deadline() {return phase == Phase.RELEASE_SENT ? unackedDeadline : absoluteDeadline;}
        Status status() {
            return new Status(identity, phase, sentAt, unackedDeadline, absoluteDeadline,
                    receiptAckAt, desiredRevision, sentRevision, appliedRevision);
        }
    }

    private final Thread thread = Thread.currentThread();
    private final LongSupplier clock;
    private final Hooks hooks;
    private final Consumer<RuntimeException> errors;
    private final int perViewer, total, tickWork;
    private final Map<UUID, Entry> entries = new LinkedHashMap<>();
    private boolean hasTime, ticking;
    private long lastTime;
    private int cursor;
    private RuntimeException lastFailure;

    public FreeTouchReleasedLedger(LongSupplier clock, Hooks hooks, Consumer<RuntimeException> errors) {
        this(clock, hooks, errors, DEFAULT_PER_VIEWER, DEFAULT_TOTAL, DEFAULT_TICK_WORK);
    }

    public FreeTouchReleasedLedger(LongSupplier clock, Hooks hooks, Consumer<RuntimeException> errors,
                                   int perViewer, int total, int tickWork) {
        this.clock = Objects.requireNonNull(clock, "clock");this.hooks = Objects.requireNonNull(hooks, "hooks");
        this.errors = Objects.requireNonNull(errors, "errors");
        if (perViewer < 1 || perViewer > DEFAULT_PER_VIEWER || total < 1 || total > DEFAULT_TOTAL
                || tickWork < 1 || tickWork > DEFAULT_TICK_WORK) {
            throw new IllegalArgumentException("Released visual budget");
        }
        this.perViewer = perViewer;this.total = total;this.tickWork = tickWork;
    }

    private void check() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Released visual server thread");
    }

    /**
     * True only when exact storage was retained and Release was accepted for transport (or this
     * exact entry was already retained). It NEVER means the client acknowledged receipt.
     * Admission failures attempt exact Stop and storage cleanup after authority was revoked.
     * The caller may begin only from its original live-grant removal; this storage ledger is
     * not an epoch tombstone registry and must not be used to recreate a closed grant identity.
     */
    public boolean begin(Identity identity) {
        check();Objects.requireNonNull(identity, "identity");
        boolean previouslyTracked = entries.containsKey(identity.token());
        Long now = time();if (now == null) {
            if (!previouslyTracked) cleanup(identity, true);
            return false;
        }
        Entry previous = entries.get(identity.token());
        if (previous != null) return previous.identity.equals(identity) && alive(previous, now);
        if (entries.size() >= total || size(identity.viewer()) >= perViewer) {
            cleanup(identity, true);report(new IllegalStateException("Released visual budget exhausted"));return false;
        }
        Entry entry;
        try {entry = new Entry(identity, now);} catch (RuntimeException failure) {
            cleanup(identity, true);report(failure);return false;
        }
        entries.put(identity.token(), entry);
        if (!alive(entry, now) || !renew(entry, now)) return false;
        try {hooks.sendRelease(identity);return retained(entry);} catch (RuntimeException failure) {
            fail(entry, failure);return false;
        }
    }

    /**
     * A newer committed save cancels older unsent/retry work before native readiness. Already
     * sent/applied history remains true; in-flight older packets cannot be recalled. The same
     * revision may later fill its first complete native-ready snapshot through desired().
     */
    public boolean invalidateAppearance(Identity identity,long revision){
        check();Objects.requireNonNull(identity,"identity");if(revision<1)throw new IllegalArgumentException("Appearance revision");
        Long now=time();Entry entry=entries.get(identity.token());
        if(now==null||entry==null||!entry.identity.equals(identity)||!alive(entry,now)||revision<entry.desiredRevision)return false;
        if(revision==entry.desiredRevision)return true;
        entry.desiredRevision=revision;entry.desired=null;entry.appearanceRetried=false;return true;
    }

    /**
     * Queue the newest complete native-ready snapshot. Paper must call this only after readiness
     * of that saved version; a superseded native ACK must not supply an older desired value.
     * True means queued/idempotently present, not sent or applied. Tick coalesces before sending.
     */
    public boolean desired(Identity identity, long revision, MutableHumanoidAppearance appearance) {
        check();Objects.requireNonNull(identity, "identity");Objects.requireNonNull(appearance, "appearance");
        if (revision < 1) throw new IllegalArgumentException("Appearance revision");
        Long now = time();Entry entry = entries.get(identity.token());
        if (now == null || entry == null || !entry.identity.equals(identity) || !alive(entry, now)) return false;
        if (revision < entry.desiredRevision) return false;
        if (revision == entry.desiredRevision && entry.desired != null) {
            if (!appearance.equals(entry.desired)) throw new IllegalArgumentException("Conflicting appearance revision");
            return true;
        }
        try {
            if (!hooks.acceptsAppearance(identity, appearance)) return false;
        } catch (RuntimeException failure) {fail(entry, failure);return false;}
        // A capability callback may synchronously commit a newer save or retire this identity.
        if(!retained(entry))return false;
        Long after=time();if(after==null||!retained(entry))return false;
        if(after>=entry.deadline()){close(entry,true);return false;}
        if(revision<entry.desiredRevision)return false;
        if(revision==entry.desiredRevision&&entry.desired!=null){if(!appearance.equals(entry.desired))throw new IllegalArgumentException("Conflicting appearance revision");return true;}
        entry.desiredRevision = revision;entry.desired = appearance;
        entry.appearanceRetried = false;
        return true;
    }

    /** First valid receipt ACK changes phase once and renews storage, never either deadline. */
    public boolean ackReleased(UUID viewer, long epoch, UUID token) {
        check();Long now = time();Entry entry = match(viewer, epoch, token);
        if (now == null || entry == null || !alive(entry, now)) return false;
        if (entry.phase == Phase.RELEASE_ACKED) return true;
        entry.phase = Phase.RELEASE_ACKED;entry.receiptAckAt = now;
        return renew(entry, now);
    }

    /** True only for the exact last transmitted revision in an acknowledged retained entry. */
    public boolean ackApplied(UUID viewer, long epoch, UUID token, long revision) {
        check();if (revision < 1) return false;
        Long now = time();Entry entry = match(viewer, epoch, token);
        if (now == null || entry == null || !alive(entry, now)
                || entry.phase != Phase.RELEASE_ACKED || revision != entry.sentRevision) return false;
        entry.appliedRevision = revision;return true;
    }

    /** Terminal ACK may precede receipt ACK. It removes only this viewer's exact entry. */
    public boolean retired(UUID viewer, long epoch, UUID token) {
        check();Entry entry = match(viewer, epoch, token);if (entry == null) return false;
        close(entry, false);return true;
    }

    /**
     * Enforce deadlines for every bounded entry, then fairly dispatch at most tickWork normal
     * entry work units. Hard cleanup is never deferred; its hooks enqueue transport retirements.
     * The adapter must scope both free-touch and avatar retirement queues to deferred-send mode
     * around bulk cleanup, then let their existing bounded ticks drain them. Otherwise immediate
     * unbind sends could exceed this ledger's normal-work budget during mass expiry.
     */
    public void tick() {
        check();if(ticking)return;ticking=true;try{tickOnce();}finally{ticking=false;}
    }
    private void tickOnce(){
        Long now = time();if (now == null) return;
        for (Entry entry : List.copyOf(entries.values())) {
            if (now >= entry.deadline()) close(entry, true);
        }
        List<Entry> current = List.copyOf(entries.values());if (current.isEmpty()) {cursor = 0;return;}
        int start = Math.floorMod(cursor, current.size()), count = Math.min(tickWork, current.size());
        for (int i = 0; i < count; i++) {
            Entry entry = current.get((start + i) % current.size());
            if (alive(entry, now)) maintain(entry, now);
        }
        cursor = (start + count) % current.size();
    }

    public Optional<Status> status(Identity identity) {
        check();Objects.requireNonNull(identity, "identity");Long now = time();
        Entry entry = entries.get(identity.token());
        return now != null && entry != null && entry.identity.equals(identity) && alive(entry, now)
                ? Optional.of(entry.status()) : Optional.empty();
    }

    /** Internal service lookup; its caller still checks the requested exact owner and scene. */
    public Optional<Status> get(UUID viewer, long epoch, UUID token) {
        check();Long now = time();Entry entry = match(viewer, epoch, token);
        return now != null && entry != null && alive(entry, now) ? Optional.of(entry.status()) : Optional.empty();
    }

    /** Exact owner query for the integration's per-viewer maintenance; immutable returned list. */
    public List<Identity> owned(ActionId owner) {
        check();Objects.requireNonNull(owner, "owner");Long now = time();if (now == null) return List.of();
        var result = new ArrayList<Identity>();
        for (Entry entry : List.copyOf(entries.values()))
            if (entry.identity.owner().equals(owner) && alive(entry, now)) result.add(entry.identity);
        return List.copyOf(result);
    }

    public int size() {check();return entries.size();}
    public int size(UUID viewer) {
        check();return (int) entries.values().stream().filter(e -> e.identity.viewer().equals(viewer)).count();
    }

    public void stop(UUID viewer, UUID token) {
        check();Entry entry = entries.get(token);
        if (entry != null && entry.identity.viewer().equals(viewer)) close(entry, true);
    }
    public void stopOwner(ActionId owner) {
        check();Objects.requireNonNull(owner, "owner");
        for (Entry entry : List.copyOf(entries.values())) if (entry.identity.owner().equals(owner)) close(entry, true);
    }
    /** Hooks/owning service determine whether an actual disconnected epoch can discard pending sends. */
    public void disconnect(UUID viewer) {
        check();for (Entry entry : List.copyOf(entries.values()))
            if (entry.identity.viewer().equals(viewer)) close(entry, true);
    }
    @Override public void close() {check();for (Entry entry : List.copyOf(entries.values())) close(entry, true);}
    /** Includes an error-sink exception, if reporting itself failed; constant-size diagnostic state. */
    public Optional<RuntimeException> lastFailure() {check();return Optional.ofNullable(lastFailure);}

    private Entry match(UUID viewer, long epoch, UUID token) {
        Entry entry = entries.get(token);
        return entry != null && entry.identity.viewer().equals(viewer) && entry.identity.epoch() == epoch ? entry : null;
    }
    private boolean retained(Entry entry) {return entries.get(entry.identity.token()) == entry;}
    private boolean alive(Entry entry, long now) {
        if (!retained(entry)) return false;
        if (now >= entry.deadline()) {close(entry, true);return false;}
        try {if (hooks.valid(entry.identity)) return current(entry)!=null;}
        catch (RuntimeException failure) {fail(entry, failure);return false;}
        close(entry, true);return false;
    }
    /** Refresh the same monotonic clock after external callbacks, without changing deadlines. */
    private Long current(Entry entry){Long now=time();if(now==null||!retained(entry))return null;if(now>=entry.deadline()){close(entry,true);return null;}return now;}
    private boolean renew(Entry entry, long now) {
        Long before=current(entry);if(before==null)return false;now=before;
        long remaining = entry.deadline() - now;
        if (remaining < 50) {close(entry, true);return false;}
        try {
            if (!hooks.renewStorage(entry.identity, (int) Math.min(STORAGE_LEASE_MILLIS, remaining))) {
                close(entry, true);return false;
            }
            Long completed=current(entry);if(completed==null)return false;
            entry.nextRenew = after(now, RENEW_MILLIS, entry.deadline());return true;
        } catch (RuntimeException failure) {fail(entry, failure);return false;}
    }
    private void maintain(Entry entry, long now) {
        Long before=current(entry);if(before==null)return;now=before;
        if (now >= entry.nextRenew && !renew(entry, now)) return;
        Long completed=current(entry);if(completed==null)return;now=completed;
        try {
            if (entry.phase == Phase.RELEASE_SENT) {
                if (!entry.releaseRetried && now - entry.sentAt >= RETRY_MILLIS) {
                    entry.releaseRetried = true;hooks.sendRelease(entry.identity);
                }
                return;
            }
            if (entry.desired == null) return;
            long candidateRevision=entry.desiredRevision;MutableHumanoidAppearance candidate=entry.desired;
            if (!hooks.acceptsAppearance(entry.identity, candidate)) return;
            Long after=time();if(after==null)return;
            if(!retained(entry)||entry.phase!=Phase.RELEASE_ACKED||entry.desiredRevision!=candidateRevision||!Objects.equals(entry.desired,candidate))return;
            if(after>=entry.deadline()){close(entry,true);return;}now=after;
            if (entry.desiredRevision > entry.sentRevision) {
                entry.sentRevision = entry.desiredRevision;entry.appearanceRetried = false;
                entry.appearanceRetryAt = after(now, RETRY_MILLIS, entry.deadline());
                hooks.sendAppearance(entry.identity, entry.sentRevision, entry.desired);
            } else if (entry.appliedRevision < entry.sentRevision && !entry.appearanceRetried
                    && now >= entry.appearanceRetryAt) {
                entry.appearanceRetried = true;
                hooks.sendAppearance(entry.identity, entry.sentRevision, entry.desired);
            }
        } catch (RuntimeException failure) {fail(entry, failure);}
    }
    private static long after(long now, long delay, long deadline) {
        return now + Math.min(delay, deadline - now);
    }
    private Long time() {
        long now;
        try {
            now = clock.getAsLong();
            if (hasTime && now < lastTime) throw new IllegalStateException("Released visual clock moved backwards");
        } catch (RuntimeException failure) {
            // Clear every entry before reporting, even if cleanup/reporting also throws.
            for (Entry entry : List.copyOf(entries.values())) close(entry, true);
            hasTime = false;report(failure);return null;
        }
        hasTime = true;lastTime = now;return now;
    }
    private void fail(Entry entry, RuntimeException failure) {close(entry, true);report(failure);}
    private void close(Entry entry, boolean force) {
        if (!entries.remove(entry.identity.token(), entry)) return;
        cleanup(entry.identity, force);
    }
    private void cleanup(Identity identity, boolean force) {
        RuntimeException failure = null;
        if (force) try {hooks.retireStop(identity);} catch (RuntimeException error) {failure = diagnostic(error);}
        try {hooks.releaseStorage(identity);} catch (RuntimeException error) {
            if (failure == null) failure = diagnostic(error);else failure.addSuppressed(diagnostic(error));
        }
        if (failure != null) report(failure);
    }
    /** Copy bounded diagnostics; never mutate or retain a reusable external throwable graph. */
    private static RuntimeException diagnostic(RuntimeException failure){
        String message=failure.getClass().getName()+": "+failure.getMessage();if(message.length()>1024)message=message.substring(0,1024);
        RuntimeException copy=new IllegalStateException(message);var stack=failure.getStackTrace();copy.setStackTrace(java.util.Arrays.copyOf(stack,Math.min(32,stack.length)));return copy;
    }
    private void report(RuntimeException failure) {
        RuntimeException copy=diagnostic(failure);var suppressed=failure.getSuppressed();if(suppressed.length>0&&suppressed[0] instanceof RuntimeException first)copy.addSuppressed(diagnostic(first));
        lastFailure = copy;
        try {errors.accept(copy);} catch (RuntimeException reporting) {copy.addSuppressed(diagnostic(reporting));}
    }
}
