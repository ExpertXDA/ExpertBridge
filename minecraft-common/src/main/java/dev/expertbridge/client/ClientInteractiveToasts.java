package dev.expertbridge.client;

import dev.expertbridge.core.ClientNoticeWire;
import dev.expertbridge.core.Wire;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class ClientInteractiveToasts {
    private record Key(String namespace, String id) {}
    private record View(ClientNoticeWire.ToastFrame frame, long expires) {}
    private record Placed(Key key, View view, int x, int y, int width, int height) {}
    private static final LinkedHashMap<Key, View> toasts = new LinkedHashMap<>();

    private ClientInteractiveToasts() {}

    static void offer(ClientNoticeWire.ToastFrame frame) {
        var key = new Key(frame.namespace(), frame.toast().id());
        toasts.put(key, new View(frame, now() + frame.toast().ttlMillis()));
        if (toasts.size() > 8) toasts.pollFirstEntry();
    }

    static void remove(ClientNoticeWire.ToastDismiss frame) { toasts.remove(new Key(frame.namespace(), frame.id())); }
    static void clear() { toasts.clear(); }

    private static long now() { return System.nanoTime() / 1_000_000; }

    private static List<Placed> visible(int width, int height, boolean interact) {
        if (!ClientBridge.active() || toasts.isEmpty()) return List.of();
        long now = now();
        toasts.values().removeIf(view -> view.expires() <= now);
        if (width < 180 || height < 90) return List.of();
        int w = Math.min(196, width - 16), x = width - w - 8, y = 8;
        var result = new ArrayList<Placed>(3);
        for (var entry : toasts.reversed().entrySet()) {
            int card = interact && !entry.getValue().frame().toast().actions().isEmpty() ? 52 : 35;
            if (result.size() >= 3 || y + card > height - 34) break;
            result.add(new Placed(entry.getKey(), entry.getValue(), x, y, w, card));
            y += card + 4;
        }
        return result;
    }

    public static void render(GuiGraphics graphics, int mx, int my, boolean interact) {
        var client = Minecraft.getInstance();
        if (client.options.hideGui) return;
        var font = client.font;
        for (var place : visible(graphics.guiWidth(), graphics.guiHeight(), interact)) {
            int x = place.x(), y = place.y(), w = place.width();
            var toast = place.view().frame().toast();
            int accent = switch (toast.signal()) {
                case INFO -> 0xff79dfff;
                case SUCCESS -> 0xff8bd4b2;
                case WARNING -> 0xffffb483;
            };
            graphics.fill(x, y, x + w, y + place.height(), 0xee151821);
            graphics.fill(x, y, x + 2, y + place.height(), accent);
            graphics.drawString(font, font.plainSubstrByWidth(toast.title(), w - 14), x + 8, y + 6, 0xffeeeeff, false);
            graphics.drawString(font, font.plainSubstrByWidth(toast.body(), w - 14), x + 8, y + 19, 0xffbabdcb, false);
            if (!interact || toast.actions().isEmpty()) continue;
            int buttonWidth = (w - 12) / toast.actions().size();
            for (int i = 0; i < toast.actions().size(); i++) {
                int bx = x + 6 + i * buttonWidth;
                boolean hot = mx >= bx && mx < bx + buttonWidth - 2 && my >= y + 33 && my < y + 49;
                graphics.fill(bx, y + 33, bx + buttonWidth - 2, y + 49, hot ? 0xff424a60 : 0xff282d3b);
                graphics.drawString(font, font.plainSubstrByWidth(toast.actions().get(i).label(), buttonWidth - 10),
                        bx + 4, y + 37, 0xffeeeeff, false);
            }
        }
    }

    public static boolean click(int width, int height, double mx, double my) {
        if (Minecraft.getInstance().options.hideGui) return false;
        for (var place : visible(width, height, true)) {
            var frame = place.view().frame();
            var actions = frame.toast().actions();
            if (actions.isEmpty() || my < place.y() + 33 || my >= place.y() + 49 || mx < place.x() + 6) continue;
            int w = (place.width() - 12) / actions.size();
            int offset = (int) mx - place.x() - 6, index = offset / w;
            if (index >= actions.size() || offset % w >= w - 2) continue;
            ClientBridge.send(new Wire.ClientNoticeData(ClientNoticeWire.encode(new ClientNoticeWire.ToastGesture(
                    frame.epoch(), frame.sequence(), frame.namespace(), frame.toast().id(), actions.get(index).action()))));
            toasts.remove(place.key());
            return true;
        }
        return false;
    }
}
