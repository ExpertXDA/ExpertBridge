package dev.expertbridge.api;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Optional, command-free buttons on the vanilla crafting table. Each plugin picks a unique
 * namespace and owns its offers. This class uses only Java 21. Plugins targeting an older
 * Bridge server can bundle this class and its nested classes in their own JAR.
 *
 * <p>Paper example, run on the server thread. Register the incoming listener and outgoing
 * channel on enable. The predicate must verify a real workbench, permission, world and
 * distance. Check the cursor and any application-specific state again before mutating it.
 * The server decides whether to close the inventory. Return the native matrix using the
 * platform's inventory close operation. Always forget viewers on inventory close and quit.
 * On disable close the provider and unregister the plugin's own listener and outgoing channel.
 * <pre>{@code
 * var api = new WorkbenchActions.Provider<Player>("example", (player, bytes) ->
 *         player.sendPluginMessage(plugin, WorkbenchActions.CHANNEL, bytes));
 * var messages = plugin.getServer().getMessenger();
 * messages.registerOutgoingPluginChannel(plugin, WorkbenchActions.CHANNEL);
 * messages.registerIncomingPluginChannel(plugin, WorkbenchActions.CHANNEL,
 *         (channel, player, bytes) -> api.receive(player, bytes));
 * var registration = api.register("tools", "Tools", this::mayUseTools, this::openTools);
 * // api.forget(player) on close or quit. registration.close() removes this action.
 * }</pre>
 *
 * <p>Wire v1 on {@code expertbridge:workbench}, big endian. Each packet starts with bytes
 * version, opcode and a 16-byte screen UUID (most significant long first). Query (0, C2S)
 * ends here. Offer (1, S2C) and Click (2, C2S) append a namespace and a 16-byte offer UUID.
 * Offer appends a byte count and ordered pairs of local ID and plain label. Click appends
 * one local ID. Strings use an unsigned byte length followed by strict UTF-8. Identifiers
 * match {@code [a-z0-9][a-z0-9._-]{0,31}}. Labels are 1–24 visible code points, up to 96 bytes.
 * Empty offers withdraw one namespace. Every offer replaces only its own namespace. A click
 * must match a live offer for this player and screen. It is not proof of permission.
 */
public final class WorkbenchActions {
    public static final String CHANNEL = "expertbridge:workbench";
    public static final int VERSION = 1;
    public static final int MAX_BYTES = 640;
    private static final int MAX_REQUEST_BYTES = 2 + 16 + 33 + 16 + 33;
    public static final int MAX_PROVIDERS = 8;
    public static final int MAX_ACTIONS = 4;
    private static final Pattern ID = Pattern.compile("[a-z0-9][a-z0-9._-]{0,31}");

    private WorkbenchActions() {}

    private static void identifier(String value) {
        if (value == null || !ID.matcher(value).matches()) throw new IllegalArgumentException("Invalid action identifier");
    }

    public record Button(String id, String label) {
        public Button {
            identifier(id);
            if (label == null || label.isBlank() || label.codePointCount(0, label.length()) > 24
                    || label.codePoints().anyMatch(c -> c == 0xa7 || Character.isISOControl(c)
                    || Character.getType(c) == Character.FORMAT || Character.getType(c) == Character.SURROGATE
                    || Character.getType(c) == Character.LINE_SEPARATOR || Character.getType(c) == Character.PARAGRAPH_SEPARATOR))
                throw new IllegalArgumentException("Invalid action label");
        }
    }

    public sealed interface Packet permits Query, Offer, Click {
        UUID screen();
    }

    public record Query(UUID screen) implements Packet {
        public Query { Objects.requireNonNull(screen); }
    }

    public record Offer(UUID screen, String namespace, UUID ticket, List<Button> buttons) implements Packet {
        public Offer {
            Objects.requireNonNull(screen);
            identifier(namespace);
            Objects.requireNonNull(ticket);
            buttons = List.copyOf(buttons);
            if (buttons.size() > MAX_ACTIONS || buttons.stream().map(Button::id).distinct().count() != buttons.size())
                throw new IllegalArgumentException("Duplicate or too many actions");
        }
    }

