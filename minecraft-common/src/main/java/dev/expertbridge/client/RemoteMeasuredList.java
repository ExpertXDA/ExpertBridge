package dev.expertbridge.client;

import dev.expertbridge.api.MeasuredList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.function.Predicate;

import static org.lwjgl.glfw.GLFW.*;

final class RemoteMeasuredList extends AbstractWidget {
    private static final int MENU_ROW = 17;

    static final class State {
        long generation = -1;
        String anchor = "";
        int hiddenPixels;
        boolean follow, pageRequested;
        String lastRange = "", lastPage = "";
        long lastSent = -1000;
    }

    private record Row(MeasuredList.Row value, int top, int height, List<FormattedCharSequence> lines) {}
    private record InlineMedia(RemoteMediaView.Resource resource, RemoteMediaView widget) {}

    private final Font font;
    private final State state;
    private final Predicate<String> send;
    private MeasuredList list;
    private List<Row> rows = List.of();
    private final java.util.Map<String, InlineMedia> media = new HashMap<>();
    private int scroll, totalHeight;
    private Row menu;
    private int menuX, menuY, menuWidth, menuIndex;

    RemoteMeasuredList(Font font, int x, int y, int width, int height, String title,
                       MeasuredList list, State state, Predicate<String> send) {
        super(x, y, width, height, Component.literal(title));
        this.font = font;
        this.state = state;
        this.send = send;
        update(list);
    }

    void update(MeasuredList value) {
        if (value.equals(list)) return;
        if (state.generation != value.generation()) {
            state.generation = value.generation();
            state.anchor = state.lastRange = state.lastPage = "";
            state.hiddenPixels = 0;
            state.follow = value.initiallyFollowTail();
            state.pageRequested = false;
        }
        list = value;
        menu = null;
        totalHeight = 0;
        var oldRows = new HashMap<String, Row>();
        for (var old : rows) oldRows.put(old.value().key(), old);
        var measured = new ArrayList<Row>(value.rows().size());
        for (var row : value.rows()) {
            var old = oldRows.get(row.key());
            var lines = old != null && old.value().text().equals(row.text()) ? old.lines()
                    : font.split(Component.literal(row.text()), Math.max(12, width - 18));
            int height = Math.max(value.estimatedHeight(), lines.size() * font.lineHeight + 10 + mediaHeight(row));
            measured.add(new Row(row, totalHeight, height, lines));
            totalHeight += height;
        }
        rows = List.copyOf(measured);
        var anchor = rows.stream().filter(row -> row.value().key().equals(state.anchor)).findFirst();
        if (state.follow) scroll = limit();
        else if (anchor.isPresent()) {
            Row row = anchor.get();
            scroll = row.top() + Math.min(state.hiddenPixels, row.height() - 1);
        }
        scroll = Math.clamp(scroll, 0, limit());
        remember();
        var allowed = new HashSet<String>();
        for (var row : rows) if (row.value().media() != null) {
            var prior = media.get(row.value().key());
            if (prior != null) prior.widget().update(row.value().media());
            allowed.add(row.value().key());
        }
        retainMedia(allowed);
    }

    private int mediaHeight(MeasuredList.Row row) {
        if (row.media() == null) return 0;
        var ref = row.media().content();
        return Math.clamp((int) ((long) Math.min(120, width - 14) * ref.height() / ref.width()), 30, 76) + 4;
    }

