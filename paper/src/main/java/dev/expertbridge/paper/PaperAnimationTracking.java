package dev.expertbridge.paper;

import dev.expertbridge.api.Animations.*;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.core.ServerAnimations.Tracked;

import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.lang.reflect.Method;
import java.util.*;

final class PaperAnimationTracking {
    private final Method trackedBy;
    private final Method bodyYaw;

    private PaperAnimationTracking(Method trackedBy, Method bodyYaw) {
        this.trackedBy = trackedBy;
        this.bodyYaw = bodyYaw;
    }

    static Optional<PaperAnimationTracking> create() {
        try {
            Method yaw;
            try {
                yaw = LivingEntity.class.getMethod("getBodyYaw");
            } catch (NoSuchMethodException unsupported) {
                yaw = null;
            }
            return Optional.of(
                    new PaperAnimationTracking(Entity.class.getMethod("getTrackedBy"), yaw));
        } catch (NoSuchMethodException unsupported) {
            return Optional.empty();
        }
    }

    Tracked resolve(UUID id) {
        Entity entity = Bukkit.getEntity(id);
        if (entity == null || !entity.isValid() || entity.isDead()) return null;
        Kind kind =
                switch (entity.getType().getKey().getKey()) {
                    case "player" -> Kind.PLAYER;
                    case "mannequin" -> Kind.NPC;
                    case "zombie" -> Kind.ZOMBIE;
                    case "wolf" -> Kind.WOLF;
                    default -> null;
                };
        if (kind == null) return null;
        var world = entity.getWorld();
        return new Tracked(
                kind,
                new TargetProvider() {
                    @Override
                    public boolean alive() {
                        return entity.isValid()
                                && !entity.isDead()
                                && entity.getWorld() == world
                                && Bukkit.getEntity(id) == entity;
                    }

                    @Override
                    public Optional<RootTransform> root() {
                        if (bodyYaw == null || !alive()) return Optional.empty();
                        var point = entity.getLocation();
                        try {
                            float yaw = (float) bodyYaw.invoke(entity);
                            return Optional.of(
                                    new RootTransform(
                                            world.getKey().toString(),
                                            new Visuals.Vec(
                                                    point.getX(), point.getY(), point.getZ()),
                                            Quaternion.axisAngle(
                                                    0,
                                                    1,
                                                    0,
                                                    (float) (Math.PI - Math.toRadians(yaw)))));
                        } catch (ReflectiveOperationException error) {
                            return Optional.empty();
                        }
                    }

                    @Override
                    public Map<UUID, Binding> viewers() {
                        var binding =
                                new Binding(world.getKey().toString(), entity.getEntityId(), id);
                        var result = new HashMap<UUID, Binding>();
                        try {
                            for (Object watcher : (Set<?>) trackedBy.invoke(entity)) {
                                if (watcher instanceof Player viewer && viewer.getWorld() == world)
                                    result.put(viewer.getUniqueId(), binding);
                            }
                        } catch (ReflectiveOperationException error) {
                            throw new IllegalStateException(
                                    "Could not read Paper entity trackers", error);
                        }
                        if (entity instanceof Player player && player.isOnline())
                            result.put(id, binding);
                        return result;
                    }
                });
    }
}
