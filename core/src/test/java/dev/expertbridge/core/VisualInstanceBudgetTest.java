package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class VisualInstanceBudgetTest {
    private static final ActionId ASSET = new ActionId("test:instance-budget");
    private static Asset asset() {
        return new Asset(ASSET,List.of(new Part("body","",Bone.INHERIT,Kind.MODEL,Transform.IDENTITY,
                List.of(new Model("minecraft:paper",1,Vec.ZERO)),1,View.ALWAYS,0,0)));
    }
    private static Instance instance(UUID id,long generation) {
        return new Instance(id,generation,ASSET,Attachment.world("minecraft:overworld",Vec.ZERO),Transform.IDENTITY,List.of());
    }

    @Test void serverAndReplicaAgreeAt65And256AndThe257thNewIdentityIsRefused() {
        UUID viewer=UUID.randomUUID();var now=new AtomicLong(1000);var bytes=new ArrayList<byte[]>();
        var server=new ServerVisuals(v->true,(v,b)->bytes.add(b),now::get);
        server.negotiate(viewer,7,9);server.register(asset());
        List<UUID> ids=new ArrayList<>();
        for(int i=0;i<256;i++) {
            UUID id=UUID.randomUUID();ids.add(id);
            assertTrue(server.put(viewer,instance(id,1)),"accepted identity "+(i+1));
            if(i==64) assertEquals(65L,server.diagnostics().get("instances"));
        }
        assertEquals(256L,server.diagnostics().get("instances"));
        assertFalse(server.put(viewer,instance(UUID.randomUUID(),1)));
        assertTrue(server.put(viewer,instance(ids.getFirst(),2)),"An existing identity may update at capacity");
        var replica=new VisualReplica();replica.reset(7);
        for(int window=0;window<6&&replica.instances().size()<256;window++) {
            now.addAndGet(1000);server.tick();
            for(byte[] packet:bytes) assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(packet)).payload()),now.get()));
            bytes.clear();
        }
        assertEquals(256,replica.instances().size());
        assertEquals(2,replica.instances().get(ids.getFirst()).generation());
        assertFalse(replica.accept(new VisualWire.Frame(7,replica.sequence()+1,now.get(),new VisualWire.Put(instance(UUID.randomUUID(),1))),now.get()));
        assertFalse(replica.synchronizedState(),"An over-budget wire snapshot requests authoritative resync");
    }

    @Test void removingOneInstanceReleasesExactlyOneSlotWithoutRevivingATombstonedGeneration() {
        UUID viewer=UUID.randomUUID();var server=new ServerVisuals(v->true,(v,b)->{},()->1000);
        server.negotiate(viewer,1,9);server.register(asset());
        List<UUID> ids=new ArrayList<>();
        for(int i=0;i<256;i++){UUID id=UUID.randomUUID();ids.add(id);assertTrue(server.put(viewer,instance(id,1)));}
        UUID removed=ids.getFirst();server.remove(viewer,removed);
        assertFalse(server.put(viewer,instance(removed,1)));
        assertTrue(server.put(viewer,instance(UUID.randomUUID(),1)));
        assertFalse(server.put(viewer,instance(UUID.randomUUID(),1)));
        assertEquals(256L,server.diagnostics().get("instances"));
    }

    @Test void version8ClientsRetainTheirHistorical64InstanceBudget() {
        UUID viewer=UUID.randomUUID();var server=new ServerVisuals(v->true,(v,b)->{},()->1000);
        server.negotiate(viewer,1,8);server.register(asset());
        for(int i=0;i<64;i++)assertTrue(server.put(viewer,instance(UUID.randomUUID(),1)));
        assertFalse(server.put(viewer,instance(UUID.randomUUID(),1)),
                "Older replicas hardcode64; admitting65 would cause repeated snapshot invalidation");
    }
}