    private void retainMedia(java.util.Set<String> visible) {
        media.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey())) return false;
            entry.getValue().resource().clear();
            return true;
        });
    }

    void clearMedia() { retainMedia(java.util.Set.of()); }

    private int limit() { return Math.max(0, totalHeight - height); }

    private Row rowAt(int offset) {
        for (var row : rows) if (offset >= row.top() && offset < row.top() + row.height()) return row;
        return null;
    }

    private void remember() {
        var first = rowAt(scroll);
        state.anchor = first == null ? "" : first.value().key();
        state.hiddenPixels = first == null ? 0 : scroll - first.top();
    }

    boolean scroll(double x, double y, double delta) {
        if (!active || delta == 0 || !isMouseOver(x, y)) return false;
        move(delta > 0 ? -30 : 30);
        return true;
    }

    private void move(int delta) {
        menu = null;
        scroll = Math.clamp(scroll + delta, 0, limit());
        state.follow = delta > 0 && scroll == limit() && list.after().isEmpty();
        state.pageRequested = true;
        remember();
    }

    void tick(long now) {
        if (active) media.values().forEach(inline -> inline.resource().tick());
        else clearMedia();
        if (!active || rows.isEmpty() || now - state.lastSent < 350) return;
        if (state.pageRequested) {
            boolean before = scroll <= 16 && !list.before().isEmpty();
            String cursor = before ? list.before() : scroll >= limit() - 16 ? list.after() : "";
            state.pageRequested = false;
            if (!cursor.isEmpty()) {
                String page = new MeasuredList.Page(list.generation(), before, cursor, list.pageLimit()).value();
                if (!page.equals(state.lastPage) || now - state.lastSent >= 2000) {
                    if (send.test(page)) {
                        state.lastPage = page;
                        state.lastSent = now;
                        return;
                    }
                    state.pageRequested = true;
                }
            }
        }
        var last = rowAt(Math.min(totalHeight - 1, scroll + height - 1));
        if (last == null || state.anchor.isEmpty()) return;
        String range = new MeasuredList.Visible(list.generation(), state.anchor, last.value().key(),
                state.hiddenPixels, state.follow).value();
        if (!range.equals(state.lastRange) && send.test(range)) {
            state.lastRange = range;
            state.lastSent = now;
        }
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (!active || !isMouseOver(event.x(), event.y())) return false;
        if (event.button() == 1) {
            openMenu(rowAt(scroll + (int) event.y() - getY()), (int) event.x(), (int) event.y());
            return true;
        }
        if (event.button() != 0) return false;
        if (menu == null) {
            for (var inline : media.values()) if (inline.widget().mouseClicked(event, twice)) return true;
        }
        if (menu != null && event.x() >= menuX && event.x() < menuX + menuWidth && event.y() >= menuY) {
            int index = ((int) event.y() - menuY) / MENU_ROW;
            if (index < menu.value().menu().items().size()) return select(index);
        }
        menu = null;
        return true;
    }

    private void openMenu(Row row, int x, int y) {
        if (row == null || row.value().menu().items().isEmpty() || width < 24
                || height < row.value().menu().items().size() * MENU_ROW) return;
        menu = row;
        menuWidth = Math.min(width, Math.max(24, row.value().menu().items().stream()
                .mapToInt(item -> font.width(item.label()) + 10).max().orElse(24)));
        menuX = Math.clamp(x, getX(), getX() + width - menuWidth);
        menuY = Math.clamp(y, getY(), getY() + height - row.value().menu().items().size() * MENU_ROW);
        menuIndex = 0;
    }

    private boolean select(int index) {
        var row = menu.value();
        var item = row.menu().items().get(index);
        if (item.enabled()) {
            if (item.localCopy()) Minecraft.getInstance().keyboardHandler.setClipboard(row.text());
            else if (!send.test(new MeasuredList.Choose(list.generation(), row.key(), row.version(), item.key()).value()))
                return true;
            menu = null;
        }
        return true;
    }

    @Override public boolean keyPressed(KeyEvent event) {
        if (!active || !isFocused()) return false;
        int key = event.key();
        if (menu != null) {
            switch (key) {
                case GLFW_KEY_ESCAPE -> menu = null;
                case GLFW_KEY_UP -> menuIndex = Math.floorMod(menuIndex - 1, menu.value().menu().items().size());
                case GLFW_KEY_DOWN -> menuIndex = (menuIndex + 1) % menu.value().menu().items().size();
                case GLFW_KEY_ENTER, GLFW_KEY_SPACE -> { return select(menuIndex); }
                default -> { return false; }
            }
            return true;
        }
        switch (key) {
            case GLFW_KEY_MENU -> openMenu(rowAt(scroll), getX(), getY());
            case GLFW_KEY_PAGE_UP -> move(-height);
            case GLFW_KEY_PAGE_DOWN -> move(height);
            case GLFW_KEY_HOME -> move(-totalHeight);
            case GLFW_KEY_END -> move(totalHeight);
            case GLFW_KEY_UP -> move(-30);
            case GLFW_KEY_DOWN -> move(30);
            default -> { return false; }
        }
        return true;
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        int x = getX(), y = getY();
        graphics.enableScissor(x, y, x + width, y + height);
        graphics.fill(x, y, x + width, y + height, 0xdd151821);
        var visibleMedia = new HashSet<String>();
        for (var row : rows) {
            int top = y + row.top() - scroll;
            if (top + row.height() <= y) continue;
            if (top >= y + height) break;
            graphics.fill(x + 2, top + row.height() - 1, x + width - 2, top + row.height(), 0xff353947);
            int lineY = top + 5;
            for (var line : row.lines()) {
                if (lineY + font.lineHeight > y && lineY < y + height)
                    graphics.drawString(font, line, x + 7, lineY, 0xffeeeeff, false);
                lineY += font.lineHeight;
            }
            int mediaHeight = mediaHeight(row.value()) - 4;
            if (mediaHeight > 0 && lineY + mediaHeight > y && lineY < y + height && visibleMedia.size() < 3) {
                String key = row.value().key();
                visibleMedia.add(key);
                int mediaY = lineY;
                var inline = media.computeIfAbsent(key, ignored -> {
                    var resource = new RemoteMediaView.Resource();
                    return new InlineMedia(resource, new RemoteMediaView(font, x + 7, mediaY,
                            Math.min(120, width - 14), mediaHeight, row.value().media(), resource));
                });
                inline.widget().setY(mediaY);
                inline.widget().render(graphics, mx, my, delta);
            }
        }
        retainMedia(visibleMedia);
        if (menu != null) {
            var items = menu.value().menu().items();
            for (int i = 0; i < items.size(); i++) {
                int top = menuY + i * MENU_ROW;
                boolean hot = i == menuIndex || mx >= menuX && mx < menuX + menuWidth && my >= top && my < top + MENU_ROW;
                graphics.fill(menuX, top, menuX + menuWidth, top + MENU_ROW, hot ? 0xff404759 : 0xff252936);
                graphics.drawString(font, font.plainSubstrByWidth(items.get(i).label(), menuWidth - 10),
                        menuX + 5, top + 4, items.get(i).enabled() ? 0xffeeeeff : 0xffbbbbbb, false);
            }
        }
        graphics.disableScissor();
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
