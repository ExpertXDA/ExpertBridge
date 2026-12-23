package dev.expertbridge.api;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/** Immutable textured geometry for declarative visuals. No URLs, expressions or render callbacks. */
public final class VisualMesh {
    private VisualMesh() {}

    public static final int MAX_VERTICES = 2048,
            MAX_TRIANGLES = 4096,
            MAX_PNG_BYTES = 131072,
            MAX_ENCODED_BYTES = 262144;

    /** Names an optional, lower-detail part on the same atlas as the supplied base group. */
    public static String detailPartKey(String group, int fromDistance) {
        Visuals.key(group);
        Visuals.detailDistance(fromDistance);
        if (group.startsWith("lod/")) throw new IllegalArgumentException("Nested mesh detail group");
        String key = "lod/" + fromDistance + "/" + group;
        Visuals.key(key);
        return key;
    }

    public record Vertex(float x, float y, float z, float u, float v) {
        public Vertex {
            Visuals.finite(x, y, z, u, v);
            if (Math.max(Math.abs(x), Math.max(Math.abs(y), Math.abs(z))) > 4
                    || u < 0
                    || u > 1
                    || v < 0
                    || v > 1) throw new IllegalArgumentException("Mesh coordinates/UV bounds");
        }
    }

    public record Triangle(int a, int b, int c) {
        public Triangle {
            if (a < 0 || b < 0 || c < 0 || a == b || a == c || b == c)
                throw new IllegalArgumentException("Mesh triangle indices");
        }
    }

    public record Part(String key, List<Vertex> vertices, List<Triangle> triangles) {
        public Part {
            Visuals.key(key);
            vertices = List.copyOf(vertices);
            triangles = List.copyOf(triangles);
            int n = vertices.size();
            if (n < 3
                    || n > MAX_VERTICES
                    || triangles.isEmpty()
                    || triangles.size() > MAX_TRIANGLES)
                throw new IllegalArgumentException("Mesh part budget");
            for (var f : triangles) {
                if (f.a >= n || f.b >= n || f.c >= n)
                    throw new IllegalArgumentException("Mesh triangle outside vertex table");
                var a = vertices.get(f.a);
                var b = vertices.get(f.b);
                var c = vertices.get(f.c);
                double x = b.x - a.x,
                        y = b.y - a.y,
                        z = b.z - a.z,
                        X = c.x - a.x,
                        Y = c.y - a.y,
                        Z = c.z - a.z;
                double nx = y * Z - z * Y, ny = z * X - x * Z, nz = x * Y - y * X;
                if (nx * nx + ny * ny + nz * nz < 1e-20)
                    throw new IllegalArgumentException("Degenerate mesh triangle");
            }
        }
    }

    /** A static bounded PNG. CRCs and dimensions are checked before any native image allocation. */
    public record Png(int width, int height, byte[] bytes) {
        public Png {
            Objects.requireNonNull(bytes);
            if (width < 1
                    || height < 1
                    || width > 512
                    || height > 512
                    || bytes.length < 57
                    || bytes.length > MAX_PNG_BYTES)
                throw new IllegalArgumentException("Mesh texture budget");
            validatePng(width, height, bytes);
            bytes = bytes.clone();
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Png p
                    && width == p.width
                    && height == p.height
                    && Arrays.equals(bytes, p.bytes);
        }

        @Override
        public int hashCode() {
            return Objects.hash(width, height, Arrays.hashCode(bytes));
        }
    }

    public record Asset(ActionId id, List<Part> parts, Png texture) {
        public Asset {
            Objects.requireNonNull(id);
            Visuals.resource(id.value());
            Objects.requireNonNull(texture);
            parts = List.copyOf(parts);
            if (parts.isEmpty()
                    || parts.size() > 32
                    || parts.stream().map(Part::key).distinct().count() != parts.size()
                    || parts.stream().mapToInt(p -> p.vertices.size()).sum() > MAX_VERTICES
                    || parts.stream().mapToInt(p -> p.triangles.size()).sum() > MAX_TRIANGLES)
                throw new IllegalArgumentException("Mesh asset budget");
        }
    }

    private static int integer(byte[] b, int at) {
        return (b[at] & 255) << 24
                | (b[at + 1] & 255) << 16
                | (b[at + 2] & 255) << 8
                | (b[at + 3] & 255);
    }

