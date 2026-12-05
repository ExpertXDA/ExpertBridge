package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.BlockScreen;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.MeshScreen;
import dev.expertbridge.api.Multimedia.ScreenFace;
import dev.expertbridge.api.Multimedia.VideoInput;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** The dedicated TLS stream contains bounded binary media frames, never arbitrary objects. */
public final class MultimediaData {
    public static final int MAGIC = 0x45424d31;
    static final String VIDEO_REVOKE_PROTOCOL = "expertbridge-video-revoke/1";
    static final String VIDEO_INPUT_PROTOCOL = "expertbridge-video-input/2";
    static final String PCM48_PROTOCOL = "expertbridge-audio-pcm48/1";
    static final String H264_PROTOCOL = "expertbridge-video-idr/5";
    static final String MESH_SCREEN_PROTOCOL = "expertbridge-video-mesh-screen/4";
    static final String BLOCK_SCREEN_PROTOCOL = "expertbridge-video-block-screen/3";
    static final int ALL_VIDEO_INPUTS = (1 << VideoInput.values().length) - 1;
    static final int MAX_SCREENS_PER_KIND = 32;
    public static final int PUBLISH = 1, GRANT = 2, OUTPUT = 3, CONTROLS = 4, KEEPALIVE = 5, REVOKE_VIDEO_SOURCE = 6;
    static final int BLOCK_SCREENS = 7, MESH_SCREENS = 8, VIDEO_JPEG_ONLY = 9;

    sealed interface Presentation permits Screen, MeshView {
        UUID id();
    }

    public record Screen(UUID channel, UUID id, UUID source, BlockScreen placement) implements Presentation { }

    public record MeshView(UUID channel, UUID id, UUID source, MeshScreen target) implements Presentation { }

    private MultimediaData() { }

    static boolean supportsBlockScreens(String protocol) {
        return BLOCK_SCREEN_PROTOCOL.equals(protocol) || supportsMeshScreens(protocol);
    }

    static boolean supportsMeshScreens(String protocol) {
        return MESH_SCREEN_PROTOCOL.equals(protocol) || H264_PROTOCOL.equals(protocol);
    }

    static int videoMask(Set<VideoInput> allowed) {
        int mask = 0;
        for (var input : allowed) mask |= 1 << input.ordinal();
        return mask;
    }

    static VideoInput readVideoInput(DataInputStream in) throws IOException {
        int index = in.readUnsignedByte() - 1;
        if (index >= VideoInput.values().length) throw new IOException("Invalid video input");
        return index < 0 ? null : VideoInput.values()[index];
    }

