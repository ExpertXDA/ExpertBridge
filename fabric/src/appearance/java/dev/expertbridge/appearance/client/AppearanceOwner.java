package dev.expertbridge.appearance.client;

import dev.expertbridge.core.PlayerVisualIdentity;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

/** Server events retain their original owner keys. Only the local avatar can have a proxy alias. */
record AppearanceOwner(UUID client, UUID advertised, UUID offline) {
    private static AppearanceOwner current;
    private static String lastName;
    private static int sampledTick;

    static void reset() {
        current = null;
        lastName = null;
    }

    private static AppearanceOwner profile(Minecraft mc) {
        var me = mc.player;
        var name = me.getGameProfile().name();
        boolean same = current != null && current.client.equals(me.getUUID()) && name.equals(lastName);
        if (same && sampledTick == me.tickCount) return current;
        var connection = mc.getConnection();
        var info = connection == null ? null : connection.getPlayerInfoIgnoreCase(name);
        UUID listed = info == null ? null : info.getProfile().id();
        if (!same || !java.util.Objects.equals(listed, current.advertised)) {
            current = new AppearanceOwner(me.getUUID(), listed,
                    same ? current.offline : PlayerVisualIdentity.offline(name));
            lastName = name;
        }
        sampledTick = me.tickCount;
        return current;
    }

    boolean matches(UUID owner) {
        return owner != null && (owner.equals(client) || owner.equals(offline) || owner.equals(advertised));
    }

    <T> T lookup(Map<UUID, T> actors, Predicate<UUID> occupied) {
        T exact = actors.get(client);
        if (exact != null) return exact;
        T listed = advertised == null ? null : actors.get(advertised);
        if (listed != null && !occupied.test(advertised)) return listed;
        T local = actors.get(offline);
        return local != null && !occupied.test(offline) ? local : null;
    }

    static Player find(ClientLevel level, UUID owner) {
        if (level == null || owner == null) return null;
        Entity exact = level.getEntity(owner);
        if (exact != null) return exact instanceof Player player ? player : null;
        var mc = Minecraft.getInstance();
        if (mc.level != level || mc.player == null || mc.player.level() != level) return null;
        return profile(mc).matches(owner) ? mc.player : null;
    }

    static boolean mine(UUID owner) {
        var mc = Minecraft.getInstance();
        return mc.player != null && find(mc.level, owner) == mc.player;
    }

    static <T> T actor(Map<UUID, T> actors, Player player) {
        if (player == null || actors.isEmpty()) return null;
        var mc = Minecraft.getInstance();
        if (mc.level == null || player.level() != mc.level) return null;
        if (player != mc.player) return actors.get(player.getUUID());
        return profile(mc).lookup(actors, id -> mc.level.getEntity(id) != null);
    }
}
