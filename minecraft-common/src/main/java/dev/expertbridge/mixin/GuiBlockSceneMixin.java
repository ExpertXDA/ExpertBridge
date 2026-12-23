package dev.expertbridge.mixin;

import dev.expertbridge.client.BlockSceneRenderer;
import net.minecraft.client.gui.render.GuiRenderer;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.GuiRenderState;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Mixin(GuiRenderer.class)
abstract class GuiBlockSceneMixin {
    @Shadow @Final @Mutable
    private Map<Class<? extends PictureInPictureRenderState>, PictureInPictureRenderer<?>> pictureInPictureRenderers;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void bridge$addBlockScene(GuiRenderState state, MultiBufferSource.BufferSource buffers,
                                     SubmitNodeCollector submissions, FeatureRenderDispatcher features,
                                     List<PictureInPictureRenderer<?>> renderers, CallbackInfo callback) {
        var registered = new HashMap<>(pictureInPictureRenderers);
        registered.put(BlockSceneRenderer.Frame.class, new BlockSceneRenderer(buffers, submissions, features));
        pictureInPictureRenderers = Map.copyOf(registered);
    }
}
