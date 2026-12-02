package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class VisualPartBudgetTest {
    static Asset asset(String key,int count,Kind kind,int segments) {
        var parts=new ArrayList<Part>();
        for(int i=0;i<count;i++)parts.add(new Part("part_"+i,"",Bone.INHERIT,kind,Transform.IDENTITY,
                List.of(new Model("minecraft:paper",1,Vec.ZERO)),segments,View.ALWAYS,0,0));
        return new Asset(new ActionId("test:"+key),parts);
    }
    static Instance instance(Asset asset){return new Instance(UUID.randomUUID(),1,asset.id(),
            Attachment.world("minecraft:overworld",Vec.ZERO),Transform.IDENTITY,List.of());}
    static ServerVisuals server(UUID viewer,int version){var result=new ServerVisuals(id->true,(id,bytes)->{},()->1000L);result.negotiate(viewer,1,version);return result;}

    @Test void twoCompleteCompositorFamiliesFitV9WithoutIncreasingTheInstanceBudget() {
        UUID viewer=UUID.randomUUID();var server=server(viewer,9);var asset=asset("composer",32,Kind.MODEL,1);server.register(asset);
        var replica=new VisualReplica();replica.reset(1);long sequence=0;
        assertTrue(replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Clear()),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Define(asset)),1000));
        for(int i=0;i<66;i++){var instance=instance(asset);assertTrue(server.put(viewer,instance));
            assertTrue(replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Put(instance)),1000));}
        assertEquals(2112,replica.instances().values().stream().mapToInt(i->VisualBudgets.parts(asset)).sum());
        assertEquals(256,Visuals.MAX_INSTANCES);
    }

    @Test void olderViewersKeepTheir2048PartBudgetEvenBelowTheir64InstanceLimit() {
        UUID viewer=UUID.randomUUID();var server=server(viewer,8);var asset=asset("legacy",32,Kind.RIBBON,2);server.register(asset);
        for(int i=0;i<32;i++)assertTrue(server.put(viewer,instance(asset)));
        assertFalse(server.put(viewer,instance(asset)));assertEquals(2048,VisualBudgets.drawableParts(8));
    }

    @Test void replacingRemovingAndUnregisteringInstancesReturnsTheirBudget() {
        UUID viewer=UUID.randomUUID();var server=server(viewer,8);
        var heavy=asset("heavy",32,Kind.RIBBON,2);var light=asset("light",16,Kind.MODEL,1);
        server.register(heavy);server.register(light);
        var all=new ArrayList<Instance>();
        for(int i=0;i<32;i++){var instance=instance(heavy);all.add(instance);assertTrue(server.put(viewer,instance));}
        assertFalse(server.put(viewer,instance(light)));
        var first=all.getFirst();
        assertTrue(server.put(viewer,new Instance(first.id(),first.generation(),light.id(),first.attachment(),first.transform(),first.nodes())));
        assertTrue(server.put(viewer,instance(light)));
        server.remove(viewer,all.get(1).id());
        assertTrue(server.put(viewer,instance(heavy)));
        server.unregister(heavy.id());
        assertTrue(server.put(viewer,instance(light)));
    }

    @Test void serverAndReplicaEnforceTheSame8192PeakIncludingInvisibleRibbonSegments() {
        UUID viewer=UUID.randomUUID();var server=server(viewer,9);
        var ribbon=asset("ribbon",32,Kind.RIBBON,24);var small=asset("small",16,Kind.MODEL,1);
        server.register(ribbon);server.register(small);var replica=new VisualReplica();replica.reset(1);long sequence=0;
        replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Clear()),1000);
        replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Define(ribbon)),1000);
        replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Define(small)),1000);
        for(int i=0;i<42;i++){var instance=instance(i<10?ribbon:small);assertTrue(server.put(viewer,instance));
            assertTrue(replica.accept(new VisualWire.Frame(1,sequence++,1000,new VisualWire.Put(instance)),1000));}
        assertEquals(8192,10*VisualBudgets.parts(ribbon)+32*VisualBudgets.parts(small));
        var overflow=instance(small);assertFalse(server.put(viewer,overflow));
        assertFalse(replica.accept(new VisualWire.Frame(1,sequence,1000,new VisualWire.Put(overflow)),1000));
        assertFalse(replica.synchronizedState());
    }

    @Test void replicaReleasesBudgetForRemovalExpiryAndReplacement() {
        var heavy=asset("heavy_replica",32,Kind.RIBBON,24);
        var light=asset("light_replica",16,Kind.MODEL,1);
        var replica=new VisualReplica();replica.reset(1);long seq=0;
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Clear()),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Define(heavy)),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Define(light)),1000));
        var all=new ArrayList<Instance>();
        for(int i=0;i<10;i++){var entry=instance(heavy);all.add(entry);assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Put(entry)),1000));}
        for(int i=0;i<32;i++)assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Put(instance(light))),1000));
        var first=all.getFirst();
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Put(new Instance(first.id(),1,light.id(),first.attachment(),first.transform(),first.nodes()))),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Put(instance(light))),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Remove(all.get(1).id(),1)),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Put(instance(heavy))),1000));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,1000,new VisualWire.Lease(List.of(all.get(2).id()),1000)),1000));
        assertTrue(replica.expire(2000).contains(all.get(2).id()));
        assertTrue(replica.accept(new VisualWire.Frame(1,seq++,2000,new VisualWire.Put(instance(heavy))),2000));
    }
}
