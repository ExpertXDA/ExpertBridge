package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.expertbridge.api.VisualMesh;
import dev.expertbridge.api.Visuals;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import org.lwjgl.system.MemoryUtil;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MeshSubmissionTest {
    @Test
    void packedBufferPreservesVertexBytesForTintedAndAnimatedMeshes() {
        var first = part("body", new VisualMesh.Vertex(.1f, 1, .2f, .4f, .9f));
        var second = part("body_1", new VisualMesh.Vertex(.3f, .8f, .6f, .6f, .8f));
        var baked = NativeVisualMesh.bake(first);
        var next = NativeVisualMesh.bake(second);
        var pose = new PoseStack();
        pose.translate(.25, 4, -.7);
        pose.mulPose(new Quaternionf().rotationXYZ(.2f, -.3f, .1f));
        pose.scale(.8f, 1.2f, -.6f);
        var instance = UUID.randomUUID();
        var tint = new Visuals.Tint(instance, "body", 0x9ae56d58);
        var material = new Visuals.Material(instance, "body", Visuals.Lighting.EMISSIVE, .82f);
        var wave = new Visuals.Surface(instance, "body", .6f, .3f, .2f);
        int light = 0xF000F0;
        int overlay = 0xA0003;
        for (var surface : new Visuals.Surface[]{null, wave}) {
            var draw = new NativeVisualMesh.Draw(first, null, surface, 1.37, material, tint);
            for (float blend : new float[]{0, .35f, .5f, .8f}) {
                try (var oldBytes = clearedBuffer(); var actualBytes = clearedBuffer()) {
                    var old = new BufferBuilder(oldBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
                    var actual = new BufferBuilder(actualBytes, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
                    emitReference(pose.last(), old, first, second, blend, light, overlay, draw);
                    NativeVisualMesh.emitGeometry(pose.last(), actual, baked, next, blend, light, overlay, draw);
                    try (var wanted = old.buildOrThrow(); var received = actual.buildOrThrow()) {
                        assertEquals(wanted.vertexBuffer(), received.vertexBuffer(), "blend=" + blend + ", surface=" + surface);
                    }
                }
            }
        }
    }

    private static ByteBufferBuilder clearedBuffer() {
        var buffer = new ByteBufferBuilder(256);
        MemoryUtil.memSet(buffer.reserve(256), 0, 256);
        buffer.clear();
        return buffer;
    }

    private static VisualMesh.Part part(String key, VisualMesh.Vertex tip) {
        return new VisualMesh.Part(key, List.of(new VisualMesh.Vertex(0, 0, 0, .1f, .3f),
                new VisualMesh.Vertex(1, .2f, .1f, .9f, .5f), tip), List.of(new VisualMesh.Triangle(0, 1, 2)));
    }

    private static Vector3f normal(VisualMesh.Part part) {
        var a = part.vertices().get(0);
        var b = part.vertices().get(1);
        var c = part.vertices().get(2);
        return new Vector3f(b.x() - a.x(), b.y() - a.y(), b.z() - a.z())
                .cross(c.x() - a.x(), c.y() - a.y(), c.z() - a.z()).normalize();
    }

    private static void emitReference(PoseStack.Pose pose, BufferBuilder buffer, VisualMesh.Part first,
                                      VisualMesh.Part second, float blend, int light, int overlay, NativeVisualMesh.Draw draw) {
        var normal = normal(first);
        if (blend > 0) normal.lerp(normal(second), blend).normalize();
        for (int i : new int[]{0, 1, 2, 2}) {
            var from = first.vertices().get(i);
            var to = second.vertices().get(i);
            float brightness = 1;
            if (draw.surface() != null) {
                var surface = draw.surface();
                double phase = Math.TAU * (draw.age() * surface.cyclesPerSecond() - from.v() / surface.wavelength());
                double wave = .5 + .5 * Math.cos(phase);
                brightness = (float) (surface.minBrightness() + (1 - surface.minBrightness()) * wave * wave);
            }
            int scale = Math.round(255 * draw.material().brightness() * brightness);
            int argb = draw.tint().argb();
            var uv = blend < .5f ? from : to;
            buffer.addVertex(pose, Math.fma(blend, to.x() - from.x(), from.x()),
                            Math.fma(blend, to.y() - from.y(), from.y()), Math.fma(blend, to.z() - from.z(), from.z()))
                    .setColor(((argb >> 16) & 255) * scale / 255, ((argb >> 8) & 255) * scale / 255,
                            (argb & 255) * scale / 255, argb >>> 24)
                    .setUv(uv.u(), uv.v()).setOverlay(overlay).setLight(light).setNormal(pose, normal);
        }
    }
}
