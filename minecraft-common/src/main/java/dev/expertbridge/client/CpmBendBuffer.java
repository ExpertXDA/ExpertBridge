package dev.expertbridge.client;

import com.tom.cpl.math.MatrixStack;
import com.tom.cpl.render.VBuffers;
import com.tom.cpl.render.VertexBuffer;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Deforms CPM's recorded custom mesh before it is queued for native rendering. */
public final class CpmBendBuffer {
    public interface Part {
        Matrix4f expertbridge$basis();

        void expertbridge$basis(Matrix4f value);
    }

    private CpmBendBuffer() {}

    static void basis(Object part, MatrixStack stack) {
        ((Part) part)
                .expertbridge$basis(
                        new Matrix4f().setTransposed(stack.storeLast().getMatrixArray()));
    }

    static VBuffers wrap(Object part, VBuffers buffers) {
        float bend = ((AnimationModelPose.BendPart) part).expertbridge$bend();
        Matrix4f basis = ((Part) part).expertbridge$basis();
        if (basis == null || Math.abs(bend) < .001f) return buffers;
        float joint =
                CustomModelAnimations.joint(
                        ((CustomModelAnimations.Part) part).expertbridge$bone());
        return buffers.map(buffer -> new Bent(buffer, basis, bend, joint));
    }

    private static final class Bent implements VertexBuffer {
        private final VertexBuffer output;
        private final BendGeometry geometry;
        private float x, y, z, nx, ny, nz, u, v, red, green, blue, alpha;

        Bent(VertexBuffer output, Matrix4f basis, float bend, float joint) {
            this.output = output;
            geometry =
                    new BendGeometry(
                            basis,
                            bend,
                            joint,
                            value ->
                                    output.addVertex(
                                            value.position().x,
                                            value.position().y,
                                            value.position().z,
                                            value.red(),
                                            value.green(),
                                            value.blue(),
                                            value.alpha(),
                                            value.u(),
                                            value.v(),
                                            value.normal().x,
                                            value.normal().y,
                                            value.normal().z));
        }

        public VertexBuffer pos(float x, float y, float z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        public VertexBuffer normal(float x, float y, float z) {
            nx = x;
            ny = y;
            nz = z;
            return this;
        }

        public VertexBuffer tex(float u, float v) {
            this.u = u;
            this.v = v;
            return this;
        }

        public VertexBuffer color(float red, float green, float blue, float alpha) {
            this.red = red;
            this.green = green;
            this.blue = blue;
            this.alpha = alpha;
            return this;
        }

        public void endVertex() {
            geometry.vertex(
                    new BendGeometry.Vertex(
                            new Vector3f(x, y, z),
                            new Vector3f(nx, ny, nz),
                            u,
                            v,
                            red,
                            green,
                            blue,
                            alpha,
                            0,
                            0));
        }

        public void finish() {
            output.finish();
        }
    }
}
