package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Visuals.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import static org.junit.jupiter.api.Assertions.*;

class VisualPresentationTest {
    private static Asset asset() {
        return new Asset(new ActionId("consumer:seal"), List.of(new Part("marker", "", Bone.INHERIT,
                Kind.MODEL, Transform.IDENTITY, List.of(new Model("minecraft:diamond", 1, Vec.ZERO)),
                1, View.FIRST_PERSON, 0, 0)));
    }
    @Test void profileAndOwnerOnlyNodesAreNegotiatedAndSurviveSnapshotWithoutMutatingWorld() {
        UUID viewer = UUID.randomUUID(), old = UUID.randomUUID(), id = UUID.randomUUID(), actor = UUID.randomUUID();
        var now = new AtomicLong(1000); var bytes = new HashMap<UUID,List<byte[]>>();
        var service = new ServerVisuals(v -> true, (v,b) -> bytes.computeIfAbsent(v,k -> new ArrayList<>()).add(b), now::get);
        service.register(asset()); service.negotiate(viewer,17,7); service.negotiate(old,18,6);
        var world = new Instance(id,1,asset().id(),Attachment.entity("minecraft:overworld",actor,Bone.RIGHT_ARM,Vec.ZERO),Transform.IDENTITY,List.of());
        assertFalse(service.put(old, world)); assertTrue(service.put(viewer, world));
        var profile = new Presentation(id,new Vec(.48,-.32,-.95),.8f);
        assertFalse(service.presentation(old,profile)); assertTrue(service.presentation(viewer,profile));
        var replica = new VisualReplica(); replica.reset(17);
        for(int pass=0;pass<2;pass++) {
            service.tick();
            for(var b:bytes.getOrDefault(viewer,List.of())) {
                var frame=VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload());
                assertTrue(replica.accept(frame,now.get()));
            }
            assertEquals(world,replica.instances().get(id)); assertEquals(profile,replica.presentation(id));
            bytes.clear(); now.addAndGet(1000); service.snapshot(viewer);
        }
        service.remove(viewer,id); bytes.clear(); service.tick();
        for(var b:bytes.get(viewer))assertTrue(replica.accept(VisualWire.decode(((Wire.VisualData)Wire.decode(b)).payload()),now.get()));
        assertNull(replica.presentation(id));
    }
    @Test void firstPersonMarkerIsLocalToOwnerAndDetachedCameraUsesWorldPolicy() {
        assertTrue(VisualVisibility.visible(View.FIRST_PERSON,Kind.MODEL,VisualVisibility.filterOwner(true,true,false)));
        assertFalse(VisualVisibility.visible(View.FIRST_PERSON,Kind.MODEL,VisualVisibility.filterOwner(false,true,false)));
        assertFalse(VisualVisibility.visible(View.FIRST_PERSON,Kind.MODEL,VisualVisibility.filterOwner(true,false,false)));
        assertFalse(VisualVisibility.visible(View.FIRST_PERSON,Kind.MODEL,VisualVisibility.filterOwner(true,true,true)));
        assertTrue(VisualVisibility.visible(View.THIRD_PERSON,Kind.MODEL,false));
        assertFalse(VisualVisibility.visible(View.THIRD_PERSON,Kind.MODEL,true));
        var definition = VisualWire.encode(new VisualWire.Frame(1,0,0,new VisualWire.Define(asset())));
        assertEquals(7,definition[0]); definition[0]=6;
        assertThrows(IllegalArgumentException.class,()->VisualWire.decode(definition));
        assertThrows(IllegalArgumentException.class,()->new Presentation(UUID.randomUUID(),new Vec(0,0,0),1));
        assertThrows(IllegalArgumentException.class,()->new Presentation(UUID.randomUUID(),new Vec(0,-.4,-1),Float.NaN));
    }
}
