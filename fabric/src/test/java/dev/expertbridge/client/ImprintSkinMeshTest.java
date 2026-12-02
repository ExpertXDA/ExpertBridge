package dev.expertbridge.client;

import java.util.*;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.client.model.player.PlayerModel;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ImprintSkinMeshTest {
    @Test void bareAndSleevedShoulderTopsAreWeldedInsideTheBareTorso() {
        for (boolean slim : new boolean[] {false, true}) {
            var layer = LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64);
            var models = new EntityModelSet(Map.of(slim ? ModelLayers.PLAYER_SLIM : ModelLayers.PLAYER, layer));
            var mesh = new ImprintSkinMesh(models, slim);
            for (int arm : new int[] {2, 5}) {
                for (int mask : new int[] {0, ImprintSkinMesh.wearMask(arm)}) {
                    var vertices = mesh.quads().stream().filter(quad -> quad.mask() == mask)
                            .flatMap(quad -> Arrays.stream(quad.vertices()))
                            .filter(v -> v.a() == arm && v.b() == 1 && v.weight() == 1)
                            .distinct().toList();
                    assertTrue(vertices.stream().filter(v -> v.ay() >= .125f).count() >= 2);
                    assertTrue(vertices.stream().allMatch(v -> Math.abs(v.bx()) < .25f && Math.abs(v.bz()) < .125f));
                    float bottom = vertices.stream().map(ImprintSkinMesh.Vertex::by).min(Float::compare).orElseThrow();
                    float top = vertices.stream().map(ImprintSkinMesh.Vertex::by).max(Float::compare).orElseThrow();
                    assertTrue(top - bottom >= 3/16f);
                }
            }
        }
    }

    @Test void paintedClothesUseTheNativeBaseSkinAtlasOnBothWidths() {
        for(boolean slim:new boolean[]{true,false}) {
            var layer=LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE,slim),64,64);
            var models=new EntityModelSet(Map.of(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER,layer));
            var mesh=new ImprintSkinMesh(models,slim);
            for(int part:List.of(64,2,8,4,32,16)){
                // Wearing a layer changes the baked geometry, including joint subdivision at
                // expanded sleeves, but must map each face back onto the same atlas rectangle.
                var areas=new HashMap<String,float[]>();
                for(var quad:mesh.quads()){
                    int mask=quad.mask();
                    if(mask!=0&&mask!=part || ImprintSkinMesh.wearMask(quad.vertices()[0].a())!=part) continue;
                    String face=Float.toString(quad.nx())+","+quad.ny()+","+quad.nz();
                    var box=areas.computeIfAbsent(mask+"/"+face,k->new float[]{1,1,0,0});
                    for(var v:quad.vertices()){
                        float u=ImprintSkinMesh.pigmentU(mask,v.u()), tv=ImprintSkinMesh.pigmentV(mask,v.v());
                        box[0]=Math.min(box[0],u);box[1]=Math.min(box[1],tv);
                        box[2]=Math.max(box[2],u);box[3]=Math.max(box[3],tv);
                    }
                }
                assertEquals(12,areas.size());
                areas.forEach((key,box)->{
                    if(key.startsWith("0/")) assertArrayEquals(box,areas.get(part+key.substring(1)),.00001f,"part "+part+" face "+key);
                });
            }
        }
    }
    @Test void bakedWideAndSlimSkinsRetainAllOverlayUvsAndShareIdenticalJointSeams() {
        for(boolean slim:new boolean[]{true,false}) {
            var layer=LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE,slim),64,64);
            var models=new EntityModelSet(Map.of(slim?ModelLayers.PLAYER_SLIM:ModelLayers.PLAYER,layer));
            var mesh=new ImprintSkinMesh(models,slim);
            var masks=new HashSet<Integer>();boolean blended=false;float min=Float.MAX_VALUE,max=-Float.MAX_VALUE;
            for(var quad:mesh.quads()) {
                masks.add(quad.mask());assertEquals(4,quad.vertices().length);
                for(var v:quad.vertices()){
                    assertTrue(v.u()>=0&&v.u()<=1&&v.v()>=0&&v.v()<=1);
                    if(v.a()==2&&v.b()==2&&quad.mask()==0){min=Math.min(min,v.ax());max=Math.max(max,v.ax());}
                    if(v.a()!=v.b()){
                        blended=true;assertTrue(v.weight()>=0&&v.weight()<=1);
                        if(v.a()==2&&v.b()==3){assertEquals(v.ax()+1/16f,v.bx(),1e-5);assertEquals(v.ay()+4/16f,v.by(),1e-5);}
                    }
                }
            }
            assertEquals(Set.of(0,2,4,8,16,32,64),masks);assertTrue(blended);
            assertEquals((slim?3:4)/16f,max-min,1e-5);
        }
    }
}
