package dev.expertbridge.paper;

import io.papermc.paper.persistence.PersistentDataContainerView;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.ContentRegistry;
import dev.expertbridge.api.CustomItems;
import dev.expertbridge.api.ItemStores;
import dev.expertbridge.api.NativeModelPack;
import dev.expertbridge.api.Visuals;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import dev.expertbridge.core.ServerContentRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

/** Native 1.21.11 item metadata with plugin-scoped registration and authoritative server updates. */
final class PaperCustomItems implements CustomItems, Listener, AutoCloseable {
    private record ModelPack(Owned owner, NativeModelPack pack, ContentRegistry.Entry entry) {}
    private record Type(Owned owner, Definition definition, Material carrier, ContentRegistry.Entry entry) {}
    private record Stack(ItemStack stack, ItemMeta meta, Type type, Item item) {}
    private enum PackStatus { QUEUED, PENDING, READY, FAILED }
    private record Offer(ModelPack pack, UUID protocolId, PackStatus status) {}
    private record QueuedOffer(Player viewer, Offer offer, URI download) {}

    private final Thread thread = Thread.currentThread();
    private final ServerContentRegistry registry;
    private final Predicate<String> enabled;
    private final Visuals visuals;
    private final java.util.logging.Logger logger;
    private final NamespacedKey pluginKey;
    private final NamespacedKey itemKey;
    private final NamespacedKey definitionRevisionKey;
    private final NamespacedKey revisionKey;
    private final Map<String, Owned> owners = new HashMap<>();
    private final Map<ActionId, Type> types = new HashMap<>();
    private final Map<ActionId, ModelPack> packs = new HashMap<>();
    private final Map<UUID, Map<ActionId, Offer>> offers = new HashMap<>();
    private final List<QueuedOffer> queuedOffers = new ArrayList<>();
    private final Map<UUID, PaperEquipmentVisuals> wearers = new HashMap<>();
    private boolean closed;

    PaperCustomItems(Plugin host, ServerContentRegistry registry, Predicate<String> enabled, Visuals visuals) {
        this.registry = registry;
        this.enabled = enabled;
        this.visuals = visuals;
        this.logger = host.getLogger();
        pluginKey = new NamespacedKey(host, "custom_item_owner");
        itemKey = new NamespacedKey(host, "custom_item_type");
        definitionRevisionKey = new NamespacedKey(host, "custom_item_definition_revision");
        revisionKey = new NamespacedKey(host, "custom_item_revision");
    }

    @Override
    public Owner owner(String pluginName) {
        checkThread();
        if (closed || !enabled.test(pluginName)) throw new IllegalStateException("Custom item owner unavailable");
        return owners.computeIfAbsent(pluginName.toLowerCase(Locale.ROOT), Owned::new);
    }

    private boolean catalogDirty;

    boolean catalogChanged() {
        boolean changed = catalogDirty;
        catalogDirty = false;
        return changed;
    }

    List<Definition> definitions() {
        checkThread();
        return types.values().stream().map(Type::definition).toList();
    }

    boolean marked(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && stack.getPersistentDataContainer().has(itemKey, PersistentDataType.STRING);
    }

    Optional<ActionId> registeredType(ItemStack stack) {
        checkThread();
        var data = stack.getPersistentDataContainer();
        var owner = owners.get(data.get(pluginKey, PersistentDataType.STRING));
        if (owner == null) return Optional.empty();
        var type = owner.readType(stack, data, data.get(definitionRevisionKey, PersistentDataType.LONG),
                data.get(revisionKey, PersistentDataType.LONG));
        return type == null ? Optional.empty() : Optional.of(type.definition().id());
    }

    void refreshEquipment() {
        checkThread();
        List.copyOf(wearers.values()).forEach(PaperEquipmentVisuals::refresh);
    }

    void flushPackOffers(Consumer<UUID> finishBatch) {
        checkThread();
        if (queuedOffers.isEmpty()) return;
        // Process resource profiles first so the client sees their GUI plans before native packs can apply.
        var batch = List.copyOf(queuedOffers);
        queuedOffers.clear();
        var sent = new LinkedHashSet<UUID>();
        for (var next : batch) {
            UUID viewer = next.viewer().getUniqueId();
            var registered = offers.get(viewer);
            ActionId id = next.offer().pack().pack().id();
            if (registered == null || registered.get(id) != next.offer() || Bukkit.getPlayer(viewer) != next.viewer())
                continue;
            try {
                sendOffer(next.viewer(), next.offer(), next.download(), registered);
                sent.add(viewer);
            } catch (RuntimeException failure) {
                logger.warning("Could not offer native model pack " + id + " (" + failure.getClass().getSimpleName() + ")");
            }
        }
        sent.forEach(finishBatch);
    }

