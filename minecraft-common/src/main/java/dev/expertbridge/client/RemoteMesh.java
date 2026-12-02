package dev.expertbridge.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.expertbridge.api.UiMesh;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.renderer.RenderPipelines;

import org.joml.Matrix3x2f;
import org.joml.Matrix3x2fc;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/**
 * Orthographic 3D projection with per-face lighting and depth sorting, one native GUI batch.
 * Geometry belongs to the consumer. No vanilla model substitution or per-frame networking.
 */
final class RemoteMesh {
    private record Triangle(Vector3f a, Vector3f b, Vector3f c, int color, float depth) {}

    static void render(
            GuiGraphics g,
            UiMesh.Scene scene,
            int x,
            int y,
            int width,
            int height,
            long now,
            boolean reduced,
            int clipX,
            int clipY,
            int clipW,
            int clipH) {
        double time = reduced ? 0 : (now % 600000) / 1000.;
        var triangles = new ArrayList<Triangle>();
        var camera = new Quaternionf().rotationYXZ(scene.yaw(), scene.pitch(), 0);
        float scale = Math.min(width, height) * scene.zoom() * .45f;
        for (var part : scene.parts()) {
            var a = part.angles();
            var v = part.velocity();
            var q =
                    new Quaternionf()
                            .rotationXYZ(
                                    a.x() + (float) (v.x() * time),
                                    a.y() + (float) (v.y() * time),
                                    a.z() + (float) (v.z() * time));
            var vertices = new ArrayList<Vector3f>();
            for (var p : part.vertices()) {
                var point = q.transform(new Vector3f(p.x(), p.y(), p.z()));
                point.y += (float) (part.bob() * Math.sin(time * 1.3 + part.phase()));
                camera.transform(point);
                vertices.add(point);
            }
            for (var f : part.faces()) {
                var p = vertices.get(f.a());
                var r = vertices.get(f.b());
                var s = vertices.get(f.c());
                var normal = new Vector3f(r).sub(p).cross(new Vector3f(s).sub(p));
                if (normal.lengthSquared() < 1e-10) continue;
                normal.normalize();
                float light =
                        .58f
                                + .42f
                                        * Math.abs(
                                                normal.dot(
                                                        new Vector3f(-.3f, .7f, .64f).normalize()));
                int color =
                        (f.color() & 0xff000000)
                                | ((int) (((f.color() >> 16) & 255) * light) << 16)
                                | ((int) (((f.color() >> 8) & 255) * light) << 8)
                                | (int) ((f.color() & 255) * light);
                triangles.add(
                        new Triangle(
                                project(p, x, y, width, height, scale),
                                project(r, x, y, width, height, scale),
                                project(s, x, y, width, height, scale),
                                color,
                                (p.z + r.z + s.z) / 3));
            }
        }
        triangles.sort(Comparator.comparingDouble(Triangle::depth));
        var scissor = new ScreenRectangle(clipX, clipY, clipW, clipH);
        var area = new ScreenRectangle(x, y, width, height).transformMaxBounds(g.pose());
        if (scissor != null) area = area.intersection(scissor);
        if (area == null) return;
        ((dev.expertbridge.mixin.GuiMeshAccess) g)
                .bridge$renderState()
                .submitGuiElement(
                        new MeshState(
                                new Matrix3x2f(g.pose()), List.copyOf(triangles), scissor, area));
    }

    private static Vector3f project(Vector3f p, int x, int y, int w, int h, float scale) {
        return new Vector3f(x + w * .5f + p.x * scale, y + h * .5f - p.y * scale, p.z);
    }

    private record MeshState(
            Matrix3x2fc pose,
            List<Triangle> triangles,
            ScreenRectangle scissorArea,
            ScreenRectangle bounds)
            implements GuiElementRenderState {
        public RenderPipeline pipeline() {
            return RenderPipelines.GUI;
        }

        public TextureSetup textureSetup() {
            return TextureSetup.noTexture();
        }

        public void buildVertices(VertexConsumer consumer) {
            for (var t : triangles) {
                vertex(consumer, t.a, t.color);
                vertex(consumer, t.b, t.color);
                vertex(consumer, t.c, t.color);
                vertex(consumer, t.c, t.color);
            }
        }

        private void vertex(VertexConsumer c, Vector3f p, int color) {
            c.addVertexWith2DPose(pose, p.x, p.y).setColor(color);
        }
    }
}
