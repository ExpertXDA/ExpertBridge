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
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

import static org.lwjgl.glfw.GLFW.*;

final class RemoteMeasuredList extends AbstractWidget {
    private static final int MENU_ROW = 15;
    private static final int MAX_VISIBLE_MEDIA = 3;
    static final String BUBBLE_PREFIX = "bridge.measured/bubbles/1:";
    private static final int GUTTER = 6;
    private static final int BUBBLE_PADDING = 7;

    static final class State {
        long generation = -1;
        String anchor = "";
        int hiddenPixels;
        boolean follow, pageRequested;
        MeasuredList.Visible lastRange;
        String lastPage = "";
        long lastSent = -1000;
        final java.util.Map<String, RemoteMediaView.Resource> media = new HashMap<>();

        void clearMedia() {
            media.values().forEach(RemoteMediaView.Resource::clear);
            media.clear();
        }

        void hide() {
            clearMedia();
            lastRange = null;
        }
    }

    private record Slot(MediaView view, int x, int y, int width, int height) {}

    private record Row(MeasuredList.Row value, int top, int height, List<FormattedCharSequence> lines, List<Slot> slots,
                       String caption, int bubbleWidth, boolean outgoing) {}

    private final Font baseFont;
    private Font font;
    private String selectedFont = "";
    private long nextFontCheck;
    private String currentPresentation;
    private final State state;
    private final Predicate<String> send;
    private final RemoteUiScreen.Rect viewport;
    private MeasuredList list;
    private String bubbleSides = "";
    private boolean bubbles;
    private UiPresentation.Theme theme = UiPresentation.DEFAULT;
    private boolean reducedMotion;
    private final java.util.Map<String, Long> arriving = new HashMap<>();
    private List<Row> rows = List.of();
    private final java.util.Map<String, RemoteMediaView> media = new HashMap<>();
    private final List<String> visibleMedia = new ArrayList<>(MAX_VISIBLE_MEDIA);
    private int scroll, totalHeight;
    private Row menu;
    private int menuX, menuY, menuWidth, menuIndex, menuRows, menuStart;

    RemoteMeasuredList(Font font, int x, int y, int width, int height, String title,
                       MeasuredList list, String presentation, RemoteUiScreen.Rect viewport,
                       State state, Predicate<String> send) {
        super(x, y, width, height, Component.literal(title));
        this.baseFont = font;
        this.font = font;
        this.state = state;
        this.send = send;
        this.viewport = viewport;
        update(list, presentation);
    }

    boolean menuOpen() { return menu != null; }

    void dismissOutside(double x, double y) {
        if (!viewport.contains(x, y)) menu = null;
    }

    @Override public void setFocused(boolean focused) {
        super.setFocused(focused);
        if (!focused) menu = null;
    }

    private UiPresentation.Appearance appearance;

    void style(UiPresentation.Theme theme, boolean reducedMotion) {
        style(theme, reducedMotion, null);
    }

    void style(UiPresentation.Theme theme, boolean reducedMotion, UiPresentation.Appearance appearance) {
        this.theme = theme;
        this.reducedMotion = reducedMotion;
        this.appearance = appearance;
    }