    private void sendOffer(Player player, Offer offer, URI download, Map<ActionId, Offer> registered) {
        var nativePack = offer.pack().pack();
        var pending = new Offer(offer.pack(), offer.protocolId(), PackStatus.PENDING);
        registered.put(nativePack.id(), pending);
        try {
            visuals.expectVanillaPack(player.getUniqueId(), pending.protocolId());
            player.addResourcePack(pending.protocolId(), download.toASCIIString(),
                    HexFormat.of().parseHex(nativePack.sha1()), null, false);
        } catch (RuntimeException failure) {
            registered.remove(nativePack.id(), pending);
            if (registered.isEmpty()) offers.remove(player.getUniqueId(), registered);
            throw failure;
        }
    }

    void release(String pluginName) {
        checkThread();
        var owner = owners.get(pluginName.toLowerCase(Locale.ROOT));
        if (owner != null) owner.close();
    }

    @Override
    public void close() {
        checkThread();
        closed = true;
        queuedOffers.clear();
        List.copyOf(owners.values()).forEach(Owned::close);
    }

    @EventHandler
    public void packStatus(PlayerResourcePackStatusEvent event) {
        if (Thread.currentThread() != thread) return;
        var byPack = offers.get(event.getPlayer().getUniqueId());
        if (byPack == null) return;
        for (var entry : byPack.entrySet()) {
            var offer = entry.getValue();
            if (offer.status() == PackStatus.QUEUED || !offer.protocolId().equals(event.getID())) continue;
            switch (event.getStatus()) {
                case SUCCESSFULLY_LOADED -> entry.setValue(new Offer(offer.pack(), offer.protocolId(), PackStatus.READY));
                case ACCEPTED, DOWNLOADED -> { }
                default -> entry.setValue(new Offer(offer.pack(), offer.protocolId(), PackStatus.FAILED));
            }
            return;
        }
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        if (Thread.currentThread() == thread) {
            offers.remove(event.getPlayer().getUniqueId());
            queuedOffers.removeIf(queued -> queued.viewer() == event.getPlayer());
        }
    }

    private void retireOffers(ModelPack pack) {
        for (var entry : List.copyOf(offers.entrySet())) {
            var byPack = entry.getValue();
            var offer = byPack.get(pack.pack().id());
            if (offer == null || offer.pack() != pack) continue;
            byPack.remove(pack.pack().id());
            if (byPack.isEmpty()) offers.remove(entry.getKey());
            var player = Bukkit.getPlayer(entry.getKey());
            if (player != null && offer.status() != PackStatus.QUEUED) player.removeResourcePack(offer.protocolId());
        }
        queuedOffers.removeIf(queued -> queued.offer().pack() == pack);
    }

