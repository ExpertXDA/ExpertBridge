package dev.expertbridge.core;

import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import dev.expertbridge.api.WorldVisuals.Display;
import dev.expertbridge.api.WorldVisuals.DisplayKind;
import dev.expertbridge.api.WorldVisuals.DisplayTemplate;
import dev.expertbridge.api.WorldVisuals.Frame;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

/** Alternate World frame payload for centred custom blocks with a frame-local model palette. */
final class BlockFrameCodec {
    private static final int TYPE = 12;
    private static final int FRAME_HEADER_BYTES = 45;
    private static final int BLOCK_BYTES = 30;
    private static final int UUID_BYTES = 16;
    private static final int MAX_TEMPLATE_BYTES = 65_536;
    // Keep the same expanded frame bound as a WorldCodec frame with no particles.
    private static final int LEGACY_HEADER_BYTES = 57, LEGACY_BLOCK_BYTES = 70, LEGACY_UUID_BYTES = 17;

    private BlockFrameCodec() {}

    static boolean encoded(byte[] bytes) {
        return bytes.length >= 2 && bytes[0] == WorldVisuals.VERSION && bytes[1] == TYPE;
    }

    static byte[] encode(Frame frame) {
        var displays = frame.displays();
        if (displays.isEmpty() || !frame.particles().isEmpty()) return null;
        for (var display : displays) {
            if (display.template().kind() != DisplayKind.CUSTOM_BLOCK
                    || Float.floatToRawIntBits(display.yaw()) != 0 || Float.floatToRawIntBits(display.pitch()) != 0) return null;
        }

        var palette = new ArrayList<byte[]>();
        var indicesByMetadata = new HashMap<ByteBuffer, Integer>();
        var indices = new int[displays.size()];
        int dimensionBytes = frame.dimension().length(); // Resource identifiers are ASCII.
        long expanded = expandedBytes(dimensionBytes, displays.size(), frame.removals().size());
        int size = FRAME_HEADER_BYTES + dimensionBytes + BLOCK_BYTES * displays.size() + UUID_BYTES * frame.removals().size();
        for (int i = 0; i < displays.size(); i++) {
            var metadata = displays.get(i).template().metadata();
            expanded += metadata.length;
            requireWithinFrame(expanded);
            var key = ByteBuffer.wrap(metadata);
            var index = indicesByMetadata.get(key);
            if (index == null) {
                index = palette.size();
                indicesByMetadata.put(key, index);
                palette.add(metadata);
                size += Integer.BYTES + metadata.length;
            }
            indices[i] = index;
        }

        var bytes = new ByteArrayOutputStream(size);
        try (var out = new DataOutputStream(bytes)) {
            out.writeByte(WorldVisuals.VERSION);
            out.writeByte(TYPE);
            writeUuid(out, frame.scope());
            out.writeLong(frame.generation());
            out.writeLong(frame.tick());
            out.writeUTF(frame.dimension());
            out.writeBoolean(frame.replace());
            out.writeShort(frame.leaseMillis());
            out.writeShort(palette.size());
            out.writeShort(displays.size());
            out.writeShort(frame.removals().size());
            for (var metadata : palette) {
                out.writeInt(metadata.length);
                out.write(metadata);
            }
            for (int i = 0; i < displays.size(); i++) {
                var display = displays.get(i);
                writeUuid(out, display.id());
                out.writeInt((int) Math.floor(display.position().x()));
                out.writeInt((int) Math.floor(display.position().y()));
                out.writeInt((int) Math.floor(display.position().z()));
                out.writeShort(indices[i]);
            }
            for (var id : frame.removals()) writeUuid(out, id);
        } catch (IOException error) {
            throw new IllegalArgumentException("Block frame encode", error);
        }
        return bytes.toByteArray();
    }

    static Frame decode(byte[] bytes) {
        if (!encoded(bytes) || bytes.length > WorldVisuals.MAX_FRAME_BYTES) throw new IllegalArgumentException("Block frame format");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes, 2, bytes.length - 2))) {
            var scope = readUuid(in);
            long generation = in.readLong(), tick = in.readLong();
            String dimension = in.readUTF();
            boolean replace = in.readBoolean();
            int lease = in.readUnsignedShort(), paletteCount = in.readUnsignedShort();
            int count = in.readUnsignedShort(), removedCount = in.readUnsignedShort();
            if (paletteCount == 0 || paletteCount > count || count + removedCount > WorldVisuals.MAX_OPERATIONS)
                throw new IllegalArgumentException("Block frame counts");

            long expanded = expandedBytes(dimension.length(), count, removedCount);
            requireWithinFrame(expanded);
            var palette = new DisplayTemplate[paletteCount];
            var metadataLengths = new int[paletteCount];
            for (int i = 0; i < paletteCount; i++) {
                int length = in.readInt();
                if (length < 1 || length > MAX_TEMPLATE_BYTES || length > in.available())
                    throw new IllegalArgumentException("Block frame palette item length");
                palette[i] = new DisplayTemplate(DisplayKind.CUSTOM_BLOCK, in.readNBytes(length));
                metadataLengths[i] = length;
            }
            if (in.available() != BLOCK_BYTES * count + UUID_BYTES * removedCount)
                throw new IllegalArgumentException("Block frame record length");
            var displays = new ArrayList<Display>(count);
            for (int i = 0; i < count; i++) {
                var id = readUuid(in);
                var position = new Visuals.Vec(in.readInt() + .5, in.readInt() + .5, in.readInt() + .5);
                int index = in.readUnsignedShort();
                if (index >= palette.length) throw new IllegalArgumentException("Block frame palette index");
                expanded += metadataLengths[index];
                requireWithinFrame(expanded);
                displays.add(new Display(id, palette[index], position, 0, 0, false));
            }
            var removals = new ArrayList<UUID>(removedCount);
            for (int i = 0; i < removedCount; i++) removals.add(readUuid(in));
            return new Frame(scope, generation, tick, dimension, replace, List.of(), displays, removals, lease);
        } catch (IOException error) {
            throw new IllegalArgumentException("Block frame decode", error);
        }
    }

    private static long expandedBytes(int dimension, int blocks, int removals) {
        return LEGACY_HEADER_BYTES + dimension + (long) LEGACY_BLOCK_BYTES * blocks + (long) LEGACY_UUID_BYTES * removals;
    }

    private static void requireWithinFrame(long expanded) {
        if (expanded > WorldVisuals.MAX_FRAME_BYTES) throw new IllegalArgumentException("Expanded block frame byte limit");
    }

    private static void writeUuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }
}
