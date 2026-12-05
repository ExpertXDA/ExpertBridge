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
    private static String dropdownKey;
    private static int optionOffset;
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
        if (value.document().root().tooltip().equals(ChatSurface.INLINE))
            ClientChatInline.update(value.document().template().value().split(":", 2)[0],
                    (ChatSurface) value.document().root().control());
        else ClientChatInline.clear();
    }

    static void close(UUID session) {
        if (snapshot != null && snapshot.session().equals(session)) clear();
    }

    static void clear() {
        clearPreviews();
        ClientChatInline.clear();
        snapshot = null;
        openScreen = null;
        sequence = 0;
        requestedUntil = 0;
        closeDropdown();
    }

    public static void removed(ChatScreen screen) {
        if (openScreen != screen) return;
        if (active()) send(snapshot.document().root(), "CLOSE");
        openScreen = null;
        requestedUntil = 0;
        closeDropdown();
        clearPreviews();
    }

    public static void render(ChatScreen screen, GuiGraphics graphics, int mx, int my, boolean command) {
        if (!active()) return;
        if (openScreen != screen) {
            openScreen = screen;
            send(snapshot.document().root(), "OPEN");
        }
        if (command) { closeDropdown(); clearPreviews(); return; }
        if (!snapshot.document().root().tooltip().equals(ChatSurface.INLINE)) renderPreviews(graphics, mx, my);
        var minecraft = Minecraft.getInstance();
        var font = minecraft.font;
        int y = graphics.guiHeight() - 30;
        for (var item : items(graphics.guiWidth())) {
            boolean enabled = snapshot.document().enabled(item.node().key());
            boolean hover = item.contains(mx) && my >= y && my < y + HEIGHT;
            int bg = enabled && hover ? 0x996a707a : minecraft.options.getBackgroundColor(0x90000000);
            graphics.fill(item.x(), y, item.x() + item.width(), y + HEIGHT, bg);
            var icon = ComposerIcon.from(item.node().tooltip());
            if (icon != null) {
                icon.draw(graphics, item.x() + (item.width() - 14) / 2, y + (HEIGHT - 14) / 2,
                        enabled ? 0xffe6f4ff : 0xff72839b);
                continue;
            }
            boolean dropdown = item.node().control() instanceof UiDocument.Choice;
            String label = font.plainSubstrByWidth(item.node().text(), item.width() - (dropdown ? 19 : 8));
            if (dropdown) graphics.drawString(font, item.node().key().equals(dropdownKey) ? "▾" : "▴",
                    item.x() + item.width() - 10, y + 4, 0xffc7cfdf, false);
            graphics.drawString(font, label, item.x() + 4, y + 4, enabled ? 0xffffffff : 0xffb0b0b0, false);
        }
        var popup = popup(graphics.guiWidth(), graphics.guiHeight());
        if (popup == null) return;
        graphics.fill(popup.x(), popup.top(), popup.x() + popup.width(), y - 2, 0xfa151e2d);
        for (int i = 0; i < popup.rows(); i++) {
            var option = popup.choice().options().get(optionOffset + i);
            int top = popup.top() + i * HEIGHT;
            boolean selected = option.value().equals(popup.choice().selected());
            if (popup.contains(mx, my) && my >= top && my < top + HEIGHT || selected)
                graphics.fill(popup.x(), top, popup.x() + popup.width(), top + HEIGHT, 0xff293a51);
            String label = font.plainSubstrByWidth(option.label(), popup.width() - 18);
            graphics.drawString(font, label, popup.x() + 6, top + 4,
                    option.enabled() ? 0xfff2f6ff : 0xff9caabf, false);
            if (selected) graphics.fill(popup.x(), top + 2, popup.x() + 2, top + HEIGHT - 2, 0xff79dfff);
        }
        int total = popup.choice().options().size();
        if (total > popup.rows()) {
            int track = popup.rows() * HEIGHT;
            int thumb = Math.max(4, track * popup.rows() / total);
            int top = popup.top() + (track - thumb) * optionOffset / (total - popup.rows());
            graphics.fill(popup.x() + popup.width() - 3, top, popup.x() + popup.width() - 1, top + thumb, 0xff91a4bf);
        }
    }

    private record Popup(Item item, UiDocument.Choice choice, int top, int width, int rows) {
        int x() { return item.x(); }
        boolean contains(double x, double y) {
            return x >= x() && x < x() + width && y >= top && y < top + rows * HEIGHT;
        }
    }

    private static Popup popup(int width, int height) {
        if (dropdownKey == null) return null;
        for (var item : items(width)) {
            if (!item.node().key().equals(dropdownKey) || !(item.node().control() instanceof UiDocument.Choice choice)) continue;
            int bottom = height - 32;
            int rows = Math.min(choice.options().size(), Math.min(10, (bottom - 4) / HEIGHT));
            if (rows < 1) return null;
            optionOffset = Math.clamp(optionOffset, 0, choice.options().size() - rows);
            return new Popup(item, choice, bottom - rows * HEIGHT, Math.min(202, width - item.x() - 4), rows);
        }
        return null;
    }

    private static void closeDropdown() {
        dropdownKey = null;
        optionOffset = 0;
    }

    public static boolean scroll(ChatScreen screen, int width, int height, double x, double y, double direction) {
        if (!active() || openScreen != screen) return false;
        var popup = popup(width, height);
        if (popup == null || !popup.contains(x, y)) return false;
        optionOffset = Math.clamp(optionOffset - (int) Math.signum(direction), 0,
                popup.choice().options().size() - popup.rows());
        return true;
    }

    public static boolean dismissDropdown(ChatScreen screen) {
        if (openScreen != screen || dropdownKey == null) return false;
        closeDropdown();
        return true;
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
        int chatEdge = (int) Math.ceil(ChatComponent.getWidth(client.options.chatWidth().get()) * scale) + 14;
        int screenWidth = graphics.guiWidth();
        int screenHeight = graphics.guiHeight();
        boolean fitsBesideChat = screenWidth - chatEdge - 6 >= 94;
        int cardWidth = Math.min(120, fitsBesideChat ? screenWidth - chatEdge - 6 : screenWidth / 2);
        int cardX = fitsBesideChat ? chatEdge : screenWidth - cardWidth - 6;
        int cardHeight = 44, bottom = screenHeight - 34;
        var chat = client.gui.getChat();
        if (declared.isEmpty() || cardWidth < 50 || scale <= 0 || !(chat instanceof ClientChatEntries.DisplayRefresh display)) {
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
            int y = fitsBesideChat
                    ? Math.min((int) ((Math.floor((screenHeight - 40) / scale) - line.index() * rowHeight) * scale) - 48,
                            previousY - cardHeight)
                    : 8 + visible.size() * (cardHeight + 4);
            if (y < 8 || y + cardHeight > bottom || !visible.add(key)) continue;
            previousY = y;
            var preview = previews.computeIfAbsent(key, id -> {
                var resource = new RemoteMediaView.Resource();
                return new Preview(resource, new RemoteMediaView(client.font, cardX, y, cardWidth, cardHeight, media, resource));
            });
            preview.widget().setX(cardX);
            preview.widget().setY(y);
            preview.widget().setWidth(cardWidth);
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

    static void retryInline(String delivery) {
        if (active() && snapshot.document().root().tooltip().equals(ChatSurface.INLINE))
            send(snapshot.document().root(), "MEDIA:" + delivery);
    }

    public static boolean clickPreview(MouseButtonEvent event) {
        if (!active()) return false;
        if (ClientChatInline.click(event)) return true;
        for (var preview : previews.values()) if (preview.widget().mouseClicked(event, false)) return true;
        return false;
    }

    public static boolean click(ChatScreen screen, int width, int height, double mx, double my, boolean command) {
        if (command || !active() || openScreen != screen) return false;
        var popup = popup(width, height);
        if (popup != null && popup.contains(mx, my)) {
            var option = popup.choice().options().get(optionOffset + (int) (my - popup.top()) / HEIGHT);
            closeDropdown();
            if (option.enabled()) send(popup.item().node(), option.value());
            return true;
        }
        if (my < height - 30 || my >= height - 30 + HEIGHT) {
            closeDropdown();
            return false;
        }
        for (var item : items(width)) {
            if (item.contains(mx) && snapshot.document().enabled(item.node().key())) {
                if (item.node().control() instanceof UiDocument.Choice) {
                    if (item.node().key().equals(dropdownKey)) closeDropdown();
                    else { dropdownKey = item.node().key(); optionOffset = 0; }
                    return true;
                }
                closeDropdown();
                var root = snapshot.document().root();
                if ((root.tooltip().equals(ChatSurface.SPLIT_TOOLBAR) || root.tooltip().equals(ChatSurface.INLINE))
                        || ((ChatSurface) root.control()).windowButton().equals(item.node().key()))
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
        var widths = nodes.stream().map(node -> Math.clamp(ComposerIcon.from(node.tooltip()) == null ? font.width(node.text()) + 8 : 24, 18, maximum)).toList();
        int total = widths.stream().mapToInt(Integer::intValue).sum() + (nodes.size() - 1) * 2;
        var toolbar = (ChatSurface) root.control();
        boolean split = (root.tooltip().equals(ChatSurface.SPLIT_TOOLBAR) || root.tooltip().equals(ChatSurface.INLINE));
        int x = split || toolbar.anchor() == ChatSurface.Anchor.LEFT ? 4 : viewportWidth - 4 - total;
        int right = viewportWidth - 4;
        var items = new ArrayList<Item>(nodes.size());
        for (int i = 0; i < nodes.size(); i++) {
            int width = widths.get(i);
            var node = nodes.get(i);
            if (split && node.kind() != UiDocument.Kind.DROPDOWN && !toolbar.windowButton().equals(node.key())) {
                right -= width;
                items.add(new Item(node, right, width));
                right -= 2;
            } else {
                items.add(new Item(node, x, width));
                x += width + 2;
            }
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
