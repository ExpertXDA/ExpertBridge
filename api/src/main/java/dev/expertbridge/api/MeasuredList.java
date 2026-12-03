package dev.expertbridge.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Bounded snapshot of variable-height rows. Providers retain overlap across pages to preserve the viewport. */
public record MeasuredList(long generation, String before, String after, int pageLimit, int estimatedHeight,
                           boolean initiallyFollowTail, List<Row> rows) implements UiDocument.Control {
    public MeasuredList {
        if (generation < 0 || pageLimit < 1 || pageLimit > 80 || estimatedHeight < 10 || estimatedHeight > 128)
            throw new IllegalArgumentException("Invalid measured list limits");
        cursor(before);
        cursor(after);
        rows = List.copyOf(rows);
        if (rows.size() > 80 || rows.stream().map(Row::key).distinct().count() != rows.size())
            throw new IllegalArgumentException("Invalid measured list rows");
    }

    public record Row(String key, long version, String text, ActionMenu menu, MediaView media) {
        public Row(String key, long version, String text, ActionMenu menu) { this(key, version, text, menu, null); }
        public Row {
            UiDocument.requireOpaqueKey(key);
            Objects.requireNonNull(text);
            Objects.requireNonNull(menu);
            if (version < 0 || text.length() > 1024) throw new IllegalArgumentException("Invalid measured row");
        }
    }

    public sealed interface Request permits Page, Visible, Choose {
        long generation();
        String value();

        static Request parse(String value) {
            if (value == null || value.length() > 360) throw new IllegalArgumentException("Invalid list request");
            var parts = value.split("\\|", -1);
            if (parts.length < 2) throw new IllegalArgumentException("Invalid list request");
            long generation = Long.parseLong(parts[1]);
            return switch (parts[0]) {
                case "P" -> {
                    if (parts.length != 5 || !parts[2].equals("B") && !parts[2].equals("A"))
                        throw new IllegalArgumentException("Invalid page request");
                    yield new Page(generation, parts[2].equals("B"), parts[3], Integer.parseInt(parts[4]));
                }
                case "V" -> {
                    if (parts.length != 6 || !parts[5].equals("1") && !parts[5].equals("0"))
                        throw new IllegalArgumentException("Invalid visible range");
                    yield new Visible(generation, parts[2], parts[3], Integer.parseInt(parts[4]), parts[5].equals("1"));
                }
                case "C" -> {
                    if (parts.length != 5) throw new IllegalArgumentException("Invalid menu choice");
                    yield new Choose(generation, parts[2], Long.parseLong(parts[3]), parts[4]);
                }
                default -> throw new IllegalArgumentException("Unknown list request");
            };
        }
    }

    public record Page(long generation, boolean before, String cursor, int limit) implements Request {
        public Page {
            UiDocument.requireOpaqueKey(cursor);
            if (generation < 0 || limit < 1 || limit > 80) throw new IllegalArgumentException("Invalid page request");
        }
        @Override public String value() { return "P|" + generation + "|" + (before ? "B" : "A") + "|" + cursor + "|" + limit; }
    }

    public record Visible(long generation, String first, String last, int offset, boolean tailFollow) implements Request {
        public Visible {
            UiDocument.requireOpaqueKey(first);
            UiDocument.requireOpaqueKey(last);
            if (generation < 0 || offset < 0 || offset > 8192) throw new IllegalArgumentException("Invalid list anchor");
        }
        @Override public String value() { return "V|" + generation + "|" + first + "|" + last + "|" + offset + "|" + (tailFollow ? "1" : "0"); }
    }

    public record Choose(long generation, String row, long version, String item) implements Request {
        public Choose {
            UiDocument.requireOpaqueKey(row);
            UiDocument.requireOpaqueKey(item);
            if (generation < 0 || version < 0) throw new IllegalArgumentException("Invalid menu request");
        }
        @Override public String value() { return "C|" + generation + "|" + row + "|" + version + "|" + item; }
    }

    public boolean accepts(Request request) {
        if (request.generation() != generation) return false;
        return switch (request) {
            case Page p -> p.limit() <= pageLimit && p.cursor().equals(p.before() ? before : after);
            case Visible v -> {
                int firstIndex = index(v.first());
                yield firstIndex >= 0 && index(v.last()) >= firstIndex;
            }
            case Choose c -> menuAction(c).isPresent();
        };
    }

    public Optional<ActionId> menuAction(Choose choice) {
        int index = index(choice.row());
        if (choice.generation() != generation || index < 0 || rows.get(index).version() != choice.version())
            return Optional.empty();
        return rows.get(index).menu().items().stream().filter(item -> item.key().equals(choice.item())
                && item.enabled() && !item.localCopy()).map(ActionMenu.Item::action).findFirst();
    }

    private int index(String key) {
        for (int i = 0; i < rows.size(); i++) if (rows.get(i).key().equals(key)) return i;
        return -1;
    }

    private static void cursor(String value) {
        Objects.requireNonNull(value);
        if (!value.isEmpty()) UiDocument.requireOpaqueKey(value);
    }
}
