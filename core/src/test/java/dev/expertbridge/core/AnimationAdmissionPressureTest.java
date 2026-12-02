package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pure service/codec checks: no game, graphics, network or original mod execution. */
class AnimationAdmissionPressureTest {
    static Clip scalarClip(String owner) {
        var tracks = new ArrayList<ScalarTrack>();
        for (String bone : new TreeSet<>(AvatarRigSchema.BONES))
            for (String channel : new TreeSet<>(AvatarRigSchema.CHANNELS)) {
                String name = "bone." + bone + "." + channel;
                tracks.add(new ScalarTrack(name, AvatarRigSchema.unit(name), CurveInterpolation.STEP, List.of(new ScalarKey(0, 0))));
            }
        for (String name : List.of("x", "y", "z", "yaw", "groundOffset", "leadPlayer")) {
            String target = "root-motion." + name;
            tracks.add(new ScalarTrack(target, AvatarRigSchema.unit(target), CurveInterpolation.STEP, List.of(new ScalarKey(0, 0))));
        }
        return new Clip(new ActionId(owner + ":scalar"), AvatarRigSchema.rig(), 240000,
                List.of(), List.of(), tracks, 0, 240000, null, true);
    }
    static Clip heavy(String id) {
        var keys = new ArrayList<Key>();
        for (int i = 0; i < MAX_KEYS; i++) keys.add(new Key(i, Transform.rotate(Quaternion.IDENTITY)));
        return new Clip(new ActionId(id), HUMANOID, MAX_KEYS,
                List.of(new Track("head", Interpolation.LINEAR, keys)));
    }
    static Layer layer(String name, int fade) { return new Layer(name, 0, Blend.REPLACE_REST, 1, Map.of(), 0, fade); }
    static final Playback PLAYBACK = new Playback(Loop.HOLD, 1, 1, 0, false, Clock.SERVER_TICKS);

    static final class Harness {
        final AtomicLong now = new AtomicLong(1000);
        final Map<UUID, Map<UUID, Binding>> bindings = new HashMap<>();
        final Map<UUID, List<Message>> output = new HashMap<>();
        final List<Lifecycle> events = new ArrayList<>();
        final ServerAnimations server = new ServerAnimations(now::get,
                (viewer, bytes) -> output.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(
                        AnimationWire.decode(((Wire.AnimationData) Wire.decode(bytes)).bytes())),
                actor -> new ServerAnimations.Tracked(Kind.PLAYER, new TargetProvider() {
                    public boolean alive() { return true; }
                    public Map<UUID, Binding> viewers() { return bindings.getOrDefault(actor, Map.of()); }
                }), ignored -> true, error -> { throw error; });
        final Owner owner = server.owner("test");
        final Clip clip = scalarClip("test");
        Harness() { server.avatarAdmission((o, a, v) -> true); owner.registerClip(clip); owner.onLifecycle(events::add); assertEquals(3900, clip.scalarOperations()); }
        UUID viewer() { UUID id = UUID.randomUUID(); server.negotiate(id, 1); return id; }
        Target target(UUID viewer) { UUID actor = UUID.randomUUID(); bind(actor, viewer); return owner.track(actor); }
        void bind(UUID actor, UUID viewer) { bindings.put(actor, Map.of(viewer, new Binding("test:world_" + viewer.toString().replace("-", ""), actor.hashCode() & 0x7fffffff, actor))); }
        Playing play(UUID viewer, int fade) { return owner.play(target(viewer), layer("base", fade), clip.id(), PLAYBACK); }
        void settle() {
            for (int i = 0; i < 3; i++) {
                now.addAndGet(50); server.tick();
                for (var e : output.entrySet()) for (Message msg : List.copyOf(e.getValue()))
                    if (msg instanceof Chunk c) server.assetReady(e.getKey(), c.hash());
            }
        }
        long plays(UUID viewer) { return output.getOrDefault(viewer, List.of()).stream().filter(Play.class::isInstance).count(); }
    }

    @Test void seventeenSamplesReallyExceedOneSharedFrameEvaluationContext() {
        Clip clip = scalarClip("test");
        var budget = new AnimationExpressions.Budget(MAX_ACTIVE_SCALAR_OPS);
        for (int i = 0; i < 16; i++) AnimationMath.sampleScalars(clip, 100, budget);
        assertThrows(IllegalArgumentException.class, () -> AnimationMath.sampleScalars(clip, 100, budget));
        for (int i = 0; i < 17; i++) assertDoesNotThrow(() ->
                AnimationMath.sampleScalars(clip, 100, new AnimationExpressions.Budget(MAX_ACTIVE_SCALAR_OPS)));
    }

