package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class VisualMaterialTest {
    private final ActionId meshId = new ActionId("consumer:mesh"), assetId = new ActionId("consumer:asset");
    private final UUID viewer = UUID.randomUUID(), old = UUID.randomUUID(), id = UUID.randomUUID();
    private final AtomicLong now = new AtomicLong(1000);
    private final List<byte[]> bytes = new ArrayList<>();
    private final ServerVisuals service = new ServerVisuals(v->true,(v,b)->{if(v.equals(viewer))bytes.add(b);},now::get);
    private VisualMesh.Asset mesh() {
        return new VisualMesh.Asset(meshId,List.of(new VisualMesh.Part("body",List.of(
                new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(1,0,0,1,0),new VisualMesh.Vertex(0,1,0,0,1)),
                List.of(new VisualMesh.Triangle(0,1,2)))),new VisualMesh.Png(1,1,VisualMeshCodecTest.png()));
    }
    private Asset asset() {
        return new Asset(assetId,List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,
                List.of(new Model(meshId.value(),1,Vec.ZERO,"body")),1,View.ALWAYS,0,0)));
    }
    private Instance instance(long gen) {return new Instance(id,gen,assetId,Attachment.world("minecraft:overworld",Vec.ZERO),Transform.IDENTITY,List.of());}
    private Material material() {return new Material(id,"body",Lighting.EMISSIVE,1);}
    private void setup() {service.registerMesh(mesh());service.register(asset());service.negotiate(viewer,17,8);service.negotiate(old,18,7);}
    private void drain(VisualReplica replica) {
        service.tick();for(var b:bytes)assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),now.get()));bytes.clear();
    }
    @Test void appendOnlyCodecAndNumericBoundsPreserveV7Compatibility() {
        var frame=new VisualWire.Frame(17,1,1000,new VisualWire.MaterialState(material()));
        var encoded=VisualWire.encode(frame);assertEquals(8,encoded[0]);assertEquals(17,encoded[25]);assertEquals(frame,VisualWire.decode(encoded));
        encoded[0]=7;assertThrows(IllegalArgumentException.class,()->VisualWire.decode(encoded));
        assertThrows(IllegalArgumentException.class,()->new Material(id,"body",Lighting.WORLD,Float.NaN));
        assertThrows(IllegalArgumentException.class,()->new Material(id,"body",Lighting.WORLD,Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,()->new Material(id,"body",Lighting.WORLD,-.1f));
        assertThrows(IllegalArgumentException.class,()->new Material(id,"body",Lighting.WORLD,1.01f));
        assertEquals(0,new Material(id,"body",Lighting.WORLD,0).brightness());
        setup();service.put(old,instance(1));assertFalse(service.material(old,material()));
        assertFalse(service.material(viewer,material()));
    }
    @Test void materialCoalescesAndSnapshotsWithoutChangingInstanceOrSurfaceClock() {
        setup();service.put(viewer,instance(1));
        var surface=new Surface(id,"body",1,1,.25f);assertTrue(service.surfaceAt(viewer,surface,300));
        assertTrue(service.material(viewer,material()));assertTrue(service.material(viewer,material()));
        var replica=new VisualReplica();replica.reset(17);service.tick();
        assertEquals(1,bytes.stream().map(b->VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()).operation()).filter(VisualWire.MaterialState.class::isInstance).count());
        for(var b:bytes)assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),now.get()));bytes.clear();
        assertEquals(material(),replica.material(id,"body"));assertEquals(instance(1),replica.instances().get(id));assertEquals(700,replica.surface(id,"body").startedMillis());
        now.set(1400);service.snapshot(viewer);drain(replica);
        assertEquals(material(),replica.material(id,"body"));assertEquals(700,replica.surface(id,"body").startedMillis());
        var world=new Material(id,"body",Lighting.WORLD,.7f);service.material(viewer,world);drain(replica);assertEquals(world,replica.material(id,"body"));
        service.put(viewer,instance(2));drain(replica);assertNull(replica.material(id,"body"));
        service.material(viewer,material());drain(replica);service.remove(viewer,id);drain(replica);assertNull(replica.material(id,"body"));
    }
    @Test void leaseAndClearRemoveMaterialsAndLatePacketDoesNotReviveExpiredInstance() {
        setup();service.put(viewer,instance(1));service.material(viewer,material());service.lease(viewer,List.of(id),1000);
        var replica=new VisualReplica();replica.reset(17);drain(replica);assertEquals(material(),replica.material(id,"body"));
        now.set(2001);replica.expire(now.get());assertNull(replica.material(id,"body"));
        assertTrue(replica.accept(new VisualWire.Frame(17,replica.sequence()+1,now.get(),new VisualWire.MaterialState(material())),now.get()));
        assertTrue(replica.instances().isEmpty());assertNull(replica.material(id,"body"));
        replica.reset(18);assertNull(replica.material(id,"body"));
    }
    @Test void relayMapsOnlyOwnedMeshNodesAndPreservesMaterial() {
        service.negotiate(viewer,17,8);var relay=new BackendVisualRelay(service);
        for(var chunk:VisualMeshAssembly.chunks(mesh()))relay.accept(viewer,"arena",chunk);
        relay.accept(viewer,"arena",new VisualWire.Define(asset()));relay.accept(viewer,"arena",new VisualWire.Put(instance(1)));
        relay.accept(viewer,"arena",new VisualWire.MaterialState(material()));var replica=new VisualReplica();replica.reset(17);drain(replica);
        var mapped=replica.instances().keySet().iterator().next();assertNotEquals(id,mapped);
        assertEquals(new Material(mapped,"body",Lighting.EMISSIVE,1),replica.material(mapped,"body"));
        relay.clear(viewer);drain(replica);assertNull(replica.material(mapped,"body"));
    }
}
