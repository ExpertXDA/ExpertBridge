package dev.expertbridge.client;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Bends complete custom quads in their owning limb's coordinates, retaining UVs and material data. */
final class BendGeometry {
    record Vertex(
            Vector3f position,
            Vector3f normal,
            float u,
            float v,
            float red,
            float green,
            float blue,
            float alpha,
            int overlay,
            int light) {
        Vertex interpolate(Vertex other, float t) {
            return new Vertex(
                    new Vector3f(position).lerp(other.position, t),
                    new Vector3f(normal).lerp(other.normal, t),
                    mix(u, other.u, t),
                    mix(v, other.v, t),
                    mix(red, other.red, t),
                    mix(green, other.green, t),
                    mix(blue, other.blue, t),
                    mix(alpha, other.alpha, t),
                    overlay,
                    light);
        }
    }

    private final Matrix4f basis, inverse;
    private final Matrix3f normals, inverseNormals;
    private final float bend, pivot, radius;
    private final Consumer<Vertex> output;
    private final boolean invertible;
    private final List<Vertex> quad = new ArrayList<>(4);

    BendGeometry(Matrix4f basis, float bend, float jointPixels, Consumer<Vertex> output) {
        this.basis = new Matrix4f(basis);
        float determinant = basis.determinant();
        invertible = Float.isFinite(determinant) && Math.abs(determinant) > 1e-8f;
        inverse = invertible ? new Matrix4f(basis).invert() : new Matrix4f();
        normals = invertible ? new Matrix3f(basis).invert().transpose() : new Matrix3f();
        inverseNormals = new Matrix3f(normals).invert();
        this.bend = bend;
        pivot = jointPixels / 16;
        radius = 1.5f / 16;
        this.output = output;
    }

    void vertex(Vertex value) {
        // A pack can collapse a limb to zero scale. There is no inverse joint space in that
        // frame; retain its collapsed geometry instead of introducing NaNs into the renderer.
        if (!invertible) {
            output.accept(value);
            return;
        }
        quad.add(
                new Vertex(
                        inverse.transformPosition(new Vector3f(value.position)),
                        inverseNormals.transform(new Vector3f(value.normal)).normalize(),
                        value.u,
                        value.v,
                        value.red,
                        value.green,
                        value.blue,
                        value.alpha,
                        value.overlay,
                        value.light));
        if (quad.size() != 4) return;
        float minY =
                quad.stream().map(Vertex::position).map(v -> v.y).min(Float::compare).orElse(0f);
        float maxY =
                quad.stream().map(Vertex::position).map(v -> v.y).max(Float::compare).orElse(0f);
        if (maxY - minY < .000001f) {
            for (Vertex vertex : quad) emit(vertex);
            quad.clear();
            return;
        }
        float[] cuts = {
            Float.NEGATIVE_INFINITY, pivot - radius, pivot, pivot + radius, Float.POSITIVE_INFINITY
        };
        for (int i = 0; i + 1 < cuts.length; i++) {
            List<Vertex> polygon = clip(quad, cuts[i], true);
            polygon = clip(polygon, cuts[i + 1], false);
            if (polygon.size() == 4) {
                for (Vertex vertex : polygon) emit(vertex);
            } else {
                // Minecraft submits quads: a duplicated last corner encodes a single triangle.
                for (int j = 1; j + 1 < polygon.size(); j++) {
                    emit(polygon.get(0));
                    emit(polygon.get(j));
                    emit(polygon.get(j + 1));
                    emit(polygon.get(j + 1));
                }
            }
        }
        quad.clear();
    }

    private static List<Vertex> clip(List<Vertex> input, float plane, boolean above) {
        if (!Float.isFinite(plane) || input.isEmpty()) return input;
        var result = new ArrayList<Vertex>(6);
        Vertex previous = input.getLast();
        boolean wasInside = above ? previous.position.y >= plane : previous.position.y <= plane;
        for (Vertex current : input) {
            boolean inside = above ? current.position.y >= plane : current.position.y <= plane;
            if (inside != wasInside) {
                float t =
                        (plane - previous.position.y) / (current.position.y - previous.position.y);
                result.add(previous.interpolate(current, t));
            }
            if (inside) result.add(current);
            previous = current;
            wasInside = inside;
        }
        return result;
    }

    private void emit(Vertex vertex) {
        var p = new Vector3f(vertex.position);
        float t = Math.clamp((p.y - pivot + radius) / (2 * radius), 0, 1);
        float angle = bend * t * t * (3 - 2 * t);
        float derivative = bend * 6 * t * (1 - t) / (2 * radius);
        float y = p.y - pivot, z = p.z;
        float sin = (float) Math.sin(angle), cos = (float) Math.cos(angle);
        p.set(p.x, cos * y - sin * z + pivot, sin * y + cos * z);
        var n = new Vector3f(vertex.normal);
        float a = cos - derivative * (sin * y + cos * z);
        float c = sin + derivative * (cos * y - sin * z);
        float det = a * cos + sin * c;
        if (Math.abs(det) > .01f)
            n.set(n.x, (cos * n.y - c * n.z) / det, (sin * n.y + a * n.z) / det);
        else n.rotateX(angle);
        basis.transformPosition(p);
        normals.transform(n).normalize();
        output.accept(
                new Vertex(
                        p,
                        n,
                        vertex.u,
                        vertex.v,
                        vertex.red,
                        vertex.green,
                        vertex.blue,
                        vertex.alpha,
                        vertex.overlay,
                        vertex.light));
    }

    private static float mix(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
