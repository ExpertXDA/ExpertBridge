package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.model.geom.ModelPart;

import org.joml.Vector3f;

/** Whole-subtree deformation for CEM: transformed child cubes keep the same joint and UV seams. */
public final class BendingVertexConsumer implements VertexConsumer {
    private final BendGeometry geometry;
    private final VertexConsumer output;
    private float x, y, z, u, v;
    private int red, green, blue, alpha, overlay, light;

    private BendingVertexConsumer(
            ModelPart part, PoseStack pose, VertexConsumer output, float bend) {
        this.output = output;
        var local = new PoseStack();
        local.last().pose().set(pose.last().pose());
        part.translateAndRotate(local);
        String bone = ((CustomModelAnimations.Part) (Object) part).expertbridge$bone();
        geometry =
                new BendGeometry(
                        local.last().pose(),
                        bend,
                        CustomModelAnimations.joint(bone),
                        value ->
                                output.addVertex(
                                        value.position().x,
                                        value.position().y,
                                        value.position().z,
                                        argb(value),
                                        value.u(),
                                        value.v(),
                                        value.overlay(),
                                        value.light(),
                                        value.normal().x,
                                        value.normal().y,
                                        value.normal().z));
    }

    public static VertexConsumer wrap(ModelPart part, PoseStack pose, VertexConsumer vertices) {
        if (vertices instanceof BendingVertexConsumer) return vertices;
        float bend = ((AnimationModelPose.BendPart) (Object) part).expertbridge$bend();
        return Math.abs(bend) < .001f
                ? vertices
                : new BendingVertexConsumer(part, pose, vertices, bend);
    }

    private static int argb(BendGeometry.Vertex v) {
        return channel(v.alpha()) << 24
                | channel(v.red()) << 16
                | channel(v.green()) << 8
                | channel(v.blue());
    }

    private static int channel(float value) {
        return Math.clamp(Math.round(value * 255), 0, 255);
    }

    public VertexConsumer addVertex(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
        return this;
    }

    public VertexConsumer setColor(int r, int g, int b, int a) {
        red = r;
        green = g;
        blue = b;
        alpha = a;
        return this;
    }

    public VertexConsumer setColor(int color) {
        return setColor(color >>> 16 & 255, color >>> 8 & 255, color & 255, color >>> 24);
    }

    public VertexConsumer setUv(float u, float v) {
        this.u = u;
        this.v = v;
        return this;
    }

    public VertexConsumer setUv1(int u, int v) {
        overlay = u | v << 16;
        return this;
    }

    public VertexConsumer setUv2(int u, int v) {
        light = u | v << 16;
        return this;
    }

    public VertexConsumer setLineWidth(float width) {
        output.setLineWidth(width);
        return this;
    }

    public VertexConsumer setNormal(float nx, float ny, float nz) {
        geometry.vertex(
                new BendGeometry.Vertex(
                        new Vector3f(x, y, z),
                        new Vector3f(nx, ny, nz),
                        u,
                        v,
                        red / 255f,
                        green / 255f,
                        blue / 255f,
                        alpha / 255f,
                        overlay,
                        light));
        return this;
    }
}
