package dev.expertbridge.client;

import dev.expertbridge.api.ClientNotices;
import dev.expertbridge.core.ClientNoticeWire;
import net.minecraft.client.GuiMessage;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;

/** Chat display overlay. The original signed messages and Minecraft's report state remain intact. */
public final class ClientChatEntries {
    public record Key(String namespace, String delivery) {}
    public record VisibleLine(Key key, int index) {}
    private static final LinkedHashMap<Key, Component> systems = new LinkedHashMap<>();
    private static final IdentityHashMap<Component, ClientNotices.ChatEntry> appearances = new IdentityHashMap<>();
    private static final LinkedHashMap<Key, ClientNotices.ChatEntry> signed = new LinkedHashMap<>();
    private static final IdentityHashMap<FormattedCharSequence, Key> lineKeys = new IdentityHashMap<>();
    private static boolean expanded;

    public interface DisplayRefresh {
        void expertbridge$refreshEntries();
        List<VisibleLine> expertbridge$visibleEntries();
    }

    private ClientChatEntries() {}

    static void receive(ClientNoticeWire.Entry frame) {
        var entry = frame.entry();
        var key = new Key(frame.namespace(), entry.deliveryId());
        switch (entry.operation()) {
            case SYSTEM -> {
                var existing = systems.get(key);
                if (existing == null) {
                    var component = Component.literal(entry.compact());
                    systems.put(key, component);
                    appearances.put(component, entry);
                    Minecraft.getInstance().gui.getChat().addMessage(component);
                    if (systems.size() > 150) appearances.remove(systems.pollFirstEntry().getValue());
                    return;
                }
                appearances.put(existing, entry);
            }
            case SIGNED_DECORATION -> {
                signed.put(key, entry);
                if (signed.size() > 150) signed.pollFirstEntry();
            }
            case REMOVE -> {
                var component = systems.get(key);
                if (component != null) appearances.put(component, null);
                signed.remove(key);
            }
            case CLEAR_OWNER -> {
                systems.forEach((id, component) -> {
                    if (id.namespace().equals(frame.namespace())) appearances.put(component, null);
                });
                signed.keySet().removeIf(id -> id.namespace().equals(frame.namespace()));
            }
        }
        refresh();
    }

    public static void expanded(boolean value) {
        if (expanded == value) return;
        expanded = value;
        if (!systems.isEmpty() || !signed.isEmpty()) refresh();
    }

    static void reset() {
        boolean changed = !systems.isEmpty() || !signed.isEmpty();
        systems.clear();
        appearances.clear();
        signed.clear();
        lineKeys.clear();
        expanded = false;
        if (changed) refresh();
    }

    private static void refresh() {
        var minecraft = Minecraft.getInstance();
        if (minecraft != null && minecraft.gui != null && minecraft.gui.getChat() instanceof DisplayRefresh display)
            display.expertbridge$refreshEntries();
    }

    public static GuiMessage decorate(GuiMessage nativeMessage) {
        if (appearances.containsKey(nativeMessage.content())) {
            var entry = appearances.get(nativeMessage.content());
            if (entry == null) return null;
            return new GuiMessage(nativeMessage.addedTime(), Component.literal(text(entry)), nativeMessage.signature(), nativeMessage.tag());
        }
        if (nativeMessage.signature() == null || signed.isEmpty()) return nativeMessage;
        String signature = HexFormat.of().formatHex(nativeMessage.signature().bytes());
        for (var entry : signed.values()) {
            if (!entry.signature().equals(signature)) continue;
            String text = text(entry);
            if (!text.isEmpty()) return new GuiMessage(nativeMessage.addedTime(), nativeMessage.content().copy()
                    .append(Component.literal("\n" + text)), nativeMessage.signature(), nativeMessage.tag());
        }
        return nativeMessage;
    }

    public static void bind(GuiMessage source, List<FormattedCharSequence> lines) {
        if (lines.isEmpty()) return;
        Key key = null;
        if (appearances.get(source.content()) != null) {
            for (var entry : systems.entrySet()) if (entry.getValue() == source.content()) {
                key = entry.getKey();
                break;
            }
        } else if (source.signature() != null && !signed.isEmpty()) {
            String signature = HexFormat.of().formatHex(source.signature().bytes());
            for (var entry : signed.entrySet()) if (entry.getValue().signature().equals(signature)) {
                key = entry.getKey();
                break;
            }
        }
        if (key == null) return;
        if (lineKeys.size() >= 512) lineKeys.clear();
        lineKeys.put(lines.getLast(), key);
    }

    public static Key key(FormattedCharSequence line) { return lineKeys.get(line); }
    public static void clearLines() { lineKeys.clear(); }

    private static String text(ClientNotices.ChatEntry entry) {
        return expanded && !entry.expanded().isEmpty() ? entry.expanded() : entry.compact();
    }
}
