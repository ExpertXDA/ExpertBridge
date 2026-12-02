package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import java.util.function.*;

/** Owned ready profiles + live scene consent. Free input is not an authoritative hit or force. */
public final class ServerAvatarFreeTouches implements AvatarFreeTouches {
    private final Thread thread = Thread.currentThread();
    private final Predicate<UUID> active;
    private final BiConsumer<UUID, byte[]> send;
    private final LongSupplier clock;
    private final Consumer<RuntimeException> errors;
    private final ServerAvatarContacts.OwnedBinding bindings;
    private final ExactRetirements retiring;
    private final FreeTouchReleasedLedger released;
    private final RetainedAvatars retained;
    /** Only existing exact owned target storage; no new binding, asset, camera or input. */
    public interface RetainedAvatars {
        boolean valid(FreeTouchReleasedLedger.Identity identity);
        boolean accepts(FreeTouchReleasedLedger.Identity identity,MutableHumanoidAppearance appearance);
        boolean renew(FreeTouchReleasedLedger.Identity identity,int leaseMillis);
        void unbind(FreeTouchReleasedLedger.Identity identity);
    }

    private static final class Live {
        UUID viewer; long epoch; Grant grant; BooleanSupplier authorized;
        long expires, sequence, window; int count; boolean stopRequested;
    }
    private record Listener(ActionId owner, Consumer<Input> listener) {}
    private final Map<UUID, Integer> versions = new HashMap<>();
    private final Map<UUID, Long> epochs = new HashMap<>();
    private final Map<UUID, Live> grants = new HashMap<>();
    private final List<Listener> listeners = new ArrayList<>();

    public ServerAvatarFreeTouches(Predicate<UUID> active, BiConsumer<UUID, byte[]> send,
            LongSupplier clock, Consumer<RuntimeException> errors, ServerAvatarContacts.OwnedBinding bindings) {
        this(active,send,clock,errors,bindings,null);
    }
    public ServerAvatarFreeTouches(Predicate<UUID> active, BiConsumer<UUID, byte[]> send,
            LongSupplier clock, Consumer<RuntimeException> errors, ServerAvatarContacts.OwnedBinding bindings,RetainedAvatars retained) {
        this.active = Objects.requireNonNull(active); this.send = Objects.requireNonNull(send);
        this.clock = Objects.requireNonNull(clock); this.errors = Objects.requireNonNull(errors);
        this.bindings = Objects.requireNonNull(bindings); retiring = new ExactRetirements(send, clock);
        this.retained=retained;
        released=retained==null?null:new FreeTouchReleasedLedger(clock,new FreeTouchReleasedLedger.Hooks(){
            public boolean valid(FreeTouchReleasedLedger.Identity id){return releaseSupported(id.viewer())&&Objects.equals(epochs.get(id.viewer()),id.epoch())&&retained.valid(id);}
            public boolean acceptsAppearance(FreeTouchReleasedLedger.Identity id,MutableHumanoidAppearance value){return retained.accepts(id,value);}
            public boolean renewStorage(FreeTouchReleasedLedger.Identity id,int lease){return retained.renew(id,lease);}
            public void releaseStorage(FreeTouchReleasedLedger.Identity id){retained.unbind(id);}
            public void sendRelease(FreeTouchReleasedLedger.Identity id){emit(id.viewer(),new FreeTouchWire.Release(id.epoch(),id.token()));}
            public void sendAppearance(FreeTouchReleasedLedger.Identity id,long revision,MutableHumanoidAppearance value){emit(id.viewer(),new FreeTouchWire.TailAppearance(id.epoch(),id.token(),id.scene(),id.owner(),id.target(),revision,value));}
            public void retireStop(FreeTouchReleasedLedger.Identity id){retiring.retire(id.viewer(),id.epoch(),id.token(),id.owner(),packet(new FreeTouchWire.Stop(id.epoch(),id.token())));}
        },errors);
    }
    private void check() { if (Thread.currentThread() != thread) throw new IllegalStateException("Free touch server thread"); }
    private static byte[] packet(FreeTouchWire.Message message) { return Wire.encode(new Wire.FreeTouchData(FreeTouchWire.encode(message))); }
    private void emit(UUID viewer, FreeTouchWire.Message message) { send.accept(viewer, packet(message)); }

