package dev.expertbridge.paper;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.CustomItems.ArmorSlot;
import dev.expertbridge.api.CustomItems.EquipmentBinding;
import dev.expertbridge.api.Visuals;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BiFunction;
import org.bukkit.Bukkit;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

/** Additional owned model geometry that follows actual server-side equipment. */
final class PaperEquipmentVisuals implements EquipmentBinding {
    private static final int LEASE_MILLIS = 5000;
    private static final double VIEW_DISTANCE_SQUARED = 64 * 64;

    private static final class SlotView {
        final UUID instance = UUID.randomUUID();
        final Set<UUID> viewers = new HashSet<>();
        ActionId asset;
        long generation;
    }

    private final Thread thread = Thread.currentThread();
    private final LivingEntity actor;
    private final Visuals visuals;
    private final BiFunction<ArmorSlot, ItemStack, Optional<ActionId>> attachment;
    private final Runnable onClose;
    private final Map<ArmorSlot, SlotView> slots = new EnumMap<>(ArmorSlot.class);
    private String world;
    private boolean closed;

    PaperEquipmentVisuals(LivingEntity actor, Visuals visuals,
            BiFunction<ArmorSlot, ItemStack, Optional<ActionId>> attachment, Runnable onClose) {
        this.actor = actor;
        this.visuals = visuals;
        this.attachment = attachment;
        this.onClose = onClose;
        world = actor.getWorld().getKey().toString();
    }

    @Override
    public UUID wearer() {
        return actor.getUniqueId();
    }

    @Override
    public Optional<UUID> visual(ArmorSlot slot) {
        checkThread();
        var view = slots.get(slot);
        return view != null && view.asset != null ? Optional.of(view.instance) : Optional.empty();
    }

    void refresh() {
        checkThread();
        if (closed) return;
        var equipment = actor.getEquipment();
        if (!actor.isValid() || actor.isDead() || equipment == null) {
            close();
            return;
        }
        String dimension = actor.getWorld().getKey().toString();
        if (!world.equals(dimension)) {
            for (var view : slots.values()) {
                clear(view);
                view.generation = Math.incrementExact(view.generation);
            }
            world = dimension;
        }
        for (var slot : ArmorSlot.values()) {
            var asset = attachment.apply(slot, equipment.getItem(EquipmentSlot.valueOf(slot.name()))).orElse(null);
            var view = slots.get(slot);
            if (asset == null) {
                if (view != null) {
                    clear(view);
                    view.asset = null;
                }
                continue;
            }
            if (view == null) {
                view = new SlotView();
                slots.put(slot, view);
            }
            if (!asset.equals(view.asset)) {
                clear(view);
                view.asset = asset;
                view.generation = Math.incrementExact(view.generation);
            }
            refresh(view);
        }
    }

    private void refresh(SlotView view) {
        for (var id : List.copyOf(view.viewers)) {
            if (visible(Bukkit.getPlayer(id))) continue;
            visuals.remove(id, view.instance);
            view.viewers.remove(id);
        }
        var source = Visuals.Attachment.entity(world, wearer(), Visuals.Bone.BODY_ROOT, Visuals.Vec.ZERO);
        var instance = new Visuals.Instance(view.instance, view.generation, view.asset, source,
                Visuals.Transform.IDENTITY, List.of());
        for (var player : actor.getWorld().getPlayers()) {
            if (!visible(player)) continue;
            var id = player.getUniqueId();
            if (view.viewers.contains(id) && visuals.lease(id, List.of(view.instance), LEASE_MILLIS)) continue;
            if (!visuals.ready(id, view.asset)) {
                visuals.prepare(id, view.asset);
                continue;
            }
            if (visuals.put(id, instance)) {
                visuals.lease(id, List.of(view.instance), LEASE_MILLIS);
                view.viewers.add(id);
            }
        }
    }

    private boolean visible(Player viewer) {
        return viewer != null && viewer.isOnline() && viewer.getWorld() == actor.getWorld()
                && viewer.canSee(actor) && visuals.version(viewer.getUniqueId()) >= 7
                && viewer.getLocation().distanceSquared(actor.getLocation()) <= VIEW_DISTANCE_SQUARED;
    }

    private void clear(SlotView view) {
        for (var viewer : view.viewers) visuals.remove(viewer, view.instance);
        view.viewers.clear();
    }

    @Override
    public void close() {
        checkThread();
        if (closed) return;
        closed = true;
        slots.values().forEach(this::clear);
        slots.clear();
        onClose.run();
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }
}
