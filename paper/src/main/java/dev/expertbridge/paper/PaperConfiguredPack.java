package dev.expertbridge.paper;

import dev.expertbridge.core.Wire;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;

/**
 * Paper 1.21.11 queues its configured resource pack before play. For clients that advertise
 * support during configuration, move the optional offer to Bridge enrollment.
 */
final class PaperConfiguredPack {
    private static final String NMS = "net.minecraft.";
    private static final int MAX_PENDING = 256;

    private final BridgePlugin plugin;
    private final Map<Object, Object> pending = new WeakHashMap<>();
    private final Field listener, tasks, server, transport, taskPack, gameListener;
    private final Method eventConnection, channels, configuredPack, required, start, send, getHandle, packetId;
    private final Class<?> packTaskType, packPacketType;
    private final Object registerPacket;
    private volatile boolean active = true;

    PaperConfiguredPack(BridgePlugin plugin) throws ReflectiveOperationException {
        this.plugin = plugin;
        var eventType = type("io.papermc.paper.event.connection.configuration.PlayerConnectionInitialConfigureEvent")
                .asSubclass(Event.class);
        var configuration = type("io.papermc.paper.connection.PaperPlayerConfigurationConnection");
        var common = type(NMS + "server.network.ServerCommonPacketListenerImpl");
        var serverType = type(NMS + "server.MinecraftServer");
        var packet = type(NMS + "network.protocol.Packet");
        var identifier = type(NMS + "resources.Identifier");
        var custom = type(NMS + "network.protocol.common.custom.CustomPacketPayload");
        var discarded = type(NMS + "network.protocol.common.custom.DiscardedPayload");
        var customPacket = type(NMS + "network.protocol.common.ClientboundCustomPayloadPacket");
        packTaskType = type(NMS + "server.network.config.ServerResourcePackConfigurationTask");
        packPacketType = type(NMS + "network.protocol.common.ClientboundResourcePackPushPacket");
        listener = field(configuration.getSuperclass(), "handle");
        tasks = field(type(NMS + "server.network.ServerConfigurationPacketListenerImpl"), "configurationTasks");
        server = field(common, "server");
        transport = common.getField("connection");
        taskPack = field(packTaskType, "info");
        gameListener = type(NMS + "server.level.ServerPlayer").getField("connection");
        eventConnection = eventType.getMethod("getConnection");
        channels = configuration.getMethod("getListeningPluginChannels");
        configuredPack = serverType.getMethod("getServerResourcePack");
        required = taskPack.getType().getMethod("isRequired");
        start = packTaskType.getMethod("start", Consumer.class);
        send = common.getMethod("send", packet);
        getHandle = type("org.bukkit.craftbukkit.entity.CraftPlayer").getMethod("getHandle");
        packetId = packPacketType.getMethod("id");
        var register = identifier.getMethod("parse", String.class).invoke(null, "minecraft:register");
        var payload = discarded.getConstructor(identifier, byte[].class).newInstance(
                register, Wire.CONFIGURED_PACK_CHANNEL.getBytes(StandardCharsets.UTF_8));
        registerPacket = customPacket.getConstructor(custom).newInstance(payload);
        plugin.getServer().getPluginManager().registerEvent(eventType, new Listener() {}, EventPriority.NORMAL,
                (unused, event) -> configure(event), plugin);
    }

    private void configure(Event event) {
        if (!active) return;
        try {
            var connection = eventConnection.invoke(event);
            var handle = listener.get(connection);
            var configured = (Optional<?>) configuredPack.invoke(server.get(handle));
            if (configured.isEmpty() || (boolean) required.invoke(configured.get())) return;
            Object existing = tasks.get(handle);
            if (existing.getClass() != ConcurrentLinkedQueue.class || !((Queue<?>) existing).isEmpty()) return;
            tasks.set(handle, new EnrollmentQueue(connection, transport.get(handle)));
            send.invoke(handle, registerPacket);
        } catch (ReflectiveOperationException failure) {
            plugin.getLogger().fine("Using the vanilla configuration pack path: " + failure.getClass().getSimpleName());
        }
    }

    private final class EnrollmentQueue extends ConcurrentLinkedQueue<Object> {
        private final Object configuration, connection;

        private EnrollmentQueue(Object configuration, Object connection) {
            this.configuration = configuration;
            this.connection = connection;
        }

        @Override public Object poll() {
            Object task = super.poll();
            if (active && task != null && task.getClass() == packTaskType && defer(task)) return super.poll();
            return task;
        }

        private boolean defer(Object task) {
            try {
                if (!((Set<?>) channels.invoke(configuration)).contains(Wire.CONFIGURED_PACK_CHANNEL)
                        || (boolean) required.invoke(taskPack.get(task))) return false;
                synchronized (pending) {
                    if (pending.size() >= MAX_PENDING || pending.containsKey(connection)) return false;
                    Consumer<Object> capture = packet -> {
                        if (packet.getClass() == packPacketType) pending.put(connection, packet);
                    };
                    start.invoke(task, capture);
                    return pending.containsKey(connection);
                }
            } catch (ReflectiveOperationException failure) {
                return false;
            }
        }
    }

    Object take(Player player) {
        try {
            var game = gameListener.get(getHandle.invoke(player));
            synchronized (pending) {
                return pending.remove(transport.get(game));
            }
        } catch (ReflectiveOperationException failure) {
            return null;
        }
    }

    boolean offer(Player player, Object packet, UUID explicitPack) {
        try {
            send.invoke(gameListener.get(getHandle.invoke(player)), packet);
            return packetId.invoke(packet).equals(explicitPack);
        } catch (ReflectiveOperationException failure) {
            plugin.getLogger().warning("Unable to send the deferred optional server resource pack");
            return false;
        }
    }

    void close() {
        active = false;
        synchronized (pending) {
            pending.clear();
        }
    }

    private static Field field(Class<?> owner, String name) throws ReflectiveOperationException {
        var field = owner.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }

    private static Class<?> type(String name) throws ClassNotFoundException {
        return Class.forName(name, false, PaperConfiguredPack.class.getClassLoader());
    }
}