    public static void writeId(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    public static UUID readId(DataInputStream in) throws IOException { return new UUID(in.readLong(), in.readLong()); }

    public static void writeFrame(DataOutputStream out, Frame frame) throws IOException {
        out.writeByte(frame.format().ordinal());
        out.writeLong(frame.sequence());
        out.writeInt(frame.size());
        out.write(frame.payload());
    }

    public static Format readFormat(DataInputStream in, Medium medium) throws IOException {
        int ordinal = in.readUnsignedByte();
        var values = Format.values();
        if (ordinal >= values.length || values[ordinal].medium() != medium) throw new IOException("Invalid media format");
        return values[ordinal];
    }

    public static Frame readFrame(DataInputStream in, Medium medium) throws IOException {
        var format = readFormat(in, medium);
        long sequence = in.readLong();
        int size = in.readInt();
        if (sequence < 0 || size <= 0 || size > format.limit()
                || format.medium() == Medium.AUDIO && size != format.limit()) throw new IOException("Invalid media frame bounds");
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return new Frame(format, sequence, bytes);
    }

    public static void writeGrant(DataOutputStream out, UUID channel, Access access, Format format) throws IOException {
        out.writeByte(GRANT);
        writeId(out, channel);
        out.writeBoolean(access.publish());
        out.writeBoolean(access.receive());
        out.writeByte(format.ordinal());
    }

    static void writeVideoRevocation(DataOutputStream out, UUID channel, UUID source) throws IOException {
        out.writeByte(REVOKE_VIDEO_SOURCE);
        writeId(out, channel);
        writeId(out, source);
    }

    static void writeScreens(DataOutputStream out, List<Screen> screens) throws IOException {
        if (screens.size() > MAX_SCREENS_PER_KIND) throw new IOException("Block screen limit");
        out.writeByte(BLOCK_SCREENS);
        out.writeByte(screens.size());
        for (var screen : screens) {
            writeId(out, screen.channel());
            writeId(out, screen.id());
            out.writeBoolean(screen.source() != null);
            if (screen.source() != null) writeId(out, screen.source());
            var placement = screen.placement();
            byte[] dimension = placement.dimension().getBytes(StandardCharsets.US_ASCII);
            out.writeByte(dimension.length);
            out.write(dimension);
            out.writeInt(placement.x());
            out.writeInt(placement.y());
            out.writeInt(placement.z());
            out.writeByte(placement.face().ordinal());
            out.writeByte(placement.width());
            out.writeByte(placement.height());
            out.writeDouble(placement.depth());
        }
    }

    static List<Screen> readScreens(DataInputStream in) throws IOException {
        int size = in.readUnsignedByte();
        if (size > MAX_SCREENS_PER_KIND) throw new IOException("Block screen limit");
        var screens = new ArrayList<Screen>(size);
        var ids = new HashSet<UUID>();
        var faces = ScreenFace.values();
        for (int i = 0; i < size; i++) {
            UUID channel = readId(in);
            UUID id = readId(in);
            if (!ids.add(id)) throw new IOException("Duplicate block screen");
            UUID source = in.readBoolean() ? readId(in) : null;
            int length = in.readUnsignedByte();
            if (length == 0 || length > 225) throw new IOException("Block screen dimension length");
            byte[] encoded = new byte[length];
            in.readFully(encoded);
            String dimension = new String(encoded, StandardCharsets.US_ASCII);
            int x = in.readInt(), y = in.readInt(), z = in.readInt();
            int face = in.readUnsignedByte();
            if (face >= faces.length) throw new IOException("Invalid block screen face");
            int width = in.readUnsignedByte(), height = in.readUnsignedByte();
            double depth = in.readDouble();
            try {
                screens.add(new Screen(channel, id, source, new BlockScreen(dimension, x, y, z, faces[face], width, height, depth)));
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Invalid block screen", invalid);
            }
        }
        return List.copyOf(screens);
    }

    static void writeMeshScreens(DataOutputStream out, List<MeshView> screens) throws IOException {
        if (screens.size() > MAX_SCREENS_PER_KIND) throw new IOException("Mesh screen limit");
        out.writeByte(MESH_SCREENS);
        out.writeByte(screens.size());
        for (var screen : screens) {
            writeId(out, screen.channel());
            writeId(out, screen.id());
            out.writeBoolean(screen.source() != null);
            if (screen.source() != null) writeId(out, screen.source());
            writeId(out, screen.target().instance());
            byte[] node = screen.target().node().getBytes(StandardCharsets.US_ASCII);
            out.writeByte(node.length);
            out.write(node);
        }
    }

    static List<MeshView> readMeshScreens(DataInputStream in) throws IOException {
        int count = in.readUnsignedByte();
        if (count > MAX_SCREENS_PER_KIND) throw new IOException("Mesh screen limit");
        var screens = new ArrayList<MeshView>(count);
        var ids = new HashSet<UUID>();
        for (int i = 0; i < count; i++) {
            UUID channel = readId(in);
            UUID id = readId(in);
            if (!ids.add(id)) throw new IOException("Duplicate mesh screen");
            UUID source = in.readBoolean() ? readId(in) : null;
            UUID instance = readId(in);
            int length = in.readUnsignedByte();
            if (length == 0 || length > 64) throw new IOException("Mesh node length");
            byte[] node = new byte[length];
            in.readFully(node);
            try {
                screens.add(new MeshView(channel, id, source,
                        new MeshScreen(instance, new String(node, StandardCharsets.US_ASCII))));
            } catch (IllegalArgumentException invalid) {
                throw new IOException("Invalid mesh screen", invalid);
            }
        }
        return List.copyOf(screens);
    }

    public static void writeOutput(DataOutputStream out, MultimediaRouter.Delivery value) throws IOException {
        var publication = value.publication();
        out.writeByte(OUTPUT);
        writeId(out, value.channel());
        writeId(out, publication.source());
        out.writeByte(value.category().ordinal());
        out.writeFloat(value.gain());
        var position = value.position();
        out.writeBoolean(position != null);
        if (position != null) {
            out.writeDouble(position.x());
            out.writeDouble(position.y());
            out.writeDouble(position.z());
        }
        writeFrame(out, publication.frame());
    }

    public static Category readCategory(DataInputStream in) throws IOException {
        int ordinal = in.readUnsignedByte();
        var values = Category.values();
        if (ordinal >= values.length) throw new IOException("Unknown multimedia category");
        return values[ordinal];
    }
}
