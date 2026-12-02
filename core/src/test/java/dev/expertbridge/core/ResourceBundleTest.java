package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceBundleTest {
    static List<VisualWire.Operation> drain(List<byte[]> sent) {
        var result = new ArrayList<VisualWire.Operation>();
        for (var b : sent) {
            var packet = Wire.decode(b);
            if (packet instanceof Wire.VisualBatch batch)
                for (byte[] frame : batch.frames()) result.add(VisualWire.decode(frame).operation());
            else if (packet instanceof Wire.VisualData frame) result.add(VisualWire.decode(frame.payload()).operation());
        }
        sent.clear(); return result;
    }
    @Test void cacheHitSendsOnlyReferenceAndMissStreamsInOrderAcrossTicks() {
        var sent=new ArrayList<byte[]>(); var now=new AtomicLong(0); UUID one=UUID.randomUUID();
        var server=new ServerVisuals(v -> true,(v,b)->sent.add(b),now::get);
        byte[] payload=new byte[60000]; new Random(12).nextBytes(payload); String hash=VisualMeshAssembly.sha256(payload);
        server.cachedHashes(one,7,List.of(hash)); server.negotiate(one,7,13);
        assertTrue(server.installResourceBundle(one,"example",payload)); server.tick();
        var ops=drain(sent); assertTrue(ops.stream().anyMatch(VisualWire.ResourceReference.class::isInstance));
        assertFalse(ops.stream().anyMatch(VisualWire.ResourceChunk.class::isInstance));
        UUID two=UUID.randomUUID(); server.negotiate(two,8,13); assertTrue(server.installResourceBundle(two,"example",payload));
        var chunks=new ArrayList<VisualWire.ResourceChunk>();
        for(int i=0;i<6;i++) { now.addAndGet(1000); server.tick(); drain(sent).stream().filter(VisualWire.ResourceChunk.class::isInstance).map(VisualWire.ResourceChunk.class::cast).forEach(chunks::add); }
        assertEquals(4,chunks.size()); for(int i=0;i<chunks.size();i++) assertEquals(i,chunks.get(i).index());
        var out=new java.io.ByteArrayOutputStream(); for(var chunk:chunks) out.writeBytes(chunk.bytes()); assertArrayEquals(payload,out.toByteArray());
    }
    @Test void inventoryIsBoundedAndWireRejectsTrailingData() {
        var hashes=List.of("a".repeat(64),"b".repeat(64)); assertEquals(hashes,MeshCacheWire.decode(MeshCacheWire.encode(hashes)));
        assertThrows(IllegalArgumentException.class,()->MeshCacheWire.decode(new byte[]{0,0,1}));
        var op=new VisualWire.ResourceReference("example",hashes.getFirst());
        assertEquals(op,VisualWire.decode(VisualWire.encode(new VisualWire.Frame(7,1,0,op))).operation());
    }
    @Test void moreThanThreeHundredDifferentResourcesEvictIdleStateButKeepLiveInstances() {
        var sent=new ArrayList<byte[]>(); var now=new AtomicLong(1000); UUID viewer=UUID.randomUUID();
        var service=new ServerVisuals(v->true,(v,b)->sent.add(b),now::get);
        var replica=new VisualReplica(); replica.reset(17); service.negotiate(viewer,17,13);
        UUID live=UUID.randomUUID();
        for (int i=0;i<320;i++) {
            var meshId=new ActionId("example:mesh/"+i); var assetId=new ActionId("example:asset/"+i);
            var part=new VisualMesh.Part("p",List.of(new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(1,0,0,1,0),new VisualMesh.Vertex(0,1,0,0,1)),List.of(new VisualMesh.Triangle(0,1,2)));
            assertTrue(service.registerMesh(new VisualMesh.Asset(meshId,List.of(part),new VisualMesh.Png(1,1,VisualMeshCodecTest.png()))));
            var definition=new dev.expertbridge.api.Visuals.Asset(assetId,List.of(new dev.expertbridge.api.Visuals.Part("p","",dev.expertbridge.api.Visuals.Bone.INHERIT,dev.expertbridge.api.Visuals.Kind.MODEL,dev.expertbridge.api.Visuals.Transform.IDENTITY,List.of(new dev.expertbridge.api.Visuals.Model(meshId.value(),1,dev.expertbridge.api.Visuals.Vec.ZERO,"p")),1,dev.expertbridge.api.Visuals.View.ALWAYS,0,0)));
            service.register(definition); UUID id=i==0?live:UUID.randomUUID();
            assertTrue(service.put(viewer,new dev.expertbridge.api.Visuals.Instance(id,1,assetId,dev.expertbridge.api.Visuals.Attachment.entity("minecraft:overworld",viewer,dev.expertbridge.api.Visuals.Bone.BODY_CENTER,dev.expertbridge.api.Visuals.Vec.ZERO),dev.expertbridge.api.Visuals.Transform.IDENTITY,List.of())),"put "+i);
            now.addAndGet(1000); service.tick();
            for (var packet : sent) { var batch=(Wire.VisualBatch)Wire.decode(packet); for (byte[] frame : batch.frames()) assertTrue(replica.accept(VisualWire.decode(frame),now.get())); }
            sent.clear();
            assertTrue(replica.instances().containsKey(live));
            if(i>0) { service.remove(viewer,id); now.addAndGet(1000); service.tick(); for (var packet : sent) { var batch=(Wire.VisualBatch)Wire.decode(packet); for (byte[] frame : batch.frames()) assertTrue(replica.accept(VisualWire.decode(frame),now.get())); } sent.clear(); }
        }
        assertEquals(1,replica.instances().size()); assertTrue(replica.instances().containsKey(live));
    }
    @Test void proxyMeshIdentityIsStableAcrossBackendsAndChangesWithDefinition() {
        var original=VisualMeshStreamTest.mesh(); var same=new VisualMesh.Asset(original.id(),original.parts(),original.texture());
        assertEquals(VisualMeshAssembly.scopedMesh(original),VisualMeshAssembly.scopedMesh(same));
        var changed=new VisualMesh.Asset(new ActionId("consumer:other"),original.parts(),original.texture());
        assertNotEquals(VisualMeshAssembly.scopedMesh(original),VisualMeshAssembly.scopedMesh(changed));
    }
    @Test void rejectedBundleRetriesWithoutReferenceAndStopsAfterThreeAttempts() {
        var sent=new ArrayList<byte[]>(); var now=new AtomicLong(1000); UUID viewer=UUID.randomUUID();
        var service=new ServerVisuals(v->true,(v,b)->sent.add(b),now::get);
        byte[] data=new byte[128]; String hash=VisualMeshAssembly.sha256(data);
        service.cachedHashes(viewer,9,List.of(hash)); service.negotiate(viewer,9,13);
        for(int attempt=0;attempt<3;attempt++) {
            assertTrue(service.installResourceBundle(viewer,"example",data));
            service.tick(); var ops=drain(sent);
            if(attempt==0) assertTrue(ops.stream().anyMatch(VisualWire.ResourceReference.class::isInstance));
            else assertTrue(ops.stream().anyMatch(VisualWire.ResourceChunk.class::isInstance));
            service.resourceReady(viewer,9,"example",hash,false); now.addAndGet(5000);
        }
        assertFalse(service.installResourceBundle(viewer,"example",data));
    }
    @Test void relayBusyDoesNotConsumeDeliveryAttemptsOrRetryByItself() {
        var sent=new ArrayList<byte[]>(); var now=new AtomicLong(1000); var viewer=UUID.randomUUID();
        var service=new ServerVisuals(v->true,(v,b)->sent.add(b),now::get); service.negotiate(viewer,22,13);
        byte[] data=new byte[200]; String hash=VisualMeshAssembly.sha256(data);
        for (int i=0;i<5;i++) {
            assertTrue(service.installResourceBundle(viewer,"example",data));
            service.resourceBusy(viewer,22,"example",hash); now.addAndGet(5000); service.tick();
            assertFalse(drain(sent).stream().anyMatch(VisualWire.ResourceChunk.class::isInstance));
        }
        assertTrue(service.installResourceBundle(viewer,"example",data)); service.tick();
        assertTrue(drain(sent).stream().anyMatch(VisualWire.ResourceChunk.class::isInstance));
    }
    @Test void guiBundlesRequireVersion14ButVersion13KeepsAudioAndMeshTransport() throws Exception {
        var sent=new ArrayList<byte[]>(); var now=new AtomicLong(1000); var viewer=UUID.randomUUID();
        var service=new ServerVisuals(v->true,(v,b)->sent.add(b),now::get); service.negotiate(viewer,22,13);
        byte[] gui=archiveEntry("assets/example/textures/gui/wheel.png");
        assertFalse(service.installResourceBundle(viewer,"example",gui)); service.tick();
        assertTrue(drain(sent).stream().noneMatch(op -> op instanceof VisualWire.ResourceChunk || op instanceof VisualWire.ResourceReference));
        assertTrue(service.installResourceBundle(viewer,"example",archiveEntry("audio/manifest.json")));
        assertTrue(service.installResourceBundle(viewer,"example",archiveEntry("mesh/body.mesh")));
        service.negotiate(viewer,22,14);
        assertTrue(service.installResourceBundle(viewer,"example",gui));
    }
    @Test void pcmBundlesRequireVersion15AndCannotBeAcknowledgedByOlderPeers() throws Exception {
        var viewer=UUID.randomUUID();var service=new ServerVisuals(v->true,(v,b)->{},()->0);
        byte[] archive=archiveEntry("media/music.pcm");String hash=VisualMeshAssembly.sha256(archive);
        service.negotiate(viewer,9,14);assertFalse(service.installResourceBundle(viewer,"example",archive));
        service.resourceReady(viewer,9,"example",hash,true);assertFalse(service.resourceReady(viewer,"example",hash));
        service.negotiate(viewer,9,15);assertTrue(service.installResourceBundle(viewer,"example",archive));assertFalse(service.resourceReady(viewer,"example",hash));
        service.resourceReady(viewer,9,"example",hash,true);assertTrue(service.resourceReady(viewer,"example",hash));
    }
    private static byte[] archiveEntry(String name) throws Exception {
        var bytes=new java.io.ByteArrayOutputStream();
        try(var zip=new java.util.zip.ZipOutputStream(bytes)) { zip.putNextEntry(new java.util.zip.ZipEntry(name));zip.write(new byte[]{1});zip.closeEntry(); }
        return bytes.toByteArray();
    }
}
