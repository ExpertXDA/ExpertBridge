package dev.expertbridge.client;

import dev.expertbridge.api.UiScrollList;
import dev.expertbridge.core.UiScrollState;
import dev.expertbridge.core.UiStyledLayout;
import dev.expertbridge.core.UiStyledLayout.Rect;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** Local scrolled viewport. The server validates selections against its document revision. */
final class RemoteScrollList {
    record Row(String widgetKey, UiScrollList.Item item, Rect rect, Component label, Component tooltip) {}

    private final String widgetPrefix;
    private final UiScrollState state;
    private UiScrollList spec;
    private Rect bounds;
    private List<Row> visible = List.of();
    private int visibleOffset = -1;
    private List<UiStyledLayout.Blit> buttonBlits = List.of();
    private Identifier buttonTexture;

    RemoteScrollList(String key, UiScrollList spec) {
        widgetPrefix = key + ":";
        this.spec = spec;
        state = new UiScrollState(spec);
    }

    void update(UiScrollList value) {
        if (value == spec || value.equals(spec)) return;
        boolean skinChanged = !java.util.Objects.equals(spec.buttonRows(), value.buttonRows());
        state.update(value);
        spec = value;
        visibleOffset = -1;
        if (bounds != null) {
            state.layout(bounds.height());
            if (skinChanged) layoutButtons();
        }
    }

    void layout(Rect rect) {
        if (rect.equals(bounds)) return;
        boolean widthChanged = bounds == null || bounds.width() != rect.width();
        bounds = rect;
        state.layout(rect.height());
        visibleOffset = -1;
        if (widthChanged) layoutButtons();
    }

    private void layoutButtons() {
        var skin = spec.buttonRows();
        buttonTexture = skin == null ? null : Identifier.parse(skin.background().texture());
        buttonBlits = skin == null ? List.of() : UiStyledLayout.slices(
                skin.background(), new Rect(0, 0, bounds.width(), skin.height()));
    }

    List<Row> rows() {
        if (bounds != null && visibleOffset != state.scroll()) {
            var next = new ArrayList<Row>(state.rows());
            for (var row : state.visibleRows(bounds)) {
                var item = row.item();
                next.add(new Row(widgetPrefix + item.id(), item, row.rect(), Component.literal(item.label()),
                        Component.literal(item.tooltip())));
            }
            visible = List.copyOf(next);
            visibleOffset = state.scroll();
        }
        return visible;
    }

    String range() {
        return spec.items().isEmpty() ? "0 / 0" : (state.scroll() + 1) + "–"
                + Math.min(spec.items().size(), state.scroll() + state.rows()) + " / " + spec.items().size();
    }

    boolean accepts(String id) {
        for (var row : rows()) {
            if (row.item().id().equals(id)) return row.item().enabled();
        }
        return false;
    }

    void render(GuiGraphics graphics, Rect rect, int mx, int my, boolean enabled,
                Map<String, AbstractWidget> widgets) {
        layout(rect);
        var font = Minecraft.getInstance().font;
        var colors = spec.colors();
        boolean buttons = spec.buttonRows() != null;
        int right = rect.x() + rect.width();
        if (!buttons && spec.separators()) {
            for (int row = 1; row <= state.rows(); row++) {
                int bottom = rect.y() + row * state.rowHeight();
                graphics.fill(rect.x() + 6, bottom - 1, right - 18, bottom, colors.separator());
            }
        }
        for (var row : rows()) {
            var area = row.rect();
            int y = area.y();
            var item = row.item();
            var widget = widgets.get(row.widgetKey());
            boolean hover = (buttons ? area.hit(mx, my)
                    : mx >= rect.x() + 4 && mx < right - 14 && my >= y && my < y + state.rowHeight())
                    || widget != null && widget.isFocused();
            if (buttons) {
                var slice = spec.buttonRows().background();
                for (var blit : buttonBlits) {
                    int x = rect.x() + blit.x(), top = y + blit.y();
                    graphics.blit(buttonTexture, x, top, x + blit.width(), top + blit.height(),
                            (float) blit.u() / slice.textureWidth(),
                            (float) (blit.u() + blit.sourceWidth()) / slice.textureWidth(),
                            (float) blit.v() / slice.textureHeight(),
                            (float) (blit.v() + blit.sourceHeight()) / slice.textureHeight());
                }
            } else if (hover) {
                graphics.fill(rect.x() + 4, y, right - 14, y + state.rowHeight() - 1, colors.hoverFill());
                graphics.fill(rect.x() + 4, y + 2, rect.x() + 6, y + state.rowHeight() - 3, colors.hoverBar());
                if (!item.tooltip().isEmpty()) graphics.setTooltipForNextFrame(font, row.tooltip(), mx, my);
            }
            var label = row.label();
            int available = rect.width() - 32;
            if (!buttons && font.width(item.label()) > available) {
                label = Component.literal(font.plainSubstrByWidth(item.label(), Math.max(0, available - 10)) + "…");
            }
            int color = !enabled || !item.enabled() ? colors.disabled()
                    : item.selected() ? colors.selected() : hover ? colors.hover() : colors.text();
            graphics.drawCenteredString(font, label, area.x() + area.width() / 2,
                    y + (area.height() - 8) / 2, color);
        }
        if (!buttons && state.overflow()) {
            int x = right - 7, thumb = rect.y() + state.thumbTop();
            graphics.fill(x, rect.y(), x + 3, rect.y() + state.visibleHeight(), colors.track());
            graphics.fill(x, thumb, x + 3, thumb + state.thumbHeight(), colors.thumb());
        }
    }

    void click(double x, double y, int button) {
        if (bounds != null && button == 0 && bounds.hit(x, y) && spec.buttonRows() == null && state.overflow()
                && x >= bounds.x() + bounds.width() - 12) state.begin(y - bounds.y());
    }

    boolean dragging() { return state.dragging(); }
    void cancel() { state.cancel(); }
    void drag(double y, int button) { if (button == 0 && bounds != null) state.drag(y - bounds.y()); }
    void release(int button) { if (button == 0) state.cancel(); }

    boolean wheel(double x, double y, double amount) {
        if (bounds == null || !bounds.hit(x, y) && (spec.buttonRows() == null || !spec.buttonRows().wholeWindowWheel()))
            return false;
        state.wheel(amount);
        return true;
    }
}
