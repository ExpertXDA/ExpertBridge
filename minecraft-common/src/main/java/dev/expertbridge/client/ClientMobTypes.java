package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;

/** Local registry aliases are valid only during the lifetime of a matching server presentation. */
public final class ClientMobTypes {
    private record Type(EntityType<?> carrier, EntityType<?> alias) {}
    private record Binding(UUID instance, Type type) {}
    private static final Map<ActionId, Type> assets = new HashMap<>();
    private static final HashSet<ActionId> ambiguous = new HashSet<>();
    private static final Map<UUID, Binding> actors = new HashMap<>();
    private static final Map<UUID, UUID> instances = new HashMap<>();
    private static final Map<EntityType<?>, EntityType<?>> carriers = new java.util.IdentityHashMap<>();

    private ClientMobTypes() {}

    public static void register(ActionId asset, EntityType<?> carrier, EntityType<?> alias) {
        if (ambiguous.contains(asset)) return;
        var type = new Type(carrier, alias);
        var existing = assets.putIfAbsent(asset, type);
        if (existing != null && !existing.equals(type)) {
            assets.remove(asset);
            ambiguous.add(asset);
        }
        carriers.put(alias, carrier);
    }

    static void put(Visuals.Instance instance) {
        remove(instance.id());
        if (instance.attachment().target() != Visuals.Target.ENTITY) return;
        var type = assets.get(instance.asset());
        if (type == null) return;
        var actor = instance.attachment().entity();
        instances.put(instance.id(), actor);
        actors.put(actor, new Binding(instance.id(), type));
    }

    static void remove(UUID instance) {
        var actor = instances.remove(instance);
        if (actor == null) return;
        var binding = actors.get(actor);
        if (binding != null && binding.instance().equals(instance)) actors.remove(actor);
    }

    static void clear() {
        actors.clear();
        instances.clear();
    }

    public static EntityType<?> type(Entity entity, EntityType<?> carrier) {
        if (actors.isEmpty() || !(entity instanceof Mob) || !(entity.level() instanceof ClientLevel level)
                || entity.isRemoved()) return carrier;
        var binding = actors.get(entity.getUUID());
        if (binding == null || binding.type().carrier() != carrier || level.getEntity(entity.getId()) != entity)
            return carrier;
        return binding.type().alias();
    }

    public static EntityType<?> carrier(EntityType<?> type) {
        return carriers.getOrDefault(type, type);
    }
}
