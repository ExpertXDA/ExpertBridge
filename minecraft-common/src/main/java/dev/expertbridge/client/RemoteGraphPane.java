package dev.expertbridge.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Focusable graph viewport. Enter resets the local view; children own gameplay actions. */
final class RemoteGraphPane extends Button {
    RemoteGraphPane(int x, int y, int width, int height, Component label, Runnable reset) {
        super(
                x,
                y,
                width,
                height,
                ClientBridge.text("ui_graph_narration", label),
                b -> reset.run(),
                DEFAULT_NARRATION);
    }

    @Override
    protected void renderContents(GuiGraphics g, int mx, int my, float dt) {
        int color = isFocused() ? 0xffd1b8ff : 0xff48465c;
        int x = getX(), y = getY();
        g.fill(x, y, x + width, y + 1, color);
        g.fill(x, y + height - 1, x + width, y + height, color);
        g.fill(x, y, x + 1, y + height, color);
        g.fill(x + width - 1, y, x + width, y + height, color);
    }
}
