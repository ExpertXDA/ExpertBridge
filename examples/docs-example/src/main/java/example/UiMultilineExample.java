package example;

import dev.expertbridge.api.*;

/** A native bounded multiline field; all accepted text is still validated by its server owner. */
public final class UiMultilineExample {
    private UiMultilineExample() {}

    public static UiDocument document() {
        var field =
                UiNodes.node("notes", UiDocument.Kind.MULTILINE)
                        .size(270, 70)
                        .text("First line\nSecond line")
                        .tooltip("Enter: new line; Tab: next control")
                        .action(new ActionId("myplugin:notes"))
                        .build();
        return new UiDocument(new ActionId("myplugin:notes"), UiDocument.SCHEMA, field);
    }
}
