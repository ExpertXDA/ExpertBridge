package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ClientNotices;
import java.io.*;
import java.util.*;

/** Wire 43, versioned bounded plain chat. There is deliberately no client action message. */
public final class ClientNoticeWire {
    public static final int MAX_PACKET = 8192;
    private ClientNoticeWire() {}
    public sealed interface Message permits Features, Show {}
    public record Features(long epoch, int version) implements Message {}
    public record Show(long epoch, long sequence, String namespace, ClientNotices.Notice notice)
            implements Message {
        public Show {
            if (sequence < 1) throw new IllegalArgumentException("Notice sequence");
            ClientNoticeWire.namespace(namespace);
            Objects.requireNonNull(notice);
            for (ActionId action : notice.keyBindings().values())
                if (!action.value().startsWith(namespace + ":"))
                    throw new IllegalArgumentException("Notice key belongs to another namespace");
        }
    }
    public static void namespace(String namespace) {
        if (namespace == null || !namespace.matches("[a-z0-9_][a-z0-9_.-]{0,63}"))
            throw new IllegalArgumentException("Notice namespace");
    }
    public static byte[] encode(Message message) {
        try {
            var bytes = new ByteArrayOutputStream();
            var out = new DataOutputStream(bytes);
            switch (message) {
                case Features f -> { out.writeByte(0); out.writeLong(f.epoch()); out.writeInt(f.version()); }
                case Show s -> {
                    out.writeByte(1); out.writeLong(s.epoch()); out.writeLong(s.sequence());
                    out.writeUTF(s.namespace()); out.writeUTF(s.notice().text());
                    out.writeByte(s.notice().keyBindings().size());
                    for (var binding : new TreeMap<>(s.notice().keyBindings()).entrySet()) {
                        out.writeUTF(binding.getKey()); out.writeUTF(binding.getValue().value());
                    }
                }
            }
            if (bytes.size() > MAX_PACKET) throw new IllegalArgumentException("Notice packet bound");
            return bytes.toByteArray();
        } catch (IOException e) { throw new IllegalArgumentException("Notice encoding", e); }
    }
    public static Message decode(byte[] bytes) {
        if (bytes == null || bytes.length > MAX_PACKET)
            throw new IllegalArgumentException("Notice packet bound");
        try {
            var in = new DataInputStream(new ByteArrayInputStream(bytes));
            int type = in.readUnsignedByte(); long epoch = in.readLong();
            Message message = switch (type) {
                case 0 -> new Features(epoch, in.readInt());
                case 1 -> {
                    long sequence = in.readLong(); String namespace = in.readUTF(), text = in.readUTF();
                    int count = in.readUnsignedByte();
                    if (count > ClientNotices.MAX_BINDINGS)
                        throw new IllegalArgumentException("Notice key label bound");
                    var bindings = new LinkedHashMap<String, ActionId>();
                    for (int i = 0; i < count; i++)
                        if (bindings.putIfAbsent(in.readUTF(), new ActionId(in.readUTF())) != null)
                            throw new IllegalArgumentException("Duplicate notice placeholder");
                    yield new Show(epoch, sequence, namespace, new ClientNotices.Notice(text, bindings));
                }
                default -> throw new IllegalArgumentException("Notice message type");
            };
            if (in.available() != 0) throw new IllegalArgumentException("Trailing notice data");
            return message;
        } catch (IOException e) { throw new IllegalArgumentException("Truncated notice data", e); }
    }
}
