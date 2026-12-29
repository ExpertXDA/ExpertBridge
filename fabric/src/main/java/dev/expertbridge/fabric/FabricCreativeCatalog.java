package dev.expertbridge.fabric;

import dev.expertbridge.client.UiItemCodec;
import dev.expertbridge.core.CreativeWire;
import dev.expertbridge.fabric.mixin.CreativeScreenAccess;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

public final class FabricCreativeCatalog {
    private static final String PREVIEW = "expertbridge_creative_entry";
    private static final List<CreativeModeTab> SLOTS = new ArrayList<>();
    private static List<Tab> tabs = List.of();
    private static List<Tab> pending;
    private static final HashSet<Integer> pendingEntries = new HashSet<>();
    private static UUID ticket = CreativeWire.EMPTY;
    private static UUID incoming;
    private static ClientLevel level;
    private static int nextRequest, clock, validUntil, sequence;
    private static Click pendingClick;
    private static boolean tabsChanged;

    private record Tab(Component title, int iconEntry, ItemStack icon, List<ItemStack> entries) {}
    private record Click(int sequence, int deadline, CreativeModeInventoryScreen screen, Slot slot,
                         int slotId, int button, ClickType type, ItemStack preview, ItemStack cursor) {}

    private record Packet(byte[] bytes) implements CustomPacketPayload {
        private static final Type<Packet> TYPE = new Type<>(Identifier.parse(CreativeWire.CHANNEL));
        private static final StreamCodec<FriendlyByteBuf, Packet> CODEC = StreamCodec.of(
                (out, message) -> out.writeBytes(message.bytes()),
                in -> {
                    if (in.readableBytes() > CreativeWire.MAX_BYTES) throw new IllegalArgumentException("Creative frame too big");
                    byte[] data = new byte[in.readableBytes()];
                    in.readBytes(data);
                    return new Packet(data);
                });
        @Override public Type<Packet> type() { return TYPE; }
    }

    private FabricCreativeCatalog() {}