    void update(MeasuredList value, String presentation) {
        currentPresentation = presentation;
        String sides = presentation.startsWith(BUBBLE_PREFIX) ? presentation.substring(BUBBLE_PREFIX.length()) : "";
        boolean nextBubbles = presentation.startsWith(BUBBLE_PREFIX)
                && sides.length() == value.rows().size() && sides.chars().allMatch(c -> c == '0' || c == '1');
        boolean fontChanged = applyFont(value);
        if (!fontChanged && value.equals(list) && nextBubbles == bubbles && sides.equals(bubbleSides)) return;
        bubbles = nextBubbles;
        bubbleSides = sides;
        if (state.generation != value.generation()) {
            state.clearMedia();
            media.clear();
            state.generation = value.generation();
            state.anchor = state.lastPage = "";
            state.lastRange = null;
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
        for (var row : rows) for (var slot : row.slots()) {
            String key = slotKey(row, slot);
            var prior = state.media.get(key);
            if (prior != null) prior.update(slot.view());
            var widget = media.get(key);
            if (widget != null) widget.update(slot.view());
            allowed.add(key);
        }
        retainMedia(allowed);
    }

    private boolean applyFont(MeasuredList value) {
        String requested = value.textLayout() == null ? "" : value.textLayout().font();
        String available = RemoteUiAppearance.available(requested) ? requested : "";
        if (available.equals(selectedFont)) return false;
        selectedFont = available;
        font = RemoteUiAppearance.font(baseFont, selectedFont);
        return true;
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
        var lines = font.split(marked(row.text()), Math.max(12, width - 18));
        var slots = measureMedia(row, mediaWidth(row));
        int height = Math.max(estimatedHeight, lines.size() * lineHeight() + 10 + mediaHeight(slots));
        return new Row(row, totalHeight, height, lines, slots, "", width, false);
    }

    private Row measureBubble(MeasuredList.Row row, boolean outgoing) {
        int lineLimit = Math.max(1, maxBubbleWidth() - 2 * BUBBLE_PADDING);
        int newline = row.text().indexOf('\n');
        String caption = newline < 0 ? "" : font.plainSubstrByWidth(row.text().substring(0, newline), lineLimit);
        String body = newline < 0 ? row.text() : row.text().substring(newline + 1);
        var lines = font.split(marked(body), lineLimit);
        int textWidth = lines.stream().mapToInt(font::width).max().orElse(0);
        int contents = Math.max(textWidth, font.width(caption));
        if (row.media() != null) contents = Math.max(contents, mediaWidth(row));
        int bubbleWidth = Math.clamp(contents + 2 * BUBBLE_PADDING, Math.min(42, maxBubbleWidth()), maxBubbleWidth());
        var slots = measureMedia(row, mediaWidth(row));
        int height = 13 + 2 * densityPadding() + lines.size() * lineHeight() + (caption.isEmpty() ? 0 : lineHeight() + 1)
                + mediaHeight(slots);
        return new Row(row, totalHeight, height, lines, slots, caption, bubbleWidth, outgoing);
    }

    private int densityPadding() {
        return Math.clamp((list.estimatedHeight() - 32) / 2, -3, 8);
    }

    private int lineHeight() { return list.textLayout() == null ? font.lineHeight : list.textLayout().lineHeight(); }

    private Component marked(String value) {
        var layout = list.textLayout();
        if (layout == null || layout.highlight().isBlank()) return Component.literal(value);
        String target = normalized(layout.highlight());
        if (target.isEmpty()) return Component.literal(value);
        var graphemes = java.text.BreakIterator.getCharacterInstance(java.util.Locale.ROOT);
        graphemes.setText(value);
        var haystack = new StringBuilder();
        int[] starts = new int[value.length() * 2 + 16], ends = new int[starts.length];
        for (int start = graphemes.first(), end = graphemes.next(); end != java.text.BreakIterator.DONE;
             start = end, end = graphemes.next()) {
            String part = normalized(value.substring(start, end));
            int offset = haystack.length();
            haystack.append(part);
            if (haystack.length() > starts.length) {
                starts = java.util.Arrays.copyOf(starts, haystack.length() * 2);
                ends = java.util.Arrays.copyOf(ends, starts.length);
            }
            java.util.Arrays.fill(starts, offset, haystack.length(), start);
            java.util.Arrays.fill(ends, offset, haystack.length(), end);
        }
        var result = Component.empty();
        int written = 0;
        for (int offset = haystack.indexOf(target); offset >= 0; offset = haystack.indexOf(target, offset + target.length())) {
            int start = starts[offset], end = ends[offset + target.length() - 1];
            if (start < written) continue;
            result.append(value.substring(written, start));
            result.append(Component.literal(value.substring(start, end)).withStyle(style -> style.withUnderlined(true)));
            written = end;
        }
        return written == 0 ? Component.literal(value) : result.append(value.substring(written));
    }

    private static String normalized(String value) {
        return java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFKC).toLowerCase(java.util.Locale.ROOT);
    }

    private int maxBubbleWidth() { return Math.min(width - 2 * GUTTER, Math.max(26, width * 68 / 100)); }

