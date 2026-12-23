package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.item.ItemStack;

import java.util.*;

/**
 * Inventory groups share vanilla carried state; no independent cursor or client-owned item storage.
 */
public final class InventoryUiOverlay {
    private record Group(
            UiWire.Snapshot snapshot, Map<String, ItemStack> items, Set<String> enabled) {}

    private record Hit(Group group, UiDocument.Node node, int x, int y) {}

    private record Heading(String text, int y) {}

    private record Layout(List<Hit> hits, List<Heading> headings, int total, int viewport) {}

    private static final Map<ActionId, Group> groups = new TreeMap<>();
    private static UUID context;
    private static long sequence, sent;
    private static int retries, offset;
    private static Wire.UiAction pending;
    private static Wire.UiResult deferred;

    private InventoryUiOverlay() {}

    public static List<UUID> sessions() {
        return groups.values().stream().map(g -> g.snapshot.session()).toList();
    }

    public static void begin(UUID id) {
        clear(false);
        context = id;
    }

    public static void result(Wire.UiResult reply) {
        if (pending == null
                || !pending.session().equals(reply.session())
                || pending.sequence() != reply.sequence()) return;
        var group =
                groups.values().stream()
                        .filter(g -> g.snapshot.session().equals(reply.session()))
                        .findFirst()
                        .orElse(null);
        if (group != null && reply.revision() > group.snapshot.revision()) {
            deferred = reply;
            return;
        }
        pending = null;
        deferred = null;
    }

    public static void tick(long now) {
        if (pending != null && now - sent > 1500 && retries < 2) {
            sent = now;
            retries++;
            ClientBridge.uiSend(pending);
        }
    }

    public static boolean update(UiWire.Snapshot snapshot) {
        if (context == null || !context.equals(snapshot.screenContext())) return false;
        var previous = groups.get(snapshot.document().template());
        if (previous != null
                && previous.snapshot.session().equals(snapshot.session())
                && previous.snapshot.revision() >= snapshot.revision()) return true;
        int count =
                (int)
                        groups.values().stream()
                                .filter(
                                        g ->
                                                !g.snapshot
                                                        .document()
                                                        .template()
                                                        .equals(snapshot.document().template()))
                                .flatMap(g -> g.snapshot.document().index().values().stream())
                                .filter(
                                        n ->
                                                n.kind() == UiDocument.Kind.ITEM_SLOT
                                                        || n.kind()
                                                                == UiDocument.Kind.READ_ONLY_SLOT)
                                .count();
        var items = new HashMap<String, ItemStack>();
        try {
            for (var node : snapshot.document().index().values())
                if (node.kind() == UiDocument.Kind.ITEM_SLOT
                        || node.kind() == UiDocument.Kind.READ_ONLY_SLOT) {
                    if (++count > 256) return false;
                    items.put(node.key(), UiItemCodec.decode(node.text()));
                }
        } catch (RuntimeException bad) {
            return false;
        }
        groups.put(
                snapshot.document().template(),
                new Group(snapshot, Map.copyOf(items), snapshot.document().enabledKeys()));
        if (deferred != null) result(deferred);
        return true;
    }

    public static void close(UUID id) {
        groups.values().removeIf(g -> g.snapshot.session().equals(id));
        if (pending != null && pending.session().equals(id)) {
            pending = null;
            deferred = null;
        }
    }

    public static void clear(boolean notify) {
        if (notify && context != null) ClientBridge.inventoryClosed(context);
        context = null;
        groups.clear();
        pending = null;
        deferred = null;
        offset = 0;
    }

    private static Layout layout() {
        var mc = Minecraft.getInstance();
        int viewport = Math.max(1, mc.getWindow().getGuiScaledHeight() - 64), y = 0;
        var hits = new ArrayList<Hit>();
        var headings = new ArrayList<Heading>();
        for (var group : groups.values()) {
            var root = group.snapshot.document().root();
            if (root.kind() != UiDocument.Kind.ITEM_SLOT
                    && root.kind() != UiDocument.Kind.READ_ONLY_SLOT
                    && !root.text().isBlank()) {
                headings.add(new Heading(root.text(), y));
                y += 12;
            }
            int index = 0;
            for (var node : group.snapshot.document().index().values())
                if (node.kind() == UiDocument.Kind.ITEM_SLOT
                        || node.kind() == UiDocument.Kind.READ_ONLY_SLOT) {
                    hits.add(new Hit(group, node, 8 + (index % 2) * 20, y + (index / 2) * 20));
                    index++;
                }
            y += ((index + 1) / 2) * 20 + 6;
        }
        offset = Math.clamp(offset, 0, Math.max(0, y - viewport));
        return new Layout(hits, headings, y, viewport);
    }