    static void initialize() {
        for (int i = 0; i < CreativeWire.MAX_TABS; i++) {
            int slot = i;
            SLOTS.add(Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Identifier.parse("expertbridge:server_" + i),
                    FabricItemGroup.builder().title(Component.literal("Server"))
                            .icon(() -> new ItemStack(Items.CHEST))
                            .displayItems((ctx, output) -> {
                                if (slot < tabs.size()) output.acceptAll(tabs.get(slot).entries());
                            }).build()));
        }
        PayloadTypeRegistry.playS2C().register(Packet.TYPE, Packet.CODEC);
        PayloadTypeRegistry.playC2S().register(Packet.TYPE, Packet.CODEC);
        ClientPlayNetworking.registerGlobalReceiver(Packet.TYPE, (packet, context) ->
                context.client().execute(() -> accept(packet.bytes())));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> reset());
        ClientTickEvents.END_CLIENT_TICK.register(FabricCreativeCatalog::tick);
    }

    private static void tick(Minecraft client) {
        clock++;
        if (pendingClick != null && pendingClick.deadline() <= clock) pendingClick = null;
        if (level != client.level) {
            reset();
            level = client.level;
        }
        if (client.player == null || !client.player.hasInfiniteMaterials()) {
            if (!tabs.isEmpty() || pending != null) reset();
            return;
        }
        if (!tabs.isEmpty() && clock >= validUntil) reset();
        if (clock < nextRequest || !ClientPlayNetworking.canSend(Packet.TYPE)) return;
        nextRequest = clock + 40;
        send(new CreativeWire.Request(ticket));
    }

    private static void accept(byte[] bytes) {
        try {
            switch (CreativeWire.decode(bytes)) {
                case CreativeWire.Start start -> {
                    incoming = start.ticket();
                    pending = new ArrayList<>(java.util.Collections.nCopies(start.tabs(), null));
                    pendingEntries.clear();
                }
                case CreativeWire.Page page -> page(page);
                case CreativeWire.Done done -> {
                    if (!done.ticket().equals(incoming) || pending == null || pending.contains(null)) return;
                    ticket = done.ticket();
                    tabsChanged |= !tabs.isEmpty() || !pending.isEmpty();
                    tabs = List.copyOf(pending);
                    validUntil = clock + 120;
                    pending = null;
                    incoming = null;
                }
                case CreativeWire.Current current -> {
                    if (current.ticket().equals(ticket)) validUntil = clock + 120;
                }
                case CreativeWire.Issued issued -> replay(issued);
                default -> {}
            }
        } catch (IllegalArgumentException invalid) {
            reset();
        }
    }

    private static void page(CreativeWire.Page page) {
        if (!page.ticket().equals(incoming) || pending == null || page.tab() >= pending.size()) return;
        var tab = pending.get(page.tab());
        if (tab == null) {
            int iconEntry = CreativeWire.iconEntry(page.icon());
            var iconItem = iconEntry < 0 ? BuiltInRegistries.ITEM.getValue(Identifier.parse(page.icon())) : Items.CHEST;
            tab = new Tab(Component.literal(page.title()), iconEntry, new ItemStack(iconItem), new ArrayList<>());
            pending.set(page.tab(), tab);
        }
        for (var row : page.rows()) {
            if (!pendingEntries.add(row.entry())) throw new IllegalArgumentException("Duplicate creative row");
            // The preview stays client-side. A grant always replays the separate
            // server-issued stack through the vanilla click handler.
            ItemStack stack = NativeCatalog.display(UiItemCodec.decode(row.item()));
            if (!stack.isEmpty()) {
                if (row.entry() == tab.iconEntry()) {
                    tab = new Tab(tab.title(), tab.iconEntry(), stack.copy(), tab.entries());
                    pending.set(page.tab(), tab);
                }
                CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt(PREVIEW, row.entry()));
                tab.entries().add(stack);
            }
        }
    }

    private static void reset() {
        tabsChanged |= !tabs.isEmpty();
        tabs = List.of();
        pending = null;
        incoming = null;
        pendingEntries.clear();
        pendingClick = null;
        ticket = CreativeWire.EMPTY;
        nextRequest = 0;
        level = null;
    }

    public static boolean consumeTabChange() {
        boolean changed = tabsChanged;
        tabsChanged = false;
        return changed;
    }

    private static void send(CreativeWire.Frame frame) {
        if (ClientPlayNetworking.canSend(Packet.TYPE))
            ClientPlayNetworking.send(new Packet(CreativeWire.encode(frame)));
    }

    public static boolean owns(CreativeModeTab candidate) {
        return SLOTS.contains(candidate);
    }

    public static boolean visible(CreativeModeTab candidate) {
        int index = SLOTS.indexOf(candidate);
        return index >= 0 && index < tabs.size() && candidate.hasAnyItems();
    }

    public static Component title(CreativeModeTab candidate) {
        int index = SLOTS.indexOf(candidate);
        return index >= 0 && index < tabs.size() ? tabs.get(index).title() : null;
    }

    public static ItemStack icon(CreativeModeTab candidate) {
        int index = SLOTS.indexOf(candidate);
        return index >= 0 && index < tabs.size() ? tabs.get(index).icon() : null;
    }

    public static boolean click(CreativeModeInventoryScreen screen, Slot slot, int slotId, int button, ClickType type) {
        var preview = slot.getItem();
        var data = preview.get(DataComponents.CUSTOM_DATA);
        if (data == null) return false;
        int entry = data.copyTag().getIntOr(PREVIEW, -1);
        if (entry < 0) return false;
        if (ticket.equals(CreativeWire.EMPTY) || clock >= validUntil || pendingClick != null) return true;
        if (type != ClickType.PICKUP && type != ClickType.QUICK_MOVE && type != ClickType.CLONE
                && type != ClickType.SWAP && type != ClickType.THROW) return true;
        var cursor = screen.getMenu().getCarried();
        if (type == ClickType.CLONE && !cursor.isEmpty()) return true;
        int next = ++sequence;
        pendingClick = new Click(next, clock + 30, screen, slot, slotId, button, type, preview, cursor.copy());
        send(new CreativeWire.Grant(ticket, entry, next));
        return true;
    }

    private static void replay(CreativeWire.Issued issued) {
        var click = pendingClick;
        if (click == null || click.sequence() != issued.sequence() || !issued.ticket().equals(ticket)) return;
        pendingClick = null;
        if (issued.item().isEmpty() || Minecraft.getInstance().screen != click.screen()
                || click.slot().getItem() != click.preview()
                || !ItemStack.matches(click.cursor(), click.screen().getMenu().getCarried())) return;
        ItemStack stack = UiItemCodec.decode(issued.item());
        if (stack.isEmpty()) return;
        click.slot().set(stack);
        try {
            ((CreativeScreenAccess) click.screen()).expertbridge$nativeCreativeClick(
                    click.slot(), click.slotId(), click.button(), click.type());
        } finally {
            click.slot().set(click.preview());
        }
    }
}
