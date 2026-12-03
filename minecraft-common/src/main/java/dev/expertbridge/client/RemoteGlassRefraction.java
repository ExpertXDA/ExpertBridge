package dev.expertbridge.client;

import com.mojang.blaze3d.pipeline.BlendFunction;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.shaders.UniformType;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.expertbridge.mixin.GuiMeshAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.BlitRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

/** One local background copy per rendered window. The GPU copy is never read back. */
final class RemoteGlassRefraction {
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("expertbridge", "pipeline/ui_glass"))
            .withVertexShader("core/position_tex_color")
            .withFragmentShader(Identifier.fromNamespaceAndPath("expertbridge", "core/ui_glass"))
            .withUniform("DynamicTransforms", UniformType.UNIFORM_BUFFER)
            .withUniform("Projection", UniformType.UNIFORM_BUFFER)
            .withSampler("Sampler0")
            .withBlend(BlendFunction.TRANSLUCENT)
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withVertexFormat(DefaultVertexFormat.POSITION_TEX_COLOR, VertexFormat.Mode.QUADS)
            .build();

    private GpuTexture copy;
    private GpuTextureView view;
    private boolean failed;

    void submit(GuiGraphics graphics, int width, int height, int refractionPixels) {
        if (failed || width < 8 || height < 8) return;
        var source = Minecraft.getInstance().getMainRenderTarget().getColorTexture();
        if (source == null || source.isClosed()) return;
        int w = source.getWidth(0), h = source.getHeight(0);
        if ((long) w * h > 9_000_000) { clear(); return; }
        try {
            var device = RenderSystem.getDevice();
            if (copy == null || copy.getWidth(0) != w || copy.getHeight(0) != h || copy.getFormat() != source.getFormat()) {
                clear();
                copy = device.createTexture("Bridge glass background", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        source.getFormat(), w, h, 1, 1);
                view = device.createTextureView(copy);
            }
            device.createCommandEncoder().copyTextureToTexture(source, copy, 0, 0, 0, 0, 0, w, h);
            var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
            int parameters = 0xff000000 | refractionPixels * 63 << 16;
            ((GuiMeshAccess) graphics).bridge$renderState().submitGuiElement(new BlitRenderState(
                    PIPELINE, TextureSetup.singleTexture(view, sampler), new Matrix3x2f(graphics.pose()),
                    2, 2, width - 2, height - 2, 0, 1, 1, 0, parameters, null));
        } catch (RuntimeException error) {
            failed = true;
            clear();
        }
    }

    void clear() {
        if (view != null) view.close();
        if (copy != null) copy.close();
        view = null;
        copy = null;
    }
}
