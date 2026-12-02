package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class VisualTintTest {
    private final ActionId meshId=new ActionId("test:tint-mesh"),assetId=new ActionId("test:tint-asset");
    private final UUID viewer=UUID.randomUUID(),old=UUID.randomUUID(),id=UUID.randomUUID();
    private final AtomicLong now=new AtomicLong(1000);
    private final List<byte[]> bytes=new ArrayList<>();
    private final ServerVisuals service=new ServerVisuals(v->true,(v,b)->{if(v.equals(viewer))bytes.add(b);},now::get);
    private VisualMesh.Asset mesh() {
        return new VisualMesh.Asset(meshId,List.of(new VisualMesh.Part("body",List.of(
                new VisualMesh.Vertex(0,0,0,0,0),new VisualMesh.Vertex(1,0,0,1,0),new VisualMesh.Vertex(0,1,0,0,1)),
                List.of(new VisualMesh.Triangle(0,1,2)))),new VisualMesh.Png(1,1,VisualMeshCodecTest.png()));
    }
    private Asset asset() {
        return new Asset(assetId,List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,
                List.of(new Model(meshId.value(),1,Vec.ZERO,"body")),1,View.ALWAYS,0,0)));
    }
    private Instance instance(long generation) {return new Instance(id,generation,assetId,Attachment.world("minecraft:overworld",Vec.ZERO),Transform.IDENTITY,List.of());}
    private void setup(){service.registerMesh(mesh());service.register(asset());service.negotiate(viewer,17,9);service.negotiate(old,18,8);}
    private List<VisualWire.Frame> frames(){return bytes.stream().map(packet->VisualWire.decode(((Wire.VisualData)Wire.decode(packet)).payload())).toList();}
    private void drain(VisualReplica replica){service.tick();for(var frame:frames())assertTrue(replica.accept(frame,now.get()));bytes.clear();}

    @Test void tintUsesAppendedOpcode18AndVersion9AndOldClientsKeepTheirOriginalRendering() {
        var operation=new VisualWire.TintState(new Tint(id,"body",0x80abcdef));
        var frame=new VisualWire.Frame(17,1,1000,operation);byte[] encoded=VisualWire.encode(frame);
        assertEquals(9,encoded[0]);assertEquals(18,encoded[25]);assertEquals(frame,VisualWire.decode(encoded));
        encoded[0]=8;assertThrows(IllegalArgumentException.class,()->VisualWire.decode(encoded));
        setup();assertTrue(service.put(old,instance(1)));assertFalse(service.tint(old,operation.tint()));
        assertFalse(service.tint(viewer,operation.tint()));
    }

    @Test void tintCoalescesAndSnapshotsWithoutResettingTheInstanceOrSurfaceClock() {
        setup();service.put(viewer,instance(1));service.surfaceAt(viewer,new Surface(id,"body",1,1,.25f),300);
        assertTrue(service.tint(viewer,new Tint(id,"body",0xffff0000)));
        assertTrue(service.tint(viewer,new Tint(id,"body",0xff00ff00)));
        assertTrue(service.tint(viewer,new Tint(id,"body",0xff00ff00)));
        service.tick();assertEquals(1,frames().stream().filter(frame->frame.operation() instanceof VisualWire.TintState).count());
        var replica=new VisualReplica();replica.reset(17);for(var frame:frames())assertTrue(replica.accept(frame,now.get()));bytes.clear();
        assertEquals(new Tint(id,"body",0xff00ff00),replica.tint(id,"body"));assertEquals(instance(1),replica.instances().get(id));
        assertEquals(700,replica.surface(id,"body").startedMillis());
        now.set(1400);service.snapshot(viewer);drain(replica);
        assertEquals(new Tint(id,"body",0xff00ff00),replica.tint(id,"body"));assertEquals(700,replica.surface(id,"body").startedMillis());
        service.put(viewer,instance(2));drain(replica);assertNull(replica.tint(id,"body"));
    }

    @Test void leaseExpiryAndLateTintCannotReviveAnExpiredInstance() {
        setup();service.put(viewer,instance(1));service.tint(viewer,new Tint(id,"body",0xffffffff));service.lease(viewer,List.of(id),1000);
        var replica=new VisualReplica();replica.reset(17);drain(replica);assertNotNull(replica.tint(id,"body"));
        now.set(2001);replica.expire(now.get());assertNull(replica.tint(id,"body"));
        assertTrue(replica.accept(new VisualWire.Frame(17,replica.sequence()+1,now.get(),new VisualWire.TintState(new Tint(id,"body",0xff123456))),now.get()));
        assertTrue(replica.instances().isEmpty());assertNull(replica.tint(id,"body"));
        replica.reset(18);assertNull(replica.tint(id,"body"));
    }

    @Test void backendTintTargetsOnlyItsMappedMeshInstanceAndCleanupRevokesIt() {
        service.negotiate(viewer,17,9);var relay=new BackendVisualRelay(service);
        for(var chunk:VisualMeshAssembly.chunks(mesh()))relay.accept(viewer,"arena",chunk);
        relay.accept(viewer,"arena",new VisualWire.Define(asset()));relay.accept(viewer,"arena",new VisualWire.Put(instance(1)));
        relay.accept(viewer,"arena",new VisualWire.TintState(new Tint(id,"body",0x77abc012)));
        var replica=new VisualReplica();replica.reset(17);drain(replica);UUID mapped=replica.instances().keySet().iterator().next();
        assertNotEquals(id,mapped);assertEquals(new Tint(mapped,"body",0x77abc012),replica.tint(mapped,"body"));
        relay.clear(viewer);drain(replica);assertNull(replica.tint(mapped,"body"));
    }
}
