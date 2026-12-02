package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.AnimationMapping;
import dev.expertbridge.api.Animations;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class AnimationTest {
    private static final Layer LAYER = Layer.additive("demo");
    private static final ActionId WAVE = new ActionId("demo:wave");
    private static final Transform ARM = Transform.rotate(Quaternion.axisAngle(1, 0, 0, 1));

    @Test void numericAndHierarchyLimits() {
        assertThrows(IllegalArgumentException.class, () -> new Quaternion(0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Animations.Vector(Float.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Animations.Vector(Float.POSITIVE_INFINITY, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new Quaternion(1, Float.NEGATIVE_INFINITY, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new Transform(null, null, new Animations.Vector(5,1,1), null, null));
        assertThrows(IllegalArgumentException.class, () -> new Transform(null, null, new Animations.Vector(0,1,1), null, null));
        assertThrows(IllegalArgumentException.class, () -> new Rig(new ActionId("demo:bad"), 1,
            List.of(new Bone("child", "missing", ARM, Set.of(Channel.ROTATION)))));
        var channels = Set.of(Channel.ROTATION);
        assertThrows(IllegalArgumentException.class, () -> new Rig(new ActionId("demo:cycle"), 1,
            List.of(new Bone("a", "b", ARM, channels), new Bone("b", "a", ARM, channels))));
        assertThrows(IllegalArgumentException.class, () -> new Rig(new ActionId("demo:duplicate"), 1,
            List.of(new Bone("a", null, ARM, channels), new Bone("a", null, ARM, channels))));
        assertThrows(IllegalArgumentException.class, () -> Animations.WOLF.validate(Map.of("tail", new Transform(null, null, null, null, .3f))));
        assertThrows(IllegalArgumentException.class, () -> Animations.HUMANOID.validate(Map.of("head", new Transform(null, null, null, false, null))));
    }

    @Test void deltaClearsOnlyNamedChannelsAndQuaternionTakesShortestPath() {
        var values = Map.of("right_arm", new Transform(null, ARM.rotation(), null, null, .7f));
        var clear = Map.of("right_arm", Set.of(Channel.ROTATION));
        var result = AnimationMath.apply(values, new PoseFrame(2,1,Map.of(),clear)).get("right_arm");
        assertNull(result.rotation());
        assertEquals(.7f, result.bend());
        var a = ARM.rotation();
        var opposite = new Quaternion(-a.x(),-a.y(),-a.z(),-a.w());
        assertEquals(a, AnimationMath.slerp(a, opposite, .5f));
    }

    @Test void streamInterpolatesSharedChannelsWithoutTakingOwnershipBeforeTheSnapshot() {
        var before = Map.of("right_arm", new Transform(null, ARM.rotation(), null, null, .2f));
        var after = Map.of("right_arm", new Transform(null, null, null, null, 1f), "head", ARM);
        var middle = AnimationMath.interpolate(before, after, .5f);
        assertEquals(ARM.rotation(), middle.get("right_arm").rotation());
        assertEquals(.6f, middle.get("right_arm").bend(), 1e-6);
        assertFalse(middle.containsKey("head"));
        assertEquals(after, AnimationMath.interpolate(before, after, 1));
    }

    @Test void stopDuringFadeInNeverRaisesTheLayerWeightAgain() {
        var layer = new Layer("crossfade", 10, Blend.REPLACE_REST, 1, Map.of(), 400, 200);
        assertEquals(.25f, AnimationMath.layerWeight(layer, 100, 0, 100, 200));
        assertEquals(.1875f, AnimationMath.layerWeight(layer, 150, 0, 100, 200));
        assertEquals(.125f, AnimationMath.layerWeight(layer, 200, 0, 100, 200));
        assertEquals(0, AnimationMath.layerWeight(layer, 300, 0, 100, 200));
    }

    @Test void additiveRotationUsesBaseThenLocalDeltaAndMirrorSwapsHands() {
        var pitch = Quaternion.axisAngle(1, 0, 0, (float)Math.PI/2);
        var yaw = Quaternion.axisAngle(0, 1, 0, (float)Math.PI/2);
        var composed = AnimationMath.compose(Transform.rotate(pitch), Transform.rotate(yaw), 1, Blend.ADDITIVE).rotation();
        assertEquals(.5f, composed.x(), 1e-6);
        assertEquals(.5f, composed.y(), 1e-6);
        assertEquals(.5f, composed.z(), 1e-6);
        assertEquals(.5f, composed.w(), 1e-6);
        var transform = new Transform(new Animations.Vector(.25f, .5f, -.75f), composed,
            new Animations.Vector(1, 2, 3), null, .5f);
        var clip = new Clip(WAVE, Animations.HUMANOID, 500, List.of(
            new Track("right_arm", Interpolation.STEP, List.of(new Key(0, transform)))));
        var mirrored = AnimationMath.sample(clip, 0, true);
        assertEquals(Set.of("left_arm"), mirrored.keySet());
        var left = mirrored.get("left_arm");
        assertEquals(new Animations.Vector(-.25f, .5f, -.75f), left.translation());
        assertEquals(new Quaternion(composed.x(), -composed.y(), -composed.z(), composed.w()), left.rotation());
        assertEquals(transform.scale(), left.scale());
        assertEquals(transform.bend(), left.bend());
    }

    @Test void explicitSpinKeepsDirectionThroughOneHundredLoopsWithoutDrift() {
        var keys = new ArrayList<Key>();
        for (int i=0; i<=4; i++)
            keys.add(new Key(i*100, Transform.rotate(Quaternion.axisAngle(0, 0, 1, (float)(i*Math.PI/2)))));
        var clip = new Clip(WAVE, Animations.HUMANOID, 400,
            List.of(new Track("right_arm", Interpolation.LINEAR, keys)),
            List.of(new Marker("beat", 50, MarkerEffect.CHIME)));
        var events = new ArrayList<String>();
        for (int i=0; i<100; i++) {
            double time = 400*i;
            AnimationMath.crossedMarkers(clip, Loop.LOOP, 100, time, time+399, mark -> events.add(mark.id()));
            var middle = AnimationMath.sample(clip, AnimationMath.phase(clip, Loop.LOOP, 100, time+250), false);
            Quaternion q = middle.get("right_arm").rotation();
            assertEquals(Math.sin(5*Math.PI/8), q.z(), 1e-6);
            assertEquals(Math.cos(5*Math.PI/8), q.w(), 1e-6);
            var seam = AnimationMath.sample(clip, AnimationMath.phase(clip, Loop.LOOP, 100, time+399.99), false);
            assertEquals(1, Math.abs(seam.get("right_arm").rotation().w()), 1e-6);
        }
        assertEquals(100, events.size());
        assertEquals(400, AnimationMath.phase(clip, Loop.HOLD, 1, 5000));
    }

    @Test void authoredRotationCanContinuePastOneRevolution() {
        var keys = new ArrayList<Key>();
        for (int i=0; i<=5; i++)
            keys.add(new Key(i*100, Transform.rotate(Quaternion.axisAngle(0, 0, 1, (float)(i*Math.PI/2)))));
        var clip = new Clip(WAVE, Animations.HUMANOID, 500, List.of(new Track("right_arm", Interpolation.LINEAR, keys)));
        var q = AnimationMath.sample(clip, 450, false).get("right_arm").rotation();
        assertEquals(Math.sin(9*Math.PI/8), q.z(), 1e-6);
        assertEquals(Math.cos(9*Math.PI/8), q.w(), 1e-6);
    }

    @Test void publicationRatesCoalesceAndStopBypassesPoseThrottle() {
        var rig = new Fixture();
        rig.service.negotiate(rig.viewer, 21);
        var stream = rig.owner.openStream(rig.target, LAYER);
        int revision = 0;
        for (int rate : List.of(20, 200)) {
            rig.messages.clear();
            for (int i=0; i<rate; i++) {
                assertTrue(stream.publish(PoseFrame.full(++revision, Map.of("right_arm", ARM))));
                rig.service.tick();
                rig.clock.addAndGet(1000/rate);
            }
            assertEquals(20, rig.messages.stream().filter(Pose.class::isInstance).count());
        }
        stream.close();
        assertInstanceOf(Stop.class, rig.messages.getLast());
    }

    @Test void heldItemStreamRequiresNewNegotiationWithoutBreakingLegacyLayers() {
        var fixture = new Fixture();
        fixture.service.negotiate(fixture.viewer, 25, Animations.MIN_SCHEMA);
        assertFalse(fixture.service.capabilities(fixture.viewer).contains(Capability.HELD_ITEM_SOCKETS));
        var base = fixture.owner.openStream(fixture.target, LAYER);
        var mask = Map.of("right_item", Set.of(Channel.ROTATION));
        var wrist = new Layer("wrist", 5, Blend.REPLACE_REST, 1, mask, 0, 0);
        assertThrows(IllegalArgumentException.class, () -> fixture.owner.openStream(fixture.target, wrist));
        var held = fixture.owner.openStream(fixture.target, wrist, Animations.HUMANOID_HELD_ITEMS);
        assertThrows(IllegalArgumentException.class, () -> base.publish(PoseFrame.full(1, Map.of("right_item", ARM))));
        assertTrue(base.publish(PoseFrame.full(1, Map.of("right_arm", ARM))));
        assertTrue(held.publish(PoseFrame.full(1, Map.of("right_item", ARM))));
        fixture.service.tick();
        assertEquals(1, fixture.messages.size());
        assertEquals(Set.of("right_arm"), assertInstanceOf(Pose.class, fixture.messages.getFirst()).values().keySet());

        fixture.service.negotiate(fixture.viewer, 25, Animations.SCHEMA);
        fixture.service.negotiate(fixture.viewer, 25, Animations.MIN_SCHEMA);
        assertTrue(fixture.service.capabilities(fixture.viewer).contains(Capability.HELD_ITEM_SOCKETS));
        fixture.clock.addAndGet(50);
        fixture.service.tick();
        assertEquals(2, fixture.messages.size());
        assertEquals(Set.of("right_item"), assertInstanceOf(Pose.class, fixture.messages.getLast()).values().keySet());
    }

    @Test void heldItemClipReusesLegacyWireButIsSentOnlyToSupportingViewers() {
        var fixture = new Fixture();
        var clip = new Clip(WAVE, Animations.HUMANOID_HELD_ITEMS, 500, List.of(
            new Track("right_item", Interpolation.LINEAR, List.of(new Key(0, ARM)))));
        assertEquals(2, Byte.toUnsignedInt(AnimationWire.encodeClip(wave())[0]));
        assertEquals(2, Byte.toUnsignedInt(AnimationWire.encodeClip(clip)[0]));
        assertEquals(clip.rig(), AnimationWire.decodeClip(AnimationWire.encodeClip(clip)).rig());
        fixture.owner.registerClip(clip);
        fixture.service.negotiate(fixture.viewer, 25, Animations.MIN_SCHEMA);
        fixture.owner.play(fixture.target, LAYER, WAVE, new Playback(Loop.HOLD, 1, 1, 0, true));
        fixture.service.tick();
        assertTrue(fixture.messages.isEmpty());

        fixture.service.negotiate(fixture.viewer, 25, Animations.SCHEMA);
        fixture.service.tick();
        var chunk = assertInstanceOf(Chunk.class, fixture.messages.getLast());
        fixture.service.assetReady(fixture.viewer, chunk.hash());
        fixture.service.tick();
        assertTrue(assertInstanceOf(Play.class, fixture.messages.getLast()).mirror());
        assertEquals(Set.of("left_item"), AnimationMath.sample(clip, 0, true).keySet());
    }

    @Test void malformedClipAndPoseBudgetsFailBeforeFullDecoding() {
        assertThrows(IllegalArgumentException.class, () -> AnimationWire.decode(new byte[] {(byte)255}));
        assertThrows(IllegalArgumentException.class, () -> AnimationWire.decode(new byte[] {5,(byte)255}));
        assertThrows(IllegalArgumentException.class, () -> AnimationWire.decodeScene(new byte[] {6,(byte)255}));
        assertThrows(IllegalArgumentException.class, () -> AnimationWire.decode(new byte[Wire.MAX_BYTES]));
        assertThrows(IllegalArgumentException.class,
            () -> new Chunk("0".repeat(64), Integer.MAX_VALUE, 0, new byte[0]));
        var chain = new ArrayList<Bone>();
        for (int i=0; i<17; i++) chain.add(new Bone("bone_"+i, i == 0 ? null : "bone_"+(i-1), ARM, Set.of(Channel.ROTATION)));
        assertThrows(IllegalArgumentException.class, () -> new Rig(new ActionId("demo:too_deep"), 1, chain));
        var rig = new Fixture();
        var stream = rig.owner.openStream(rig.target, LAYER);
        assertThrows(IllegalArgumentException.class, () -> stream.publish(PoseFrame.full(1, Map.of("unknown", ARM))));
        assertTrue(stream.publish(PoseFrame.full(1, Map.of("right_arm", ARM))));
    }

    @Test void missingAcknowledgementRetriesUnderBudgetAndStillRequiresVerification() {
        var rig = new Fixture();
        rig.owner.registerClip(wave());
        rig.service.negotiate(rig.viewer, 20);
        rig.owner.play(rig.target, LAYER, WAVE, new Playback(Loop.HOLD, 1, 1, 0, false));
        rig.service.tick();
        var first = assertInstanceOf(Chunk.class, rig.messages.getLast());
        rig.clock.addAndGet(6000);
        rig.service.tick();
        assertEquals(List.of(first), rig.messages);
        for (int i=0; i<4; i++) {
            rig.clock.addAndGet(6500);
            rig.service.tick();
        }
        assertEquals(3, rig.messages.size());
        for (Message message : rig.messages) {
            var retry = assertInstanceOf(Chunk.class, message);
            assertEquals(first.hash(), retry.hash());
            assertArrayEquals(first.data(), retry.data());
        }
        rig.service.assetReady(rig.viewer, first.hash());
        rig.service.tick();
        assertInstanceOf(Play.class, rig.messages.getLast());
    }

    @Test void engineMappingConvertsBothEntryPointsAndReportsUnsupportedSourceBones() {
        var mapper = new AnimationMapping(Animations.HUMANOID, Map.of("engine.hand.R", "right_arm"), 1d/16);
        var source = new AnimationMapping.SourcePose(new dev.expertbridge.api.Visuals.Vec(24, 8, -4),
            ARM.rotation(), null, null, .5f);
        var pose = mapper.full(1, Map.of("engine.hand.R", source)).pose();
        assertEquals(new Animations.Vector(1.5f,.5f,-.25f), pose.get("right_arm").translation());
        var track = new AnimationMapping.SourceTrack("engine.hand.R", Interpolation.STEP,
            List.of(new AnimationMapping.SourceKey(0, source)));
        assertEquals(pose, AnimationMath.sample(mapper.clip(WAVE, 500, List.of(track), List.of()), 0, false));
        var unsupported = new AnimationMapping.SourcePose(null, null, null, false, null);
        var report = mapper.validate(Map.of("engine.hand.R", unsupported, "engine.tail", source));
        assertFalse(report.valid());
        assertEquals(Set.of("engine.hand.R","engine.tail"),
            new HashSet<>(report.issues().stream().map(AnimationMapping.Issue::sourceBone).toList()));
        assertTrue(report.values().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> mapper.full(2, Map.of("engine.hand.R", unsupported)));
    }

    @Test void animationAdministrationReadsAndStopsTheActualSession() {
        var fixture = new Fixture();
        fixture.owner.registerClip(wave());
        var session = fixture.owner.play(fixture.target, LAYER, WAVE, new Playback(Loop.HOLD, 1, 1, 0, false));
        fixture.clock.addAndGet(300);
        var info = fixture.service.sessions(fixture.target.id()).getFirst();
        assertEquals(300, info.phaseMs());
        assertEquals(session.id(), info.id());
        assertEquals(fixture.target.generation(), fixture.service.inspect(fixture.target.id()).orElseThrow().generation());
        assertEquals(AnimationWire.hash(AnimationWire.encodeClip(wave())), fixture.service.validateAsset(WAVE).orElseThrow().sha256());
        assertTrue(fixture.service.stopSession(info.id()));
        assertFalse(session.active());
        assertTrue(fixture.service.sessions(null).isEmpty());
    }

    @Test void assetAndPoseWireRoundTripRejectTrailingAndOversize() {
        Clip clip = wave();
        byte[] raw = AnimationWire.encodeClip(clip);
        assertEquals(clip, AnimationWire.decodeClip(raw));
        assertThrows(IllegalArgumentException.class, () -> AnimationWire.decodeClip(Arrays.copyOf(raw, raw.length+1)));
        var actor = new Actor(UUID.randomUUID(), 2, Kind.PACKET_NPC, new Binding("minecraft:overworld", 11, UUID.randomUUID()));
        var pose = new Pose(actor, UUID.randomUUID(), UUID.randomUUID(), true, LAYER, 5, 15, Map.of("right_arm",ARM));
        var encoded = Wire.encode(new Wire.AnimationData(41,1,AnimationWire.encode(pose)));
        var frame = assertInstanceOf(Wire.AnimationData.class, Wire.decode(encoded));
        assertEquals(pose, AnimationWire.decode(frame.bytes()));
        assertThrows(IllegalArgumentException.class, () -> new Chunk(AnimationWire.hash(raw), raw.length, 0, new byte[1]));
    }

    @Test void streamCoalescesDeltasAndInvalidatesViewerBindingOnIdReuse() {
        var rig = new Fixture();
        var stream = rig.owner.openStream(rig.target, LAYER);
        assertFalse(stream.publish(new PoseFrame(2,1,Map.of(),Map.of())));
        assertTrue(stream.publish(PoseFrame.full(1, Map.of("right_arm", ARM))));
        rig.service.tick();
        assertTrue(rig.messages.isEmpty(), "Negotiation is mandatory");
        rig.service.negotiate(rig.viewer, 24);
        rig.service.tick();
        var first = assertInstanceOf(Pose.class, rig.messages.getFirst());
        rig.clock.addAndGet(10);
        assertTrue(stream.publish(new PoseFrame(2,1,Map.of("right_arm",new Transform(null,null,null,null,.4f)),Map.of())));
        assertTrue(stream.publish(new PoseFrame(3,2,Map.of("head",ARM),Map.of())));
        rig.service.tick();
        assertEquals(1, rig.messages.size());
        rig.clock.addAndGet(40);
        rig.service.tick();
        var second = assertInstanceOf(Pose.class, rig.messages.getLast());
        assertEquals(first.session(), second.session());
        assertEquals(.4f, second.values().get("right_arm").bend());
        assertEquals(ARM, second.values().get("head"));
        rig.bindings.put(rig.viewer, new Binding("minecraft:overworld", 10, UUID.randomUUID()));
        rig.clock.addAndGet(50);
        rig.service.tick();
        var stop = assertInstanceOf(Stop.class, rig.messages.get(2));
        var latest = assertInstanceOf(Pose.class, rig.messages.getLast());
        assertEquals(first.session(), stop.session());
        assertNotEquals(first.session(), latest.session());
        assertNotEquals(first.actor().binding().entityUuid(), latest.actor().binding().entityUuid());
        rig.clock.addAndGet(ServerAnimations.TTL);
        rig.service.tick();
        assertFalse(stream.active());
        assertInstanceOf(Stop.class, rig.messages.getLast());
    }

    @Test void clipStartsLateViewerAtCurrentPhaseAndPauseDoesNotStreamFrames() {
        var rig = new Fixture();
        rig.owner.registerClip(wave());
        var playback = rig.owner.play(rig.target, LAYER, WAVE, new Playback(Loop.LOOP, 5, 1, 0, false));
        rig.clock.addAndGet(800);
        rig.service.negotiate(rig.viewer, 19);
        rig.service.tick();
        var chunk = assertInstanceOf(Chunk.class, rig.messages.getFirst());
        assertEquals(1, rig.messages.size());
        rig.service.assetReady(rig.viewer, chunk.hash());
        rig.service.tick();
        var started = assertInstanceOf(Play.class, rig.messages.getLast());
        assertEquals(800, started.position());
        assertEquals(300, AnimationMath.phase(wave(), Loop.LOOP, 5, started.position()));
        rig.clock.addAndGet(20);
        rig.service.tick();
        assertEquals(2, rig.messages.size());
        playback.pause();
        rig.clock.addAndGet(50);
        rig.service.tick();
        var paused = assertInstanceOf(Play.class, rig.messages.getLast());
        assertTrue(paused.paused());
        assertEquals(820, paused.position());
        playback.seek(150);
        playback.resume();
        rig.service.tick();
        assertEquals(150, assertInstanceOf(Play.class, rig.messages.getLast()).position());
        rig.owner.close();
        assertFalse(playback.active());
        assertInstanceOf(Stop.class, rig.messages.getLast());
    }

    @Test void twoOwnersCanCloseTheirLeasesWithoutAffectingTheOther() {
        var id = UUID.randomUUID();
        var service = new ServerAnimations(() -> 0, (player, bytes) -> fail("Unexpected delivery"),
            entity -> new ServerAnimations.Tracked(Kind.PLAYER, new TargetProvider() {
                @Override public boolean alive() { return true; }
                @Override public Map<UUID, Binding> viewers() { return Map.of(); }
            }), name -> true, error -> fail(error));
        Owner first = service.owner("Demo"), second = service.owner("Other");
        var firstTarget = first.track(id);
        var secondTarget = second.track(id);
        var firstStream = first.openStream(firstTarget, LAYER);
        var secondStream = second.openStream(secondTarget, LAYER);
        assertThrows(IllegalArgumentException.class, () -> second.openStream(firstTarget, LAYER));
        assertThrows(IllegalArgumentException.class, () -> second.registerClip(wave()));
        first.close();
        assertFalse(firstStream.active());
        assertTrue(secondStream.active());
        service.invalidate(id);
        assertFalse(secondStream.active());
    }

    @Test void workerCanConstructImmutablePoseButCannotAccessLiveService() throws Exception {
        var fixture = new Fixture();
        var stream = fixture.owner.openStream(fixture.target, LAYER);
        try (var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pose = worker.submit(() -> {
                assertThrows(IllegalStateException.class, () -> fixture.owner.track(UUID.randomUUID()));
                assertThrows(IllegalStateException.class, () -> stream.publish(PoseFrame.full(1, Map.of())));
                var map = new HashMap<>(Map.of("right_arm", ARM));
                var frame = PoseFrame.full(1, map);
                map.clear();
                return frame;
            }).get();
            assertTrue(stream.publish(pose));
            assertEquals(ARM, pose.pose().get("right_arm"));
        }
    }

    @Test void sceneValidatesAllRolesBeforeStartingAndCancelsTogether() {
        var rig = new Fixture();
        rig.owner.registerClip(wave());
        var second = rig.owner.registerTarget(UUID.randomUUID(), Kind.PACKET_NPC, Animations.HUMANOID, new TargetProvider() {
            @Override public boolean alive() { return true; }
            @Override public Map<UUID, Binding> viewers() { return rig.bindings; }
        });
        var roles = List.of(new Role("first", rig.target, LAYER, WAVE, Playback.ONCE),
            new Role("second", second, LAYER, WAVE, Playback.ONCE));
        assertThrows(IllegalArgumentException.class, () -> rig.owner.playScene(roles,
            SceneStop.ALL_ON_PARTICIPANT_END, Set.of(), Set.of(rig.viewer)));
        assertEquals(0L, rig.service.diagnostics().get("layers"));
        rig.service.negotiate(rig.viewer, 19);
        var scene = rig.owner.playScene(roles, SceneStop.ALL_ON_PARTICIPANT_END, Set.of(), Set.of(rig.viewer));
        rig.service.tick();
        assertEquals(SceneState.PREPARING, scene.state());
        var asset = assertInstanceOf(Chunk.class, rig.messages.getLast());
        rig.clock.addAndGet(1000);
        rig.service.assetReady(rig.viewer, asset.hash());
        rig.service.tick();
        assertEquals(SceneState.RUNNING, scene.state());
        var plays = assertInstanceOf(PlayGroup.class, rig.messages.getLast()).roles();
        assertEquals(2, plays.size());
        assertEquals(0, plays.getFirst().position());
        assertEquals(rig.clock.get(), plays.getFirst().started());
        assertEquals(plays.getFirst().started(), plays.getLast().started());
        second.close();
        assertFalse(scene.active());
        assertEquals(0L, rig.service.diagnostics().get("layers"));
    }

    @Test void pendingSceneTimesOutWithoutApplyingAnyRole() {
        var rig = new Fixture();
        rig.owner.registerClip(wave());
        var second = rig.owner.registerTarget(UUID.randomUUID(), Kind.PACKET_NPC, Animations.HUMANOID, new TargetProvider() {
            @Override public boolean alive() { return true; }
            @Override public Map<UUID, Binding> viewers() { return rig.bindings; }
        });
        rig.service.negotiate(rig.viewer, 1);
        var scene = rig.owner.playScene(List.of(new Role("first", rig.target, LAYER, WAVE, Playback.ONCE),
            new Role("second", second, LAYER, WAVE, Playback.ONCE)), SceneStop.ALL_ON_PARTICIPANT_END,
            Set.of(), Set.of(rig.viewer));
        rig.service.tick();
        assertInstanceOf(Chunk.class, rig.messages.getLast());
        rig.service.assetReady(rig.viewer, "0".repeat(64));
        rig.clock.addAndGet(5_001);
        rig.service.tick();
        assertEquals(SceneState.VIEWER_TIMEOUT, scene.state());
        assertTrue(rig.messages.stream().noneMatch(PlayGroup.class::isInstance));
        assertEquals(0L, rig.service.diagnostics().get("layers"));
    }

    @Test void tickClockAndMarkersHaveIndependentBoundedSemantics() {
        var rig = new Fixture();
        var clip = new Clip(WAVE, Animations.HUMANOID, 500, wave().tracks(),
            List.of(new Marker("start", 0, MarkerEffect.CHIME), new Marker("spark", 100, MarkerEffect.SPARK)));
        assertEquals(clip, AnimationWire.decodeClip(AnimationWire.encodeClip(clip)));
        var crossed = new ArrayList<String>();
        AnimationMath.crossedMarkers(clip, Loop.LOOP, 2, 90, 625, marker -> crossed.add(marker.id()));
        assertEquals(List.of("spark","start","spark"), crossed);
        rig.owner.registerClip(clip);
        rig.service.negotiate(rig.viewer, 1);
        rig.owner.play(rig.target, LAYER, WAVE, new Playback(Loop.LOOP, 5, 1, 0, false, Clock.SERVER_TICKS));
        rig.clock.addAndGet(600);
        rig.service.tick();
        rig.service.assetReady(rig.viewer, assertInstanceOf(Chunk.class, rig.messages.getLast()).hash());
        rig.clock.addAndGet(600);
        rig.service.tick();
        var play = assertInstanceOf(Play.class, rig.messages.get(rig.messages.size()-2));
        assertEquals(100, play.position());
        assertEquals(Clock.SERVER_TICKS, play.clock());
        assertEquals(100, assertInstanceOf(TickClock.class, rig.messages.getLast()).tickTime());
    }

    @Test void replacementKeepsActiveClipAndRecoveryReopensOnlyTheMissingDelivery() {
        var rig = new Fixture();
        Clip original = rig.owner.registerClip(wave());
        rig.service.negotiate(rig.viewer, 19);
        var old = rig.owner.play(rig.target, LAYER, WAVE, new Playback(Loop.HOLD, 1, 1, 0, false));
        rig.service.tick();
        var oldChunk = assertInstanceOf(Chunk.class, rig.messages.getLast());
        rig.service.assetReady(rig.viewer, oldChunk.hash());
        rig.service.tick();
        Play oldStart = assertInstanceOf(Play.class, rig.messages.getLast());
        Clip updated = rig.owner.replaceClip(new Clip(WAVE, Animations.HUMANOID, 600, original.tracks()));
        var next = rig.owner.play(rig.target, Layer.additive("new"), WAVE, Playback.ONCE);
        rig.service.tick();
        var fresh = assertInstanceOf(Chunk.class, rig.messages.getLast());
        assertNotEquals(oldChunk.hash(), fresh.hash());
        assertEquals(AnimationWire.hash(AnimationWire.encodeClip(updated)), fresh.hash());
        rig.service.assetReady(rig.viewer, fresh.hash());
        rig.service.tick();
        Play newStart = assertInstanceOf(Play.class, rig.messages.getLast());
        assertEquals(fresh.hash(), newStart.hash());
        old.seek(300);
        rig.service.tick();
        assertEquals(oldChunk.hash(), assertInstanceOf(Play.class, rig.messages.getLast()).hash());
        rig.service.assetMissing(rig.viewer, fresh.hash());
        assertEquals(newStart.session(), assertInstanceOf(Stop.class, rig.messages.getLast()).session());
        rig.service.tick();
        rig.service.assetReady(rig.viewer, assertInstanceOf(Chunk.class, rig.messages.getLast()).hash());
        rig.service.tick();
        Play retried = assertInstanceOf(Play.class, rig.messages.getLast());
        assertNotEquals(newStart.session(), retried.session());
        assertEquals(next.id(), retried.source());
        assertTrue(old.active());
        assertTrue(next.active());
        assertEquals(oldStart.source(), old.id());
    }

    @Test void mixedSceneWaitsForStreamAndCarriesBothInitialRoles() {
        var rig = new Fixture();
        rig.owner.registerClip(wave());
        var streamTarget = rig.owner.registerTarget(UUID.randomUUID(), Kind.PACKET_NPC, Animations.HUMANOID, new TargetProvider() {
            @Override public boolean alive() { return true; }
            @Override public Map<UUID, Binding> viewers() { return rig.bindings; }
        });
        rig.service.negotiate(rig.viewer, 12);
        var scene = rig.owner.playScene(List.of(new Role("clip", rig.target, LAYER, WAVE, Playback.ONCE)),
            List.of(new StreamRole("stream", streamTarget, LAYER)), SceneStop.ALL_ON_PARTICIPANT_END,
            Set.of(), Set.of(rig.viewer));
        rig.service.tick();
        rig.service.assetReady(rig.viewer, assertInstanceOf(Chunk.class, rig.messages.getLast()).hash());
        rig.clock.addAndGet(800);
        rig.service.tick();
        assertEquals(SceneState.PREPARING, scene.state());
        assertTrue(scene.streams().get("stream").publish(PoseFrame.full(1,Map.of("right_arm",ARM))));
        rig.service.tick();
        assertEquals(SceneState.RUNNING, scene.state());
        var part = assertInstanceOf(ScenePart.class, rig.messages.getLast());
        var roles = AnimationWire.decodeScene(part.data()).roles();
        var play = assertInstanceOf(Play.class, roles.getFirst());
        var pose = assertInstanceOf(Pose.class, roles.getLast());
        assertEquals(0, play.position());
        assertEquals(play.started(), pose.started());
        assertEquals(ARM, pose.values().get("right_arm"));
    }

    @Test void sceneAnchorConvertsWorldPositionToLocalAndEnforcesRootBudget() {
        var zero = new dev.expertbridge.api.Visuals.Vec(100, 70, 200);
        var root = new RootTransform("minecraft:overworld", zero, Quaternion.axisAngle(0,1,0,(float)Math.PI/2));
        var anchor = new SceneAnchor(new RootTransform(root.world(),
            new dev.expertbridge.api.Visuals.Vec(100.5,70,200), Quaternion.IDENTITY), Map.of());
        Transform local = AnimationMath.align(root, anchor, "actor");
        assertEquals(0, local.translation().x(), 1e-6);
        assertEquals(.5, local.translation().z(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> AnimationMath.align(root,
            new SceneAnchor(new RootTransform(root.world(), new dev.expertbridge.api.Visuals.Vec(102,70,200), Quaternion.IDENTITY),Map.of()), "actor"));
    }

    @Test void lifecycleReportsOwnerLocalCommittedChangesAndUnsubscribeIsIndependent() {
        var rig = new Fixture();
        rig.service.negotiate(rig.viewer, 19);
        var notices = new ArrayList<Lifecycle>();
        java.util.function.Consumer<Lifecycle> callback = event -> {
            if (event instanceof SessionEvent session && session.closed().isPresent())
                assertEquals(0L, rig.service.diagnostics().get("layers"));
            notices.add(event);
        };
        var observer = rig.owner.onLifecycle(callback);
        var duplicate = rig.owner.onLifecycle(callback);
        duplicate.close();

        var stream = rig.owner.openStream(rig.target, LAYER);
        stream.publish(PoseFrame.full(1, Map.of("right_arm", ARM)));
        assertTrue(notices.isEmpty(), "callbacks must wait for a committed state");
        rig.service.tick();
        assertEquals(2, notices.size());
        assertEquals(stream.id(), assertInstanceOf(SessionEvent.class, notices.getFirst()).session());
        assertEquals(rig.viewer, assertInstanceOf(DeliveryEvent.class, notices.getLast()).viewer());
        rig.service.disconnect(rig.viewer);
        rig.clock.addAndGet(ServerAnimations.TTL);
        rig.service.tick();
        assertEquals(EndReason.VIEWER_LEFT, assertInstanceOf(DeliveryEvent.class, notices.get(2)).closed().orElseThrow());
        assertEquals(EndReason.STREAM_EXPIRED, assertInstanceOf(SessionEvent.class, notices.get(3)).closed().orElseThrow());
        rig.service.shutdown();
        assertEquals(EndReason.BRIDGE_DISABLED, assertInstanceOf(TargetEvent.class, notices.getLast()).closed().orElseThrow());
        observer.close();
        assertThrows(IllegalArgumentException.class, () -> rig.service.owner("Demo"));
    }

    @Test void playbackLeaseRefreshRebindsAtCurrentTimeWithoutResendingAssets() {
        var rig = new Fixture();
        rig.owner.registerClip(wave());
        rig.service.negotiate(rig.viewer, 19);
        rig.owner.play(rig.target, LAYER, WAVE, new Playback(Loop.LOOP, 60, 1, 0, false));
        rig.service.tick();
        rig.service.assetReady(rig.viewer, assertInstanceOf(Chunk.class, rig.messages.getLast()).hash());
        rig.service.tick();
        var first = assertInstanceOf(Play.class, rig.messages.getLast());
        assertEquals(1, rig.heartbeats.size());
        rig.clock.addAndGet(1200);
        rig.service.tick();
        assertEquals(2, rig.heartbeats.size());
        assertEquals(first, rig.messages.getLast());
        rig.service.refresh(rig.viewer);
        rig.service.tick();
        var fresh = assertInstanceOf(Play.class, rig.messages.getLast());
        assertEquals(first.source(), fresh.source());
        assertNotEquals(first.session(), fresh.session());
        assertEquals(1200, fresh.position());
        assertEquals(1, rig.messages.stream().filter(Chunk.class::isInstance).count());
    }

    private static Clip wave() {
        return new Clip(WAVE, Animations.HUMANOID, 500, List.of(
            new Track("right_arm", Interpolation.LINEAR, List.of(new Key(0, ARM), new Key(500, Transform.rotate(Quaternion.IDENTITY))))));
    }

    private static final class Fixture {
        final AtomicLong clock = new AtomicLong(1_000);
        final UUID viewer = UUID.randomUUID();
        final List<Message> messages = new ArrayList<>();
        final List<Long> heartbeats = new ArrayList<>();
        final Map<UUID, Binding> bindings = new HashMap<>();
        final ServerAnimations service = new ServerAnimations(clock::get, (id,bytes) -> {
            assertEquals(viewer,id);
            var packet = assertInstanceOf(Wire.AnimationData.class, Wire.decode(bytes));
            Message message = AnimationWire.decode(packet.bytes());
            if (message instanceof Heartbeat) heartbeats.add(packet.sequence());
            else messages.add(message);
        }, id -> null, "demo"::equals, error -> fail(error));
        final Owner owner = service.owner("Demo");
        final Target target = owner.registerTarget(UUID.randomUUID(), Kind.PACKET_NPC, Animations.HUMANOID, new TargetProvider() {
            @Override public boolean alive() { return true; }
            @Override public Map<UUID, Binding> viewers() { return bindings; }
        });

        Fixture() {
            bindings.put(viewer, new Binding("minecraft:overworld", 10, UUID.randomUUID()));
        }
    }
}

