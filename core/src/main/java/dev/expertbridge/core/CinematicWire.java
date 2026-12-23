package dev.expertbridge.core;

import dev.expertbridge.api.Cinematics;
import dev.expertbridge.api.Visuals;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class CinematicWire {
    public static final int MAX_BYTES = 28_000;

    private CinematicWire() {}

    public sealed interface Message permits Features, Start, Pulse, Stop {
        long epoch();
    }

    public record Features(long epoch, int version, boolean optionalEnabled, boolean reducedMotion) implements Message {
        public Features {
            if (version < 0 || version > 255) throw new IllegalArgumentException("Invalid cinematic version");
        }
    }

    public record Start(long epoch, UUID id, long startTick, String dimension, int length,
                        boolean optional, List<Cinematics.Cue> cues) implements Message {
        public Start {
            Objects.requireNonNull(id);
            if (startTick < 0) throw new IllegalArgumentException("Invalid cinematic start");
            cues = new Cinematics.Program(dimension, length, optional, cues).cues();
        }
    }

    public record Pulse(long epoch, long tick) implements Message {
        public Pulse {
            if (tick < 0) throw new IllegalArgumentException("Invalid cinematic clock");
        }
    }

    public record Stop(long epoch, UUID id) implements Message {
        public Stop { Objects.requireNonNull(id); }
    }

    public static byte[] encode(Message message) {
        try {
            var bytes = new ByteArrayOutputStream();
            try (var out = new DataOutputStream(bytes)) {
                out.writeLong(message.epoch());
                switch (message) {
                    case Features features -> {
                        out.writeByte(0);
                        out.writeByte(features.version());
                        out.writeBoolean(features.optionalEnabled());
                        out.writeBoolean(features.reducedMotion());
                    }
                    case Start start -> {
                        out.writeByte(1);
                        writeUuid(out, start.id());
                        out.writeLong(start.startTick());
                        UiWire.text(out, start.dimension());
                        out.writeShort(start.length());
                        out.writeBoolean(start.optional());
                        out.writeByte(start.cues().size());
                        for (var cue : start.cues()) writeCue(out, cue);
                    }
                    case Pulse pulse -> {
                        out.writeByte(2);
                        out.writeLong(pulse.tick());
                    }
                    case Stop stop -> {
                        out.writeByte(3);
                        writeUuid(out, stop.id());
                    }
                }
            }
            if (bytes.size() > MAX_BYTES) throw new IllegalArgumentException("Cinematic packet size");
            return bytes.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static Message decode(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("Cinematic packet size");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            long epoch = in.readLong();
            Message message = switch (in.readUnsignedByte()) {
                case 0 -> new Features(epoch, in.readUnsignedByte(), UiWire.bool(in), UiWire.bool(in));
                case 1 -> readStart(in, epoch);
                case 2 -> new Pulse(epoch, in.readLong());
                case 3 -> new Stop(epoch, readUuid(in));
                default -> throw new IllegalArgumentException("Unknown cinematic packet");
            };
            if (in.available() != 0) throw new IllegalArgumentException("Trailing cinematic data");
            return message;
        } catch (IOException invalid) {
            throw new IllegalArgumentException("Truncated cinematic packet", invalid);
        }
    }

    private static Start readStart(DataInputStream in, long epoch) throws IOException {
        UUID id = readUuid(in);
        long startTick = in.readLong();
        String dimension = UiWire.text(in, 256);
        int length = in.readUnsignedShort();
        boolean optional = UiWire.bool(in);
        int count = in.readUnsignedByte();
        if (count < 1 || count > Cinematics.MAX_CUES) throw new IllegalArgumentException("Cinematic cue count");
        var cues = new ArrayList<Cinematics.Cue>(count);
        for (int i = 0; i < count; i++) cues.add(readCue(in));
        return new Start(epoch, id, startTick, dimension, length, optional, cues);
    }

    private static void writeCue(DataOutputStream out, Cinematics.Cue cue) throws IOException {
        out.writeShort(cue.at());
        out.writeShort(cue.length());
        switch (cue) {
            case Cinematics.Caption caption -> {
                out.writeByte(0);
                UiWire.text(out, caption.text());
                out.writeInt(caption.color());
                out.writeByte(caption.screenY());
                out.writeByte(caption.transition().ordinal());
            }
            case Cinematics.Screen screen -> {
                out.writeByte(1);
                writeColorCue(out, screen.from(), screen.to(), screen.transition());
            }
            case Cinematics.Environment environment -> {
                out.writeByte(2);
                writeColorCue(out, environment.from(), environment.to(), environment.transition());
            }
            case Cinematics.Audio audio -> {
                out.writeByte(3);
                UiWire.text(out, audio.sound());
                out.writeByte(audio.channel().ordinal());
                out.writeFloat(audio.volume());
                out.writeFloat(audio.pitch());
                out.writeBoolean(audio.loop());
            }
            case Cinematics.Particles particles -> {
                out.writeByte(4);
                out.writeDouble(particles.origin().x());
                out.writeDouble(particles.origin().y());
                out.writeDouble(particles.origin().z());
                out.writeByte(particles.shape().ordinal());
                out.writeInt(particles.color());
                out.writeFloat(particles.radius());
                out.writeFloat(particles.height());
                out.writeFloat(particles.scale());
                out.writeByte(particles.count());
                out.writeByte(particles.cadence());
            }
        }
    }

    private static Cinematics.Cue readCue(DataInputStream in) throws IOException {
        int at = in.readUnsignedShort(), length = in.readUnsignedShort();
        return switch (in.readUnsignedByte()) {
            case 0 -> new Cinematics.Caption(at, length, UiWire.text(in, 256), in.readInt(),
                    in.readUnsignedByte(), value(in, Cinematics.Transition.values()));
            case 1 -> new Cinematics.Screen(at, length, in.readInt(), in.readInt(),
                    value(in, Cinematics.Transition.values()));
            case 2 -> new Cinematics.Environment(at, length, in.readInt(), in.readInt(),
                    value(in, Cinematics.Transition.values()));
            case 3 -> new Cinematics.Audio(at, length, UiWire.text(in, 256),
                    value(in, Cinematics.Channel.values()), in.readFloat(), in.readFloat(), UiWire.bool(in));
            case 4 -> new Cinematics.Particles(at, length,
                    new Visuals.Vec(in.readDouble(), in.readDouble(), in.readDouble()),
                    value(in, Cinematics.ParticleShape.values()), in.readInt(),
                    in.readFloat(), in.readFloat(), in.readFloat(), in.readUnsignedByte(), in.readUnsignedByte());
            default -> throw new IllegalArgumentException("Unknown cinematic cue");
        };
    }

    private static <T> T value(DataInputStream in, T[] values) throws IOException {
        int ordinal = in.readUnsignedByte();
        if (ordinal >= values.length) throw new IllegalArgumentException("Invalid cinematic enumeration");
        return values[ordinal];
    }

    private static void writeColorCue(DataOutputStream out, int from, int to, Cinematics.Transition transition)
            throws IOException {
        out.writeInt(from);
        out.writeInt(to);
        out.writeByte(transition.ordinal());
    }

    private static void writeUuid(DataOutputStream out, UUID id) throws IOException {
        out.writeLong(id.getMostSignificantBits());
        out.writeLong(id.getLeastSignificantBits());
    }

    private static UUID readUuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }
}
