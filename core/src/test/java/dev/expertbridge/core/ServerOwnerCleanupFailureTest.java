package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.lang.reflect.Field;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import static org.junit.jupiter.api.Assertions.*;

/** In-process transport fault injection against production services. No socket/game runtime. */
class ServerOwnerCleanupFailureTest {
    enum Kind { TOUCH, AVATAR, CAMERA }
    static final ActionId OWNER = new ActionId("test:cleanup"), OTHER = new ActionId("test:other");
    static final Avatars.Support SUPPORT = new Avatars.Support(Avatars.VERSION, EnumSet.allOf(Avatars.Capability.class));
    static final Cameras.Pose POSE = new Cameras.Pose(null, null, 0, 0, 0, 0, 0, 0);
    record Sent(UUID viewer, Object message) {}
    static final class Harness {
        final Kind kind;
        long now;
        boolean failStop, failSet, failRelease, failPrepare, failAsset, failActive, failReporter;
        final List<Sent> attempts = new ArrayList<>();
        final List<RuntimeException> reported = new ArrayList<>();
        final ServerAvatarFreeTouches touch;
        final ServerAvatars avatars;
        final ServerCameras cameras;
        final Object service;
        String hash;
        Harness(Kind kind) {
            this.kind = kind;
            var active = (java.util.function.Predicate<UUID>) v -> { if (failActive) throw new IllegalStateException("predicate"); return true; };
            var errors = (java.util.function.Consumer<RuntimeException>) e -> { reported.add(e); if (failReporter) throw new IllegalArgumentException("reporter"); };
            touch = new ServerAvatarFreeTouches(active, this::send, () -> now, errors, (v,t,a,o,h,r) -> true);
            avatars = new ServerAvatars(active, this::send, () -> now);
            cameras = new ServerCameras(active, this::send, () -> now, errors);
            service = switch (kind) { case TOUCH -> touch; case AVATAR -> avatars; case CAMERA -> cameras; };
            hash = avatars.registerProfile(OWNER, profile("owner"));
        }
        void send(UUID viewer, byte[] bytes) {
            Object wire = Wire.decode(bytes);
            Object message = wire instanceof Wire.FreeTouchData m ? FreeTouchWire.decode(m.payload())
                    : wire instanceof Wire.AvatarData m ? AvatarWire.decode(m.payload())
                    : CameraWire.decode(((Wire.CameraData) wire).payload());
            attempts.add(new Sent(viewer, message)); // Records possibly delivered data BEFORE throwing.
            if (failStop && isStop(message) || failSet && (message instanceof FreeTouchWire.Set || message instanceof AvatarWire.Bind || message instanceof CameraWire.Set)
                    || failRelease && message instanceof FreeTouchWire.Release || failPrepare && message instanceof AvatarWire.Prepare || failAsset && message instanceof AvatarWire.Asset)
                throw new IllegalStateException("transport");
        }
        void negotiate(UUID viewer, long epoch) { negotiate(viewer, epoch, true); }
        void negotiate(UUID viewer, long epoch, boolean extended) {
            switch (kind) {
                case TOUCH -> touch.negotiate(viewer, epoch, extended ? AvatarFreeTouches.VERSION : 1);
                case CAMERA -> cameras.negotiate(viewer, epoch, extended ? 5 : 4);
                case AVATAR -> avatars.negotiate(viewer, epoch, extended ? SUPPORT : new Avatars.Support(Avatars.VERSION, Set.of()));
            }
        }
        void invalid(UUID viewer) {
            switch (kind) {
                case TOUCH -> touch.negotiate(viewer, 1, 0);
                case CAMERA -> cameras.negotiate(viewer, 1, 0);
                case AVATAR -> avatars.negotiate(viewer, 1, Avatars.Support.none());
            }
        }
        boolean supported(UUID viewer) { return switch (kind) { case TOUCH -> touch.supported(viewer); case CAMERA -> cameras.supported(viewer); case AVATAR -> avatars.support(viewer).version() == Avatars.VERSION; }; }
        UUID start(UUID viewer) { return start(viewer, OWNER); }
        UUID start(UUID viewer, ActionId owner) {
            return switch (kind) {
                case TOUCH -> touch.start(viewer, owner, UUID.randomUUID(), ref(viewer), ref(UUID.randomUUID()), true, AvatarFreeTouches.Settings.DEFAULT, AvatarFreeTouches.State.IDLE, 10_000, () -> true);
                case CAMERA -> cameras.start(viewer, owner, POSE, true, 10_000);
                case AVATAR -> avatars.bind(viewer, viewer, owner, hash, 10_000, new Avatars.Placement("minecraft:overworld", 0, 0, 0, 0, 1)).token();
            };
        }
        boolean update(UUID viewer, UUID token) { return switch (kind) { case TOUCH -> touch.update(viewer, token, AvatarFreeTouches.State.IDLE, 1000); case CAMERA -> cameras.update(viewer, token, POSE, true, 1000); case AVATAR -> avatars.renew(viewer, token, 1000); }; }
        void stop(UUID viewer, UUID token) { switch (kind) { case TOUCH -> touch.stop(viewer, token); case CAMERA -> cameras.stop(viewer, token); case AVATAR -> avatars.unbind(viewer, token); } }
        void stopOwner() { switch (kind) { case TOUCH -> touch.stopOwner(OWNER); case CAMERA -> cameras.stopOwner(OWNER); case AVATAR -> avatars.stopOwner(OWNER); } }
        void disconnect(UUID viewer) { switch (kind) { case TOUCH -> touch.disconnect(viewer); case CAMERA -> cameras.disconnect(viewer); case AVATAR -> avatars.disconnect(viewer); } }
        void tick() { switch (kind) { case TOUCH -> touch.tick(); case CAMERA -> cameras.tick(); case AVATAR -> avatars.tick(); } }
        int live() { return map(service, switch (kind) { case TOUCH -> "grants"; case AVATAR -> "bindings"; case CAMERA -> "sessions"; }).size(); }
        int pending() { return ((ExactRetirements) field(service, "retiring")).size(); }
        List<Sent> stops() { return attempts.stream().filter(a -> isStop(a.message)).toList(); }
        void otherProfile() { if (kind == Kind.AVATAR) hash = avatars.registerProfile(OTHER, profile("other")); }
    }
    static Avatars.Profile profile(String name) { return new Avatars.Profile(name, Avatars.Mode.NATIVE_APPEARANCE, Set.of(), List.of(), new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.FIRST_PERSON_VIEW, 1D), Avatars.RootAnchor.CENTER, 0, "", 1)); }
    static AvatarContacts.BindingRef ref(UUID actor) { return new AvatarContacts.BindingRef(UUID.randomUUID(), actor, "a".repeat(64), 1); }
    static Object field(Object object, String name) { try { Field f = object.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(object); } catch (ReflectiveOperationException e) { throw new AssertionError(e); } }
    static Map<?,?> map(Object object, String name) { return (Map<?,?>) field(object, name); }
    static boolean isStop(Object message) { return message instanceof FreeTouchWire.Stop || message instanceof AvatarWire.Stop || message instanceof CameraWire.Stop; }
    static UUID token(Object message) { return switch (message) { case FreeTouchWire.Stop m -> m.token(); case AvatarWire.Stop m -> m.token(); case CameraWire.Stop m -> m.session(); case FreeTouchWire.Set m -> m.grant().token(); case AvatarWire.Bind m -> m.binding().token(); case CameraWire.Set m -> m.session(); default -> throw new AssertionError(message); }; }
    static long epoch(Object message) { return switch (message) { case FreeTouchWire.Stop m -> m.epoch(); case AvatarWire.Stop m -> m.epoch(); case CameraWire.Stop m -> m.epoch(); default -> throw new AssertionError(message); }; }

    @ParameterizedTest @EnumSource(Kind.class)
    void ownerFailureRevokesEveryTargetAndRetainsExactRecovery(Kind kind) {
        Harness h = new Harness(kind); Map<UUID, UUID> tokens = new HashMap<>();
        for (int i=0; i<3; i++) { UUID v=UUID.randomUUID(); h.negotiate(v, 7); tokens.put(v, h.start(v)); }
        h.failStop = true;
        RuntimeException error = assertThrows(RuntimeException.class, h::stopOwner);
        assertEquals("transport", error.getMessage()); assertEquals(2, error.getSuppressed().length);
        assertEquals(0, h.live()); assertEquals(3, h.pending()); assertEquals(3, h.stops().size());
        if (kind == Kind.AVATAR) { assertTrue(map(h.avatars, "profiles").isEmpty()); assertEquals(0, field(h.avatars, "bytes")); }
        h.otherProfile();
        for (UUID v : tokens.keySet()) { assertFalse(h.update(v, tokens.get(v))); assertThrows(IllegalStateException.class, () -> h.start(v, OTHER)); }
        h.stopOwner(); assertEquals(3, h.stops().size(), "repeat owner cleanup must not become a send loop");
        h.failStop = false; h.now = 250; h.tick();
        assertEquals(0, h.pending()); assertEquals(6, h.stops().size());
        for (Sent sent : h.stops()) { assertEquals(tokens.get(sent.viewer), token(sent.message)); assertEquals(7, epoch(sent.message)); }
        for (UUID v : tokens.keySet()) assertNotEquals(tokens.get(v), h.start(v, OTHER));
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void uncertainStartAndUpdateNeverLeaveUnknownAuthority(Kind kind) {
        Harness h = new Harness(kind); UUID v=UUID.randomUUID(); h.negotiate(v, 3);
        h.failSet=h.failStop=true;
        assertThrows(IllegalStateException.class, () -> h.start(v));
        assertEquals(0,h.live()); assertEquals(1,h.pending());
        UUID unknown=token(h.stops().getFirst().message);
        assertFalse(h.update(v,unknown)); assertThrows(IllegalStateException.class, () -> h.start(v));
        h.failSet=h.failStop=false; h.now=250; h.tick();
        UUID current=h.start(v); assertNotEquals(unknown,current);
        h.failSet=h.failStop=true;
        assertThrows(IllegalStateException.class, () -> h.update(v,current));
        assertEquals(0,h.live()); assertEquals(1,h.pending()); assertEquals(current,token(h.stops().getLast().message));
        h.failSet=h.failStop=false; h.now=500; h.tick(); assertEquals(0,h.pending());
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void disconnectClearsAllNegotiationEvenWhenSendFails(Kind kind) {
        Harness h=new Harness(kind); UUID v=UUID.randomUUID();h.negotiate(v,3);UUID old=h.start(v);h.failStop=true;
        assertThrows(IllegalStateException.class,()->h.disconnect(v));
        assertEquals(0,h.live());assertEquals(0,h.pending());assertFalse(h.supported(v));
        h.failStop=false;h.negotiate(v,4);UUID current=h.start(v);h.stop(v,old);assertTrue(h.update(v,current));
        int sent=h.stops().size();h.now=30_000;h.tick();assertEquals(sent+1,h.stops().size(),"only current expired token, no old-epoch retry");
        assertEquals(current,token(h.stops().getLast().message));
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void sameEpochDowngradeAndInvalidNegotiationPreserveQuarantine(Kind kind) {
        Harness h=new Harness(kind);UUID v=UUID.randomUUID();h.negotiate(v,9);UUID old=h.start(v);h.failStop=true;
        assertThrows(IllegalStateException.class,()->h.negotiate(v,9,false));assertEquals(0,h.live());assertEquals(1,h.pending());
        h.negotiate(v,9);assertThrows(IllegalStateException.class,()->h.start(v));assertEquals(1,h.stops().size());
        h.invalid(v);assertFalse(h.supported(v));h.negotiate(v,9);assertEquals(1,h.pending());assertThrows(IllegalStateException.class,()->h.start(v));
        h.failStop=false;h.now=250;h.tick();assertEquals(0,h.pending());UUID current=h.start(v);assertNotEquals(old,current);
        h.failStop=true;assertThrows(IllegalStateException.class,()->h.invalid(v));assertFalse(h.supported(v));assertEquals(0,h.live());assertEquals(1,h.pending());
        h.negotiate(v,10);assertEquals(0,h.pending());h.failStop=false;h.start(v);
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void newEpochInstallsDespiteOldStopFailureWithoutRetryingOldToken(Kind kind) {
        Harness h=new Harness(kind);UUID v=UUID.randomUUID();h.negotiate(v,1);h.start(v);h.failStop=true;
        assertThrows(IllegalStateException.class,()->h.negotiate(v,2));assertTrue(h.supported(v));assertEquals(0,h.pending());
        h.failStop=false;UUID token=h.start(v);h.now=250;h.tick();assertEquals(1,h.stops().size());assertTrue(h.update(v,token));
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void expiryAndThrowingPredicatesCleanAllBeforeThrowingReporter(Kind kind) {
        Harness h=new Harness(kind);for(int i=0;i<3;i++){UUID v=UUID.randomUUID();h.negotiate(v,1);h.start(v);}
        h.failActive=h.failStop=h.failReporter=true;
        RuntimeException failure=assertThrows(RuntimeException.class,h::tick);
        assertEquals("predicate",failure.getMessage());assertEquals(0,h.live());assertEquals(3,h.pending());assertEquals(3,h.stops().size());
        if(kind!=Kind.AVATAR)assertTrue(Arrays.stream(failure.getSuppressed()).anyMatch(e->"reporter".equals(e.getMessage())));
        h.failActive=h.failStop=h.failReporter=false;h.now=250;h.tick();assertEquals(0,h.pending());
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void retriesAreFairRateBoundedAndRecoverAfterLongFailure(Kind kind) {
        Harness h=new Harness(kind);Set<UUID> expected=new HashSet<>();
        for(int i=0;i<80;i++){UUID v=UUID.randomUUID();h.negotiate(v,1);expected.add(h.start(v));}
        h.failStop=true;assertThrows(RuntimeException.class,h::stopOwner);h.now=250;
        if(kind==Kind.AVATAR)assertThrows(RuntimeException.class,h::tick);else h.tick();
        assertEquals(144,h.stops().size());
        if(kind==Kind.AVATAR)assertThrows(RuntimeException.class,h::tick);else h.tick();
        assertEquals(160,h.stops().size()); // The 16 remaining failures aren't starved by the first 64.
        h.tick();assertEquals(160,h.stops().size(),"same-time tick cannot resend immediately");
        for(int i=0;i<20;i++){h.now+=30_000;for(int pass=0;pass<2;pass++){if(kind==Kind.AVATAR)assertThrows(RuntimeException.class,h::tick);else h.tick();}}
        int before=h.stops().size();h.failStop=false;h.now+=30_000;h.tick();h.tick();
        assertEquals(before+80,h.stops().size());assertEquals(0,h.pending());
        assertEquals(expected,new HashSet<>(h.stops().stream().map(s->token(s.message)).toList()));
    }
    @Test void failedReleaseFallsBackToHardStopButSuccessfulReleaseDoesNot() {
        Harness h=new Harness(Kind.TOUCH);UUID v=UUID.randomUUID();h.negotiate(v,7);UUID id=h.start(v);
        h.touch.release(v,id);assertEquals(0,h.live());assertEquals(0,h.pending());assertTrue(h.stops().isEmpty());
        id=h.start(v);UUID failed=id;h.failRelease=h.failStop=true;
        assertThrows(IllegalStateException.class,()->h.touch.release(v,failed));assertEquals(0,h.live());assertEquals(1,h.pending());
        assertFalse(h.touch.update(v,failed,AvatarFreeTouches.State.IDLE,1000));
        h.failStop=false;h.now=250;h.tick();assertEquals(0,h.pending());assertEquals(failed,token(h.stops().getLast().message));
    }
    @Test void avatarOwnerFinalizerClearsProfilesAndBothPreparationMaps() {
        Harness h=new Harness(Kind.AVATAR);UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        for(UUID v:List.of(a,b)){h.negotiate(v,1);assertTrue(h.avatars.prepare(v,OWNER,h.hash));h.start(v);}
        AvatarWire.Prepare p=h.attempts.stream().filter(s->s.viewer.equals(a)&&s.message instanceof AvatarWire.Prepare).map(s->(AvatarWire.Prepare)s.message).findFirst().orElseThrow();
        h.avatars.assetReady(a,new AvatarWire.AssetReady(1,h.hash,p.request()));assertTrue(h.avatars.profileReady(a,OWNER,h.hash));
        h.failStop=true;assertThrows(RuntimeException.class,h::stopOwner);
        assertTrue(map(h.avatars,"profiles").isEmpty());
        for(String field:List.of("preparing","prepared"))for(Object inner:map(h.avatars,field).values())assertTrue(((Map<?,?>)inner).isEmpty());
        h.otherProfile();int count=h.attempts.size();assertFalse(h.avatars.prepare(a,OTHER,h.hash));assertThrows(IllegalStateException.class,()->h.start(a,OTHER));assertEquals(count,h.attempts.size());
    }
    @Test void avatarPrepareAndAssetTransferFailureDoNotStrandPreparationOrRevokeExistingBinding() {
        Harness h=new Harness(Kind.AVATAR);UUID v=UUID.randomUUID();h.negotiate(v,1);UUID old=h.start(v);
        h.failPrepare=true;assertThrows(IllegalStateException.class,()->h.avatars.prepare(v,OWNER,h.hash));assertTrue(map(h.avatars,"preparing").isEmpty());
        h.failPrepare=false;h.failAsset=true;assertThrows(IllegalStateException.class,()->h.start(v));assertEquals(1,h.live());assertEquals(0,h.pending());
        h.failAsset=false;assertTrue(h.update(v,old));assertTrue(h.avatars.prepare(v,OWNER,h.hash));
    }
    @Test void globalReservationBudgetIsNotFreedByFailedOwnerCleanup() {
        Harness h=new Harness(Kind.CAMERA);for(int i=0;i<ExactRetirements.MAX_IDENTITIES;i++){UUID v=UUID.randomUUID();h.negotiate(v,1);h.start(v);}
        h.failStop=true;assertThrows(RuntimeException.class,h::stopOwner);assertEquals(4096,h.pending());
        UUID fresh=UUID.randomUUID();h.negotiate(fresh,1);assertThrows(IllegalStateException.class,()->h.start(fresh));
        int before=h.stops().size();h.failStop=false;h.now=250;h.tick();assertEquals(before+64,h.stops().size());assertEquals(4032,h.pending());assertNotNull(h.start(fresh));
    }
    @ParameterizedTest @EnumSource(Kind.class)
    void freshExpiryCleanupSharesTheSameBoundedTickBudget(Kind kind) {
        Harness h=new Harness(kind);for(int i=0;i<80;i++){UUID v=UUID.randomUUID();h.negotiate(v,1);h.start(v);}
        h.now=10_000;h.tick();assertEquals(0,h.live());assertEquals(64,h.stops().size());assertEquals(16,h.pending());
        h.tick();assertEquals(80,h.stops().size());assertEquals(0,h.pending());
    }
    @ParameterizedTest @EnumSource(value=Kind.class,names={"AVATAR","CAMERA"})
    void replacementStopFailureNeverPublishesNewUnknownBinding(Kind kind) {
        Harness h=new Harness(kind);UUID v=UUID.randomUUID();h.negotiate(v,1);UUID old=h.start(v);h.failStop=true;
        int before=h.attempts.size();assertThrows(IllegalStateException.class,()->h.start(v));assertEquals(0,h.live());assertEquals(1,h.pending());
        assertEquals(old,token(h.stops().getLast().message));
        assertFalse(h.attempts.subList(before,h.attempts.size()).stream().anyMatch(s->s.message instanceof CameraWire.Set||s.message instanceof AvatarWire.Bind));
    }

}