    public record Click(UUID screen, String namespace, UUID ticket, String id) implements Packet {
        public Click {
            Objects.requireNonNull(screen);
            identifier(namespace);
            Objects.requireNonNull(ticket);
            identifier(id);
        }
    }

    public static byte[] encode(Packet packet) {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            out.writeByte(VERSION);
            out.writeByte(packet instanceof Query ? 0 : packet instanceof Offer ? 1 : 2);
            uuid(out, packet.screen());
            if (packet instanceof Offer offer) {
                string(out, offer.namespace());
                uuid(out, offer.ticket());
                out.writeByte(offer.buttons().size());
                for (var button : offer.buttons()) {
                    string(out, button.id());
                    string(out, button.label());
                }
            } else if (packet instanceof Click click) {
                string(out, click.namespace());
                uuid(out, click.ticket());
                string(out, click.id());
            }
            return buffer.toByteArray();
        } catch (IOException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /** Malformed, excessive, trailing and unsupported payloads are rejected. */
    public static Packet decode(byte[] bytes) {
        if (bytes == null || bytes.length < 18 || bytes.length > MAX_BYTES)
            throw new IllegalArgumentException("Invalid workbench frame size");
        try (var in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            if (in.readUnsignedByte() != VERSION) throw new IllegalArgumentException("Unsupported workbench version");
            int kind = in.readUnsignedByte();
            UUID screen = uuid(in);
            Packet packet = switch (kind) {
                case 0 -> new Query(screen);
                case 1 -> {
                    String namespace = string(in, 32);
                    UUID ticket = uuid(in);
                    int count = in.readUnsignedByte();
                    if (count > MAX_ACTIONS) throw new IllegalArgumentException("Too many workbench buttons");
                    var buttons = new ArrayList<Button>(count);
                    for (int i = 0; i < count; i++) buttons.add(new Button(string(in, 32), string(in, 96)));
                    yield new Offer(screen, namespace, ticket, buttons);
                }
                case 2 -> new Click(screen, string(in, 32), uuid(in), string(in, 32));
                default -> throw new IllegalArgumentException("Unknown workbench opcode");
            };
            if (in.available() != 0) throw new IllegalArgumentException("Trailing workbench data");
            return packet;
        } catch (IOException malformed) {
            throw new IllegalArgumentException("Malformed workbench data", malformed);
        }
    }

    private static void uuid(DataOutputStream out, UUID value) throws IOException {
        out.writeLong(value.getMostSignificantBits());
        out.writeLong(value.getLeastSignificantBits());
    }

    private static UUID uuid(DataInputStream in) throws IOException {
        return new UUID(in.readLong(), in.readLong());
    }

    private static void string(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        out.writeByte(bytes.length);
        out.write(bytes);
    }

    private static String string(DataInputStream in, int max) throws IOException {
        int size = in.readUnsignedByte();
        if (size == 0 || size > max || size > in.available()) throw new IllegalArgumentException("Invalid string length");
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(in.readNBytes(size))).toString();
    }

    public record Choice(String label, Click click) {}

    /** A client creates one menu per open screen. Drop it on close, disconnect or change of server. */
    public static final class Menu {
        private final Query query = new Query(UUID.randomUUID());
        private final Map<String, Offer> offers = new TreeMap<>();
        private List<Choice> choices = List.of();

        public Query query() { return query; }
        public List<Choice> choices() { return choices; }

        public void accept(Offer offer) {
            if (!query.screen().equals(offer.screen())) return;
            if (offer.buttons().isEmpty()) offers.remove(offer.namespace());
            else if (offers.containsKey(offer.namespace()) || offers.size() < MAX_PROVIDERS)
                offers.put(offer.namespace(), offer);
            else return;
            var result = new ArrayList<Choice>();
            for (var entry : offers.values()) for (var button : entry.buttons()) {
                result.add(new Choice(button.label(), new Click(entry.screen(), entry.namespace(), entry.ticket(), button.id())));
            }
            choices = List.copyOf(result);
        }
    }

