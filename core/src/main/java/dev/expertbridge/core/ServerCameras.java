package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;

/** Consent/epoch gated session service. Pointer rate capped at 40 events per second. */
public final class ServerCameras implements Cameras {
    private final Thread owner = Thread.currentThread();
    private final Predicate<UUID> active;
    private final BiConsumer<UUID, byte[]> send;
    private final LongSupplier clock;
    private final Consumer<RuntimeException> errors;
    private final ExactRetirements retiring;
    private final Map<UUID, Integer> versions = new HashMap<>();
    private final Map<UUID, Long> epochs = new HashMap<>();
    private final Map<UUID, Session> sessions = new HashMap<>();
    private final Map<UUID, Long> revisions = new HashMap<>();
    private final List<Consumer<Pointer>> listeners = new ArrayList<>();
    private static class Session {
        UUID token = UUID.randomUUID(); ActionId owner;
        long epoch, revision, expires, received, window; int count; boolean capture; Pose lastPose;
    }
    public ServerCameras(Predicate<UUID> active, BiConsumer<UUID, byte[]> send, LongSupplier clock, Consumer<RuntimeException> errors) {
        this.active = Objects.requireNonNull(active); this.send = Objects.requireNonNull(send);
        this.clock = Objects.requireNonNull(clock); this.errors = Objects.requireNonNull(errors);
        retiring = new ExactRetirements(send, clock);
    }
    private void check() { if (Thread.currentThread() != owner) throw new IllegalStateException("Camera service thread"); }
    private static byte[] packet(CameraWire.Message message) { return Wire.encode(new Wire.CameraData(CameraWire.encode(message))); }
    private void emit(UUID viewer, CameraWire.Message message) { send.accept(viewer, packet(message)); }
    public void negotiate(UUID viewer, long epoch, int version) {
        check(); var failures = new ExactRetirements.Failures(); boolean accepted = false;
        try { accepted = active.test(viewer) && epoch > 0 && (version == LEGACY_VERSION || version == CONTROL_VERSION || version == PERSPECTIVE_VERSION || version == NAMEPLATE_VERSION); }
        catch (RuntimeException failure) { failures.add(failure); }
        Long previous = epochs.get(viewer);
        if (!accepted || previous != null && (previous != epoch || versions.getOrDefault(viewer, 0) != version)) {
            try { revokeViewer(viewer, failures); }
            finally { epochs.remove(viewer); versions.remove(viewer); }
        }
        if (accepted) {
            retiring.newEpoch(viewer, epoch);
            epochs.put(viewer, epoch); versions.put(viewer, version);
        }
        failures.throwIfAny();
    }
    public boolean supported(UUID viewer) { check(); return active.test(viewer) && epochs.containsKey(viewer); }
    public boolean controlSupported(UUID viewer) { check(); return supported(viewer) && versions.getOrDefault(viewer, 0) >= CONTROL_VERSION; }
    public boolean perspectiveSupported(UUID viewer){check();return supported(viewer)&&versions.getOrDefault(viewer,0)>=PERSPECTIVE_VERSION;}
    public boolean localLookSupported(UUID viewer){check();return perspectiveSupported(viewer);}
    public boolean nameplateAlignmentSupported(UUID viewer){check();return supported(viewer)&&versions.getOrDefault(viewer,0)>=NAMEPLATE_VERSION;}
    public UUID start(UUID viewer, ActionId owner, Pose pose, boolean capture, int lease) {
        check(); Objects.requireNonNull(owner); validate(pose,lease); validateLocalLook(viewer,pose,capture);
        if (!supported(viewer) || pose.control() != null && !controlSupported(viewer) || pose.perspective()!=Perspective.ALL && !perspectiveSupported(viewer) || pose.localLook()!=null && !localLookSupported(viewer) || pose.nameplateAlignment()!=NameplateAlignment.SCREEN_ALIGNED && !nameplateAlignmentSupported(viewer)) throw new IllegalStateException("Camera unsupported or consent missing");
        retiring.requireAdmission(viewer, sessions.size());
        Session old = sessions.get(viewer);
        if (old != null && !old.owner.equals(owner)) throw new IllegalStateException("Camera owned by another session");
        if (old != null) stop(viewer, old.token);
        Session session = new Session(); session.owner = owner; session.epoch = epochs.get(viewer); session.expires = Math.addExact(clock.getAsLong(),lease); sessions.put(viewer, session);
        // update may fail after transmission. It revokes this otherwise unreturned token.
        try {
            if (!update(viewer, session.token, pose, capture, lease)) throw new IllegalStateException("Camera support changed during start");
        } catch (RuntimeException failure) { failDelivery(viewer, session, failure); }
        return session.token;
    }
    private static void validate(Pose pose,int lease) {
        Objects.requireNonNull(pose); if (lease < 50 || lease > 30000) throw new IllegalArgumentException("Camera lease 50..30000ms");
    }
    private static void validateLocalLook(UUID viewer,Pose pose,boolean capture) {
        if(pose.localLook()!=null&&(capture||!viewer.equals(pose.actor())))throw new IllegalArgumentException("Local look requires own viewer and no pointer transmission");
    }
    private void failDelivery(UUID viewer, Session session, RuntimeException failure) {
        var failures = new ExactRetirements.Failures(); failures.add(failure);
        failures.run(() -> stop(viewer, session.token)); failures.throwIfAny();
    }
    public boolean update(UUID viewer, UUID token, Pose pose, boolean capture, int lease) {
        // Preserve legacy argument validation before lookup and outside the retirement boundary.
        check(); validate(pose,lease); Session session = sessions.get(viewer);
        if (session == null || !session.token.equals(token)) return false;
        try {
            validateLocalLook(viewer,pose,capture);
            if(session.lastPose!=null&&!CameraLocalLookPolicy.same(session.lastPose,pose))throw new IllegalArgumentException("Local look policy changed; start a new camera token");
            if (!supported(viewer) || !Objects.equals(epochs.get(viewer), session.epoch)
                    || pose.control() != null && !controlSupported(viewer) || pose.perspective()!=Perspective.ALL && !perspectiveSupported(viewer) || pose.localLook()!=null && !localLookSupported(viewer) || pose.nameplateAlignment()!=NameplateAlignment.SCREEN_ALIGNED && !nameplateAlignmentSupported(viewer)) {
                stop(viewer, token); return false;
            }
            long now=clock.getAsLong();
            if(sessions.get(viewer)!=session)return false;if(now>=session.expires){stop(viewer,token);return false;}
            session.expires = Math.addExact(now,lease); session.capture = capture; session.lastPose=pose;
            session.revision = Math.addExact(revisions.getOrDefault(viewer, 0L), 1);
            revisions.put(viewer, session.revision);
            emit(viewer, new CameraWire.Set(session.epoch, token, session.revision, pose, capture, lease));
        } catch (RuntimeException failure) { failDelivery(viewer, session, failure); }
        return true;
    }
    public void stop(UUID viewer, UUID token) {
        check(); Session session = sessions.get(viewer);
        if (session == null || !session.token.equals(token)) return;
        sessions.remove(viewer);
        retiring.retire(viewer, session.epoch, token, session.owner, packet(new CameraWire.Stop(session.epoch, token)));
    }
    public void stopOwner(ActionId owner) {
        check(); Objects.requireNonNull(owner); var failures = new ExactRetirements.Failures();
        for (var entry : List.copyOf(sessions.entrySet())) if (entry.getValue().owner.equals(owner)) failures.run(() -> stop(entry.getKey(), entry.getValue().token));
        failures.throwIfAny();
    }
    private void revokeViewer(UUID viewer, ExactRetirements.Failures failures) {
        Session session = sessions.get(viewer);
        if (session != null) failures.run(() -> stop(viewer, session.token));
    }
    /** Actual connection teardown, unlike a same-epoch feature change. */
    public void disconnect(UUID viewer) {
        check(); var failures = new ExactRetirements.Failures();
        try { revokeViewer(viewer, failures); }
        finally { epochs.remove(viewer); versions.remove(viewer); revisions.remove(viewer); retiring.disconnect(viewer); }
        failures.throwIfAny();
    }
    public void tick() {
        check(); long now = clock.getAsLong(); var failures = new ExactRetirements.Failures();
        retiring.deferSends(true);
        try {
            for (var entry : List.copyOf(sessions.entrySet())) {
                boolean valid = false;
                try { valid = now < entry.getValue().expires && active.test(entry.getKey()); }
                catch (RuntimeException failure) { failures.add(failure); }
                if (!valid) failures.run(() -> stop(entry.getKey(), entry.getValue().token));
            }
        } finally { retiring.deferSends(false); }
        retiring.tick(now, failures);
        failures.report(errors);
    }
    public void receive(UUID viewer, CameraWire.Pointer event) {
        check(); Session session = sessions.get(viewer); if (session == null) return;
        long now = clock.getAsLong();
        try {
            if (!supported(viewer) || now >= session.expires) { stop(viewer, session.token); return; }
        } catch (RuntimeException failure) { failDelivery(viewer, session, failure); }
        if (!session.capture || event.epoch() != session.epoch || !session.token.equals(event.session()) || event.sequence() <= session.received) return;
        session.received = event.sequence();
        if (now - session.window >= 1000) { session.window = now; session.count = 0; }
        if (session.count++ >= 40) return;
        var out = new Pointer(viewer, session.token, event.sequence(), event.dx(), event.dy());
        var failures = new ExactRetirements.Failures();
        for (var listener : List.copyOf(listeners)) failures.run(() -> listener.accept(out));
        failures.report(errors);
    }
    public Subscription onPointer(Consumer<Pointer> listener) {
        check(); listeners.add(Objects.requireNonNull(listener)); return () -> { check(); listeners.remove(listener); };
    }
}
