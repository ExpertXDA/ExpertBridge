package dev.expertbridge.client;

import dev.expertbridge.api.ChatSurface;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.core.UiWire;
import dev.expertbridge.core.Wire;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.input.MouseButtonEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.HashMap;
import java.util.HashSet;

/** ChatScreen retains the vanilla editor, command suggestions and history. */
public final class ClientChatToolbar {
    private static final int HEIGHT = 15;
    private static UiWire.Snapshot snapshot;
    private static ChatScreen openScreen;
    private static long sequence;
    private static long requestedUntil;
    private record Preview(RemoteMediaView.Resource resource, RemoteMediaView widget) {}
    private static final HashMap<String, Preview> previews = new HashMap<>();

    private ClientChatToolbar() {}

    private record Item(UiDocument.Node node, int x, int width) {
        boolean contains(double mx) { return mx >= x && mx < x + width; }
    }

    static void update(UiWire.Snapshot value) {
        if (snapshot == null || !snapshot.session().equals(value.session())) {
            clear();
        } else if (snapshot.revision() >= value.revision()) return;
        snapshot = value;
    }

    static void close(UUID session) {
        if (snapshot != null && snapshot.session().equals(session)) clear();
    }

    static void clear() {
        clearPreviews();
        snapshot = null;
        openScreen = null;
        sequence = 0;
        requestedUntil = 0;
    }

    public static void removed(ChatScreen screen) {
        if (openScreen != screen) return;
        if (active()) send(snapshot.document().root(), "CLOSE");
        openScreen = null;
        requestedUntil = 0;
        clearPreviews();
    }

    public static void render(ChatScreen screen, GuiGraphics graphics, int mx, int my, boolean command) {
        if (!active()) return;
        if (openScreen != screen) {
            openScreen = screen;
            send(snapshot.document().root(), "OPEN");
        }
        if (command) { clearPreviews(); return; }
        renderPreviews(graphics, mx, my);
        var minecraft = Minecraft.getInstance();
        var font = minecraft.font;
        int y = graphics.guiHeight() - 30;
        for (var item : items(graphics.guiWidth())) {
            boolean enabled = snapshot.document().enabled(item.node().key());
            boolean hover = item.contains(mx) && my >= y && my < y + HEIGHT;
            int bg = enabled && hover ? 0x996a707a : minecraft.options.getBackgroundColor(0x90000000);
            graphics.fill(item.x(), y, item.x() + item.width(), y + HEIGHT, bg);
            String label = font.plainSubstrByWidth(item.node().text(), item.width() - 8);
            graphics.drawString(font, label, item.x() + 4, y + 4, enabled ? 0xffffffff : 0xffb0b0b0, false);
        }
    }

    private static void clearPreviews() {
        previews.values().forEach(preview -> preview.resource().clear());
        previews.clear();
    }

    private static void renderPreviews(GuiGraphics graphics, int mx, int my) {
        var client = Minecraft.getInstance();
        var declared = ((ChatSurface) snapshot.document().root().control()).entryMedia();
        double scale = client.options.chatScale().get();
        int rowHeight = (int) (9 * (1 + client.options.chatLineSpacing().get()));
        int x = ChatComponent.getWidth(client.options.chatWidth().get()) + 14;
        int width = Math.min(120, graphics.guiWidth() - x - 6), bottom = graphics.guiHeight() - 34;
        var chat = client.gui.getChat();
        if (declared.isEmpty() || width < 50 || scale <= 0 || !(chat instanceof ClientChatEntries.DisplayRefresh display)) {
            clearPreviews();
            return;
        }
        String owner = snapshot.document().template().value().split(":", 2)[0];
        int previousY = bottom;
        var visible = new HashSet<String>();
        for (var line : display.expertbridge$visibleEntries()) {
            if (!line.key().namespace().equals(owner)) continue;
            String key = line.key().delivery();
            var media = declared.get(key);
            if (media == null || visible.size() >= 2) continue;
            int y = (int) ((Math.floor((graphics.guiHeight() - 40) / scale) - line.index() * rowHeight) * scale) - 48;
            if (y < 8 || y + 44 > previousY || !visible.add(key)) continue;
            previousY = y;
            var preview = previews.computeIfAbsent(key, id -> {
                var resource = new RemoteMediaView.Resource();
                return new Preview(resource, new RemoteMediaView(client.font, x, y, width, 44, media, resource));
            });
            preview.widget().setX(x);
            preview.widget().setY(y);
            preview.widget().setWidth(width);
            preview.widget().update(media);
            preview.resource().tick();
            preview.widget().render(graphics, mx, my, 0);
        }
        previews.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey())) return false;
            entry.getValue().resource().clear();
            return true;
        });
    }

    public static boolean clickPreview(MouseButtonEvent event) {
        if (!active()) return false;
        for (var preview : previews.values()) if (preview.widget().mouseClicked(event, false)) return true;
        return false;
    }

    public static boolean click(ChatScreen screen, int width, int height, double mx, double my, boolean command) {
        if (command || !active() || openScreen != screen || my < height - 30 || my >= height - 30 + HEIGHT)
            return false;
        for (var item : items(width)) {
            if (item.contains(mx) && snapshot.document().enabled(item.node().key())) {
                if (((ChatSurface) snapshot.document().root().control()).windowButton().equals(item.node().key()))
                    requestedUntil = System.nanoTime() + 2_500_000_000L;
                send(item.node(), "");
                return true;
            }
        }
        return false;
    }

    static boolean allowsWindow(ChatScreen screen, UiWire.Snapshot window) {
        if (!active() || openScreen != screen || requestedUntil == 0 || System.nanoTime() - requestedUntil >= 0
                || window.document().root().kind() == UiDocument.Kind.RADIAL) return false;
        String owner = snapshot.document().template().value().split(":", 2)[0];
        if (!window.document().template().value().startsWith(owner + ":")) return false;
        requestedUntil = 0;
        return true;
    }

    private static List<Item> items(int viewportWidth) {
        var root = snapshot.document().root();
        var nodes = root.children();
        int available = viewportWidth - 8 - Math.max(0, nodes.size() - 1) * 2;
        if (!root.enabled() || nodes.isEmpty() || available < nodes.size() * 18) return List.of();
        int maximum = Math.min(120, available / nodes.size());
        var font = Minecraft.getInstance().font;
        var widths = nodes.stream().map(node -> Math.clamp(font.width(node.text()) + 8, 18, maximum)).toList();
        int total = widths.stream().mapToInt(Integer::intValue).sum() + (nodes.size() - 1) * 2;
        int x = ((ChatSurface) root.control()).anchor() == ChatSurface.Anchor.LEFT ? 4 : viewportWidth - 4 - total;
        var items = new ArrayList<Item>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            int width = widths.get(i);
            items.add(new Item(nodes.get(i), x, width));
            x += width + 2;
        }
        return items;
    }

    private static boolean active() {
        return snapshot != null && ClientBridge.active() && ClientBridge.uiEnabled();
    }

    private static void send(UiDocument.Node node, String value) {
        ClientBridge.uiSend(new Wire.UiAction(snapshot.epoch(), snapshot.session(), snapshot.revision(), sequence++, node.key(), value));
    }
}
