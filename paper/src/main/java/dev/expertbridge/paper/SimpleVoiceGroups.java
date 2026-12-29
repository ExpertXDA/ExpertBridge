package dev.expertbridge.paper;

import dev.expertbridge.api.Multimedia;
import dev.expertbridge.core.MultimediaData;
import dev.expertbridge.core.MultimediaRouter;
import dev.expertbridge.core.MultimediaRouter.CompatibilityGroup;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** Game-thread group controls for stock SVC clients on the native transport. */
final class SimpleVoiceGroups implements AutoCloseable {
    private static final String CREATE = "voicechat:create_group";
    private static final String JOIN = "voicechat:set_group";
    private static final String LEAVE = "voicechat:leave_group";
    private static final String ADD = "voicechat:add_group";
    private static final String REMOVE = "voicechat:remove_group";
    private static final String JOINED = "voicechat:joined_group";
    private static final String STATE = "voicechat:state";
    private static final String REMOVE_STATE = "voicechat:remove_state";
    private static final List<String> INBOUND = List.of(CREATE, JOIN, LEAVE);
    private static final List<String> OUTBOUND = List.of(ADD, REMOVE, JOINED, STATE, REMOVE_STATE);
    private static final int LABEL_LENGTH = 24;
    private static final int MAX_GROUPS = 32;
    private static final int MAX_GROUP_SIZE = 32;
    private static final long CONTROL_INTERVAL = 200_000_000L;
    private static final Pattern LABEL = Pattern.compile("^[^\\p{C}\\s][^\\p{C}]{0,23}$");

    private record Group(String name, byte[] password, CompatibilityGroup type, Multimedia.Channel room, Set<UUID> members) {}
    private record State(String name, boolean disabled, UUID group) {}
    private static final class Peer {
        final Set<UUID> groups = new HashSet<>();
        final Map<UUID, String> managed = new HashMap<>();
        UUID joinedManaged;
        final Map<UUID, State> states = new HashMap<>();
        long lastControl;
    }

    private final BridgePlugin plugin;
    private final MultimediaRouter router;
    private final PaperCompatibilityPayloads payloads;
    private final Function<UUID, ExternalMultimedia.Link> links;
    private final Predicate<UUID> disabled;
    private final Multimedia.Owner owner;
    private final Map<UUID, Group> groups = new LinkedHashMap<>();
    private final Map<UUID, Group> membership = new HashMap<>();
    private final Map<UUID, Peer> peers = new LinkedHashMap<>();

    SimpleVoiceGroups(BridgePlugin plugin, MultimediaRouter router, PaperCompatibilityPayloads payloads,
                      Function<UUID, ExternalMultimedia.Link> links, Predicate<UUID> disabled) {
        this.plugin = plugin;
        this.router = router;
        this.payloads = payloads;
        this.links = links;
        this.disabled = disabled;
        owner = router.owner("simple-voice-chat");
        var messenger = plugin.getServer().getMessenger();
        INBOUND.forEach(key -> messenger.registerIncomingPluginChannel(plugin, key, this::control));
        OUTBOUND.forEach(key -> messenger.registerOutgoingPluginChannel(plugin, key));
    }

    void reset(UUID player) {
        peers.remove(player);
        changeGroup(player, null);
    }

    void tick(Set<UUID> connected) {
        for (var id : List.copyOf(peers.keySet())) {
            if (!connected.contains(id) || !ready(id) || Bukkit.getPlayer(id) == null) reset(id);
        }
        for (var id : connected) {
            var player = Bukkit.getPlayer(id);
            if (player == null || !ready(id)) continue;
            peers.computeIfAbsent(id, ignored -> new Peer());
            if (membership.containsKey(id) && (!permitted(player) || router.inManagedVoiceCall(id, links.apply(id)))) {
                changeGroup(id, null);
                if (peers.get(id).joinedManaged == null) joined(player, null, false);
            }
        }
        synchronize();
    }

    private boolean ready(UUID id) {
        var link = links.apply(id);
        return link != null && link.ready();
    }

    static boolean permitted(Player player) {
        return !player.isPermissionSet("voicechat.groups") || player.hasPermission("voicechat.groups");
    }

