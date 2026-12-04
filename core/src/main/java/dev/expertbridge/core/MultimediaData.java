package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Access;
import dev.expertbridge.api.Multimedia.Category;
import dev.expertbridge.api.Multimedia.Format;
import dev.expertbridge.api.Multimedia.Frame;
import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.VideoInput;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Set;
import java.util.UUID;

/** The dedicated TLS stream contains bounded binary media frames, never arbitrary objects. */
public final class MultimediaData {
    public static final int MAGIC = 0x45424d31;
    static final String VIDEO_REVOKE_PROTOCOL = "expertbridge-video-revoke/1";
    static final String VIDEO_INPUT_PROTOCOL = "expertbridge-video-input/2";
    static final int ALL_VIDEO_INPUTS = (1 << VideoInput.values().length) - 1;
    public static final int PUBLISH = 1, GRANT = 2, OUTPUT = 3, CONTROLS = 4, KEEPALIVE = 5, REVOKE_VIDEO_SOURCE = 6;

    private MultimediaData() { }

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
                || format == Format.PCM_16K_MONO && size != format.limit()) throw new IOException("Invalid media frame bounds");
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
