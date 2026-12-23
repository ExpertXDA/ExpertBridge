package dev.expertbridge.client;

import dev.expertbridge.api.UiPresentation;
import dev.expertbridge.mixin.EditBoxAccessor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.network.chat.Component;

/** Uses the native editor with the inset and colors of the remote window. */
final class RemoteEditBox extends EditBox {
    private final Font font;
    private final int hintColor;
    private Component hint;

    RemoteEditBox(Font font, int x, int y, int width, int height, String name, UiPresentation.Theme theme) {
        super(font, x, y, width, height, Component.literal(name));
        this.font = font;
        hintColor = theme.muted();
        setBordered(false);
        setTextShadow(false);
        setTextColor(theme.text());
        setTextColorUneditable(theme.muted());
    }

    @Override public int getInnerWidth() { return Math.max(1, getWidth() - 10); }

    @Override public void setHint(Component hint) { this.hint = hint; }

    @Override public void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        var position = (EditBoxAccessor) (EditBox) this;
        int textX = getX() + 5;
        int textY = getY() + Math.max(0, (getHeight() - font.lineHeight) / 2);
        position.bridge$textX(textX);
        position.bridge$textY(textY);
        super.renderWidget(graphics, mx, my, delta);
        if (hint != null && getValue().isEmpty() && !isFocused()) {
            graphics.drawString(font, hint.getVisualOrderText(), textX, textY, hintColor, false);
        }
    }
}
