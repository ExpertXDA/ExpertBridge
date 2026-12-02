package dev.expertbridge.mixin;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import net.minecraft.client.renderer.rendertype.*;
import dev.expertbridge.client.LightingSetupCopy;
import java.util.Map;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.gen.Invoker;
/** Exact immutable setup copy, keeping native texture/sampler suppliers, atlas, overlay and order. */
@Mixin(RenderSetup.class)
public abstract class RenderSetupLightingMixin implements LightingSetupCopy {
 @Shadow @Final Map textures;
 @Shadow @Final boolean useLightmap,useOverlay,affectsCrumbling,sortOnUpload;
 @Shadow @Final LayeringTransform layeringTransform;
 @Shadow @Final OutputTarget outputTarget;
 @Shadow @Final TextureTransform textureTransform;
 @Shadow @Final RenderSetup.OutlineProperty outlineProperty;
 @Shadow @Final int bufferSize;
 @Invoker("<init>") static RenderSetup bridge$newLightingSetup(RenderPipeline pipeline,Map textures,boolean lightmap,boolean overlay,LayeringTransform layering,OutputTarget output,TextureTransform texture,RenderSetup.OutlineProperty outline,boolean crumbling,boolean sort,int size){throw new AssertionError("Mixin not applied");}
 public RenderSetup bridge$withLightingPipeline(RenderPipeline pipeline){return bridge$newLightingSetup(pipeline,textures,useLightmap,useOverlay,layeringTransform,outputTarget,textureTransform,outlineProperty,affectsCrumbling,sortOnUpload,bufferSize);}
}
