package dev.expertbridge.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.util.Locale;

final class BridgeUiPreferencesScreen extends Screen {
    private final Screen parent;

    BridgeUiPreferencesScreen(Screen parent) {
        super(ClientBridge.text("ui_preferences"));
        this.parent = parent;
    }

    @Override protected void init() {
        int w = Math.min(224, width - 16), x = (width - w) / 2;
        int y = Math.max(8, (height - (ClientUiPreferences.Option.values().length + 1) * 24 - 8) / 2);
        for (var option : ClientUiPreferences.Option.values()) {
            boolean enabled = ClientUiPreferences.enabled(option);
            var label = ClientBridge.text("ui_pref_" + option.name().toLowerCase(Locale.ROOT),
                    net.minecraft.network.chat.Component.translatable(enabled ? "options.on" : "options.off"));
            addRenderableWidget(Button.builder(label, button -> {
                ClientUiPreferences.toggle(option);
                rebuildWidgets();
            }).bounds(x, y, w, 20).build());
            y += 24;
        }
        addRenderableWidget(Button.builder(net.minecraft.network.chat.Component.translatable("gui.done"),
                button -> onClose()).bounds(x, y + 6, w, 20).build());
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
