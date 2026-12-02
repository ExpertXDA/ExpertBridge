package example;

import dev.expertbridge.api.*;

import java.util.*;

/** Compilable authoring example; register actions and page binding in the consumer plugin. */
public final class UiTableExample {
    private UiTableExample() {}

    public static UiDocument document() {
        var columns =
                new UiTables.Definition(
                        List.of(
                                new UiTables.Column(
                                        "number", "Number", 100, new ActionId("myplugin:sort")),
                                new UiTables.Column("name", "Name", 130, null)),
                        88,
                        18);
        var rows = new ArrayList<UiDocument.Node>();
        for (int i = 0; i < 64; i++)
            rows.add(
                    UiTables.row(
                            columns,
                            "record-" + i,
                            List.of(Integer.toString(i), "Record " + i),
                            false,
                            new ActionId("myplugin:select")));
        var table =
                UiTables.table(
                        "records",
                        columns,
                        new UiDocument.VirtualPage(10000, 0, 64, 18),
                        rows,
                        new ActionId("myplugin:page"),
                        "number",
                        true);
        var root =
                UiNodes.node("root", UiDocument.Kind.PANEL)
                        .at(0, 32)
                        .size(250, 128)
                        .text("Records")
                        .add(table)
                        .build();
        return new UiDocument(new ActionId("myplugin:records"), UiDocument.SCHEMA, root);
    }
}
