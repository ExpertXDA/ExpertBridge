package dev.expertbridge.paper;

import dev.expertbridge.core.MultimediaData;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Minimal wire subset shared with the Plasmo Voice 2.1 client. */
final class PlasmoWire {
    static final String CHANNEL = "plasmo:voice/v2";
    static final int MAGIC = 0x4e9004e9;
    static final int PING = 1, MICROPHONE = 2, AUDIO = 3;
    static final int CONNECTION = 1, REQUEST = 2, CONFIG = 3, PLAYERS = 7, PLAYER = 10, STATE = 11;
    static final int SOURCE_REQUEST = 15, SOURCE = 16;
    static final String CIPHER = "AES/CBC/PKCS5Padding";
    private static final String PROXIMITY = "proximity";
    private static final String LABEL = "pv.activation.proximity";
    private static final String ICON = "plasmovoice:textures/icons/speaker.png";
    static final UUID ACTIVATION = UUID.nameUUIDFromBytes("proximity_activation".getBytes(StandardCharsets.UTF_8));
    private static final UUID LINE = UUID.nameUUIDFromBytes("proximity_line".getBytes(StandardCharsets.UTF_8));

    @FunctionalInterface interface Writer { void write(DataOutputStream out) throws IOException; }
    private PlasmoWire() { }

    static byte[] encode(Writer writer) throws IOException {
        var buffer = new ByteArrayOutputStream(256);
        writer.write(new DataOutputStream(buffer));
        return buffer.toByteArray();
    }

    static byte[] connect(UUID token, int port) throws IOException {
        return connect(token, "", port);
    }

    static byte[] connect(UUID token, String host, int port) throws IOException {
        return encode(out -> {
            out.writeByte(CONNECTION);
            MultimediaData.writeId(out, token);
            out.writeUTF(host);
            out.writeInt(port);
        });
    }

    static byte[] config(UUID server, byte[] key) throws IOException {
        return encode(out -> {
            out.writeByte(CONFIG);
            MultimediaData.writeId(out, server);
            out.writeInt(48_000);
            out.writeInt(1_200);
            out.writeBoolean(true);
            out.writeUTF("opus");
            out.writeInt(2);
            out.writeUTF("mode");
            out.writeUTF("VOIP");
            out.writeUTF("bitrate");
            out.writeUTF("32000");
            out.writeBoolean(true);
            out.writeUTF(CIPHER);
            out.writeInt(key.length);
            out.write(key);

            out.writeInt(1); // Source line.
            out.writeUTF(PROXIMITY);
            out.writeUTF(LABEL);
            out.writeUTF(ICON);
            out.writeDouble(1);
            out.writeInt(1);
            out.writeBoolean(false);

            out.writeInt(1); // Capture activation, keeping the original binding and settings.
            out.writeUTF(PROXIMITY);
            out.writeUTF(LABEL);
            out.writeUTF(ICON);
            out.writeInt(1);
            out.writeInt(48);
            out.writeInt(48);
            out.writeBoolean(true);
            out.writeBoolean(false);
            out.writeBoolean(false);
            out.writeBoolean(false);
            out.writeInt(1);
            out.writeInt(0); // Client permissions.
        });
    }

    record PlayerInfo(UUID id, String name, boolean disabled, boolean muted) {
        void write(DataOutputStream out) throws IOException {
            MultimediaData.writeId(out, id);
            out.writeUTF(name);
            out.writeBoolean(false);
            out.writeBoolean(disabled);
            out.writeBoolean(muted);
        }
    }

    static byte[] players(java.util.List<PlayerInfo> players) throws IOException {
        return encode(out -> {
            out.writeByte(PLAYERS);
            out.writeInt(players.size());
            for (var player : players) player.write(out);
        });
    }

    static byte[] source(UUID stream) throws IOException {
        return source(stream, null, null, false);
    }

    static byte[] source(UUID stream, UUID speaker, String nickname, boolean spatial) throws IOException {
        return encode(out -> {
            out.writeByte(SOURCE);
            out.writeUTF(spatial ? "PLAYER" : "DIRECT");
            out.writeUTF("expertbridge");
            MultimediaData.writeId(out, stream);
            out.writeBoolean(false);
            out.writeByte(0);
            out.writeBoolean(true);
            out.writeUTF("opus");
            out.writeInt(0);
            out.writeBoolean(false);
            MultimediaData.writeId(out, LINE);
            out.writeBoolean(spatial);
            out.writeInt(0);
            if (spatial) {
                new PlayerInfo(speaker, nickname, false, false).write(out);
            } else {
                // Direct audio is non-positional, but Plasmo uses its sender profile
                // for the listener's per-player volume and mute controls.
                out.writeBoolean(speaker != null);
                if (speaker != null) {
                    MultimediaData.writeId(out, speaker);
                    out.writeUTF(nickname);
                    out.writeInt(0); // No profile properties.
                }
                out.writeBoolean(false);
                out.writeBoolean(true);
            }
        });
    }
}