    private void control(String action, Player player, byte[] message) {
        UUID id = player.getUniqueId();
        if (!ready(id) || message.length > 2 * LABEL_LENGTH * 3 + 20) return;
        var peer = peers.computeIfAbsent(id, ignored -> new Peer());
        long now = System.nanoTime();
        if (!action.equals(LEAVE) && peer.lastControl != 0 && now - peer.lastControl < CONTROL_INTERVAL) return;
        peer.lastControl = now;
        try (var in = new DataInputStream(new ByteArrayInputStream(message))) {
            if (action.equals(LEAVE)) {
                if (in.available() != 0) return;
                if (peer.joinedManaged != null) {
                    var menu = router.voiceMenus().get(peer.joinedManaged);
                    if (menu != null && menu.joined(id)) menu.leave(id);
                    synchronize();
                    return;
                }
                if (membership.containsKey(id)) {
                    changeGroup(id, null);
                    joined(player, null, false);
                    synchronize();
                }
                return;
            }
            if (!permitted(player)) {
                player.sendMessage("You don't have permission to use voice groups.");
                return;
            }
            if (!action.equals(JOIN) && router.inManagedVoiceCall(id, links.apply(id))) {
                player.sendMessage("Leave your active call before joining a voice group.");
                return;
            }
            switch (action) {
                case CREATE -> create(player, in);
                case JOIN -> join(player, in);
                default -> { return; }
            }
        } catch (IOException invalid) {
            // Malformed group controls cannot change router membership.
        }
    }

    private void create(Player player, DataInputStream in) throws IOException {
        String name = readLabel(in);
        byte[] password = in.readBoolean() ? readLabel(in).getBytes(StandardCharsets.UTF_8) : null;
        short type = in.readShort();
        if (in.available() != 0 || type < 0 || type >= CompatibilityGroup.values().length) return;
        if (groups.size() >= MAX_GROUPS) {
            player.sendMessage("The server's voice group limit is reached.");
            return;
        }
        var mode = CompatibilityGroup.values()[type];
        Multimedia.Channel room;
        try {
            room = router.openCompatibilityGroup(owner, mode);
        } catch (IllegalStateException full) {
            player.sendMessage("The server has no available voice rooms.");
            return;
        }
        var group = new Group(name, password, mode, room, new HashSet<>());
        groups.put(room.id(), group);
        enter(player, group);
    }

    private void join(Player player, DataInputStream in) throws IOException {
        UUID key = MultimediaData.readId(in);
        var group = groups.get(key);
        byte[] password = in.readBoolean() ? readLabel(in).getBytes(StandardCharsets.UTF_8) : null;
        if (in.available() != 0) return;
        UUID playerId = player.getUniqueId();
        var menu = router.voiceMenus().get(key);
        if (menu != null && peers.get(playerId).managed.containsKey(key) && menu.visible(playerId) && password == null) {
            if (menu.join(playerId)) {
                changeGroup(playerId, null);
                synchronize();
            }
            return;
        }
        if (router.inManagedVoiceCall(playerId, links.apply(playerId))) {
            player.sendMessage("Leave your active call before joining a voice group.");
            return;
        }
        if (group == null || group.members().size() >= MAX_GROUP_SIZE && !group.members().contains(player.getUniqueId())) {
            player.sendMessage("That voice group is unavailable.");
            return;
        }
        if (group.password() != null && (password == null || !MessageDigest.isEqual(group.password(), password))) {
            joined(player, null, true);
            return;
        }
        enter(player, group);
    }

    private void enter(Player player, Group group) {
        changeGroup(player.getUniqueId(), group);
        synchronize();
        joined(player, group.room().id(), false);
    }

    private void changeGroup(UUID player, Group next) {
        var previous = membership.get(player);
        if (previous == next) return;
        synchronized (router) {
            if (previous != null) {
                membership.remove(player);
                previous.room().access(player, Multimedia.Access.NONE);
                previous.members().remove(player);
                if (previous.members().isEmpty()) {
                    previous.room().close();
                    groups.remove(previous.room().id());
                    if (previous.password() != null) java.util.Arrays.fill(previous.password(), (byte) 0);
                }
            }
            if (next != null) {
                next.room().access(player, Multimedia.Access.BOTH);
                next.members().add(player);
                membership.put(player, next);
            }
        }
    }

