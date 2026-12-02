package dev.expertbridge.api;

import java.util.*;

/** Composable table: native sort buttons, a virtual list and selectable read-only cell rows. */
public final class UiTables {
    public record Column(String key, String title, int width, ActionId sortAction) {
        public Column {
            if (key == null
                    || !key.matches("[a-zA-Z0-9_.-]{1,40}")
                    || title == null
                    || title.length() > 256
                    || width < 24
                    || width > 620) throw new IllegalArgumentException("Invalid table column");
        }
    }

    public record Definition(List<Column> columns, int viewportHeight, int rowHeight) {
        public Definition {
            columns = List.copyOf(columns);
            if (columns.isEmpty()
                    || columns.size() > 12
                    || columns.stream().map(Column::key).distinct().count() != columns.size()
                    || viewportHeight < 18
                    || viewportHeight > 4096
                    || rowHeight < 14
                    || rowHeight > 24
                    || columns.stream().mapToInt(Column::width).sum() + (columns.size() - 1) * 4
                            > 620) throw new IllegalArgumentException("Invalid table layout");
        }

        public int width() {
            return columns.stream().mapToInt(Column::width).sum() + (columns.size() - 1) * 4;
        }
    }

    private UiTables() {}

    public static UiDocument.Node row(
            Definition table, String key, List<String> cells, boolean selected, ActionId select) {
        if (cells.size() != table.columns().size())
            throw new IllegalArgumentException("Table cell count mismatch");
        var children = new ArrayList<UiDocument.Node>();
        for (int i = 0; i < cells.size(); i++) {
            var column = table.columns().get(i);
            children.add(
                    UiNodes.node(key + "." + column.key(), UiDocument.Kind.TEXT)
                            .at(0, 3)
                            .size(column.width(), table.rowHeight() - 4)
                            .text(cells.get(i))
                            .build());
        }
        return UiNodes.node(key, UiDocument.Kind.ROW)
                .size(table.width(), table.rowHeight())
                .text(String.join(" · ", cells))
                .selected(selected)
                .action(select)
                .add(children.toArray(UiDocument.Node[]::new))
                .build();
    }

    public static UiDocument.Node table(
            String key,
            Definition table,
            UiDocument.VirtualPage page,
            List<UiDocument.Node> rows,
            ActionId request,
            String sortedColumn,
            boolean ascending) {
        if (page.rowHeight() != table.rowHeight()
                || sortedColumn != null
                        && table.columns().stream().noneMatch(c -> c.key().equals(sortedColumn)))
            throw new IllegalArgumentException("Table page/sort mismatch");
        var header = UiNodes.node(key + ".header", UiDocument.Kind.ROW).size(table.width(), 18);
        for (var column : table.columns()) {
            String title =
                    column.title()
                            + (column.key().equals(sortedColumn) ? ascending ? " ▲" : " ▼" : "");
            var cell =
                    UiNodes.node(
                                    key + ".sort." + column.key(),
                                    column.sortAction() == null
                                            ? UiDocument.Kind.TEXT
                                            : UiDocument.Kind.BUTTON)
                            .size(column.width(), 18)
                            .text(title);
            if (column.sortAction() != null) cell.action(column.sortAction());
            header.add(cell.build());
        }
        for (var row : rows)
            if (!(row.control() instanceof UiDocument.Selection)
                    || row.children().size() != table.columns().size()
                    || row.bounds().width() != table.width())
                throw new IllegalArgumentException("Table rows must match the declared columns");
        var list =
                new UiDocument.Node(
                        key + ".rows",
                        UiDocument.Kind.LIST,
                        new UiDocument.Bounds(0, 0, table.width(), table.viewportHeight()),
                        "",
                        request,
                        true,
                        rows,
                        page,
                        "");
        return UiNodes.node(key, UiDocument.Kind.COLUMN)
                .size(table.width(), table.viewportHeight() + 22)
                .add(header.build(), list)
                .build();
    }
}
