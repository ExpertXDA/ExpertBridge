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
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.BlitRenderState;
import net.minecraft.resources.Identifier;
import org.joml.Matrix3x2f;

/** One GPU background copy per frame, shared by glass and the window fade. */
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
    private boolean failed, copied;

    void beginFrame() { copied = false; }

    void submit(GuiGraphics graphics, int width, int height, int refractionPixels) {
        if (width < 8 || height < 8 || !capture()) return;
        int parameters = 0xff000000 | refractionPixels * 63 << 16;
        draw(graphics, PIPELINE, 2, 2, width - 2, height - 2, parameters);
    }

    void cover(GuiGraphics graphics, int width, int height, int alpha) {
        if (alpha <= 0 || !capture()) return;
        graphics.nextStratum();
        draw(graphics, RenderPipelines.GUI_TEXTURED, 0, 0, width, height, alpha << 24 | 0xffffff);
    }

    private void draw(GuiGraphics graphics, RenderPipeline pipeline, int x, int y, int right, int bottom, int color) {
        var sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR);
        ((GuiMeshAccess) graphics).bridge$renderState().submitGuiElement(new BlitRenderState(
                pipeline, TextureSetup.singleTexture(view, sampler), new Matrix3x2f(graphics.pose()),
                x, y, right, bottom, 0, 1, 1, 0, color, null));
    }

    boolean available() {
        var source = Minecraft.getInstance().getMainRenderTarget().getColorTexture();
        return !failed && source != null && !source.isClosed()
                && (long) source.getWidth(0) * source.getHeight(0) <= 9_000_000;
    }

    private boolean capture() {
        if (copied) return true;
        if (!available()) { clear(); return false; }
        var source = Minecraft.getInstance().getMainRenderTarget().getColorTexture();
        int w = source.getWidth(0), h = source.getHeight(0);
        try {
            var device = RenderSystem.getDevice();
            if (copy == null || copy.getWidth(0) != w || copy.getHeight(0) != h || copy.getFormat() != source.getFormat()) {
                clear();
                copy = device.createTexture("Bridge glass background", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        source.getFormat(), w, h, 1, 1);
                view = device.createTextureView(copy);
            }
            device.createCommandEncoder().copyTextureToTexture(source, copy, 0, 0, 0, 0, 0, w, h);
            copied = true;
            return true;
        } catch (RuntimeException error) {
            failed = true;
            clear();
            return false;
        }
    }

    void clear() {
        if (view != null) view.close();
        if (copy != null) copy.close();
        view = null;
        copy = null;
        copied = false;
    }
}
