package dev.expertbridge.core;

import dev.expertbridge.api.UiDocument;

/** Shared bounded geometry for a loaded page, independent of client widgets or the data provider. */
public final class UiListWindow {
    public record View(
            int offset, int limit, int first, int last, int requestedStart, boolean loaded) {}

    private UiListWindow() {}

    public static int contentHeight(UiDocument.VirtualPage page) {
        return page.total() == 0 ? 0 : page.total() * (page.rowHeight() + 4) - 4;
    }

    public static View visible(UiDocument.VirtualPage page, int height, int offset) {
        if (height < 1) throw new IllegalArgumentException("Viewport must be positive");
        int limit = Math.max(0, contentHeight(page) - height);
        offset = Math.clamp(offset, 0, limit);
        if (page.total() == 0) return new View(0, 0, 0, -1, 0, true);
        int stride = page.rowHeight() + 4,
                first = offset / stride,
                last = Math.min(page.total() - 1, (offset + height - 1) / stride);
        int start =
                Math.clamp(
                        first - Math.max(1, page.pageSize() / 4),
                        0,
                        Math.max(0, page.total() - page.pageSize()));
        return new View(
                offset,
                limit,
                first,
                last,
                start,
                first >= page.start() && last < page.start() + page.count());
    }
}
