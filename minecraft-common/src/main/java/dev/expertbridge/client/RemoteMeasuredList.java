package dev.expertbridge.client;

import dev.expertbridge.api.MediaView;
import dev.expertbridge.api.MeasuredList;
import dev.expertbridge.api.UiPresentation;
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
    private static final int MENU_ROW = 15;
    static final String BUBBLE_PREFIX = "bridge.measured/bubbles/1:";
    private static final int GUTTER = 6;
    private static final int BUBBLE_PADDING = 7;

    static final class State {
        long generation = -1;
        String anchor = "";
        int hiddenPixels;
        boolean follow, pageRequested;
        String lastRange = "", lastPage = "";
        long lastSent = -1000;
        final java.util.Map<String, RemoteMediaView.Resource> media = new HashMap<>();

        void clearMedia() {
            media.values().forEach(RemoteMediaView.Resource::clear);
            media.clear();
        }
    }

    private record Row(MeasuredList.Row value, int top, int height, List<FormattedCharSequence> lines,
                       String caption, int bubbleWidth, boolean outgoing) {}

    private final Font font;
    private final State state;
    private final Predicate<String> send;
    private MeasuredList list;
    private String bubbleSides = "";
    private boolean bubbles;
    private UiPresentation.Theme theme = UiPresentation.DEFAULT;
    private boolean reducedMotion;
    private final java.util.Map<String, Long> arriving = new HashMap<>();
    private List<Row> rows = List.of();
    private final java.util.Map<String, RemoteMediaView> media = new HashMap<>();
    private int scroll, totalHeight;
    private Row menu;
    private int menuX, menuY, menuWidth, menuIndex, menuRows, menuStart;

    RemoteMeasuredList(Font font, int x, int y, int width, int height, String title,
                       MeasuredList list, String presentation, State state, Predicate<String> send) {
        super(x, y, width, height, Component.literal(title));
        this.font = font;
        this.state = state;
        this.send = send;
        update(list, presentation);
    }

    void style(UiPresentation.Theme theme, boolean reducedMotion) {
        this.theme = theme;
        this.reducedMotion = reducedMotion;
    }

    void update(MeasuredList value, String presentation) {
        String sides = presentation.startsWith(BUBBLE_PREFIX) ? presentation.substring(BUBBLE_PREFIX.length()) : "";
        boolean nextBubbles = presentation.startsWith(BUBBLE_PREFIX)
                && sides.length() == value.rows().size() && sides.chars().allMatch(c -> c == '0' || c == '1');
        if (value.equals(list) && nextBubbles == bubbles && sides.equals(bubbleSides)) return;
        bubbles = nextBubbles;
        bubbleSides = sides;
        if (state.generation != value.generation()) {
            state.clearMedia();
            media.clear();
            state.generation = value.generation();
            state.anchor = state.lastRange = state.lastPage = "";
            state.hiddenPixels = 0;
            state.follow = value.initiallyFollowTail();
            state.pageRequested = false;
        }
        animateTail(value);
        list = value;
        menu = null;
        totalHeight = 0;
        var measured = new ArrayList<Row>(value.rows().size());
        for (int i = 0; i < value.rows().size(); i++) {
            var row = value.rows().get(i);
            Row placed = bubbles ? measureBubble(row, bubbleSides.charAt(i) == '1') : measurePlain(row, value.estimatedHeight());
            measured.add(placed);
            totalHeight += placed.height();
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
            var prior = state.media.get(row.value().key());
            if (prior != null) prior.update(row.value().media());
            var widget = media.get(row.value().key());
            if (widget != null) widget.update(row.value().media());
            allowed.add(row.value().key());
        }
        retainMedia(allowed);
    }

    private void animateTail(MeasuredList next) {
        if (list == null || list.generation() != next.generation() || !bubbles || !state.follow || reducedMotion) {
            arriving.clear();
            return;
        }
        if (list.rows().isEmpty()) return;
        String oldTail = list.rows().getLast().key();
        int tail = -1;
        for (int i = 0; i < next.rows().size(); i++) {
            if (next.rows().get(i).key().equals(oldTail)) {
                tail = i;
                break;
            }
        }
        if (tail < 0) return;
        long now = System.nanoTime();
        for (int i = tail + 1; i < next.rows().size(); i++) arriving.put(next.rows().get(i).key(), now);
    }

    private Row measurePlain(MeasuredList.Row row, int estimatedHeight) {
        var lines = font.split(Component.literal(row.text()), Math.max(12, width - 18));
        int height = Math.max(estimatedHeight, lines.size() * font.lineHeight + 10 + mediaHeight(row, mediaWidth(row)));
        return new Row(row, totalHeight, height, lines, "", width, false);
    }

    private Row measureBubble(MeasuredList.Row row, boolean outgoing) {
        int lineLimit = Math.max(1, maxBubbleWidth() - 2 * BUBBLE_PADDING);
        int newline = row.text().indexOf('\n');
        String caption = newline < 0 ? "" : font.plainSubstrByWidth(row.text().substring(0, newline), lineLimit);
        String body = newline < 0 ? row.text() : row.text().substring(newline + 1);
        var lines = font.split(Component.literal(body), lineLimit);
        int textWidth = lines.stream().mapToInt(font::width).max().orElse(0);
        int contents = Math.max(textWidth, font.width(caption));
        if (row.media() != null) contents = Math.max(contents, mediaWidth(row));
        int bubbleWidth = Math.clamp(contents + 2 * BUBBLE_PADDING, Math.min(42, maxBubbleWidth()), maxBubbleWidth());
        int height = 13 + lines.size() * font.lineHeight + (caption.isEmpty() ? 0 : font.lineHeight + 1)
                + mediaHeight(row, mediaWidth(row));
        return new Row(row, totalHeight, height, lines, caption, bubbleWidth, outgoing);
    }

    private int maxBubbleWidth() { return Math.min(width - 2 * GUTTER, Math.max(26, width * 68 / 100)); }

    private int mediaWidth(MeasuredList.Row row) {
        int maximum = row.media() != null && row.media().content().format() == MediaView.Format.WAV ? 168 : 236;
        return Math.max(12, Math.min(maximum, bubbles ? maxBubbleWidth() - 2 * BUBBLE_PADDING : width - 14));
    }

    private static int mediaHeight(MeasuredList.Row row, int previewWidth) {
        if (row.media() == null) return 0;
        var ref = row.media().content();
        if (ref.format() == MediaView.Format.WAV) return 34;
        return Math.clamp((int) ((long) previewWidth * ref.height() / ref.width()), 44, 156) + 4;
    }

    private int topPadding() { return bubbles ? Math.max(0, height - totalHeight) : 0; }

    private void retainMedia(java.util.Set<String> visible) {
        media.keySet().retainAll(visible);
        state.media.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey())) return false;
            entry.getValue().clear();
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
        if (menu != null && x >= menuX && x < menuX + menuWidth && y >= menuY && y < menuY + menuRows * MENU_ROW) {
            menuStart = Math.clamp(menuStart + (delta > 0 ? -1 : 1), 0, menu.value().menu().items().size() - menuRows);
            return true;
        }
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
        if (active) state.media.values().forEach(RemoteMediaView.Resource::tick);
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
            openMenu(rowAt(scroll + (int) event.y() - getY() - topPadding()), (int) event.x(), (int) event.y());
            return true;
        }
        if (event.button() != 0) return false;
        if (menu == null) {
            for (var inline : media.values()) if (inline.mouseClicked(event, twice)) return true;
        }
        if (menu != null && event.x() >= menuX && event.x() < menuX + menuWidth && event.y() >= menuY) {
            int index = ((int) event.y() - menuY) / MENU_ROW;
            if (index < menuRows) return select(menuStart + index);
        }
        menu = null;
        return true;
    }

    private void openMenu(Row row, int x, int y) {
        if (row == null || row.value().menu().items().isEmpty() || width < 24 || height < MENU_ROW) return;
        menu = row;
        menuWidth = Math.min(width, Math.max(24, row.value().menu().items().stream()
                .mapToInt(item -> font.width(item.label()) + 10).max().orElse(24)));
        menuX = Math.clamp(x, getX(), getX() + width - menuWidth);
        menuRows = Math.min(row.value().menu().items().size(), height / MENU_ROW);
        menuY = Math.clamp(y, getY(), getY() + height - menuRows * MENU_ROW);
        menuIndex = 0;
        menuStart = 0;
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
                case GLFW_KEY_UP -> moveMenu(-1);
                case GLFW_KEY_DOWN -> moveMenu(1);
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

    private void moveMenu(int direction) {
        menuIndex = Math.floorMod(menuIndex + direction, menu.value().menu().items().size());
        menuStart = Math.clamp(menuStart, Math.max(0, menuIndex - menuRows + 1), menuIndex);
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        int x = getX(), y = getY();
        graphics.enableScissor(x, y, x + width, y + height);
        boolean light = (theme.text() & 255) < 128;
        int textColor = bubbles ? theme.text() : 0xffeeeeff;
        int background = bubbles ? (light ? 0xffe6edf5 : 0xff121e2d) : 0xdd151821;
        graphics.fill(x, y, x + width, y + height, background);
        long now = System.nanoTime();
        if (!arriving.isEmpty()) arriving.values().removeIf(start -> now - start >= 180_000_000L);
        var visibleMedia = new HashSet<String>();
        for (var row : rows) {
            int top = y + topPadding() + row.top() - scroll;
            if (top + row.height() <= y) continue;
            if (top >= y + height) break;
            int textX = x + 7;
            int lineY = top + 5;
            if (bubbles) {
                int bubbleX = row.outgoing() ? x + width - GUTTER - row.bubbleWidth() : x + GUTTER;
                int bubbleColor = row.outgoing() ? (light ? 0xffc9e6f4 : 0xff294c64) : (light ? 0xfff6f9fd : 0xff23364b);
                Long start = reducedMotion ? null : arriving.get(row.value().key());
                if (start != null) {
                    float progress = Math.clamp((now - start) / 180_000_000f, 0, 1);
                    bubbleColor = RemoteMediaView.blend(bubbleColor, background, (1 - progress) * (1 - progress) * .5f);
                }
                fillBubble(graphics, bubbleX, top + 1, row.bubbleWidth(), row.height() - 4, bubbleColor);
                textX = bubbleX + BUBBLE_PADDING;
                if (!row.caption().isEmpty()) {
                    graphics.drawString(font, row.caption(), textX, lineY, theme.muted(), false);
                    lineY += font.lineHeight + 1;
                }
            } else {
                graphics.fill(x + 2, top + row.height() - 1, x + width - 2, top + row.height(), 0xff353947);
            }
            for (var line : row.lines()) {
                if (lineY + font.lineHeight > y && lineY < y + height)
                    graphics.drawString(font, line, textX, lineY, textColor, false);
                lineY += font.lineHeight;
            }
            renderInline(graphics, row, textX, lineY, y, mx, my, delta, visibleMedia);
        }
        retainMedia(visibleMedia);
        if (menu != null) renderMenu(graphics, mx, my);
        graphics.disableScissor();
    }

    private static void fillBubble(GuiGraphics g, int x, int y, int width, int height, int color) {
        g.fill(x + 4, y, x + width - 4, y + 1, color);
        g.fill(x + 2, y + 1, x + width - 2, y + 3, color);
        g.fill(x, y + 3, x + width, y + height - 3, color);
        g.fill(x + 2, y + height - 3, x + width - 2, y + height - 1, color);
        g.fill(x + 4, y + height - 1, x + width - 4, y + height, color);
    }

    private void renderInline(GuiGraphics graphics, Row row, int x, int y, int viewTop, int mx, int my, float delta,
                              java.util.Set<String> visible) {
        int previewWidth = mediaWidth(row.value());
        int previewHeight = mediaHeight(row.value(), previewWidth) - 4;
        if (previewHeight <= 0 || y + previewHeight <= viewTop || y >= viewTop + height || visible.size() >= 3) return;
        String key = row.value().key();
        visible.add(key);
        var inline = media.computeIfAbsent(key, ignored -> {
            var resource = state.media.computeIfAbsent(key, unused -> new RemoteMediaView.Resource());
            return new RemoteMediaView(font, x, y, previewWidth, previewHeight, row.value().media(), resource);
        });
        inline.style(theme, reducedMotion);
        inline.setX(x);
        inline.setY(y);
        inline.render(graphics, mx, my, delta);
    }

    private void renderMenu(GuiGraphics graphics, int mx, int my) {
        var items = menu.value().menu().items();
        for (int offset = 0; offset < menuRows; offset++) {
            int i = menuStart + offset;
            int top = menuY + offset * MENU_ROW;
            boolean hot = i == menuIndex || mx >= menuX && mx < menuX + menuWidth && my >= top && my < top + MENU_ROW;
            graphics.fill(menuX, top, menuX + menuWidth, top + MENU_ROW, hot ? theme.elevated() : theme.panel());
            graphics.drawString(font, font.plainSubstrByWidth(items.get(i).label(), menuWidth - 10),
                    menuX + 5, top + 3, items.get(i).enabled() ? theme.text() : theme.muted(), false);
        }
        if (items.size() > menuRows) {
            int barTop = menuY + menuStart * menuRows * MENU_ROW / items.size();
            int barHeight = Math.max(2, menuRows * menuRows * MENU_ROW / items.size());
            graphics.fill(menuX + menuWidth - 2, barTop, menuX + menuWidth, barTop + barHeight, theme.interactive());
        }
    }

    @Override protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}
