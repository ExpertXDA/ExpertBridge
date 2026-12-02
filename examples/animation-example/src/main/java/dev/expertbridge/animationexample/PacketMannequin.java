package dev.expertbridge.animationexample;

import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.UUID;

/** Paper 1.21.11 demonstration fixture. The fake entity is never added to the server world. */
final class PacketMannequin {
    private final Constructor<?> add;
    private final Constructor<?> remove;
    private final Object mannequin;
    private final Object zero;
    private final Method handle;
    private final Field connection;
    private final Method send;

    PacketMannequin() {
        try {
            var vec = Class.forName("net.minecraft.world.phys.Vec3");
            var entityType = Class.forName("net.minecraft.world.entity.EntityType");
            add =
                    Class.forName("net.minecraft.network.protocol.game.ClientboundAddEntityPacket")
                            .getConstructor(
                                    int.class,
                                    UUID.class,
                                    double.class,
                                    double.class,
                                    double.class,
                                    float.class,
                                    float.class,
                                    entityType,
                                    int.class,
                                    vec,
                                    double.class);
            remove =
                    Class.forName(
                                    "net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket")
                            .getConstructor(int[].class);
            mannequin = entityType.getField("MANNEQUIN").get(null);
            zero = vec.getField("ZERO").get(null);
            handle =
                    Class.forName("org.bukkit.craftbukkit.entity.CraftPlayer")
                            .getMethod("getHandle");
            connection = handle.getReturnType().getField("connection");
            send =
                    connection
                            .getType()
                            .getMethod(
                                    "send", Class.forName("net.minecraft.network.protocol.Packet"));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException(
                    "The packet mannequin fixture requires Mojang-mapped Paper 1.21.11", error);
        }
    }

    void spawn(Player viewer, int id, UUID uuid, Location at) {
        try {
            send(
                    viewer,
                    add.newInstance(
                            id, uuid, at.getX(), at.getY(), at.getZ(), 0f, 180f, mannequin, 0, zero,
                            180d));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Mannequin spawn packet", error);
        }
    }

    void remove(Player viewer, int id) {
        try {
            send(viewer, remove.newInstance((Object) new int[] {id}));
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Mannequin remove packet", error);
        }
    }

    private void send(Player viewer, Object packet) throws ReflectiveOperationException {
        send.invoke(connection.get(handle.invoke(viewer)), packet);
    }
}
