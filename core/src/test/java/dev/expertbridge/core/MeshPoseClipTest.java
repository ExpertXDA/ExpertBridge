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
}
