package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ClientNotices;
import java.io.*;
import java.util.*;

/** Wire 43, versioned bounded plain chat. There is deliberately no client action message. */
public final class ClientNoticeWire {
    public static final int MAX_PACKET = 8192;
    private ClientNoticeWire() {}
    public sealed interface Message permits Features, Show, EntryFeatures, StyledEntries, Entry, ToastFrame, ToastDismiss, ToastGesture {}
    public record Features(long epoch, int version) implements Message {}
    public record EntryFeatures(long epoch, boolean enabled) implements Message {}
    public record StyledEntries(long epoch) implements Message {}
    public record ToastFrame(long epoch, long sequence, String namespace, ClientNotices.Toast toast) implements Message {}
    public record ToastDismiss(long epoch, long sequence, String namespace, String id) implements Message {}
    public record ToastGesture(long epoch, long revision, String namespace, String id, ActionId action) implements Message {}
    public record Entry(long epoch, long sequence, String namespace, ClientNotices.ChatEntry entry) implements Message {
        public Entry {
            if (sequence < 1) throw new IllegalArgumentException("Notice sequence");
            ClientNoticeWire.namespace(namespace);
            Objects.requireNonNull(entry);
        }
    }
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
                case EntryFeatures f -> { out.writeByte(2); out.writeLong(f.epoch()); out.writeBoolean(f.enabled()); }
                case StyledEntries f -> { out.writeByte(7); out.writeLong(f.epoch()); }
                case Entry e -> {
                    out.writeByte(3); out.writeLong(e.epoch()); out.writeLong(e.sequence()); out.writeUTF(e.namespace());
                    out.writeByte(e.entry().operation().ordinal());
                    out.writeUTF(e.entry().deliveryId()); out.writeUTF(e.entry().signature());
                    out.writeUTF(e.entry().compact()); out.writeUTF(e.entry().expanded());
                }
                case ToastFrame t -> {
                    out.writeByte(4); out.writeLong(t.epoch()); out.writeLong(t.sequence()); out.writeUTF(t.namespace());
                    out.writeUTF(t.toast().id()); out.writeUTF(t.toast().title()); out.writeUTF(t.toast().body());
                    out.writeByte(t.toast().signal().ordinal()); out.writeShort(t.toast().ttlMillis());
                    out.writeByte(t.toast().actions().size());
                    for (var action : t.toast().actions()) { out.writeUTF(action.action().value()); out.writeUTF(action.label()); }
                }
                case ToastDismiss t -> {
                    out.writeByte(5); out.writeLong(t.epoch()); out.writeLong(t.sequence()); out.writeUTF(t.namespace()); out.writeUTF(t.id());
                }
                case ToastGesture t -> {
                    out.writeByte(6); out.writeLong(t.epoch()); out.writeLong(t.revision()); out.writeUTF(t.namespace());
                    out.writeUTF(t.id()); out.writeUTF(t.action().value());
                }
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
                case 2 -> new EntryFeatures(epoch, in.readBoolean());
                case 7 -> new StyledEntries(epoch);
                case 3 -> {
                    long sequence = in.readLong();
                    String owner = in.readUTF();
                    int operation = in.readUnsignedByte();
                    if (operation >= ClientNotices.ChatOperation.values().length) throw new IllegalArgumentException("Chat operation");
                    yield new Entry(epoch, sequence, owner, new ClientNotices.ChatEntry(
                            ClientNotices.ChatOperation.values()[operation], in.readUTF(), in.readUTF(), in.readUTF(), in.readUTF()));
                }
                case 4 -> {
                    long seq = in.readLong(); String owner = in.readUTF(), id = in.readUTF(), title = in.readUTF(), body = in.readUTF();
                    namespace(owner);
                    int signal = in.readUnsignedByte(), ttl = in.readUnsignedShort(), count = in.readUnsignedByte();
                    if (seq < 1 || signal >= ClientNotices.Signal.values().length || count > 2) throw new IllegalArgumentException("Toast bounds");
                    var actions = new ArrayList<ClientNotices.ToastAction>(count);
                    for (int i = 0; i < count; i++) {
                        var action = new ActionId(in.readUTF());
                        if (!action.value().startsWith(owner + ":")) throw new IllegalArgumentException("Foreign toast action");
                        actions.add(new ClientNotices.ToastAction(action, in.readUTF()));
                    }
                    yield new ToastFrame(epoch, seq, owner, new ClientNotices.Toast(id, title, body,
                            ClientNotices.Signal.values()[signal], ttl, actions));
                }
                case 5, 6 -> {
                    long seq = in.readLong(); String owner = in.readUTF(), id = in.readUTF();
                    namespace(owner);
                    if (seq < 1 || !dev.expertbridge.api.UiDocument.validOpaqueKey(id)) throw new IllegalArgumentException("Invalid toast key");
                    if (type == 5) yield new ToastDismiss(epoch, seq, owner, id);
                    var action = new ActionId(in.readUTF());
                    if (!action.value().startsWith(owner + ":")) throw new IllegalArgumentException("Foreign toast gesture");
                    yield new ToastGesture(epoch, seq, owner, id, action);
                }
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
