package dev.expertbridge.client;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.platform.DepthTestFunction;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.GpuTextureView;
import com.mojang.blaze3d.textures.TextureFormat;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.nio.ByteBuffer;
import java.util.OptionalInt;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.Identifier;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

/** Publishes a regular RGBA texture for GUI, HUD and world surfaces. */
final class LiveVideoTexture extends AbstractTexture {
    private static final Identifier CONVERT = Identifier.fromNamespaceAndPath("expertbridge", "core/live_video");
    private static final RenderPipeline PIPELINE = RenderPipeline.builder()
            .withLocation(Identifier.fromNamespaceAndPath("expertbridge", "pipeline/live_video"))
            .withVertexShader(CONVERT)
            .withFragmentShader(CONVERT)
            .withSampler("Planes")
            .withDepthTestFunction(DepthTestFunction.NO_DEPTH_TEST)
            .withDepthWrite(false)
            .withCull(false)
            .withVertexFormat(DefaultVertexFormat.POSITION, VertexFormat.Mode.TRIANGLES)
            .build();

    private final int width;
    private final int height;
    private final boolean planar;
    private ByteBuffer staging;
    private GpuTexture planes;
    private GpuTextureView planesView;
    private GpuBuffer triangle;

    LiveVideoTexture(int width, int height, boolean planar) {
        this.width = width;
        this.height = height;
        this.planar = planar;
        var device = RenderSystem.getDevice();
        try {
            texture = device.createTexture("ExpertBridge live video", GpuTexture.USAGE_COPY_DST
                            | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    TextureFormat.RGBA8, width, height, 1, 1);
            textureView = device.createTextureView(texture);
            if (planar) {
                planes = device.createTexture("ExpertBridge live video planes",
                        GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
                        TextureFormat.RED8, width, height * 3 / 2, 1, 1);
                planesView = device.createTextureView(planes);
                try (var stack = MemoryStack.stackPush()) {
                    var positions = stack.malloc(9 * Float.BYTES);
                    positions.putFloat(-1).putFloat(-1).putFloat(0);
                    positions.putFloat(3).putFloat(-1).putFloat(0);
                    positions.putFloat(-1).putFloat(3).putFloat(0).flip();
                    triangle = device.createBuffer(() -> "ExpertBridge video conversion", GpuBuffer.USAGE_VERTEX, positions);
                }
            }
            staging = MemoryUtil.memAlloc(planar ? width * height * 3 / 2 : width * height * 4);
        } catch (RuntimeException | Error failure) {
            close();
            throw failure;
        }
    }

    boolean planar() { return planar; }

    void upload(byte[] frame) {
        staging.clear().put(frame).flip();
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        if (!planar) {
            encoder.writeToTexture(texture, staging, NativeImage.Format.RGBA, 0, 0, 0, 0, width, height);
            return;
        }
        encoder.writeToTexture(planes, staging, NativeImage.Format.LUMINANCE, 0, 0, 0, 0, width, height * 3 / 2);
        try (var pass = encoder.createRenderPass(() -> "ExpertBridge video conversion", textureView, OptionalInt.empty())) {
            pass.setPipeline(PIPELINE);
            pass.setVertexBuffer(0, triangle);
            pass.bindTexture("Planes", planesView, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST));
            pass.draw(0, 3);
        }
    }

    @Override public void close() {
        if (staging != null) {
            MemoryUtil.memFree(staging);
            staging = null;
        }
        if (triangle != null) triangle.close();
        if (planesView != null) planesView.close();
        if (planes != null) planes.close();
        triangle = null;
        planesView = null;
        planes = null;
        super.close();
    }
}
