package example;

import dev.expertbridge.api.*;

import java.util.List;

/** Confirm selected values from the server; unavailable options remain readable but cannot act. */
public final class UiDropdownExample {
    private UiDropdownExample() {}

    public static UiDocument document() {
        var options =
                List.of(
                        new UiDocument.Option("normal", "Normal", true),
                        new UiDocument.Option("locked", "Unavailable", false),
                        new UiDocument.Option("careful", "Careful", true));
        var choice =
                UiNodes.node("mode", UiDocument.Kind.DROPDOWN)
                        .size(240, 18)
                        .text("Mode")
                        .choices(options, "normal")
                        .action(new ActionId("myplugin:mode"))
                        .build();
        return new UiDocument(new ActionId("myplugin:mode"), UiDocument.SCHEMA, choice);
    }
}
