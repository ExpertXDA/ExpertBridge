package dev.expertbridge.api;

import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Server-owned definitions and cosmetic state for platform-encoded items. */
public interface CustomItems {
    enum ArmorSlot { HEAD, CHEST, LEGS, FEET }

    /** Native equipment asset from a registered resource pack. */
    record Armor(ArmorSlot slot, ActionId model, Optional<ActionId> geometry) {
        public Armor(ArmorSlot slot, ActionId model) {
            this(slot, model, Optional.empty());
        }

        public Armor {
            Objects.requireNonNull(slot);
            Objects.requireNonNull(model);
            Objects.requireNonNull(geometry);
        }
    }

    /**
     * The material supplies the native item mechanics. An empty model uses its default item model.
     * Durability is zero for an item with its carrier's ordinary durability.
     */
    record Definition(ActionId id, long revision, ActionId carrier, Optional<ActionId> model, Optional<Armor> armor,
                      String name, int durability, int cooldownTicks) {
        public Definition {
            Objects.requireNonNull(id);
            Objects.requireNonNull(carrier);
            Objects.requireNonNull(model);
            Objects.requireNonNull(armor);
            Objects.requireNonNull(name);
            if (revision < 1 || name.isBlank() || name.length() > 160 || durability < 0 || durability > 1_000_000
                    || cooldownTicks < 0 || cooldownTicks > 72_000)
                throw new IllegalArgumentException("Invalid custom item definition");
        }
    }

    /** One plain-text lore line with an sRGB color. */
    record Line(String text, int rgb) {
        public Line {
            Objects.requireNonNull(text);
            if (text.length() > 256 || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0
                    || text.indexOf('\u00a7') >= 0 || rgb < 0 || rgb > 0xffffff)
                throw new IllegalArgumentException("Invalid lore line");
        }
    }

    /** Charge and accent are available to the native item model as Custom Model Data. */
    record State(double charge, int accent, boolean glint, List<Line> lore) {
        public State {
            lore = List.copyOf(lore);
            if (!Double.isFinite(charge) || charge < 0 || charge > 1 || accent < 0 || accent > 0xffffff
                    || lore.size() > 24) throw new IllegalArgumentException("Invalid custom item state");
        }
    }

    /** Marker and revisions for server-side lookup. It provides no proof of authenticity. */
    record Item(ActionId definition, long definitionRevision, long revision, int count) {}

    interface EquipmentBinding extends Subscription {
        UUID wearer();
        Optional<UUID> visual(ArmorSlot slot);
    }

    Owner owner(String pluginName);

    interface Owner extends Subscription {
        /** Registers the native item and equipment model keys in a validated pack. */
        void registerPack(NativeModelPack pack);

        /** Offers the exact registered pack to one viewer using Minecraft's native resource-pack flow. */
        boolean offerPack(UUID viewer, ActionId id, URI download);

        /** True when this player confirmed the current pack revision was loaded. */
        boolean packReady(UUID viewer, ActionId id);

        void register(Definition definition);

        ItemStores.Item create(ActionId definition, int count, State state);

        Optional<Item> inspect(ItemStores.Item stack);

        /** Applies one state change while preserving the server stack and its current durability. */
        Optional<ItemStores.Item> update(ItemStores.Item stack, long expectedRevision, State state);

        /** Native ItemStack JSON for a UiItemGrid or item icon. */
        String preview(ItemStores.Item stack);

        /** Encodes the display appropriate for a viewer without changing the authoritative stack. */
        ItemStores.Item presentation(UUID viewer, ItemStores.Item stack);

        /** Starts the definition's native cooldown for this player. */
        boolean startCooldown(UUID player, ItemStores.Item stack);

        /** Tracks geometry for the owner's actual equipped armor on a server entity. */
        EquipmentBinding trackEquipment(UUID wearer);
    }
}
