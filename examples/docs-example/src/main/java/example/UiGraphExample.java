package example;

import dev.expertbridge.api.*;

import java.util.List;

/** Compiles against the public SDK; the consumer registers and validates the select/move actions. */
public final class UiGraphExample {
    private UiGraphExample() {}

    public static UiDocument document() {
        var one =
                UiNodes.node("one", UiDocument.Kind.BUTTON)
                        .at(12, 22)
                        .size(90, 18)
                        .text("First")
                        .action(new ActionId("myplugin:select"))
                        .build();
        var two =
                UiNodes.node("two", UiDocument.Kind.BUTTON)
                        .at(160, 70)
                        .size(90, 18)
                        .text("Second")
                        .action(new ActionId("myplugin:select"))
                        .build();
        var graph =
                UiNodes.node("graph", UiDocument.Kind.GRAPH)
                        .size(280, 136)
                        .text("Diagram")
                        .graph(List.of(new UiDocument.Link("one", "two")), true)
                        .action(new ActionId("myplugin:move"))
                        .add(one, two)
                        .build();
        return new UiDocument(new ActionId("myplugin:diagram"), UiDocument.SCHEMA, graph);
    }
}
