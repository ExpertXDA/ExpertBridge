package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.ModelPart.Vertex;

import org.joml.Vector3f;

/**
 * Subdivides the side quads at the joint and along its short transition, retaining the original
 * UVs.
 */
public final class AnimationBendMesh {
    private AnimationBendMesh() {}

    public static void compile(
            ModelPart.Cube cube,
            float radians,
            PoseStack.Pose pose,
            VertexConsumer out,
            int light,
            int overlay,
            int color) {
        float pivot = (cube.minY + cube.maxY) * .5f;
        float radius = Math.max(1, (cube.maxY - cube.minY) * .13f);
        float centerZ = (cube.minZ + cube.maxZ) * .5f;
        var position = new Vector3f();
        var normal = new Vector3f();
        for (var polygon : cube.polygons) {
            Vertex[] v = polygon.vertices();
            if (v.length != 4) continue;
            if (Math.abs(polygon.normal().y()) > .5f || Math.abs(v[0].y() - v[2].y()) < .001f) {
                for (Vertex vertex : v)
                    emit(
                            vertex, polygon, pivot, radius, centerZ, radians, pose, out, light,
                            overlay, color, position, normal);
                continue;
            }
            int a = v[0].y() == v[1].y() ? 0 : 1;
            Vertex bottomA = v[a],
                    bottomB = v[(a + 1) % 4],
                    topB = v[(a + 2) % 4],
                    topA = v[(a + 3) % 4];
            float previous = 0;
            float[] breaks =
                    bottomA.y() < topA.y()
                            ? new float[] {pivot - radius, pivot, pivot + radius}
                            : new float[] {pivot + radius, pivot, pivot - radius};
            for (int i = 0; i <= breaks.length; i++) {
                float t =
                        i == breaks.length
                                ? 1
                                : (breaks[i] - bottomA.y()) / (topA.y() - bottomA.y());
                if (t <= previous || t > 1) continue;
                emit(
                        lerp(bottomA, topA, previous),
                        polygon,
                        pivot,
                        radius,
                        centerZ,
                        radians,
                        pose,
                        out,
                        light,
                        overlay,
                        color,
                        position,
                        normal);
                emit(
                        lerp(bottomB, topB, previous),
                        polygon,
                        pivot,
                        radius,
                        centerZ,
                        radians,
                        pose,
                        out,
                        light,
                        overlay,
                        color,
                        position,
                        normal);
                emit(
                        lerp(bottomB, topB, t),
                        polygon,
                        pivot,
                        radius,
                        centerZ,
                        radians,
                        pose,
                        out,
                        light,
                        overlay,
                        color,
                        position,
                        normal);
                emit(
                        lerp(bottomA, topA, t),
                        polygon,
                        pivot,
                        radius,
                        centerZ,
                        radians,
                        pose,
                        out,
                        light,
                        overlay,
                        color,
                        position,
                        normal);
                previous = t;
            }
        }
    }

    private static void emit(
            Vertex v,
            ModelPart.Polygon polygon,
            float pivot,
            float radius,
            float centerZ,
            float radians,
            PoseStack.Pose pose,
            VertexConsumer out,
            int light,
            int overlay,
            int color,
            Vector3f position,
            Vector3f normal) {
        float t = Math.clamp((v.y() - pivot + radius) / (2 * radius), 0, 1);
        float angle = radians * t * t * (3 - 2 * t);
        position.set(v.x(), v.y() - pivot, v.z() - centerZ)
                .rotateX(angle)
                .add(0, pivot, centerZ)
                .div(16);
        pose.pose().transformPosition(position);
        normal.set(polygon.normal()).rotateX(angle);
        pose.transformNormal(normal, normal);
        out.addVertex(
                position.x,
                position.y,
                position.z,
                color,
                v.u(),
                v.v(),
                overlay,
                light,
                normal.x,
                normal.y,
                normal.z);
    }

    private static Vertex lerp(Vertex a, Vertex b, float t) {
        return new Vertex(
                mix(a.x(), b.x(), t),
                mix(a.y(), b.y(), t),
                mix(a.z(), b.z(), t),
                mix(a.u(), b.u(), t),
                mix(a.v(), b.v(), t));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
