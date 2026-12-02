package dev.expertbridge.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.expertbridge.api.Visuals;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;
import java.util.HashMap;
import java.util.Map;

/** Built-in trusted shader only. No shader code or expressions are accepted from consumers. */
final class MeshMaterials {
    static final RenderPipeline EMISSIVE = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("expertbridge", "pipeline/mesh_emissive"))
            .withVertexShader("core/entity").withFragmentShader("core/entity")
            .withShaderDefine("EMISSIVE").withShaderDefine("NO_CARDINAL_LIGHTING")
            .withShaderDefine("NO_OVERLAY").withShaderDefine("ALPHA_CUTOUT", .1f)
            .withSampler("Sampler0")
            .withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
            .withCull(false).withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
            .withDepthWrite(true).build();
    static final RenderPipeline EMISSIVE_ALPHA = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("expertbridge", "pipeline/mesh_emissive_alpha"))
            .withVertexShader("core/entity").withFragmentShader("core/entity")
            .withShaderDefine("EMISSIVE").withShaderDefine("NO_CARDINAL_LIGHTING")
            .withShaderDefine("NO_OVERLAY").withSampler("Sampler0")
            .withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
            .withCull(false).withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
            .withBlend(BlendFunction.TRANSLUCENT).withDepthWrite(true).build();
    private static final Map<Identifier, RenderType> emissiveAlphaTypes = new HashMap<>();
    private static final Map<Identifier, RenderType> emissiveTypes = new HashMap<>();
    static final RenderPipeline EMISSIVE_SOFT = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
            .withLocation(Identifier.fromNamespaceAndPath("expertbridge", "pipeline/mesh_emissive_soft"))
            .withVertexShader("core/entity").withFragmentShader("core/entity")
            .withShaderDefine("EMISSIVE").withShaderDefine("NO_CARDINAL_LIGHTING")
            .withShaderDefine("NO_OVERLAY").withSampler("Sampler0")
            .withVertexFormat(DefaultVertexFormat.NEW_ENTITY, VertexFormat.Mode.QUADS)
            .withCull(false).withDepthTestFunction(DepthTestFunction.LEQUAL_DEPTH_TEST)
            .withBlend(BlendFunction.TRANSLUCENT).withDepthWrite(false).build();
    private static final Map<Identifier, RenderType> emissiveSoftTypes = new HashMap<>();

    private MeshMaterials() {}

    static RenderType type(Identifier texture, Visuals.Material material) {
        return type(texture, material, null);
    }

    static RenderType type(Identifier texture, Visuals.Material material, Visuals.Tint tint) {
        return type(texture,material,tint,false);
    }

    static RenderType type(Identifier texture, Visuals.Material material, Visuals.Tint tint, boolean textureAlpha) {
        if (ShaderPackPipeline.active()) {
            // Shader packs route known entity pipelines to their deferred and shadow passes.
            boolean blended=textureAlpha || tint!=null && (tint.argb()>>>24)!=255;
            return blended?RenderTypes.entityTranslucent(texture):RenderTypes.entityCutoutNoCull(texture);
        }
        if(textureAlpha) {
            if(material==null || material.lighting()==Visuals.Lighting.WORLD) return RenderTypes.entityTranslucent(texture);
            return emissiveSoftTypes.computeIfAbsent(texture,id->RenderType.create("expertbridge_mesh_emissive_soft",
                    RenderSetup.builder(EMISSIVE_SOFT).withTexture("Sampler0",id).createRenderSetup()));
        }
        boolean alpha = tint != null && (tint.argb() >>> 24) != 255;
        if (alpha) {
            if (material == null || material.lighting() == Visuals.Lighting.WORLD)
                return RenderTypes.entityTranslucent(texture);
            return emissiveAlphaTypes.computeIfAbsent(texture, id -> RenderType.create(
                    "expertbridge_mesh_emissive_alpha", RenderSetup.builder(EMISSIVE_ALPHA)
                            .withTexture("Sampler0", id).createRenderSetup()));
        }
        if (material == null || material.lighting() == Visuals.Lighting.WORLD)
            return RenderTypes.entityCutoutNoCull(texture);
        return emissiveTypes.computeIfAbsent(texture, id -> RenderType.create(
                "expertbridge_mesh_emissive", RenderSetup.builder(EMISSIVE)
                        .withTexture("Sampler0", id).createRenderSetup()));
    }

    static void release(Identifier texture) { emissiveTypes.remove(texture); emissiveAlphaTypes.remove(texture); emissiveSoftTypes.remove(texture); }
    static void clear() { emissiveTypes.clear(); emissiveAlphaTypes.clear(); emissiveSoftTypes.clear(); }

    static int brightness(Visuals.Material material, float surfaceBrightness) {
        return Math.round(255 * (material == null ? 1 : material.brightness()) * surfaceBrightness);
    }
}