    @Test void seventeenIndependentWorldsAndAudiencesDoNotShareAnEvaluationBudget() {
        var h = new Harness(); var viewers = new ArrayList<UUID>();
        for (int i = 0; i < 17; i++) { UUID v = h.viewer(); viewers.add(v); Target target = h.target(v); h.owner.playTo(target, layer("private", 0), h.clip.id(), PLAYBACK, v::equals); }
        h.settle();
        for (UUID viewer : viewers) assertEquals(1, h.plays(viewer));
        assertEquals(17, h.server.diagnostics().get("layers")); h.server.shutdown();
    }
    @Test void aSingleViewersSeventeenthRoleIsRejectedAtomicallyAcrossOwners() {
        var h = new Harness(); UUID viewer = h.viewer();
        for (int i = 0; i < 16; i++) h.play(viewer, 0);
        Owner other = h.server.owner("other"); Clip clip = scalarClip("other"); other.registerClip(clip);
        Target target = other.track(h.target(viewer).id());
        var failure = assertThrows(AnimationCapacityException.class, () -> other.play(target, layer("extra", 0), clip.id(), PLAYBACK));
        assertEquals(AnimationCapacityException.Resource.VIEWER_SCALAR_OPERATIONS, failure.resource());
        assertEquals(66300, failure.requested()); assertEquals(16, h.server.diagnostics().get("layers"));
        h.settle(); assertEquals(16, h.plays(viewer)); h.server.shutdown();
    }
    @Test void changedAudienceRejectsOnlyThatViewerAndRetriesAfterCapacityIsReleased() {
        var h = new Harness(); UUID full = h.viewer(), independent = h.viewer(); var active = new ArrayList<Playing>();
        for (int i = 0; i < 16; i++) active.add(h.play(full, 0));
        boolean[] allowed = {false}; Target target = h.target(full);
        Playing late = h.owner.playTo(target, layer("late", 0), h.clip.id(), PLAYBACK, ignored -> allowed[0]);
        h.settle(); assertEquals(16, h.plays(full)); allowed[0] = true; h.settle();
        assertEquals(16, h.plays(full)); assertTrue(late.active());
        assertEquals(1, h.events.stream().filter(DeliveryRejected.class::isInstance).count());
        assertDoesNotThrow(() -> h.play(independent, 0)); h.settle(); assertEquals(1, h.plays(independent));
        active.getFirst().close(); h.settle(); assertEquals(17, h.plays(full)); h.server.shutdown();
    }
    @Test void fadeOutWorkStaysReservedUntilTheClientStopsSampling() {
        var h = new Harness(); UUID viewer = h.viewer(); var roles = new ArrayList<Playing>();
        for (int i = 0; i < 16; i++) roles.add(h.play(viewer, 500)); h.settle();
        roles.getFirst().close();
        assertThrows(AnimationCapacityException.class, () -> h.play(viewer, 0));
        assertDoesNotThrow(() -> h.play(h.viewer(), 0));
        h.now.addAndGet(501); assertDoesNotThrow(() -> h.play(viewer, 0)); h.server.shutdown();
    }
    @Test void requiredScenePreflightIsAtomic() {
        var h = new Harness(); UUID viewer = h.viewer();
        for (int i = 0; i < 15; i++) h.play(viewer, 0);
        Target a = h.target(viewer), b = h.target(viewer);
        assertThrows(AnimationCapacityException.class, () -> h.owner.playScene(
                List.of(new Role("a", a, layer("a", 0), h.clip.id(), PLAYBACK), new Role("b", b, layer("b", 0), h.clip.id(), PLAYBACK)),
                SceneStop.ALL_ON_PARTICIPANT_END, Set.of(a.id(), b.id()), Set.of(viewer)));
        assertEquals(15, h.server.diagnostics().get("layers")); assertTrue(h.events.stream().noneMatch(SceneEvent.class::isInstance)); h.server.shutdown();
    }
    @Test void aRequiredViewerReturningIntoAnOverloadedContextFailsSceneExplicitly() {
        var h = new Harness(); UUID required = h.viewer(); Target a = h.target(required), b = h.target(required);
        Scene scene = h.owner.playScene(List.of(new Role("a", a, layer("a", 0), h.clip.id(), PLAYBACK), new Role("b", b, layer("b", 0), h.clip.id(), PLAYBACK)),
                SceneStop.ALL_ON_PARTICIPANT_END, Set.of(a.id(), b.id()), Set.of(required));
        h.settle(); assertEquals(SceneState.RUNNING, scene.state());
        h.bindings.put(a.id(), Map.of()); h.bindings.put(b.id(), Map.of()); h.settle();
        for (int i = 0; i < 16; i++) h.play(required, 0); h.settle();
        h.bind(a.id(), required); h.bind(b.id(), required); h.settle();
        assertEquals(SceneState.RENDER_BUDGET_EXCEEDED, scene.state()); assertFalse(scene.active());
        assertTrue(h.events.stream().anyMatch(e -> e instanceof DeliveryRejected r && r.viewer().equals(required)));
        assertEquals(16, h.server.diagnostics().get("layers")); h.server.shutdown();
    }
    @Test void optionalLateViewerOverloadDoesNotStopRequiredParticipants() {
        var h = new Harness(); UUID required = h.viewer(), full = h.viewer();
        Target a = h.target(required), b = h.target(required);
        Scene scene = h.owner.playScene(List.of(new Role("a", a, layer("a", 0), h.clip.id(), PLAYBACK), new Role("b", b, layer("b", 0), h.clip.id(), PLAYBACK)),
                SceneStop.ALL_ON_PARTICIPANT_END, Set.of(a.id(), b.id()), Set.of(required));
        for (int i = 0; i < 16; i++) h.play(full, 0);
        h.settle();
        for (Target t : List.of(a, b)) {
            var expanded = new HashMap<>(h.bindings.get(t.id()));
            expanded.put(full, new Binding("test:overworld", t.id().hashCode() & 0x7fffffff, t.id()));
            h.bindings.put(t.id(), expanded);
        }
        h.settle();
        assertEquals(SceneState.RUNNING, scene.state()); assertEquals(16, h.plays(full));
        assertEquals(2, h.events.stream().filter(DeliveryRejected.class::isInstance).count());
        assertEquals(2, h.server.diagnostics().get("rejectedViewerDeliveries")); h.server.shutdown();
    }
    @Test void newlyExposedLoadCanExplicitlyFailAStillPreparingRequiredScene() {
        var h = new Harness(); UUID required = h.viewer(); Target a = h.target(required), b = h.target(required);
        h.bindings.put(a.id(), Map.of()); h.bindings.put(b.id(), Map.of());
        Scene scene = h.owner.playScene(List.of(new Role("a", a, layer("a", 0), h.clip.id(), PLAYBACK), new Role("b", b, layer("b", 0), h.clip.id(), PLAYBACK)),
                SceneStop.ALL_ON_PARTICIPANT_END, Set.of(a.id(), b.id()), Set.of(required));
        var others = new ArrayList<Target>();
        for (int i = 0; i < 16; i++) {
            Target t = h.target(h.viewer()); others.add(t); h.owner.play(t, layer("base", 0), h.clip.id(), PLAYBACK);
        }
        h.settle(); assertEquals(SceneState.PREPARING, scene.state());
        for (Target other : others) h.bind(other.id(), required);
        h.settle(); assertEquals(16, h.plays(required));
        h.bind(a.id(), required); h.bind(b.id(), required); h.settle();
        assertEquals(SceneState.RENDER_BUDGET_EXCEEDED, scene.state()); h.server.shutdown();
    }
    @Test void pausedLayersStillReserveWorkAndClosedEpochReleasesFadeReservations() {
        var h = new Harness(); UUID viewer = h.viewer(); var roles = new ArrayList<Playing>();
        for (int i = 0; i < 16; i++) { var role = h.play(viewer, 1000); role.pause(); roles.add(role); }
        h.settle(); assertThrows(AnimationCapacityException.class, () -> h.play(viewer, 0));
        roles.forEach(Playing::close); h.server.disconnect(viewer); h.server.negotiate(viewer, 2);
        for (int i = 0; i < 16; i++) assertDoesNotThrow(() -> h.play(viewer, 0)); h.server.shutdown();
    }
    @Test void countPressureIsTypedAndReplacementDoesNotConsumeAnotherRegistration() {
        var h = new Harness(); h.owner.releaseClip(h.clip.id());
        Clip base = new Clip(new ActionId("test:count0"), HUMANOID, 1, List.of(new Track("head", Interpolation.STEP, List.of(new Key(0, Transform.rotate(Quaternion.IDENTITY))))));
        for (int i = 0; i < MAX_CLIPS; i++) h.owner.registerClip(new Clip(new ActionId("test:count" + i), base.rig(), 1, base.tracks()));
        var capacity = assertThrows(AnimationCapacityException.class, () -> h.owner.registerClip(new Clip(new ActionId("test:overflow"), base.rig(), 1, base.tracks())));
        assertEquals(AnimationCapacityException.Resource.REGISTERED_CLIPS, capacity.resource());
        assertDoesNotThrow(() -> h.owner.replaceClip(base)); assertEquals(MAX_CLIPS, h.server.diagnostics().get("registeredClips")); h.server.shutdown();
    }
    @Test void replacedOrReleasedTransferVersionsRemainChargedUntilThePinEnds() {
        var h = new Harness(); UUID viewer = h.viewer(); Clip first = heavy("test:transfer-version"); h.owner.registerClip(first);
        h.server.tick(); h.owner.prepareClip(viewer, first.id());
        long before = h.server.diagnostics().get("decodedClipBytes");
        Clip replacement = new Clip(first.id(), first.rig(), first.durationMs() + 1, first.tracks());
        h.owner.replaceClip(replacement);
        assertEquals(before + replacement.estimatedDecodedBytes(), h.server.diagnostics().get("decodedClipBytes"));
        h.owner.releaseClip(replacement.id()); assertEquals(before, h.server.diagnostics().get("decodedClipBytes"));
        h.server.disconnect(viewer); assertEquals(h.clip.estimatedDecodedBytes(), h.server.diagnostics().get("decodedClipBytes")); h.server.shutdown();
    }

