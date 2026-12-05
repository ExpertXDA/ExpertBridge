package dev.expertbridge.client;

import dev.expertbridge.api.ChatSurface;
import dev.expertbridge.api.MediaView;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.FormattedCharSink;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Reserves rows in vanilla's display queue, so attachments scroll with their message. */
public final class ClientChatInline {
    private record Row(ClientChatEntries.Key key, int fromBottom, int count) implements FormattedCharSequence {
        @Override public boolean accept(FormattedCharSink sink) { return true; }
    }

    private record Hit(RemoteMediaView widget, int top, int bottom) {}
    private record Media(RemoteMediaView.Resource resource, RemoteMediaView widget) {}
    private static final Map<FormattedCharSequence, Row> rows = new IdentityHashMap<>();
    private static final Map<String, Media> views = new HashMap<>();
    private static final Map<String, Long> retries = new HashMap<>();
    private static final List<Hit> hits = new ArrayList<>();
    private static Map<String, MediaView> media = Map.of();
    private static Map<String, ItemStack> items = Map.of();
    private static String owner = "";

    private ClientChatInline() {}

    static void update(String namespace, ChatSurface surface) {
        var next = surface.entryMedia();
        boolean relayout = !owner.equals(namespace)
                || !media.keySet().equals(next.keySet()) || !items.keySet().equals(surface.entryItems().keySet())
                || media.entrySet().stream().anyMatch(e -> next.containsKey(e.getKey())
                        && e.getValue().content().format() != next.get(e.getKey()).content().format());
        owner = namespace;
        media = next;
        retries.keySet().retainAll(next.keySet());
        var decoded = new HashMap<String, ItemStack>();
        surface.entryItems().forEach((key, value) -> decoded.put(key, UiItemCodec.decode(value)));
        items = Map.copyOf(decoded);
        if (relayout) ClientChatEntries.refreshLayout();
    }

    static void clear() {
        var hadEntries = !media.isEmpty() || !items.isEmpty();
        owner = "";
        media = Map.of();
        items = Map.of();
        closeViews();
        retries.clear();
        if (hadEntries) ClientChatEntries.refreshLayout();
    }

    public static void clearLines() { rows.clear(); }

    static List<FormattedCharSequence> reserve(ClientChatEntries.Key key, List<FormattedCharSequence> lines) {
        if (!key.namespace().equals(owner)) return lines;
        var attachment = media.get(key.delivery());
        int count = attachment != null ? attachment.content().format() == MediaView.Format.WAV ? 4 : 6
                : items.containsKey(key.delivery()) ? 2 : 0;
        if (count == 0) return lines;
        if (rows.size() > 900) rows.clear();
        var result = new ArrayList<>(lines);
        for (int i = count - 1; i >= 0; i--) {
            var row = new Row(key, i, count);
            result.add(row);
            rows.put(row, row);
        }
        return result;
    }

    public static void render(GuiGraphics graphics, Font font, List<GuiMessage.Line> lines,
                              int first, int page, int tick, int mx, int my, boolean focused) {
        hits.clear();
        if (rows.isEmpty()) { closeViews(); return; }
        var options = Minecraft.getInstance().options;
        double scale = options.chatScale().get();
        int lineHeight = (int) (9 * (1 + options.chatLineSpacing().get()));
        int bottom = (int) Math.floor((graphics.guiHeight() - 40) / scale);
        int width = Math.min(196, ChatComponent.getWidth(options.chatWidth().get()) - 8);
        if (width < 44) { closeViews(); return; }
        int clipBottom = (int) (bottom * scale);
        int clipTop = Math.max(0, (int) ((bottom - page * lineHeight) * scale));
        int end = Math.min(lines.size(), first + page);
        if (clipBottom <= clipTop || first >= end) { closeViews(); return; }
        var visible = new HashSet<String>();
        for (int index = first; index < end; index++) {
            var line = lines.get(index);
            var part = rows.get(line.content());
            if (part == null || !part.key().namespace().equals(owner)
                    || !focused && tick - line.addedTime() >= 190) continue;
            String key = part.key().delivery();
            if (!visible.add(key)) continue;
            int base = bottom - (index - first - part.fromBottom()) * lineHeight;
            int y = (int) ((base - part.count() * lineHeight) * scale) + 1;
            int h = Math.max(1, (int) (part.count() * lineHeight * scale) - 2);
            var value = media.get(key);
            var item = items.get(key);
            if (value != null) {
                if (views.size() >= 8 && !views.containsKey(key)) continue;
                var card = views.computeIfAbsent(key, id -> {
                    var resource = new RemoteMediaView.Resource();
                    return new Media(resource, new RemoteMediaView(font, 5, y, width, h, value, resource));
                });
                card.widget().setY(y);
                card.widget().setWidth(width);
                card.widget().setHeight(h);
                card.widget().update(value);
                card.resource().tick();
                card.resource().loadChatPreview();
                if (card.resource().needsChatGrant() && System.nanoTime() >= retries.getOrDefault(key, 0L)) {
                    retries.put(key, System.nanoTime() + 6_000_000_000L);
                    ClientChatToolbar.retryInline(key);
                }
                graphics.enableScissor(4, clipTop, width + 5, clipBottom);
                card.widget().render(graphics, mx, my, 0);
                graphics.disableScissor();
                if (focused) hits.add(new Hit(card.widget(), clipTop, clipBottom));
            } else if (item != null && !item.isEmpty() && h >= 12) {
                graphics.enableScissor(4, clipTop, width + 5, clipBottom);
                graphics.fill(5, y, 5 + width, y + h, 0xe918293a);
                graphics.renderItem(item, 7, y);
                graphics.renderItemDecorations(font, item, 7, y);
                graphics.drawString(font, font.plainSubstrByWidth(item.getHoverName().getString(), width - 25),
                        27, y + Math.max(0, (h - 8) / 2), 0xffe6f4ff, false);
                graphics.disableScissor();
                if (focused && mx >= 5 && mx < 5 + width && my >= Math.max(y, clipTop) && my < Math.min(y + h, clipBottom))
                    graphics.setTooltipForNextFrame(font, item, mx, my);
            }
        }
        views.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey()) && media.containsKey(entry.getKey())) return false;
            entry.getValue().resource().clear();
            return true;
        });
    }

    public static void hide() { closeViews(); }

    private static void closeViews() {
        views.values().forEach(entry -> entry.resource().clear());
        views.clear();
        hits.clear();
    }

    static boolean click(MouseButtonEvent event) {
        for (var hit : hits)
            if (event.y() >= hit.top() && event.y() < hit.bottom() && hit.widget().mouseClicked(event, false)) return true;
        return false;
    }
}
