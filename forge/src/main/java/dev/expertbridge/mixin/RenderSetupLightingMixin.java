package dev.expertbridge.mixin;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import dev.expertbridge.client.LightingSetupCopy;
import java.util.Map;
import net.minecraft.client.renderer.rendertype.LayeringTransform;
import net.minecraft.client.renderer.rendertype.OutputTarget;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.TextureTransform;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Preserves the Forge texture bindings and render state when changing only the pipeline. */
@Mixin(RenderSetup.class)
public abstract class RenderSetupLightingMixin implements LightingSetupCopy {
    @Shadow @Final private Map<?, ?> textures;
    @Shadow @Final private Map<?, ?> texturesWithSamplers;
    @Shadow @Final private boolean useLightmap;
    @Shadow @Final private boolean useOverlay;
    @Shadow @Final private boolean affectsCrumbling;
    @Shadow @Final private boolean sortOnUpload;
    @Shadow @Final private LayeringTransform layeringTransform;
    @Shadow @Final private OutputTarget outputTarget;
    @Shadow @Final private TextureTransform textureTransform;
    @Shadow @Final private RenderSetup.OutlineProperty outlineProperty;
    @Shadow @Final private int bufferSize;

    @Invoker("<init>")
    static RenderSetup bridge$newLightingSetup(
            RenderPipeline pipeline,
            Map<?, ?> textures,
            boolean lightmap,
            boolean overlay,
            LayeringTransform layering,
            OutputTarget output,
            TextureTransform texture,
            RenderSetup.OutlineProperty outline,
            boolean crumbling,
            boolean sort,
            int size,
            Map<?, ?> texturesWithSamplers) {
        throw new AssertionError("Mixin not applied");
    }

    @Override
    public RenderSetup bridge$withLightingPipeline(RenderPipeline pipeline) {
        return bridge$newLightingSetup(
                pipeline, textures, useLightmap, useOverlay, layeringTransform, outputTarget,
                textureTransform, outlineProperty, affectsCrumbling, sortOnUpload, bufferSize,
                texturesWithSamplers);
    }
}
