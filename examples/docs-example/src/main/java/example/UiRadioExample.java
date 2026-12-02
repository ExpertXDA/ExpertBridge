package example;

import dev.expertbridge.api.*;

import java.util.List;

/** The owner authorizes a value and publishes a new confirmed Choice; selection is never client-owned. */
public final class UiRadioExample {
    private UiRadioExample() {}

    public static UiDocument document() {
        var options =
                List.of(
                        new UiDocument.Option("normal", "Normal", true),
                        new UiDocument.Option("unavailable", "Unavailable", false),
                        new UiDocument.Option("careful", "Careful", true));
        var radio =
                UiNodes.node("mode", UiDocument.Kind.RADIO)
                        .size(240, 70)
                        .text("Mode")
                        .choices(options, "normal")
                        .action(new ActionId("myplugin:mode"))
                        .build();
        return new UiDocument(new ActionId("myplugin:radio"), UiDocument.SCHEMA, radio);
    }
}
