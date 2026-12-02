package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualRetirementTest {
    private record Flight(byte[] wire, java.util.function.LongConsumer success) {}
    private final Map<UUID,List<byte[]>> sent = new HashMap<>();
    private final Map<UUID,VisualReplica> replicas = new HashMap<>();
    private final Map<UUID,Integer> clears = new HashMap<>();
    private long now = 1000;
    private final ServerVisuals server = new ServerVisuals(id -> true,
            (id, packet) -> sent.computeIfAbsent(id,k -> new ArrayList<>()).add(packet), () -> now);

    private UUID join(int version) {
        var id = UUID.randomUUID();
        var replica = new VisualReplica();
        replica.reset(1);
        replicas.put(id,replica);
        server.negotiate(id,1,version);
        return id;
    }

    private void tick() {
        server.tick();
        for (var entry : sent.entrySet()) {
            UUID viewer = entry.getKey();
            for (byte[] packet : entry.getValue()) {
                var decoded = Wire.decode(packet);
                var frames = decoded instanceof Wire.VisualBatch batch ? batch.frames()
                        : List.of(((Wire.VisualData)decoded).payload());
                for (var bytes : frames) {
                    var frame = VisualWire.decode(bytes);
                    assertTrue(replicas.get(viewer).accept(frame,now),frame::toString);
                    if (frame.operation() instanceof VisualWire.Clear) clears.merge(viewer,1,Integer::sum);
                    if (frame.operation() instanceof VisualWire.Prepare p)
                        server.assetReady(viewer,new Wire.VisualAssetReady(1,p.asset(),p.hash(),p.request(),true));
                }
            }
        }
        sent.clear();
        now += 50;
    }

    private VisualMesh.Asset mesh(String name, float tip) {
        var skin = new VisualMesh.Png(1,1,VisualMeshCodecTest.png());
        var triangle = new VisualMesh.Part("skin",
                List.of(new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(0,tip,0,0,1),
                        new VisualMesh.Vertex(1,0,0,1,0)),List.of(new VisualMesh.Triangle(0,1,2)));
        return new VisualMesh.Asset(new ActionId("patient:"+name),List.of(triangle),skin);
    }

    private Asset rig(String name, VisualMesh.Asset mesh) {
        var part = new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,
                List.of(new Model(mesh.id().value(),1,Vec.ZERO,"skin")),1,View.ALWAYS,0,0);
        return new Asset(new ActionId("patient:rig_"+name),List.of(part));
    }

    private Instance visible(UUID id, Asset rig, int generation) {
        return new Instance(id,generation,rig.id(),Attachment.world("minecraft:overworld",Vec.ZERO),
                Transform.IDENTITY,List.of());
    }

    @Test void rotatingOneHundredClipsPreservesUnrelatedViewersAndLiveInstances() {
        UUID actor = join(15), spectator = join(15), stationary = UUID.randomUUID();
        var staticMesh = mesh("other",.8f);
        var staticRig = rig("other",staticMesh);
        server.registerMesh(staticMesh);
        server.register(staticRig);
        for (UUID id : List.of(actor,spectator)) {
            assertTrue(server.prepare(id,staticRig.id()));
            assertTrue(server.put(id,visible(stationary,staticRig,1)));
        }
        tick();
        for (int i=0; i<100; i++) {
            var mesh=mesh("school_"+i,1);
            var rig=rig("school_"+i,mesh);
            server.registerMesh(mesh);
            server.register(rig);
            assertTrue(server.prepare(actor,rig.id()));
            tick();
            assertTrue(server.ready(actor,rig.id()));
            assertTrue(server.ready(spectator,staticRig.id()));
            UUID instance=UUID.randomUUID();
            assertTrue(server.put(actor,visible(instance,rig,1)));
            tick();
            assertTrue(replicas.get(actor).instances().containsKey(instance));
            server.unregister(rig.id());
            server.unregisterMesh(mesh.id());
            tick();
            assertFalse(replicas.get(actor).instances().containsKey(instance));
            assertFalse(server.ready(actor,rig.id()));
            assertTrue(replicas.get(actor).instances().containsKey(stationary));
            assertTrue(replicas.get(spectator).instances().containsKey(stationary));
        }
        assertEquals(1,clears.get(spectator));
        assertEquals(1, clears.get(actor), "Free space lets new clips preserve ready and queued work");
    }

    @Test void reusingAMeshNameReloadsOnlyItsOriginalViewerWithTheNewGeometry() {
        UUID viewer=join(10),other=join(10);
        UUID instance=UUID.randomUUID();
        var old=mesh("socket",.6f);
        var cut=rig("first",old);
        server.registerMesh(old);
        server.register(cut);
        assertTrue(server.prepare(viewer,cut.id()));
        tick();
        assertTrue(server.put(viewer,visible(instance,cut,1)));
        tick();
        server.unregisterMesh(old.id());
        var next=mesh("socket",1.2f);
        var newRig=rig("second",next);
        server.registerMesh(next);
        server.register(newRig);
        assertTrue(server.prepare(other,newRig.id()));
        assertTrue(server.prepare(viewer,newRig.id()));
        tick();
        for (var id : List.of(viewer,other)) {
            assertEquals(next,replicas.get(id).meshes().get(next.id()));
            assertTrue(server.ready(id,newRig.id()));
        }
        assertFalse(replicas.get(viewer).instances().containsKey(instance));
        assertEquals(1,clears.get(other));
        assertEquals(2,clears.get(viewer));
    }

    @Test void negotiatedRetirementReusesNamesWithoutClearingAnUnrelatedPreparedRig() {
        UUID viewer = join(Visuals.DEFINITION_RETIREMENT_VERSION);
        var fixed = mesh("pinned", .9f);
        var active = rig("pinned", fixed);
        var replaced = mesh("reused", .6f);
        var rolling = rig("reused", replaced);
        for (var mesh : List.of(fixed, replaced)) server.registerMesh(mesh);
        for (var asset : List.of(active, rolling)) {
            server.register(asset);
            assertTrue(server.prepare(viewer, asset.id()));
        }
        tick();
        UUID held = UUID.randomUUID(), changed = UUID.randomUUID();
        assertTrue(server.put(viewer, visible(held, active, 1)));
        assertTrue(server.put(viewer, visible(changed, rolling, 1)));
        tick();
        server.unregisterMesh(replaced.id());
        var replacement = mesh("reused", 1.4f);
        server.registerMesh(replacement);
        server.register(rolling);
        assertTrue(server.prepare(viewer, rolling.id()));
        assertTrue(server.put(viewer, visible(changed, rolling, 2)));
        tick();

        assertEquals(1, clears.get(viewer));
        assertTrue(server.ready(viewer, active.id()));
        assertEquals(replacement, replicas.get(viewer).meshes().get(replacement.id()));
        assertEquals(1L, replicas.get(viewer).instances().get(held).generation());
        assertEquals(2L, replicas.get(viewer).instances().get(changed).generation());
    }

    @Test void capacityPressureReleasesOnlyUnpinnedDefinitionsWithoutResendingTheLiveSet() {
        UUID viewer = join(Visuals.DEFINITION_RETIREMENT_VERSION);
        var fixed = mesh("keep", 1f);
        var retained = rig("keep", fixed);
        server.registerMesh(fixed);
        server.register(retained);
        assertTrue(server.prepareProfileAsset(viewer, 1, retained.id(), server.definitionDigest(retained.id()).orElseThrow()));
        assertTrue(server.pinProfileAsset(viewer, 1, retained.id()));
        tick();
        for (int i = 0; i < VisualMeshAssembly.MAX_ASSETS + 5; i++) {
            var next = mesh("pressure_" + i, 1f);
            var temporary = rig("pressure_" + i, next);
            server.registerMesh(next);
            server.register(temporary);
            assertTrue(server.prepare(viewer, temporary.id()));
            tick();
            assertTrue(server.ready(viewer, temporary.id()));
            assertTrue(server.ready(viewer, retained.id()));
        }
        assertEquals(1, clears.get(viewer));
        assertEquals(VisualMeshAssembly.MAX_ASSETS, replicas.get(viewer).meshes().size());
        assertEquals(fixed, replicas.get(viewer).meshes().get(fixed.id()));
    }

    @Test void delayedProtectedDispatchCannotConsumeTheFirstChunkOfANewerSnapshot() {
        var flight = new ArrayDeque<Flight>();
        server.protectedDispatch((id,packet,ok,failed) -> {
            flight.add(new Flight(packet,ok));
            return true;
        });
        UUID viewer=join(15);
        var mesh=VisualMeshStreamTest.mesh();
        var asset=VisualMeshStreamTest.asset();
        server.registerMesh(mesh);
        server.register(asset);
        assertTrue(server.prepare(viewer,asset.id()));
        boolean overlapped=false;
        for (int t=0; t<90 && !server.ready(viewer,asset.id()); t++) {
            server.tick();
            if (!flight.isEmpty()) {
                var next=flight.remove();
                Wire.Packet packet=Wire.decode(next.wire());
                var frames=packet instanceof Wire.VisualBatch batch ? batch.frames()
                        : List.of(((Wire.VisualData)packet).payload());
                boolean containsMesh=frames.stream().map(VisualWire::decode)
                        .anyMatch(f -> f.operation() instanceof VisualWire.MeshChunk);
                if (containsMesh && !overlapped) {
                    server.snapshot(viewer);
                    overlapped=true;
                }
                for (var bytes:frames) {
                    var frame=VisualWire.decode(bytes);
                    assertTrue(replicas.get(viewer).accept(frame,now),frame.operation().getClass()::getSimpleName);
                    if (frame.operation() instanceof VisualWire.Prepare ack)
                        server.assetReady(viewer,new Wire.VisualAssetReady(1,ack.asset(),ack.hash(),ack.request(),true));
                }
                next.success().accept(now);
            }
            now+=50;
        }
        assertTrue(overlapped);
        assertTrue(server.ready(viewer,asset.id()));
        assertEquals(mesh,replicas.get(viewer).meshes().get(mesh.id()));
    }
}
