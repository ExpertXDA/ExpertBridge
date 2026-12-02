package dev.expertbridge.api;

import java.util.*;

/** Bounded authored 3D geometry. Pure data, local animation, no resources or executable content. */
public final class UiMesh {
    private UiMesh() {}

    public record Vertex(float x, float y, float z) {
        public Vertex {
            finite(x, y, z);
            if (Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) > 2)
                throw new IllegalArgumentException("Mesh vertex bounds");
        }
    }

    public record Face(int a, int b, int c, int color) {
        public Face {
            if (a < 0 || b < 0 || c < 0 || a == b || b == c || a == c || (color >>> 24) == 0)
                throw new IllegalArgumentException("Mesh face");
        }
    }

    /** Euler initial angles and angular velocity are radians, bob in model units. */
    public record Part(
            String key,
            List<Vertex> vertices,
            List<Face> faces,
            Vertex angles,
            Vertex velocity,
            float bob,
            float phase) {
        public Part {
            if (key == null || !key.matches("[a-zA-Z0-9_.-]{1,64}"))
                throw new IllegalArgumentException("Mesh key");
            vertices = List.copyOf(vertices);
            faces = List.copyOf(faces);
            Objects.requireNonNull(angles);
            Objects.requireNonNull(velocity);
            finite(bob, phase);
            int vertexCount = vertices.size();
            if (vertices.size() < 3
                    || vertices.size() > 256
                    || faces.isEmpty()
                    || faces.size() > 256
                    || bob < 0
                    || bob > .15
                    || Math.abs(phase) > 16
                    || faces.stream()
                            .anyMatch(
                                    f ->
                                            f.a() >= vertexCount
                                                    || f.b() >= vertexCount
                                                    || f.c() >= vertexCount))
                throw new IllegalArgumentException("Mesh part budget");
        }
    }

    public record Scene(List<Part> parts, float yaw, float pitch, float zoom)
            implements UiDocument.Control {
        public Scene {
            parts = List.copyOf(parts);
            finite(yaw, pitch, zoom);
            if (parts.isEmpty()
                    || parts.size() > 8
                    || parts.stream().map(Part::key).distinct().count() != parts.size()
                    || parts.stream().mapToInt(p -> p.faces().size()).sum() > 1024
                    || Math.abs(yaw) > Math.PI
                    || Math.abs(pitch) > Math.PI / 2
                    || zoom < .1
                    || zoom > 1) throw new IllegalArgumentException("Mesh scene budget");
        }
    }

    private static void finite(float... values) {
        for (float v : values)
            if (!Float.isFinite(v)) throw new IllegalArgumentException("Nonfinite mesh");
    }
}
