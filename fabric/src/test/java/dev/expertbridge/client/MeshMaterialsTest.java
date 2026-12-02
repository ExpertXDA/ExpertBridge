package dev.expertbridge.client;

import com.mojang.blaze3d.platform.DepthTestFunction;
import dev.expertbridge.api.Visuals.*;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MeshMaterialsTest {
    @Test void emissivePipelineSkipsBothLightmapAndDirectionalShadingWithoutSeeingThroughWalls() {
        var pipeline=MeshMaterials.EMISSIVE;
        assertTrue(pipeline.getShaderDefines().flags().contains("EMISSIVE"));
        assertTrue(pipeline.getShaderDefines().flags().contains("NO_CARDINAL_LIGHTING"));
        assertTrue(pipeline.getShaderDefines().flags().contains("NO_OVERLAY"));
        assertFalse(pipeline.getShaderDefines().flags().contains("PER_FACE_LIGHTING"));
        assertFalse(pipeline.getSamplers().contains("Sampler2"));
        assertEquals(DepthTestFunction.LEQUAL_DEPTH_TEST,pipeline.getDepthTestFunction());
        assertTrue(pipeline.isWriteDepth());assertFalse(pipeline.isCull());
    }
    @Test void materialAndSurfaceBrightnessComposeWhileDefaultRemainsUnchanged() {
        assertEquals(255,MeshMaterials.brightness(null,1));
        var material=new Material(UUID.randomUUID(),"surface",Lighting.EMISSIVE,.8f);
        assertEquals(204,MeshMaterials.brightness(material,1));
        assertEquals(102,MeshMaterials.brightness(material,.5f));
        assertEquals(0,MeshMaterials.brightness(new Material(material.instance(),"surface",Lighting.WORLD,0),1));
    }
}
