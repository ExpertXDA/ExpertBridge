package dev.expertbridge.examples;

import dev.expertbridge.api.ExpertBridgeApi;
import dev.expertbridge.api.Physics;
import dev.expertbridge.api.PhysicsAbi;
import dev.expertbridge.api.Visuals;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** An independent stateful consumer, implemented without a Bridge core trajectory type. */
final class SpringExample implements AutoCloseable {
    private final JavaPlugin plugin;
    private final Physics physics;
    private final Physics.Owner owner;
    private final Physics.Kernel module;
    private final Visuals visuals;

    SpringExample(JavaPlugin plugin, ExpertBridgeApi bridge) {
        this.plugin = plugin;
        physics = bridge.physics();
        visuals = bridge.visuals();
        owner = physics.owner("bridgeexamples.spring");
        try (var stream = plugin.getResource("physics/spring-chain.wasm")) {
            module = owner.register(Objects.requireNonNull(stream).readNBytes(PhysicsAbi.MAX_MODULE_BYTES + 1));
        } catch (IOException | RuntimeException error) {
            owner.close();
            throw new IllegalStateException("Spring kernel preparation failed", error);
        }
        Objects.requireNonNull(plugin.getCommand("bridgephysics")).setExecutor((sender, command, label, args) -> {
            if (args.length != 1) return false;
            Player viewer = Bukkit.getPlayerExact(args[0]);
            if (viewer == null || !visuals.supported(viewer.getUniqueId())) return false;
            spawn(viewer);
            return true;
        });
    }

    private void spawn(Player viewer) {
        UUID viewerId = viewer.getUniqueId();
        var location = viewer.getLocation().add(0, 3, 10);
        String dimension = location.getWorld().getKey().toString();
        UUID object = UUID.randomUUID();
        var position = new Visuals.Vec(location.getX(), location.getY(), location.getZ());
        var parameters = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(-5).array();
        var spec = new Physics.ObjectSpec(object, 1, dimension, 1, 20261202, position, Visuals.Vec.ZERO, Visuals.Rotation.IDENTITY, parameters, true);
        var initial = new Visuals.Instance(object, 1, WorldAnchorExample.ASSET, Visuals.Attachment.world(dimension, position), Visuals.Transform.IDENTITY, List.of());
        if (!visuals.put(viewerId, initial) || !visuals.lease(viewerId, List.of(object), 10_000)) return;
        boolean started = owner.start(module, spec, new Physics.Authority() {
            private int steps;
            private boolean logged;

            @Override public Physics.Control controls(long tick, PhysicsAbi.Output previous) {
                return new Physics.Control(PhysicsAbi.NOMINAL_STEP_MICROS, 1, 0, tick * 50_000, new byte[0], true);
            }
            @Override public Physics.Scene scene(long tick) { return (kind, from, to) -> Physics.QueryResult.unknown(); }
            @Override public Set<UUID> viewers() {
                return viewer.isOnline() && viewer.getWorld() == location.getWorld() ? Set.of(viewerId) : Set.of();
            }
            @Override public PhysicsAbi.Output accept(long tick, PhysicsAbi.Output proposed) {
                if (!logged && physics.ready(viewerId, object)) {
                    logged = true;
                    plugin.getLogger().info("SPRING_REPLICATED object=" + object + " hash=" + module.sha256());
                }
                if (++steps % 2 == 0) {
                    visuals.put(viewerId, new Visuals.Instance(object, 1, WorldAnchorExample.ASSET,
                            Visuals.Attachment.world(dimension, proposed.position()), Visuals.Transform.IDENTITY, List.of()));
                }
                if (steps % 100 == 0) visuals.lease(viewerId, List.of(object), 10_000);
                if (steps >= 600 || viewers().isEmpty()) owner.stop(object);
                return proposed;
            }
            @Override public void stopped(Physics.End reason) {
                visuals.remove(viewerId, object);
                plugin.getLogger().info("SPRING_STOP object=" + object + " reason=" + reason + " steps=" + steps);
            }
        });
        if (!started) visuals.remove(viewerId, object);
        else plugin.getLogger().info("SPRING_STARTED object=" + object + " hash=" + module.sha256());
    }

    @Override public void close() { owner.close(); }
}