    private int mediaWidth(MeasuredList.Row row) {
        int maximum = row.extraMedia().isEmpty() && row.media() != null && row.media().content().format() == MediaView.Format.WAV ? 168 : 236;
        return Math.max(12, Math.min(maximum, bubbles ? maxBubbleWidth() - 2 * BUBBLE_PADDING : width - 14));
    }

    private static List<Slot> measureMedia(MeasuredList.Row row, int width) {
        var views = row.mediaViews();
        var result = new ArrayList<Slot>(views.size());
        int top = 0;
        for (int i = 0; i < views.size(); i++) {
            var first = views.get(i);
            if (width >= 92 && picture(first) && i + 1 < views.size() && picture(views.get(i + 1))) {
                var second = views.get(++i);
                int left = (width - 4) / 2;
                int right = width - 4 - left;
                int h = Math.clamp(Math.max(imageHeight(first, left), imageHeight(second, right)), 44, 110);
                result.add(new Slot(first, 0, top, left, h));
                result.add(new Slot(second, left + 4, top, right, h));
                top += h + 4;
            } else {
                int h = picture(first) ? imageHeight(first, width) : 34;
                result.add(new Slot(first, 0, top, width, h));
                top += h + 4;
            }
        }
        return List.copyOf(result);
    }

    private static boolean picture(MediaView view) {
        return view.content().format() != MediaView.Format.WAV && view.content().format() != MediaView.Format.FILE;
    }

    private static int imageHeight(MediaView view, int width) {
        return Math.clamp((int) ((long) width * view.content().height() / view.content().width()), 44, 156);
    }

    private static int mediaHeight(List<Slot> slots) {
        if (slots.isEmpty()) return 0;
        var last = slots.getLast();
        return last.y() + last.height() + 4;
    }

    private static String slotKey(Row row, Slot slot) { return row.value().key() + '|' + slot.view().content().id(); }

    private int topPadding() { return bubbles ? Math.max(0, height - totalHeight) : 0; }
    private int rowOriginY() { return getY() + topPadding() - scroll; }
    private int viewTop() { return Math.max(viewport.y(), getY()); }
    private int viewBottom() { return Math.min(viewport.bottom(), getY() + height); }
    private int viewLeft() { return Math.max(viewport.x(), getX()); }
    private int viewRight() { return Math.min(viewport.right(), getX() + width); }

    private void retainMedia(Collection<String> visible) {
        media.keySet().retainAll(visible);
        state.media.entrySet().removeIf(entry -> {
            if (visible.contains(entry.getKey())) return false;
            entry.getValue().clear();
            return true;
        });
    }

    private int limit() { return Math.max(0, totalHeight - height); }

    private Row rowAt(int offset) {
        int index = rowIndexAt(offset);
        return index < 0 ? null : rows.get(index);
    }