    private void synchronize() {
        var menus = router.voiceMenus();
        var activeMenus = new HashMap<UUID, UUID>();
        var online = new LinkedHashMap<UUID, Player>();
        peers.keySet().forEach(id -> {
            Player player = Bukkit.getPlayer(id);
            if (player != null && ready(id)) online.put(id, player);
        });
        online.forEach((id, viewer) -> {
            Peer peer = peers.get(id);
            Map<UUID, String> visible = new HashMap<>();
            menus.forEach((key, menu) -> {
                try {
                    if (!permitted(viewer) || !menu.visible(id)) return;
                    String label = menu.label();
                    if (label == null || !LABEL.matcher(label).matches()) return;
                    visible.put(key, label);
                    if (menu.joined(id)) activeMenus.put(id, key);
                } catch (RuntimeException unavailable) {
                    // Fail closed on a provider callback without publishing a private entry.
                }
            });
            for (UUID key : List.copyOf(peer.managed.keySet())) {
                if (visible.containsKey(key)) continue;
                peer.managed.remove(key);
                send(viewer, REMOVE, out -> MultimediaData.writeId(out, key));
            }
            visible.forEach((key, label) -> {
                if (!label.equals(peer.managed.put(key, label))) send(viewer, ADD, out -> {
                    MultimediaData.writeId(out, key);
                    writeText(out, label);
                    out.writeBoolean(false);
                    out.writeBoolean(true);
                    out.writeBoolean(false);
                    out.writeShort(CompatibilityGroup.ISOLATED.ordinal());
                });
            });
            UUID active = activeMenus.get(id);
            if (!java.util.Objects.equals(active, peer.joinedManaged)) {
                peer.joinedManaged = active;
                joined(viewer, active, false);
            }
            for (var known : List.copyOf(peer.groups)) {
                if (groups.containsKey(known)) continue;
                peer.groups.remove(known);
                send(viewer, REMOVE, out -> MultimediaData.writeId(out, known));
            }
            groups.forEach((key, group) -> {
                if (peer.groups.add(key)) send(viewer, ADD, out -> {
                    MultimediaData.writeId(out, key);
                    writeText(out, group.name());
                    out.writeBoolean(group.password() != null);
                    out.writeBoolean(false);
                    out.writeBoolean(false);
                    out.writeShort(group.type().ordinal());
                });
            });
        });
        var speakers = new LinkedHashMap<>(online);
        for (var player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (speakers.containsKey(id) || !router.hasVoiceEndpoint(id)) continue;
            speakers.put(id, player);
            menus.forEach((key, menu) -> {
                try {
                    if (menu.joined(id)) activeMenus.put(id, key);
                } catch (RuntimeException unavailable) {
                    // Ignore a stale menu until its owner withdraws it.
                }
            });
        }
        online.forEach((id, viewer) -> {
            Peer peer = peers.get(id);
            for (var other : List.copyOf(peer.states.keySet())) {
                if (speakers.containsKey(other) && viewer.canSee(speakers.get(other))
                        && router.voiceAudienceAllows(other, id)) continue;
                peer.states.remove(other);
                send(viewer, REMOVE_STATE, out -> MultimediaData.writeId(out, other));
            }
            speakers.forEach((other, subject) -> {
                if (!viewer.canSee(subject) || !router.voiceAudienceAllows(other, id)) return;
                var group = membership.get(other);
                UUID managed = activeMenus.get(other);
                UUID room = managed != null && peer.managed.containsKey(managed) && router.voiceAudienceAllows(other, id)
                        ? managed : group == null ? null : group.room().id();
                var previous = peer.states.get(other);
                boolean muted = disabled.test(other);
                if (previous != null && previous.disabled() == muted && previous.name().equals(subject.getName())
                        && java.util.Objects.equals(previous.group(), room)) return;
                var state = new State(subject.getName(), muted, room);
                peer.states.put(other, state);
                send(viewer, STATE, out -> {
                    out.writeBoolean(state.disabled());
                    out.writeBoolean(false);
                    MultimediaData.writeId(out, other);
                    writeText(out, state.name());
                    writeOptionalId(out, state.group());
                });
            });
        });
    }

    private void joined(Player player, UUID room, boolean wrongPassword) {
        send(player, JOINED, out -> {
            writeOptionalId(out, room);
            out.writeBoolean(wrongPassword);
        });
    }

    private static void writeOptionalId(DataOutputStream out, UUID room) throws IOException {
        out.writeBoolean(room != null);
        if (room != null) MultimediaData.writeId(out, room);
    }

    private static String readLabel(DataInputStream in) throws IOException {
        int length = in.readUnsignedByte();
        if (length > LABEL_LENGTH * 3 || length > in.available()) throw new IOException("Invalid voice group field");
        String value = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(in.readNBytes(length))).toString();
        if (value.length() > LABEL_LENGTH || !LABEL.matcher(value).matches()) throw new IOException("Invalid voice group label");
        return value;
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        out.writeByte(bytes.length);
        out.write(bytes);
    }

    @FunctionalInterface
    private interface Encoder { void write(DataOutputStream out) throws IOException; }

    private void send(Player player, String channel, Encoder encoder) {
        var buffer = new ByteArrayOutputStream();
        try (var out = new DataOutputStream(buffer)) {
            encoder.write(out);
            payloads.send(player, channel, buffer.toByteArray());
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
    }

    @Override public void close() {
        List.copyOf(membership.keySet()).forEach(id -> changeGroup(id, null));
        owner.close();
        peers.clear();
        var messenger = plugin.getServer().getMessenger();
        INBOUND.forEach(key -> messenger.unregisterIncomingPluginChannel(plugin, key));
        OUTBOUND.forEach(key -> messenger.unregisterOutgoingPluginChannel(plugin, key));
    }
}