    public void negotiate(UUID viewer, long epoch, int version) {
        check(); var failures = new ExactRetirements.Failures(); boolean accepted = false;
        try { accepted = active.test(viewer) && epoch > 0 && version == VERSION; }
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
    public boolean releaseSupported(UUID viewer) { check(); return supported(viewer) && versions.getOrDefault(viewer, 0) >= RELEASE_VERSION; }
    private boolean owned(UUID viewer, ActionId owner, AvatarContacts.BindingRef binding) {
        return bindings.ready(viewer, binding.token(), binding.actor(), owner, binding.hash(), binding.revision());
    }
    private boolean valid(Live live) {
        return supported(live.viewer) && Objects.equals(epochs.get(live.viewer), live.epoch)
                && clock.getAsLong() < live.expires && owned(live.viewer, live.grant.owner(), live.grant.actor())
                && owned(live.viewer, live.grant.owner(), live.grant.target()) && live.authorized.getAsBoolean();
    }
    public UUID start(UUID viewer, ActionId owner, UUID scene, AvatarContacts.BindingRef actor,
            AvatarContacts.BindingRef target, boolean inputEnabled, Settings settings, State state,
            int lease, BooleanSupplier authorized) {
        check(); Objects.requireNonNull(authorized);
        if (inputEnabled && !viewer.equals(actor.actor())) throw new IllegalArgumentException("Free touch input owner");
        retiring.requireAdmission(viewer, grants.size() + (released == null ? 0 : released.size()));
        int count = 0;
        for (Live live : grants.values()) if (live.viewer.equals(viewer)) {
            count++;
            if (inputEnabled && live.grant.inputEnabled() || live.grant.target().actor().equals(target.actor()))
                throw new IllegalStateException("Free touch actor owned");
        }
        if (count >= 16) throw new IllegalStateException("Free touch grant budget");
        Live live = new Live(); live.viewer = viewer;
        live.grant = new Grant(UUID.randomUUID(), scene, owner, actor, target, 1, lease, inputEnabled, settings, state);
        live.authorized = authorized; live.expires = clock.getAsLong() + lease;
        live.epoch = epochs.getOrDefault(viewer, 0L);
        if (!valid(live)) throw new IllegalStateException("Free touch consent or ready profiles missing");
        if(retained!=null&&releaseSupported(viewer)&&!retained.valid(new FreeTouchReleasedLedger.Identity(viewer,live.epoch,live.grant.token(),owner,scene,target)))throw new IllegalStateException("Free touch mutable appearance unsupported");
        grants.put(live.grant.token(), live);
        try { emit(viewer, new FreeTouchWire.Set(live.epoch, live.grant, versions.getOrDefault(viewer, VERSION))); }
        catch (RuntimeException failure) { failDelivery(live, failure); }
        return live.grant.token();
    }
    private void failDelivery(Live live, RuntimeException failure) {
        var failures = new ExactRetirements.Failures(); failures.add(failure);
        failures.run(() -> stop(live.viewer, live.grant.token())); failures.throwIfAny();
    }
    public boolean update(UUID viewer, UUID token, State state, int lease) {
        check(); AvatarContacts.lease(lease); Live live = grants.get(token);
        if (live == null || !live.viewer.equals(viewer) || live.stopRequested) return false;
        try { if (!valid(live)) { stop(viewer, token); return false; } }
        catch (RuntimeException failure) { failDelivery(live, failure); }
        Grant old = live.grant;
        if (state.sequence() < old.state().sequence() || state.sequence() == old.state().sequence() && !state.equals(old.state())) return false;
        // Never roll back a revision after an uncertain external send; retire its exact token.
        live.grant = new Grant(old.token(), old.scene(), old.owner(), old.actor(), old.target(), Math.addExact(old.revision(), 1), lease, old.inputEnabled(), old.settings(), state);
        live.expires = clock.getAsLong() + lease;
        try { emit(viewer, new FreeTouchWire.Set(live.epoch, live.grant, versions.getOrDefault(viewer, VERSION))); }
        catch (RuntimeException failure) { failDelivery(live, failure); }
        return true;
    }
    public void release(UUID viewer, UUID token) {
        check(); Live live = grants.get(token);
        if (live == null || !live.viewer.equals(viewer)) return;
        boolean supported;
        try { supported = releaseSupported(viewer); }
        catch (RuntimeException failure) { failDelivery(live, failure); return; }
        if (!supported) { stop(viewer, token); return; }
        grants.remove(token);
        if(released!=null){if(!released.begin(new FreeTouchReleasedLedger.Identity(viewer,live.epoch,token,live.grant.owner(),live.grant.scene(),live.grant.target())))throw new IllegalStateException("Free touch released storage unavailable");return;}
        try { emit(viewer, new FreeTouchWire.Release(live.epoch, token)); }
        catch (RuntimeException failure) {
            // Release may or may not have arrived. Revoke authority and recover with exact hard Stop.
            var failures = new ExactRetirements.Failures(); failures.add(failure);
            failures.run(() -> retire(live)); failures.throwIfAny();
        }
    }
    private void retire(Live live) {
        retiring.retire(live.viewer, live.epoch, live.grant.token(), live.grant.owner(), packet(new FreeTouchWire.Stop(live.epoch, live.grant.token())));
    }
    public void stop(UUID viewer, UUID token) {
        check(); Live live = grants.get(token);
        if (live == null || !live.viewer.equals(viewer)) {if(released!=null)released.stop(viewer,token);return;}
        grants.remove(token); retire(live);
    }
    public void stopOwner(ActionId owner) {
        check(); Objects.requireNonNull(owner); var failures = new ExactRetirements.Failures();
        for (Live live : List.copyOf(grants.values())) if (live.grant.owner().equals(owner)) failures.run(() -> stop(live.viewer, live.grant.token()));
        if(released!=null)failures.run(()->released.stopOwner(owner));
        failures.throwIfAny();
    }
    private void revokeViewer(UUID viewer, ExactRetirements.Failures failures) {
        if(released!=null)failures.run(()->released.disconnect(viewer));
        for (Live live : List.copyOf(grants.values())) if (live.viewer.equals(viewer)) failures.run(() -> stop(viewer, live.grant.token()));
    }
    /** Actual connection teardown. Capability renegotiation deliberately does not discard pending Stops. */
    public void disconnect(UUID viewer) {
        check(); var failures = new ExactRetirements.Failures();
        try { revokeViewer(viewer, failures); }
        finally { epochs.remove(viewer); versions.remove(viewer); retiring.disconnect(viewer); }
        failures.throwIfAny();
    }
    public void tick() {
        check(); long now = clock.getAsLong(); var failures = new ExactRetirements.Failures();
        retiring.deferSends(true);
        try {
            if(released!=null)failures.run(released::tick);
            for (Live live : List.copyOf(grants.values())) {
                boolean valid = false;
                try { valid = valid(live); } catch (RuntimeException failure) { failures.add(failure); }
                if (!valid) failures.run(() -> stop(live.viewer, live.grant.token()));
            }
        } finally { retiring.deferSends(false); }
        retiring.tick(now, failures);
        failures.report(errors);
    }
    public void receive(UUID viewer, FreeTouchWire.Input packet) {
        check(); Live live = grants.get(packet.token());
        if (live == null || !live.viewer.equals(viewer) || live.stopRequested) return;
        boolean withdrawal = packet.kind() == Kind.STOP;
        if (withdrawal) {
            if (packet.value() != 0 || versions.getOrDefault(viewer, 0) < RELEASE_VERSION
                    || !live.grant.actor().actor().equals(viewer) && !live.grant.target().actor().equals(viewer)) return;
        } else if (!live.grant.inputEnabled() || !live.grant.actor().actor().equals(viewer)) return;
        try { if (!valid(live)) { stop(viewer, packet.token()); return; } }
        catch (RuntimeException failure) { failDelivery(live, failure); }
        if (packet.epoch() != live.epoch || packet.sequence() <= live.sequence) return;
        live.sequence = packet.sequence(); long now = clock.getAsLong();
        if (now - live.window >= 1000) { live.window = now; live.count = 0; }
        // Consent withdrawal is not an ordinary motion event and cannot be rate-dropped.
        // Freeze further input/renewals before callbacks, while preserving release/stop for its owner.
        if (withdrawal) live.stopRequested = true;
        else if (live.count++ >= 40) return;
        Grant grant = live.grant;
        Input event = new Input(viewer, packet.token(), grant.scene(), grant.owner(), packet.sequence(), packet.kind(), packet.value());
        var failures = new ExactRetirements.Failures();
        for (Listener listener : List.copyOf(listeners)) if (listener.owner().equals(grant.owner())) failures.run(() -> listener.listener().accept(event));
        failures.report(errors);
    }
    private FreeTouchReleasedLedger.Status tail(UUID viewer,ActionId owner,UUID scene,UUID token){
        if(released==null||!releaseSupported(viewer))return null;
        var status=released.get(viewer,epochs.getOrDefault(viewer,0L),token).orElse(null);
        return status!=null&&status.identity().owner().equals(owner)&&status.identity().scene().equals(scene)?status:null;
    }
    public TailState tailState(UUID viewer,ActionId owner,UUID scene,UUID token){check();var status=tail(viewer,owner,scene,token);return status==null?TailState.NONE:status.phase()==FreeTouchReleasedLedger.Phase.RELEASE_SENT?TailState.RELEASE_SENT:TailState.RELEASED;}
    public boolean invalidateTailAppearance(UUID viewer,ActionId owner,UUID scene,UUID token,long revision){check();var status=tail(viewer,owner,scene,token);return status!=null&&released.invalidateAppearance(status.identity(),revision);}
    public boolean updateTailAppearance(UUID viewer,ActionId owner,UUID scene,UUID token,long revision,MutableHumanoidAppearance appearance){check();var status=tail(viewer,owner,scene,token);return status!=null&&status.phase()==FreeTouchReleasedLedger.Phase.RELEASE_ACKED&&released.desired(status.identity(),revision,appearance);}
    public void acknowledge(UUID viewer,FreeTouchWire.VisualAck ack){check();if(released==null||!releaseSupported(viewer)||!Objects.equals(epochs.get(viewer),ack.epoch()))return;switch(ack.phase()){
        case RELEASED->released.ackReleased(viewer,ack.epoch(),ack.token());case APPLIED->released.ackApplied(viewer,ack.epoch(),ack.token(),ack.revision());case RETIRED->released.retired(viewer,ack.epoch(),ack.token());
    }}
    public Subscription onInput(ActionId owner, Consumer<Input> consumer) {
        check(); Listener listener = new Listener(Objects.requireNonNull(owner), Objects.requireNonNull(consumer)); listeners.add(listener);
        return () -> { check(); listeners.remove(listener); };
    }
}