    @FunctionalInterface
    public interface Registration extends AutoCloseable {
        @Override void close();
    }

    /** Server-thread registry for one namespace. The key must identify the current player connection. */
    public static final class Provider<P> implements AutoCloseable {
        private record Handler<P>(Button button, Predicate<P> allowed, Consumer<P> clicked) {}
        private static final class Budget {
            long start = System.nanoTime();
            int used;

            boolean available() {
                long now = System.nanoTime();
                if (now - start >= 1_000_000_000L) {
                    used = 0;
                    start = now;
                }
                return used++ < 24;
            }
        }
        private final String namespace;
        private final BiConsumer<P, byte[]> send;
        private final Map<String, Handler<P>> handlers = new LinkedHashMap<>();
        private final Map<P, Offer> grants = new LinkedHashMap<>();
        private final Map<P, Budget> budgets = new LinkedHashMap<>();
        private boolean closed;

        public Provider(String namespace, BiConsumer<P, byte[]> send) {
            identifier(namespace);
            this.namespace = namespace;
            this.send = Objects.requireNonNull(send);
        }

        public Registration register(String id, String label, Predicate<P> allowed, Consumer<P> clicked) {
            if (closed) throw new IllegalStateException("Closed provider");
            var handler = new Handler<>(new Button(id, label), Objects.requireNonNull(allowed), Objects.requireNonNull(clicked));
            if (handlers.size() >= MAX_ACTIONS || handlers.putIfAbsent(id, handler) != null)
                throw new IllegalArgumentException("Duplicate or too many registered actions");
            List.copyOf(grants.keySet()).forEach(this::refresh);
            return () -> {
                if (handlers.get(id) != handler) return;
                handlers.remove(id);
                List.copyOf(grants.keySet()).forEach(this::refresh);
            };
        }

        /** Hand only messages delivered on CHANNEL to this method. No click ever dispatches a command. */
        public void receive(P player, byte[] payload) {
            if (closed || payload == null || payload.length > MAX_REQUEST_BYTES
                    || !budgets.computeIfAbsent(player, ignored -> new Budget()).available()) return;
            Packet packet;
            try { packet = decode(payload); }
            catch (IllegalArgumentException invalid) { return; }
            if (packet instanceof Query query) {
                offer(player, query.screen());
            } else if (packet instanceof Click click && namespace.equals(click.namespace())) {
                Offer grant = grants.get(player);
                if (grant == null || !grant.screen().equals(click.screen()) || !grant.ticket().equals(click.ticket())
                        || grant.buttons().stream().noneMatch(button -> button.id().equals(click.id()))) return;
                var handler = handlers.get(click.id());
                if (handler == null) return;
                // Consume before entering the callback. A synchronous inventory close forgets this player.
                grants.put(player, new Offer(click.screen(), namespace, UUID.randomUUID(), List.of()));
                if (handler.allowed().test(player)) handler.clicked().accept(player);
                refresh(player);
            }
        }

        /** Refresh this viewer after a change to permissions or application state. */
        public void refresh(P player) {
            Offer previous = grants.get(player);
            if (previous != null) offer(player, previous.screen());
        }

        private void offer(P player, UUID screen) {
            var buttons = handlers.values().stream().filter(handler -> handler.allowed().test(player))
                    .map(Handler::button).toList();
            var previous = grants.get(player);
            if (buttons.isEmpty() && previous == null) return;
            var offer = new Offer(screen, namespace, UUID.randomUUID(), buttons);
            grants.put(player, offer);
            send.accept(player, encode(offer));
        }

        /** Call on every native inventory close and disconnect, including proxy transfers. */
        public void forget(P player) {
            grants.remove(player);
            budgets.remove(player);
        }

        @Override public void close() {
            closed = true;
            handlers.clear();
            List.copyOf(grants.keySet()).forEach(this::refresh);
            grants.clear();
            budgets.clear();
        }
    }
}