    @Test void batchPressureDoesNotLeakTheFirstRoleAndInvalidSecondRoleIsNotPressure() {
        var h = new Harness(); h.owner.releaseClip(h.clip.id());
        Clip template = heavy("test:heavy0");
        int existing = (int) (MAX_CACHED_DECODED_BYTES / template.estimatedDecodedBytes()) - 1;
        for (int i = 0; i < existing; i++) h.owner.registerClip(new Clip(new ActionId("test:heavy" + i), template.rig(), template.durationMs(), template.tracks()));
        Clip first = new Clip(new ActionId("test:first"), template.rig(), template.durationMs(), template.tracks());
        Clip second = new Clip(new ActionId("test:second"), template.rig(), template.durationMs(), template.tracks());
        var pressure = assertThrows(AnimationCapacityException.class, () -> h.owner.registerClips(List.of(first, second)));
        assertEquals(AnimationCapacityException.Resource.DECODED_BYTES, pressure.resource());
        assertEquals(existing, h.server.diagnostics().get("registeredClips")); assertTrue(h.server.validateAsset(first.id()).isEmpty());
        Clip invalid = new Clip(new ActionId("foreign:second"), template.rig(), template.durationMs(), template.tracks());
        assertThrows(IllegalArgumentException.class, () -> h.owner.registerClips(List.of(first, invalid)));
        assertEquals(existing, h.server.diagnostics().get("registeredClips"));
        assertTrue(h.owner.releaseClipsIfUnused(Set.of(template.id())));
        h.owner.registerClips(List.of(first, second)); assertEquals(existing + 1, h.server.diagnostics().get("registeredClips")); h.server.shutdown();
    }
    @Test void atomicIdleReleasePreservesPlayingPreparingAndPartialTransferPins() {
        var h = new Harness(); UUID viewer = h.viewer(); Target a = h.target(viewer), b = h.target(viewer);
        Clip second = new Clip(new ActionId("test:second"), h.clip.rig(), h.clip.durationMs(), h.clip.tracks(), h.clip.markers(), h.clip.scalarTracks(), 0, h.clip.durationMs(), null, true);
        h.owner.registerClip(second);
        Scene preparing = h.owner.playScene(List.of(new Role("a", a, layer("a", 0), h.clip.id(), PLAYBACK), new Role("b", b, layer("b", 0), second.id(), PLAYBACK)),
                SceneStop.ALL_ON_PARTICIPANT_END, Set.of(a.id(), b.id()), Set.of(viewer));
        assertEquals(SceneState.PREPARING, preparing.state());
        assertFalse(h.owner.releaseClipsIfUnused(Set.of(h.clip.id(), second.id())));
        assertTrue(h.server.validateAsset(h.clip.id()).isPresent()); assertTrue(h.server.validateAsset(second.id()).isPresent());
        preparing.close(); assertTrue(h.owner.releaseClipsIfUnused(Set.of(h.clip.id(), second.id())));
        Clip heavy = heavy("test:transfer"); h.owner.registerClip(heavy);
        h.server.tick(); assertFalse(h.owner.prepareClip(viewer, heavy.id()));
        assertFalse(h.owner.releaseClipsIfUnused(Set.of(heavy.id())));
        for (int i = 0; i < 20; i++) { h.server.tick(); h.owner.prepareClip(viewer, heavy.id()); }
        assertTrue(h.owner.releaseClipsIfUnused(Set.of(heavy.id()))); h.server.shutdown();
    }
}
