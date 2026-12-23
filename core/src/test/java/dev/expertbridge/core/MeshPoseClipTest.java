package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class MeshPoseClipTest {
    private static VisualMesh.Part part(String key,float y){
        return new VisualMesh.Part(key,List.of(new VisualMesh.Vertex(0,y,0,.5f,.5f),new VisualMesh.Vertex(1,y,0,.5f,.5f),
                new VisualMesh.Vertex(0,y,1,.5f,.5f)),List.of(new VisualMesh.Triangle(0,1,2)));
    }
    private static VisualMesh.Asset asset(String name){
        return new VisualMesh.Asset(new ActionId("test:poses"),List.of(part(name,0),part(name+"_1",1),part(name+"_2",2)),
                new VisualMesh.Png(1,1,VisualMeshCodecTest.png()));
    }
    @Test void wrapSeeksToSameFrameWhileOneShotHoldsFinalPose(){
        var mesh=asset("kfloop_1200_wing");var loop=MeshPoseClip.read(mesh,mesh.parts().getFirst());
        assertEquals(new MeshPoseClip.Sample(0,1,.5f),loop.sample(.2));
        assertEquals(new MeshPoseClip.Sample(2,0,.5f),loop.sample(1));
        assertEquals(new MeshPoseClip.Sample(0,1,0),loop.sample(1.2));
        var other=asset("kfhold_1200_wing");var once=MeshPoseClip.read(other,other.parts().getFirst());
        assertEquals(new MeshPoseClip.Sample(2,2,0),once.sample(9));
        assertEquals(new MeshPoseClip.Sample(1,2,0),once.sample(.6));
    }
    @Test void unrelatedOrDifferentlyIndexedGeometryStaysStatic(){
        var ordinary=asset("wing");assertNull(MeshPoseClip.read(ordinary,ordinary.parts().getFirst()));
        var base=part("kfhold_900_wing",0);
        var broken=new VisualMesh.Part("kfhold_900_wing_1",base.vertices(),List.of(new VisualMesh.Triangle(2,1,0)));
        var asset=new VisualMesh.Asset(ordinary.id(),List.of(base,broken),ordinary.texture());
        assertNull(MeshPoseClip.read(asset,base));
    }

    @Test void lowerDetailPoseKeepsTheBaseTimelineAndIncompleteAlternatesAreIgnored() {
        String base = "kfloop_1200_wing";
        String far = VisualMesh.detailPartKey(base, 24);
        String incomplete = VisualMesh.detailPartKey(base, 40);
        var frames = new ArrayList<VisualMesh.Part>();
        for (int i = 0; i < 2; i++) {
            String suffix = i == 0 ? "" : "_1";
            var geometry = part(base + suffix, i);
            frames.add(new VisualMesh.Part(geometry.key(), geometry.vertices(),
                    List.of(new VisualMesh.Triangle(0, 1, 2), new VisualMesh.Triangle(2, 1, 0))));
            frames.add(part(far + suffix, i));
        }
        frames.add(part(incomplete, 0));
        var asset = new VisualMesh.Asset(new ActionId("test:detail"), frames,
                new VisualMesh.Png(1, 1, VisualMeshCodecTest.png()));
        var clips = new IdentityHashMap<VisualMesh.Part, MeshPoseClip>();
        for (var frame : frames) {
            var clip = MeshPoseClip.read(asset, frame);
            if (clip != null) clips.put(frame, clip);
        }
        var levels = MeshDetailLevels.index(asset, clips).get(base);
        var alternate = assertDoesNotThrow(levels::getFirst);
        assertEquals(1, levels.size());
        assertEquals(far, alternate.part().key());
        assertFalse(alternate.reaches(575));
        assertTrue(alternate.reaches(576));
        assertEquals(clips.get(frames.getFirst()).sample(1.1), clips.get(alternate.part()).sample(1.1));
        assertThrows(IllegalArgumentException.class, () -> VisualMesh.detailPartKey(base, 3));
    }
}
