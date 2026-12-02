package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationWire.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real delivery, detached preflight and required-scene paths share the schema10 gate. */
class SparseScalarNegotiationTest {
    private static Clip clip(boolean sparse) {
        double[] keys=new double[2048*3];for(int k=0;k<2048;k++){keys[k*3]=k;keys[k*3+1]=k%2;}
        keys[25*3+2]=-0.;keys[53*3+2]=1./7;
        var track=ScalarTrack.fromPacked("bone.root.rx",ScalarUnit.DEGREES,CurveInterpolation.HERMITE,keys);
        return new Clip(new ActionId("test:sparse"),AvatarRigSchema.rig(),2048,List.of(),List.of(),List.of(track),0,2048,null,true,sparse);
    }
    static final class Harness implements AutoCloseable {
        final AtomicLong now=new AtomicLong(1000);
        final Map<UUID,List<Message>> output=new HashMap<>();
        final Map<UUID,Map<UUID,Binding>> bindings=new HashMap<>();
        final ServerAnimations server=new ServerAnimations(now::get,(viewer,bytes)->output.computeIfAbsent(viewer,k->new ArrayList<>()).add(AnimationWire.decode(((Wire.AnimationData)Wire.decode(bytes)).bytes())),
                actor->new ServerAnimations.Tracked(Kind.PLAYER,new TargetProvider(){public boolean alive(){return true;}public Map<UUID,Binding> viewers(){return bindings.getOrDefault(actor,Map.of());}}),
                owner->true,error->{throw error;});
        final Owner owner=server.owner("test");
        final Clip clip=clip(true);
        Harness(){server.avatarAdmission((o,a,v)->true);owner.registerClip(clip);}
        UUID viewer(int schema){UUID id=UUID.randomUUID();server.negotiate(id,1,schema);return id;}
        Target target(Set<UUID> viewers){UUID id=UUID.randomUUID();var map=new HashMap<UUID,Binding>();for(UUID viewer:viewers)map.put(viewer,new Binding("test:world",Math.abs(id.hashCode()),id));bindings.put(id,map);return owner.track(id);}
        Scene scene(Set<UUID> viewers,Set<UUID> required){Target a=target(viewers),b=target(viewers);var playback=new Playback(Loop.HOLD,1,1,0,false,Clock.SERVER_TICKS);return owner.playScene(List.of(new Role("a",a,Layer.additive("a"),clip.id(),playback),new Role("b",b,Layer.additive("b"),clip.id(),playback)),SceneStop.ALL_ON_PARTICIPANT_END,Set.of(a.id(),b.id()),required);}
        void advance(int ticks,boolean acknowledge){for(int i=0;i<ticks;i++){now.addAndGet(50);server.tick();if(acknowledge)for(var entry:output.entrySet())for(Message msg:List.copyOf(entry.getValue()))if(msg instanceof Chunk chunk)server.assetReady(entry.getKey(),chunk.hash());}}
        boolean has(UUID viewer,Class<? extends Message> type){return output.getOrDefault(viewer,List.of()).stream().anyMatch(type::isInstance);}
        @Override public void close(){server.shutdown();}
    }
    @Test void capabilitiesAndDeliveryRequireExplicitTenNotPackedNine() {
        var output=new HashMap<UUID,List<Message>>();var transport=new AnimationDelivery(()->0,(viewer,packet)->output.computeIfAbsent(viewer,k->new ArrayList<>()).add(AnimationWire.decode(((Wire.AnimationData)Wire.decode(packet)).bytes())),e->{throw e;});
        Clip sparse=clip(true),ordinary=clip(false);var asset=new AnimationAsset(sparse,AnimationWire.encodeClip(sparse));
        for(int schema=MIN_SCHEMA;schema<=SCHEMA;schema++){
            UUID viewer=new UUID(0,schema);transport.negotiate(viewer,1,schema);
            assertEquals(schema>=10,transport.capabilities(viewer).contains(Capability.SPARSE_SCALAR_TANGENTS));
            assertEquals(schema>=9,transport.capabilities(viewer).contains(Capability.PACKED_SCALAR_STORAGE));
            assertEquals(schema>=8,transport.supports(viewer,ordinary));assertEquals(schema>=10,transport.supports(viewer,sparse));
            transport.assetReady(viewer,asset.hash);assertFalse(transport.verified(viewer,asset.hash));
            transport.beginTick();assertFalse(transport.deliver(viewer,asset));
            assertEquals(schema>=10,output.getOrDefault(viewer,List.of()).stream().anyMatch(Chunk.class::isInstance));
        }
        UUID viewer=new UUID(0,9);transport.negotiate(viewer,2,10);assertFalse(transport.supports(viewer,sparse));
        transport.negotiate(viewer,1,10);transport.negotiate(viewer,1,9);assertTrue(transport.supports(viewer,sparse));
        transport.disconnect(viewer);transport.negotiate(viewer,2,9);assertFalse(transport.supports(viewer,sparse));
    }
    @Test void preflightOldPeerNeverSendsAndNewPeerRequiresActualAck() {
        try(var h=new Harness()){
            UUID old=h.viewer(9),fresh=h.viewer(10);
            String hash=AnimationWire.hash(AnimationWire.encodeClip(h.clip));h.server.assetReady(old,hash);
            h.server.tick();assertFalse(h.owner.prepareClip(old,h.clip.id()));assertFalse(h.owner.clipReady(old,h.clip.id()));assertFalse(h.has(old,Chunk.class));
            assertFalse(h.owner.prepareClip(fresh,h.clip.id()));assertTrue(h.has(fresh,Chunk.class));assertFalse(h.owner.clipReady(fresh,h.clip.id()));
            h.server.assetReady(fresh,hash);assertTrue(h.owner.clipReady(fresh,h.clip.id()));assertTrue(h.owner.prepareClip(fresh,h.clip.id()));
            assertFalse(h.owner.clipReady(old,h.clip.id()));
        }
    }
    @Test void oldRequiredPeerPreventsEveryRoleAndReceivesZeroChunks() {
        try(var h=new Harness()){
            UUID old=h.viewer(9),fresh=h.viewer(10);Scene scene=h.scene(Set.of(old,fresh),Set.of(old,fresh));h.advance(30,true);
            assertEquals(SceneState.PREPARING,scene.state());assertFalse(h.has(old,Chunk.class));assertFalse(h.has(old,PlayGroup.class));assertFalse(h.has(fresh,PlayGroup.class));
            h.now.addAndGet(5001);h.server.tick();assertEquals(SceneState.VIEWER_TIMEOUT,scene.state());
        }
    }
    @Test void optionalOldPeerSkippedAndCapableRequiredPeerStillNeedsDecodeAck() {
        try(var h=new Harness()){
            UUID old=h.viewer(9),fresh=h.viewer(10);Scene scene=h.scene(Set.of(old,fresh),Set.of(fresh));h.advance(30,true);
            assertEquals(SceneState.RUNNING,scene.state());assertTrue(h.has(fresh,PlayGroup.class));assertFalse(h.has(old,Chunk.class));assertFalse(h.has(old,PlayGroup.class));
        }
        try(var h=new Harness()){
            UUID fresh=h.viewer(10);Scene scene=h.scene(Set.of(fresh),Set.of(fresh));h.advance(30,false);
            assertEquals(SceneState.PREPARING,scene.state());assertTrue(h.has(fresh,Chunk.class));assertFalse(h.has(fresh,PlayGroup.class));
            h.now.addAndGet(5001);h.server.tick();assertEquals(SceneState.VIEWER_TIMEOUT,scene.state());
        }
    }
}
