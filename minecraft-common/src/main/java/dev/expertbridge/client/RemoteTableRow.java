package dev.expertbridge.client;

import dev.expertbridge.api.UiPresentation;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/** Native focus/narration/keyboard activation. Read-only cell labels are rendered by the layout. */
public final class RemoteTableRow extends Button {
    private boolean selected;
    private Component description;
    private UiPresentation.Theme flat;

    public void flat(UiPresentation.Theme theme) { flat = theme; }

    public RemoteTableRow(
            int x,
            int y,
            int width,
            int height,
            Component narration,
            boolean selected,
            OnPress press) {
        super(
                x,
                y,
                width,
                height,
                ClientBridge.text(selected ? "ui_row_selected" : "ui_row", narration),
                press,
                DEFAULT_NARRATION);
        this.selected = selected;
        description = narration;
    }

    public void label(Component value, boolean selected) {
        description = value;
        this.selected = selected;
        setMessage(ClientBridge.text(selected ? "ui_row_selected" : "ui_row", description));
    }

    @Override
    protected void renderContents(GuiGraphics g, int mx, int my, float dt) {
        int x = getX(), y = getY();
        if (flat != null) {
            if (selected) g.fill(x, y + 2, x + 2, y + height - 2, flat.interactive());
            else if (isHoveredOrFocused()) g.fill(x, y + 2, x + 1, y + height - 2, flat.muted());
            if (isFocused()) g.fill(x + 4, y + height - 1, x + width - 2, y + height, flat.interactive());
            return;
        }
        int color =
                !active
                        ? 0xff34333f
                        : selected ? 0xff79dfff : isHoveredOrFocused() ? 0xffd1b8ff : 0xff48465c;
        g.fill(x, y, x + width, y + 1, color);
        g.fill(x, y + height - 1, x + width, y + height, color);
        g.fill(x, y, x + 1, y + height, color);
        g.fill(x + width - 1, y, x + width, y + height, color);
        if (selected) g.fill(x + 1, y + 1, x + 3, y + height - 1, color);
    }
}