    public static boolean scroll(double delta) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof InventoryScreen) || groups.isEmpty()) return false;
        var layout = layout();
        double x = mc.mouseHandler.getScaledXPos(mc.getWindow()),
                y = mc.mouseHandler.getScaledYPos(mc.getWindow());
        if (x < 7 || x >= 51 || y < 31 || y >= 32 + Math.min(layout.viewport, layout.total))
            return false;
        offset =
                Math.clamp(
                        offset - (int) Math.signum(delta) * 20,
                        0,
                        Math.max(0, layout.total - layout.viewport));
        return true;
    }

    public static void render(GuiGraphics g, int mx, int my) {
        var mc = Minecraft.getInstance();
        if (!(mc.screen instanceof InventoryScreen) || groups.isEmpty()) return;
        var layout = layout();
        int bottom = 32 + Math.min(layout.viewport, layout.total);
        g.fill(6, 30, 52, bottom + 2, 0xd0101018);
        g.enableScissor(7, 31, 51, bottom);
        for (var heading : layout.headings)
            g.drawString(
                    mc.font,
                    mc.font.plainSubstrByWidth(heading.text, 40),
                    8,
                    32 + heading.y - offset,
                    0xffd1b8ff);
        for (var hit : layout.hits) {
            int x = hit.x, y = 32 + hit.y - offset;
            if (y + 20 <= 31 || y >= bottom) continue;
            var node = hit.node;
            g.fill(
                    x - 1,
                    y - 1,
                    x + 19,
                    y + 19,
                    hit.group.enabled.contains(node.key()) ? 0xff79dfff : 0xff726b82);
            g.fill(x, y, x + 18, y + 18, 0xff252333);
            var stack = hit.group.items.getOrDefault(node.key(), ItemStack.EMPTY);
            g.renderItem(stack, x + 1, y + 1);
            g.renderItemDecorations(mc.font, stack, x + 1, y + 1);
            if (mx >= x && mx < x + 18 && my >= y && my < y + 18) {
                if (!stack.isEmpty()) g.setTooltipForNextFrame(mc.font, stack, mx, my);
                else if (!node.tooltip().isBlank()) g.setTooltipForNextFrame(
                        mc.font, net.minecraft.network.chat.Component.literal(node.tooltip()), mx, my);
            }
        }
        g.disableScissor();
        if (layout.total > layout.viewport) {
            int thumb = Math.max(8, layout.viewport * layout.viewport / layout.total),
                    y = 32 + offset * (layout.viewport - thumb) / (layout.total - layout.viewport);
            g.fill(50, y, 52, y + thumb, 0xffd1b8ff);
        }
        if (mc.player != null && mx < 56) {
            var carried = mc.player.containerMenu.getCarried();
            g.renderItem(carried, mx - 8, my - 8);
            g.renderItemDecorations(mc.font, carried, mx - 8, my - 8);
        }
    }

    public static boolean click(double mouseX, double mouseY, int button) {
        if (!(Minecraft.getInstance().screen instanceof InventoryScreen) || groups.isEmpty())
            return false;
        var layout = layout();
        int bottom = 32 + Math.min(layout.viewport, layout.total);
        if (mouseX < 6 || mouseX >= 52 || mouseY < 30 || mouseY >= bottom + 2) return false;
        for (var hit : layout.hits) {
            int y = 32 + hit.y - offset;
            if (mouseX >= hit.x - 1
                    && mouseX < hit.x + 19
                    && mouseY >= Math.max(31, y - 1)
                    && mouseY < Math.min(bottom, y + 19)) {
                if ((button == 0 || button == 1)
                        && hit.group.enabled.contains(hit.node.key())
                        && hit.node.kind() == UiDocument.Kind.ITEM_SLOT
                        && pending == null) {
                    var snapshot = hit.group.snapshot;
                    pending =
                            new Wire.UiAction(
                                    snapshot.epoch(),
                                    snapshot.session(),
                                    snapshot.revision(),
                                    sequence++,
                                    hit.node.key(),
                                    button == 0 ? "L" : "R");
                    sent = System.nanoTime() / 1_000_000;
                    retries = 0;
                    ClientBridge.uiSend(pending);
                }
                return true;
            }
        }
        return true;
    }
}