    private void checkThread() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("Expected Bridge owner thread");
    }

    private final class Owned implements Owner {
        private final String name;
        private final Map<UUID, PaperEquipmentVisuals> tracked = new HashMap<>();

        private Owned(String name) {
            this.name = name;
        }

        @Override
        public void registerPack(NativeModelPack pack) {
            active();
            if (packs.size() >= 128 && !packs.containsKey(pack.id()))
                throw new IllegalStateException("Native model pack capacity reached");
            for (var installed : packs.values()) {
                var other = installed.pack();
                if (other.id().equals(pack.id())) continue;
                if (other.itemModels().stream().anyMatch(pack.itemModels()::contains)
                        || other.equipmentModels().stream().anyMatch(pack.equipmentModels()::contains))
                    throw new IllegalArgumentException("Native model key is registered in another pack");
            }
            var old = packs.get(pack.id());
            if (old != null && old.owner() == this) {
                for (var type : types.values()) {
                    if (type.owner() != this) continue;
                    var definition = type.definition();
                    if (definition.model().filter(old.pack().itemModels()::contains)
                            .filter(model -> !pack.itemModels().contains(model)).isPresent()
                            || definition.armor().map(Armor::model).filter(old.pack().equipmentModels()::contains)
                                    .filter(model -> !pack.equipmentModels().contains(model)).isPresent())
                        throw new IllegalArgumentException("Pack revision removed a model used by " + definition.id());
                }
            }
            var entry = registry.register(pack.id(), name, ContentRegistry.Kind.MODEL_PACK, pack.revision());
            packs.put(pack.id(), new ModelPack(this, pack, entry));
            if (old != null) retireOffers(old);
        }

        @Override
        public boolean offerPack(UUID viewer, ActionId id, URI download) {
            active();
            if (!("https".equalsIgnoreCase(download.getScheme()) || "http".equalsIgnoreCase(download.getScheme()))
                    || download.getHost() == null || download.getFragment() != null || download.getUserInfo() != null)
                throw new IllegalArgumentException("Expected a direct HTTP(S) resource pack URL");
            var pack = packs.get(id);
            if (pack == null || pack.owner() != this) throw new IllegalArgumentException("Unknown owned pack: " + id);
            var player = Bukkit.getPlayer(viewer);
            if (player == null) return false;
            var byPack = offers.computeIfAbsent(viewer, ignored -> new HashMap<>());
            var previous = byPack.get(id);
            if (previous != null && previous.status() != PackStatus.FAILED) return true;
            if (previous == null && byPack.size() >= 32) return false;
            var packKey = id.value() + ":" + pack.pack().revision() + ":" + pack.pack().sha256();
            var protocolId = UUID.nameUUIDFromBytes(packKey.getBytes(StandardCharsets.UTF_8));
            if (visuals.version(viewer) >= Visuals.GUI_RESOURCE_VERSION) {
                var queued = new Offer(pack, protocolId, PackStatus.QUEUED);
                byPack.put(id, queued);
                queuedOffers.add(new QueuedOffer(player, queued, download));
            } else {
                sendOffer(player, new Offer(pack, protocolId, PackStatus.PENDING), download, byPack);
            }
            return true;
        }

        @Override
        public boolean packReady(UUID viewer, ActionId id) {
            active();
            var offer = offers.getOrDefault(viewer, Map.of()).get(id);
            return offer != null && offer.pack().owner() == this && offer.status() == PackStatus.READY;
        }

        private boolean modelReady(UUID viewer, ActionId model, boolean equipment) {
            return packs.values().stream().filter(record -> record.owner() == this).anyMatch(record ->
                    (equipment ? record.pack().equipmentModels() : record.pack().itemModels()).contains(model)
                            && packReady(viewer, record.pack().id()));
        }

        @Override
        public void register(Definition definition) {
            active();
            var carrier = Material.matchMaterial(definition.carrier().value());
            if (carrier == null || carrier.isAir() || !carrier.isItem())
                throw new IllegalArgumentException("Unknown native item carrier: " + definition.carrier());
            if (definition.model().isPresent() && !hasModel(definition.model().orElseThrow(), false)
                    || definition.armor().isPresent() && !hasModel(definition.armor().orElseThrow().model(), true))
                throw new IllegalArgumentException("Definition references an unregistered native model: " + definition.id());
            definition.armor().flatMap(Armor::geometry).ifPresent(geometry -> {
                if (visuals.definitionDigest(geometry).isEmpty())
                    throw new IllegalArgumentException("Unregistered armor geometry: " + geometry);
            });
            var old = types.get(definition.id());
            if (old == null && types.size() >= 512) throw new IllegalStateException("Custom item definition capacity reached");
            if (old != null && old.owner() == this && (old.carrier() != carrier
                    || old.definition().durability() != definition.durability()))
                throw new IllegalArgumentException("An item revision cannot change its carrier or maximum durability");
            var entry = registry.register(definition.id(), name, ContentRegistry.Kind.ITEM, definition.revision());
            types.put(definition.id(), new Type(this, definition, carrier, entry));
            catalogDirty = true;
        }

        private boolean hasModel(ActionId id, boolean equipment) {
            return packs.values().stream().filter(record -> record.owner() == this).anyMatch(record ->
                    (equipment ? record.pack().equipmentModels() : record.pack().itemModels()).contains(id));
        }

        @Override
        public ItemStores.Item create(ActionId id, int count, State state) {
            active();
            var type = types.get(id);
            if (type == null || type.owner() != this) throw new IllegalArgumentException("Unknown owned item: " + id);
            int maxCount = type.definition().durability() == 0 ? type.carrier().getMaxStackSize() : 1;
            if (count < 1 || count > maxCount) throw new IllegalArgumentException("Invalid custom item count");
            var stack = new ItemStack(type.carrier(), count);
            return apply(stack, stack.getItemMeta(), type, 1, state);
        }

        @Override
        public Optional<Item> inspect(ItemStores.Item stack) {
            active();
            return read(stack).map(Stack::item);
        }

        @Override
        public Optional<ItemStores.Item> update(ItemStores.Item item, long expectedRevision, State state) {
            active();
            return read(item).filter(stack -> stack.item().revision() == expectedRevision)
                    .map(stack -> apply(stack.stack(), stack.meta(), stack.type(), Math.incrementExact(expectedRevision), state));
        }

        @Override
        public String preview(ItemStores.Item item) {
            active();
            var stack = read(item).orElseThrow(() -> new IllegalArgumentException("Not an owned custom item"));
            return PaperItems.json(stack.stack());
        }

        @Override
        public ItemStores.Item presentation(UUID viewer, ItemStores.Item item) {
            active();
            var stack = read(item).orElseThrow(() -> new IllegalArgumentException("Not an owned custom item"));
            var definition = stack.type().definition();
            var meta = stack.meta();
            if (definition.model().filter(model -> !modelReady(viewer, model, false)).isPresent()) meta.setItemModel(null);
            if (definition.armor().filter(armor -> !modelReady(viewer, armor.model(), true)).isPresent()) {
                var equipment = meta.getEquippable();
                equipment.setModel(PaperItems.defaultEquipmentModel(stack.type().carrier()));
                meta.setEquippable(equipment);
            }
            stack.stack().setItemMeta(meta);
            return PaperItems.encode(stack.stack());
        }

        @Override
        public boolean startCooldown(UUID viewer, ItemStores.Item item) {
            active();
            var player = Bukkit.getPlayer(viewer);
            var stack = read(item).orElse(null);
            if (player == null || stack == null || stack.type().definition().cooldownTicks() == 0
                    || player.hasCooldown(stack.stack())) return false;
            player.setCooldown(stack.stack(), stack.type().definition().cooldownTicks());
            return true;
        }

        @Override
        public EquipmentBinding trackEquipment(UUID wearer) {
            active();
            if (tracked.containsKey(wearer)) return tracked.get(wearer);
            if (wearers.size() >= 128 || wearers.containsKey(wearer)
                    || !(Bukkit.getEntity(wearer) instanceof org.bukkit.entity.LivingEntity actor)
                    || !actor.isValid() || actor.isDead() || actor.getEquipment() == null)
                throw new IllegalStateException("Equipment wearer unavailable: " + wearer);
            var binding = new PaperEquipmentVisuals(actor, visuals, this::geometry, () -> {
                tracked.remove(wearer);
                wearers.remove(wearer);
            });
            wearers.put(wearer, binding);
            tracked.put(wearer, binding);
            binding.refresh();
            return binding;
        }

        private Optional<ActionId> geometry(ArmorSlot slot, ItemStack stack) {
            return read(stack).flatMap(item -> item.type().definition().armor())
                    .filter(armor -> armor.slot() == slot).flatMap(Armor::geometry);
        }

        private Optional<Stack> read(ItemStores.Item encoded) {
            return PaperItems.FORMAT.equals(encoded.format()) ? read(PaperItems.decode(encoded)) : Optional.empty();
        }

        private Optional<Stack> read(ItemStack stack) {
            if (stack == null || stack.getType().isAir()) return Optional.empty();
            return read(stack, stack.getItemMeta());
        }

        private Optional<Stack> read(ItemStack stack, ItemMeta meta) {
            var data = meta.getPersistentDataContainer();
            Long definitionRevision = data.get(definitionRevisionKey, PersistentDataType.LONG);
            Long revision = data.get(revisionKey, PersistentDataType.LONG);
            var type = readType(stack, data, definitionRevision, revision);
            if (type == null) return Optional.empty();
            return Optional.of(new Stack(stack, meta, type,
                    new Item(type.definition().id(), definitionRevision, revision, stack.getAmount())));
        }

        private Type readType(ItemStack stack, PersistentDataContainerView data, Long definitionRevision, Long revision) {
            if (!name.equals(data.get(pluginKey, PersistentDataType.STRING))) return null;
            String key = data.get(itemKey, PersistentDataType.STRING);
            if (key == null || definitionRevision == null || definitionRevision < 1 || revision == null || revision < 1)
                return null;
            ActionId id;
            try {
                id = new ActionId(key);
            } catch (IllegalArgumentException invalid) {
                return null;
            }
            var type = types.get(id);
            if (type == null || type.owner() != this || stack.getType() != type.carrier()
                    || definitionRevision > type.definition().revision()) return null;
            return type;
        }

        private void active() {
            checkThread();
            if (owners.get(name) != this) throw new IllegalStateException("Custom item owner is closed");
        }

        @Override
        public void close() {
            checkThread();
            if (!owners.remove(name, this)) return;
            List.copyOf(tracked.values()).forEach(PaperEquipmentVisuals::close);
            if (types.values().removeIf(type -> release(type.owner(), type.entry()))) catalogDirty = true;
            packs.values().removeIf(pack -> {
                if (!release(pack.owner(), pack.entry())) return false;
                retireOffers(pack);
                return true;
            });
        }

        private boolean release(Owned owner, ContentRegistry.Entry entry) {
            if (owner != this) return false;
            registry.remove(entry);
            return true;
        }
    }

    private ItemStores.Item apply(ItemStack stack, ItemMeta meta, Type type, long revision, State state) {
        var definition = type.definition();
        var data = meta.getPersistentDataContainer();
        data.set(pluginKey, PersistentDataType.STRING, type.owner().name);
        data.set(itemKey, PersistentDataType.STRING, definition.id().value());
        data.set(definitionRevisionKey, PersistentDataType.LONG, definition.revision());
        data.set(revisionKey, PersistentDataType.LONG, revision);
        meta.setItemName(definition.name());
        meta.setItemModel(definition.model().map(PaperCustomItems::key).orElse(null));
        meta.setLore(state.lore().stream().map(line -> rgb(line.rgb()) + line.text()).toList());
        meta.setEnchantmentGlintOverride(state.glint());
        var model = meta.getCustomModelDataComponent();
        model.setFloats(List.of((float) state.charge()));
        model.setColors(List.of(Color.fromRGB(state.accent())));
        model.setFlags(List.of(state.glint()));
        meta.setCustomModelDataComponent(model);
        if (definition.durability() != 0) {
            meta.setMaxStackSize(1);
            ((Damageable) meta).setMaxDamage(definition.durability());
        }
        if (definition.armor().isPresent()) {
            var armor = definition.armor().orElseThrow();
            var equippable = meta.getEquippable();
            equippable.setSlot(EquipmentSlot.valueOf(armor.slot().name()));
            equippable.setModel(key(armor.model()));
            meta.setEquippable(equippable);
        } else {
            var nativeMeta = new ItemStack(type.carrier()).getItemMeta();
            meta.setEquippable(nativeMeta.hasEquippable() ? nativeMeta.getEquippable() : null);
        }
        if (definition.cooldownTicks() > 0) {
            var cooldown = meta.getUseCooldown();
            cooldown.setCooldownGroup(key(definition.id()));
            cooldown.setCooldownSeconds(definition.cooldownTicks() / 20f);
            meta.setUseCooldown(cooldown);
        } else if (meta.hasUseCooldown() && key(definition.id()).equals(meta.getUseCooldown().getCooldownGroup())) {
            var nativeMeta = new ItemStack(type.carrier()).getItemMeta();
            meta.setUseCooldown(nativeMeta.hasUseCooldown() ? nativeMeta.getUseCooldown() : null);
        }
        if (!stack.setItemMeta(meta)) throw new IllegalStateException("Could not apply custom item metadata");
        return PaperItems.encode(stack);
    }

    private static NamespacedKey key(ActionId id) {
        return NamespacedKey.fromString(id.value());
    }

    private static String rgb(int value) {
        var code = new StringBuilder("\u00a7x");
        for (char digit : HexFormat.of().toHexDigits(value, 6).toCharArray()) code.append('\u00a7').append(digit);
        return code.toString();
    }
}
