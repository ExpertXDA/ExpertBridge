package dev.expertbridge.core;

import dev.expertbridge.api.Multimedia.Medium;
import dev.expertbridge.api.Multimedia.Provider;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Objects;

/** Small bootstrap messages carried only by the authenticated Bridge control lane. */
public final class MultimediaControl {
    public static final int TYPE = 50;
    public static final int VERSION = 1;
    public static final int LIMIT = 80;

    public sealed interface Message permits Hello, Endpoint, Stop, Preference, AudioStatus { long epoch(); }
    public record Hello(long epoch) implements Message { }
    public record Endpoint(long epoch, Medium medium, int port, byte[] fingerprint, byte[] ticket) implements Message {
        public Endpoint {
            Objects.requireNonNull(medium);
            if (epoch <= 0 || port < 1 || port > 65_535 || fingerprint.length != 32 || ticket.length != 32)
                throw new IllegalArgumentException("Invalid multimedia endpoint");
            fingerprint = fingerprint.clone();
            ticket = ticket.clone();
        }
        @Override public byte[] fingerprint() { return fingerprint.clone(); }
        @Override public byte[] ticket() { return ticket.clone(); }
    }
    public record Stop(long epoch, Medium medium) implements Message { }
    public record Preference(long epoch, Provider preferred) implements Message { }
    public record AudioStatus(long epoch, int availableMask, Provider active) implements Message {
        public AudioStatus {
            if (availableMask < 0 || availableMask >= 1 << Provider.values().length
                    || active != null && (availableMask & 1 << active.ordinal()) == 0)
                throw new IllegalArgumentException("Invalid audio provider status");
        }
    }

    private MultimediaControl() { }

    public static byte[] encode(Message message) {
        try (var bytes = new ByteArrayOutputStream(LIMIT); var out = new DataOutputStream(bytes)) {
            out.writeByte(TYPE);
            out.writeByte(VERSION);
            out.writeLong(message.epoch());
            switch (message) {
                case Hello ignored -> out.writeByte(0);
                case Endpoint endpoint -> {
                    out.writeByte(1);
                    out.writeByte(endpoint.medium().ordinal());
                    out.writeShort(endpoint.port());
                    out.write(endpoint.fingerprint());
                    out.write(endpoint.ticket());
                }
                case Stop stop -> {
                    out.writeByte(2);
                    out.writeByte(stop.medium().ordinal());
                }
                case Preference preference -> {
                    out.writeByte(3);
                    out.writeByte(providerId(preference.preferred()));
                }
                case AudioStatus status -> {
                    out.writeByte(4);
                    out.writeByte(status.availableMask());
                    out.writeByte(providerId(status.active()));
                }
            }
            return bytes.toByteArray();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    public static Message decode(byte[] bytes) {
        if (bytes.length > LIMIT) throw new IllegalArgumentException("Oversized multimedia offer");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != TYPE || in.readUnsignedByte() != VERSION)
                throw new IllegalArgumentException("Unknown multimedia protocol");
            long epoch = in.readLong();
            if (epoch <= 0) throw new IllegalArgumentException("Invalid multimedia epoch");
            Message message = switch (in.readUnsignedByte()) {
                case 0 -> new Hello(epoch);
                case 1 -> new Endpoint(epoch, medium(in), in.readUnsignedShort(), in.readNBytes(32), in.readNBytes(32));
                case 2 -> new Stop(epoch, medium(in));
                case 3 -> new Preference(epoch, provider(in));
                case 4 -> new AudioStatus(epoch, in.readUnsignedByte(), provider(in));
                default -> throw new IllegalArgumentException("Unknown multimedia message");
            };
            if (in.available() != 0) throw new IllegalArgumentException("Trailing multimedia bytes");
            return message;
        } catch (IOException failure) {
            throw new IllegalArgumentException("Truncated multimedia control", failure);
        }
    }

    private static Medium medium(DataInputStream in) throws IOException {
        int ordinal = in.readUnsignedByte();
        if (ordinal >= Medium.values().length) throw new IllegalArgumentException("Unknown multimedia kind");
        return Medium.values()[ordinal];
    }

    private static int providerId(Provider provider) { return provider == null ? 0 : provider.ordinal() + 1; }

    private static Provider provider(DataInputStream in) throws IOException {
        int ordinal = in.readUnsignedByte() - 1;
        if (ordinal >= Provider.values().length) throw new IllegalArgumentException("Unknown audio provider");
        return ordinal < 0 ? null : Provider.values()[ordinal];
    }
}
