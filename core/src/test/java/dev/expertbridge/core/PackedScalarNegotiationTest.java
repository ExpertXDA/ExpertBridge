package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pure negotiation, asset transport and scene lifecycle checks, no game/network. */
class PackedScalarNegotiationTest {
    private static Clip dense(int totalKeys, boolean program) {
        var tracks = new ArrayList<ScalarTrack>();
        for (int i = 0, remaining = totalKeys; remaining > 0; i++) {
            int count = Math.min(MAX_COMPACT_TRACK_KEYS, remaining);remaining -= count;
            double[] keys = new double[count * 3];
            for (int k = 0; k < count; k++) { keys[k * 3] = k; keys[k * 3 + 1] = k % 2; }
            tracks.add(ScalarTrack.fromPacked("bone." + List.of("root", "body", "chest", "head").get(i) + ".rx",
                    ScalarUnit.DEGREES, CurveInterpolation.STEP, keys));
        }
        ScalarProgram expression = program ? new ScalarProgram(List.of(ScalarNode.time(),
                new ScalarNode(ScalarOp.SAMPLE_TRACK, 0, -1, -1, 0)),
                List.of(new ScalarOutput("bone.root.rx", ScalarUnit.DEGREES, 1)), tracks) : null;
        return new Clip(new ActionId("test:dense"), AvatarRigSchema.rig(), MAX_COMPACT_TRACK_KEYS,
                List.of(), List.of(), program ? List.of() : tracks, 0, MAX_COMPACT_TRACK_KEYS, expression, true);
    }
    private static AnimationDelivery delivery(Map<UUID,List<Message>> messages, AtomicLong now) {
        return new AnimationDelivery(now::get, (viewer, packet) -> messages.computeIfAbsent(viewer, key -> new ArrayList<>())
                .add(AnimationWire.decode(((Wire.AnimationData) Wire.decode(packet)).bytes())), error -> { throw error; });
    }
    @Test void exactLegacyThresholdOnlyGatesPackedDependentClips() {
        var output = new HashMap<UUID,List<Message>>();var transport = delivery(output, new AtomicLong());
        // Three tracks, no program: old admission is4096+3*256+48*N.
        int lastLegacy = (int) ((MAX_CLIP_DECODED_BYTES - 4096 - 3 * 256) / 48);
        Clip accepted = dense(lastLegacy, false), needsPacked = dense(lastLegacy + 1, false);
        assertFalse(accepted.requiresPackedScalarStorage());assertTrue(needsPacked.requiresPackedScalarStorage());
        assertEquals(7, AnimationWire.encodeClip(accepted)[0]);assertEquals(7, AnimationWire.encodeClip(needsPacked)[0]);
        assertTrue(needsPacked.estimatedDecodedBytes() < MAX_CLIP_DECODED_BYTES);
        for (int schema = MIN_SCHEMA; schema <= SCHEMA; schema++) {
            UUID viewer = new UUID(0, schema);transport.negotiate(viewer, 1, schema);
            assertEquals(schema >= 8, transport.supports(viewer, accepted));
            assertEquals(schema >= 9, transport.supports(viewer, needsPacked));
            assertEquals(schema >= 8, transport.capabilities(viewer).contains(Capability.COMPACT_SCALAR_CURVES));
            assertEquals(schema >= 9, transport.capabilities(viewer).contains(Capability.PACKED_SCALAR_STORAGE));
        }
        // The historical formula also charges program nodes/outputs/curves.
        assertTrue(dense(lastLegacy, true).requiresPackedScalarStorage());
        assertFalse(dense(20, true).requiresPackedScalarStorage());
    }
    @Test void unknownVersionsStaleEpochAndDescendingAnnouncementsCannotGrantSupport() {
        var transport = delivery(new HashMap<>(), new AtomicLong());UUID viewer = UUID.randomUUID();
        for (int bad : new int[]{-1, 0, MIN_SCHEMA - 1, Math.max(SCHEMA, BINARY32_SCHEMA) + 1, 255, Integer.MAX_VALUE}) {
            transport.negotiate(viewer, 1, bad);assertFalse(transport.hasViewer(viewer));
        }
        transport.negotiate(viewer, 1, 8);transport.negotiate(viewer, 2, 9);
        assertFalse(transport.capabilities(viewer).contains(Capability.PACKED_SCALAR_STORAGE));
        transport.negotiate(viewer, 1, Math.max(SCHEMA, BINARY32_SCHEMA) + 1);
        assertFalse(transport.capabilities(viewer).contains(Capability.PACKED_SCALAR_STORAGE));
        // ClientBridge's actual announcement policy sends max→min; no downgrade.
        for (int schema = SCHEMA; schema >= MIN_SCHEMA; schema--) {
            var packet = new Wire.AnimationFeatures(1, schema);
            var decoded = assertInstanceOf(Wire.AnimationFeatures.class, Wire.decode(Wire.encode(packet)));
            assertEquals(packet, decoded);transport.negotiate(viewer, decoded.epoch(), decoded.schema());
        }
        assertTrue(transport.capabilities(viewer).contains(Capability.PACKED_SCALAR_STORAGE));
        assertTrue(transport.disconnect(viewer));transport.negotiate(viewer, 2, 8);
        assertFalse(transport.capabilities(viewer).contains(Capability.PACKED_SCALAR_STORAGE));
        byte[] announcement = Wire.encode(new Wire.AnimationFeatures(1, 9));
        assertThrows(IllegalArgumentException.class, () -> Wire.decode(Arrays.copyOf(announcement, announcement.length - 1)));
    }
    @Test void unsupportedPeerGetsNoChunksAndCannotForgeReadiness() {
        var now = new AtomicLong();var output = new HashMap<UUID,List<Message>>();var transport = delivery(output, now);
        var clip = dense(180000, false);var asset = new AnimationAsset(clip, AnimationWire.encodeClip(clip));
        UUID old = UUID.randomUUID(), fresh = UUID.randomUUID();transport.negotiate(old, 1, 8);transport.negotiate(fresh, 1, 9);
        transport.assetReady(old, asset.hash);assertFalse(transport.verified(old, asset.hash));
        for (int i = 0; i < 20; i++) { transport.beginTick();assertFalse(transport.deliver(old, asset));assertFalse(transport.deliver(fresh, asset)); }
        assertTrue(output.getOrDefault(old, List.of()).isEmpty());assertFalse(transport.verified(fresh, asset.hash));
        assertTrue(output.get(fresh).stream().anyMatch(Chunk.class::isInstance));
        // A decode failure/missing-ready ACK must not start playback; only a valid ACK unlocks it.
        assertFalse(transport.forgetAsset(fresh, asset.hash));
        transport.assetReady(fresh, asset.hash);assertTrue(transport.deliver(fresh, asset));
        assertFalse(transport.deliver(old, asset));
        transport.negotiate(old, 1, 9);transport.beginTick();assertFalse(transport.deliver(old, asset));
        assertTrue(output.get(old).stream().anyMatch(Chunk.class::isInstance));
    }
    static final class Harness implements AutoCloseable {
        final AtomicLong now = new AtomicLong(1000);
        final Map<UUID,List<Message>> output = new HashMap<>();
        final Map<UUID,Map<UUID,Binding>> bindings = new HashMap<>();
        final List<Lifecycle> events = new ArrayList<>();
        final ServerAnimations server = new ServerAnimations(now::get, (viewer, bytes) -> output.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(AnimationWire.decode(((Wire.AnimationData)Wire.decode(bytes)).bytes())),
                actor -> new ServerAnimations.Tracked(Kind.PLAYER, new TargetProvider() {
                    public boolean alive(){return true;}
                    public Map<UUID,Binding> viewers(){return bindings.getOrDefault(actor, Map.of());}
                }), ignored -> true, error -> {throw error;});
        final Owner owner = server.owner("test");
        final Clip clip = dense(180000, false);
        Harness(){server.avatarAdmission((o,a,v)->true);owner.registerClip(clip);owner.onLifecycle(events::add);}
        UUID viewer(int schema){UUID id=UUID.randomUUID();server.negotiate(id,1,schema);return id;}
        Target target(Set<UUID> viewers){UUID id=UUID.randomUUID();var map=new HashMap<UUID,Binding>();for(UUID viewer:viewers)map.put(viewer,new Binding("test:world",Math.abs(id.hashCode()),id));bindings.put(id,map);return owner.track(id);}
        Scene scene(Set<UUID> viewers,Set<UUID> required){Target a=target(viewers),b=target(viewers);var playback=new Playback(Loop.HOLD,1,1,0,false,Clock.SERVER_TICKS);return owner.playScene(List.of(new Role("a",a,Layer.additive("a"),clip.id(),playback),new Role("b",b,Layer.additive("b"),clip.id(),playback)),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(a.id(),b.id()),required);}
        void advance(int ticks,boolean acknowledge){for(int i=0;i<ticks;i++){now.addAndGet(50);server.tick();if(acknowledge)for(var entry:output.entrySet())for(Message msg:List.copyOf(entry.getValue()))if(msg instanceof Chunk chunk)server.assetReady(entry.getKey(),chunk.hash());}}
        boolean has(UUID viewer,Class<? extends Message> type){return output.getOrDefault(viewer,List.of()).stream().anyMatch(type::isInstance);}
        @Override public void close(){server.shutdown();}
    }
    @Test void unsupportedRequiredPeerCannotStartAnyRoleAndTimesOutExplicitly() {
        try(var h=new Harness()){
            UUID old=h.viewer(8),fresh=h.viewer(9);Scene scene=h.scene(Set.of(old,fresh),Set.of(old,fresh));
            h.advance(30,true);assertEquals(SceneState.PREPARING,scene.state());assertFalse(h.has(old,Chunk.class));assertFalse(h.has(old,PlayGroup.class));assertFalse(h.has(fresh,PlayGroup.class));
            h.now.addAndGet(5001);h.server.tick();assertEquals(SceneState.VIEWER_TIMEOUT,scene.state());
            assertTrue(h.events.stream().anyMatch(e->e instanceof SceneEvent s&&s.state()==SceneState.VIEWER_TIMEOUT));
        }
    }
    @Test void optionalOldObserverIsSkippedWhileRequiredNewPeerStarts() {
        try(var h=new Harness()){
            UUID old=h.viewer(8),fresh=h.viewer(9);Scene scene=h.scene(Set.of(old,fresh),Set.of(fresh));h.advance(30,true);
            assertEquals(SceneState.RUNNING,scene.state());assertTrue(h.has(fresh,PlayGroup.class));assertFalse(h.has(old,Chunk.class));assertFalse(h.has(old,PlayGroup.class));
        }
    }
    @Test void newPeerStillNeedsSuccessfulDecodeAcknowledgment() {
        try(var h=new Harness()){
            UUID fresh=h.viewer(9);Scene scene=h.scene(Set.of(fresh),Set.of(fresh));h.advance(30,false);
            assertEquals(SceneState.PREPARING,scene.state());assertTrue(h.has(fresh,Chunk.class));assertFalse(h.has(fresh,PlayGroup.class));
            h.now.addAndGet(5001);h.server.tick();assertEquals(SceneState.VIEWER_TIMEOUT,scene.state());
        }
    }
}