    private int rowIndexAt(int offset) {
        int first = 0, last = rows.size() - 1;
        while (first <= last) {
            int middle = (first + last) >>> 1;
            var row = rows.get(middle);
            if (offset < row.top()) last = middle - 1;
            else if (offset >= row.top() + row.height()) first = middle + 1;
            else return middle;
        }
        return -1;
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
        int origin = rowOriginY();
        int firstOffset = Math.max(0, viewTop() - origin);
        int endOffset = Math.min(totalHeight, viewBottom() - origin);
        if (!active || viewLeft() >= viewRight() || firstOffset >= endOffset) {
            hide();
            return;
        }
        if (!state.media.isEmpty()) state.media.values().forEach(RemoteMediaView.Resource::tick);
        if (now - state.lastSent < 350) return;
        if (state.pageRequested) {
            boolean before = firstOffset <= 16 && !list.before().isEmpty();
            String cursor = before ? list.before() : endOffset >= totalHeight - 16 ? list.after() : "";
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
        var first = rowAt(firstOffset);
        var last = rowAt(endOffset - 1);
        if (first == null || last == null) return;
        String firstKey = first.value().key(), lastKey = last.value().key();
        int hidden = firstOffset - first.top();
        boolean following = state.follow && endOffset == totalHeight;
        var previous = state.lastRange;
        if (previous != null && previous.first().equals(firstKey) && previous.last().equals(lastKey)
                && previous.offset() == hidden && previous.tailFollow() == following) return;
        var range = new MeasuredList.Visible(list.generation(), firstKey, lastKey, hidden, following);
        if (send.test(range.value())) {
            state.lastRange = range;
            state.lastSent = now;
        }
    }

    void hide() {
        media.clear();
        state.hide();
        menu = null;
    }

    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {
        if (!active || !isMouseOver(event.x(), event.y())) return false;
        if (event.button() == 1) {
            openMenu(rowAt(scroll + (int) event.y() - getY() - topPadding()), (int) event.x(), (int) event.y());
            return true;
        }
        if (event.button() != 0) return false;
        if (menu == null) {
            var clickedRow = rowAt(scroll + (int) event.y() - getY() - topPadding());
            if (clickedRow != null) for (var slot : clickedRow.slots()) {
                var widget = media.get(slotKey(clickedRow, slot));
                if (widget != null && widget.galleryClick(event) && clickedRow.value().menu().items().stream()
                        .anyMatch(MeasuredList::galleryAction)) {
                    var row = clickedRow.value();
                    return send.test(new MeasuredList.OpenMedia(list.generation(), row.key(), slot.view().content().id()).value());
                }
            }
            var images = rows.stream().flatMap(row -> row.slots().stream().map(slot -> media.get(slotKey(row, slot)))).filter(Objects::nonNull)
                    .filter(RemoteMediaView::imageReady).toList();
            for (int i = 0; i < images.size(); i++) {
                if (images.get(i).galleryClick(event) && showImage(images, i)) return true;
            }
            for (var inline : media.values()) if (inline.mouseClicked(event, twice)) return true;
        }
        if (menu != null && event.x() >= menuX && event.x() < menuX + menuWidth && event.y() >= menuY) {
            int index = ((int) event.y() - menuY) / MENU_ROW;
            if (index < menuRows) return select(menuStart + index);
        }
        menu = null;
        return true;
    }

    private boolean showImage(List<RemoteMediaView> images, int index) {
        var image = images.get(index);
        if (!media.containsValue(image) || !image.imageReady()) return false;
        Runnable previous = index == 0 ? null : () -> showImage(images, index - 1);
        Runnable next = index + 1 == images.size() ? null : () -> showImage(images, index + 1);
        return image.openGallery(images.size() == 1 ? null : new ClientImageViewer.Navigation(previous, next, index, images.size()));
    }

    private void openMenu(Row row, int x, int y) {
        menu = null;
        int left = viewLeft(), top = viewTop(), right = viewRight(), bottom = viewBottom();
        int visibleWidth = right - left;
        int visibleHeight = bottom - top;
        if (row == null || row.value().menu().items().isEmpty() || visibleWidth < 24 || visibleHeight < MENU_ROW) return;
        menu = row;
        menuWidth = Math.min(visibleWidth, Math.max(24, row.value().menu().items().stream()
                .mapToInt(item -> font.width(item.label()) + 10).max().orElse(24)));
        menuX = Math.clamp(x, left, right - menuWidth);
        menuRows = Math.min(row.value().menu().items().size(), visibleHeight / MENU_ROW);
        menuY = Math.clamp(y, top, bottom - menuRows * MENU_ROW);
        menuIndex = -1;
        menuStart = 0;
        moveMenu(1);
    }

    private boolean select(int index) {
        if (index < 0) return true;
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
        if (key == GLFW_KEY_MENU || key == GLFW_KEY_F10 && event.modifiers() == GLFW_MOD_SHIFT) {
            int origin = rowOriginY(), first = Math.max(0, viewTop() - origin);
            openMenu(first < viewBottom() - origin ? rowAt(first) : null, viewLeft(), viewTop());
            return menu != null;
        }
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
        var items = menu.value().menu().items();
        int index = menuIndex < 0 && direction < 0 ? 0 : menuIndex;
        for (int i = 0; i < items.size(); i++) {
            index = Math.floorMod(index + direction, items.size());
            if (!items.get(index).enabled()) continue;
            menuIndex = index;
            menuStart = Math.clamp(menuStart, Math.max(0, index - menuRows + 1), index);
            return;
        }
    }

    @Override protected void renderWidget(GuiGraphics graphics, int mx, int my, float delta) {
        int x = getX(), y = getY();
        int left = viewLeft(), right = viewRight(), viewTop = viewTop(), viewBottom = viewBottom();
        if (left >= right || viewTop >= viewBottom) { hide(); return; }
        graphics.enableScissor(left, viewTop, right, viewBottom);
        boolean light = (theme.text() & 255) < 128;
        int textColor = bubbles ? theme.text() : 0xffeeeeff;
        int background = appearance != null ? theme.background() | 0xff000000
                : bubbles ? (light ? 0xffe6edf5 : 0xff121e2d) : 0xdd151821;
        graphics.fill(x, y, x + width, y + height, background);
        long now = System.nanoTime();
        if (list.textLayout() != null && !list.textLayout().font().isEmpty() && now >= nextFontCheck) {
            update(list, currentPresentation);
            nextFontCheck = now + 300_000_000L;
        }
        if (!arriving.isEmpty()) arriving.values().removeIf(start -> now - start >= 180_000_000L);
        visibleMedia.clear();
        int origin = rowOriginY();
        for (int i = rowIndexAt(Math.max(0, viewTop - origin)); i >= 0 && i < rows.size(); i++) {
            var row = rows.get(i);
            int top = origin + row.top();
            if (top >= viewBottom) break;
            int textX = x + 7;
            int lineY = top + 5 + (bubbles ? densityPadding() : 0);
            if (bubbles) {
                int bubbleX = row.outgoing() ? x + width - GUTTER - row.bubbleWidth() : x + GUTTER;
                int bubbleColor = appearance != null ? row.outgoing()
                        ? RemoteMediaView.blend(theme.elevated(), theme.interactive(), .18f) : theme.panel()
                        : row.outgoing() ? (light ? 0xffc9e6f4 : 0xff294c64) : (light ? 0xfff6f9fd : 0xff23364b);
                Long start = reducedMotion ? null : arriving.get(row.value().key());
                if (start != null) {
                    float progress = Math.clamp((now - start) / 180_000_000f, 0, 1);
                    bubbleColor = RemoteMediaView.blend(bubbleColor, background, (1 - progress) * (1 - progress) * .5f);
                }
                if (appearance == null) fillBubble(graphics, bubbleX, top + 1, row.bubbleWidth(), row.height() - 4, bubbleColor);
                else RemoteUiAppearance.rounded(graphics, bubbleX, top + 1, row.bubbleWidth(), row.height() - 4,
                        appearance.bubbleRadius(), bubbleColor);
                textX = bubbleX + BUBBLE_PADDING;
                if (!row.caption().isEmpty()) {
                    graphics.drawString(font, row.caption(), textX, lineY, theme.muted(), false);
                    lineY += lineHeight() + 1;
                }
            } else {
                graphics.fill(x + 2, top + row.height() - 1, x + width - 2, top + row.height(), 0xff353947);
            }
            for (var line : row.lines()) {
                if (lineY + lineHeight() > viewTop && lineY < viewBottom)
                    graphics.drawString(font, line, textX, lineY, textColor, false);
                lineY += lineHeight();
            }
            if (active) for (var slot : row.slots())
                renderInline(graphics, row, slot, textX + slot.x(), lineY + slot.y(), viewTop, viewBottom, mx, my, delta);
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

    private void renderInline(GuiGraphics graphics, Row row, Slot slot, int x, int y, int viewTop, int viewBottom,
                              int mx, int my, float delta) {
        int previewWidth = slot.width(), previewHeight = slot.height();
        if (y + previewHeight <= viewTop || y >= viewBottom || x >= viewRight() || x + previewWidth <= viewLeft()
                || visibleMedia.size() >= MAX_VISIBLE_MEDIA) return;
        String key = slotKey(row, slot);
        visibleMedia.add(key);
        var inline = media.get(key);
        if (inline == null || inline.getWidth() != previewWidth || inline.getHeight() != previewHeight) {
            var resource = state.media.computeIfAbsent(key, ignored -> new RemoteMediaView.Resource());
            inline = new RemoteMediaView(font, x, y, previewWidth, previewHeight, slot.view(), resource);
            media.put(key, inline);
        }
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