    private static void validatePng(int width, int height, byte[] bytes) {
        byte[] signature = {(byte) 137, 80, 78, 71, 13, 10, 26, 10};
        for (int i = 0; i < 8; i++)
            if (bytes[i] != signature[i]) throw new IllegalArgumentException("Not a PNG");
        int offset = 8, chunks = 0, depth = 0, color = 0, interlace = 0;
        boolean header = false, image = false, end = false;
        var compressed = new ByteArrayOutputStream();
        while (offset < bytes.length) {
            if (++chunks > 512 || bytes.length - offset < 12)
                throw new IllegalArgumentException("Truncated PNG chunk");
            int size = integer(bytes, offset);
            if (size < 0 || size > bytes.length - offset - 12)
                throw new IllegalArgumentException("PNG chunk length");
            String type =
                    new String(bytes, offset + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            for (int i = 0; i < 4; i++) {
                char letter = type.charAt(i);
                if (!(letter >= 'A' && letter <= 'Z' || letter >= 'a' && letter <= 'z'))
                    throw new IllegalArgumentException("PNG chunk type");
            }
            var crc = new CRC32();
            crc.update(bytes, offset + 4, size + 4);
            if (crc.getValue() != Integer.toUnsignedLong(integer(bytes, offset + 8 + size)))
                throw new IllegalArgumentException("PNG CRC");
            if (!header && !type.equals("IHDR"))
                throw new IllegalArgumentException("PNG header order");
            switch (type) {
                case "IHDR" -> {
                    if (header
                            || size != 13
                            || integer(bytes, offset + 8) != width
                            || integer(bytes, offset + 12) != height)
                        throw new IllegalArgumentException("PNG dimensions/header");
                    depth = bytes[offset + 16] & 255;
                    color = bytes[offset + 17] & 255;
                    interlace = bytes[offset + 20] & 255;
                    boolean validDepth =
                            switch (color) {
                                case 0 -> Set.of(1, 2, 4, 8, 16).contains(depth);
                                case 2, 4, 6 -> depth == 8 || depth == 16;
                                case 3 -> Set.of(1, 2, 4, 8).contains(depth);
                                default -> false;
                            };
                    if (!validDepth
                            || bytes[offset + 18] != 0
                            || bytes[offset + 19] != 0
                            || (bytes[offset + 20] & 255) > 1)
                        throw new IllegalArgumentException("Unsupported PNG encoding");
                    header = true;
                }
                case "IDAT" -> {
                    image = true;
                    compressed.write(bytes, offset + 8, size);
                }
                case "IEND" -> {
                    if (size != 0 || !image || offset + 12 != bytes.length)
                        throw new IllegalArgumentException("PNG end");
                    end = true;
                }
                case "acTL", "fcTL", "fdAT" ->
                        throw new IllegalArgumentException(
                                "Animated PNG is not a static mesh texture");
                default -> {
                    if (Character.isUpperCase(type.charAt(0)) && !type.equals("PLTE"))
                        throw new IllegalArgumentException("Unknown critical PNG chunk");
                }
            }
            offset += size + 12;
        }
        if (!header || !image || !end) throw new IllegalArgumentException("Incomplete PNG");
        int channels =
                switch (color) {
                    case 0, 3 -> 1;
                    case 2 -> 3;
                    case 4 -> 2;
                    case 6 -> 4;
                    default -> throw new IllegalArgumentException("PNG color");
                };
        int expected = 0;
        if (interlace == 0) expected = ((width * channels * depth + 7) / 8 + 1) * height;
        else {
            int[] xs = {0, 4, 0, 2, 0, 1, 0},
                    ys = {0, 0, 4, 0, 2, 0, 1},
                    dx = {8, 8, 4, 4, 2, 2, 1},
                    dy = {8, 8, 8, 4, 4, 2, 2};
            for (int i = 0; i < 7; i++) {
                int w = Math.max(0, (width - xs[i] + dx[i] - 1) / dx[i]),
                        h = Math.max(0, (height - ys[i] + dy[i] - 1) / dy[i]);
                if (w > 0 && h > 0) expected += ((w * channels * depth + 7) / 8 + 1) * h;
            }
        }
        // Bound zlib output before STB/native decoding, including tiny-header compression bombs.
        var inflater = new Inflater();
        int total = 0;
        try {
            inflater.setInput(compressed.toByteArray());
            byte[] output = new byte[8192];
            while (!inflater.finished()) {
                int n = inflater.inflate(output);
                total += n;
                if (total > expected)
                    throw new IllegalArgumentException("PNG decompressed size limit");
                if (n == 0 && !inflater.finished())
                    throw new IllegalArgumentException("Incomplete PNG zlib stream");
            }
            if (total != expected || inflater.getRemaining() != 0)
                throw new IllegalArgumentException("PNG decompressed shape/trailing data");
        } catch (DataFormatException error) {
            throw new IllegalArgumentException("Invalid PNG zlib stream", error);
        } finally {
            inflater.end();
        }
    }
}
