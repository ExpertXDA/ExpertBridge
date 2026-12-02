package dev.expertbridge.core;

import dev.expertbridge.api.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Deterministic bounded numeric mesh format, independent of Blockbench and consumers. */
public final class VisualMeshCodec {
    private VisualMeshCodec() {}

    private static final int MAGIC = 0x45424d33;

    public static byte[] encode(VisualMesh.Asset asset) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            out.writeInt(MAGIC);
            out.writeByte(1);
            text(out, asset.id().value());
            out.writeShort(asset.texture().width());
            out.writeShort(asset.texture().height());
            var png = asset.texture().bytes();
            out.writeInt(png.length);
            out.write(png);
            out.writeByte(asset.parts().size());
            for (var p : asset.parts()) {
                text(out, p.key());
                out.writeShort(p.vertices().size());
                out.writeShort(p.triangles().size());
                for (var v : p.vertices()) {
                    out.writeFloat(v.x());
                    out.writeFloat(v.y());
                    out.writeFloat(v.z());
                    out.writeFloat(v.u());
                    out.writeFloat(v.v());
                }
                for (var f : p.triangles()) {
                    out.writeShort(f.a());
                    out.writeShort(f.b());
                    out.writeShort(f.c());
                }
            }
            out.flush();
            if (bytes.size() > VisualMesh.MAX_ENCODED_BYTES)
                throw new IllegalArgumentException("Encoded mesh budget");
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
    }

    public static VisualMesh.Asset decode(byte[] data) {
        if (data.length > VisualMesh.MAX_ENCODED_BYTES)
            throw new IllegalArgumentException("Encoded mesh budget");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(data));
            if (in.readInt() != MAGIC || in.readUnsignedByte() != 1)
                throw new IllegalArgumentException("Mesh format/version");
            var id = new ActionId(text(in, 225));
            int width = in.readUnsignedShort(),
                    height = in.readUnsignedShort(),
                    size = in.readInt();
            if (size < 1 || size > VisualMesh.MAX_PNG_BYTES || size > in.available())
                throw new IllegalArgumentException("PNG byte budget");
            var png = in.readNBytes(size);
            int count = in.readUnsignedByte();
            if (count < 1 || count > 32) throw new IllegalArgumentException("Mesh part count");
            var parts = new ArrayList<VisualMesh.Part>();
            int vertices = 0, triangles = 0;
            for (int i = 0; i < count; i++) {
                String key = text(in, 64);
                int n = in.readUnsignedShort(), m = in.readUnsignedShort();
                vertices += n;
                triangles += m;
                if (n < 3
                        || m < 1
                        || vertices > VisualMesh.MAX_VERTICES
                        || triangles > VisualMesh.MAX_TRIANGLES
                        || n * 20 + m * 6 > in.available())
                    throw new IllegalArgumentException("Mesh geometry budget");
                var vs = new ArrayList<VisualMesh.Vertex>(n);
                var fs = new ArrayList<VisualMesh.Triangle>(m);
                for (int j = 0; j < n; j++)
                    vs.add(
                            new VisualMesh.Vertex(
                                    in.readFloat(),
                                    in.readFloat(),
                                    in.readFloat(),
                                    in.readFloat(),
                                    in.readFloat()));
                for (int j = 0; j < m; j++)
                    fs.add(
                            new VisualMesh.Triangle(
                                    in.readUnsignedShort(),
                                    in.readUnsignedShort(),
                                    in.readUnsignedShort()));
                parts.add(new VisualMesh.Part(key, vs, fs));
            }
            if (in.available() != 0) throw new IllegalArgumentException("Trailing mesh bytes");
            return new VisualMesh.Asset(id, parts, new VisualMesh.Png(width, height, png));
        } catch (IOException error) {
            throw new IllegalArgumentException("Truncated mesh data", error);
        }
    }

    private static void text(DataOutputStream out, String text) throws IOException {
        var bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeShort(bytes.length);
        out.write(bytes);
    }

    private static String text(DataInputStream in, int limit) throws IOException {
        int n = in.readUnsignedShort();
        if (n > limit || n > in.available()) throw new IllegalArgumentException("Mesh text budget");
        return new String(in.readNBytes(n), StandardCharsets.UTF_8);
    }
}
