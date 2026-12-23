package dev.expertbridge.core;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class CreativeWireTest {
    private final UUID ticket = UUID.randomUUID();

    @Test void catalogAndGrantRoundTrip() {
        for (var frame : List.of(
                new CreativeWire.Request(ticket), new CreativeWire.Start(ticket, 3),
                new CreativeWire.Page(ticket, 1, "Блоки и станции", "minecraft:crafting_table",
                        List.of(new CreativeWire.Row(15, "{\"id\":\"minecraft:crafting_table\"}"))),
                new CreativeWire.Done(ticket), new CreativeWire.Current(ticket), new CreativeWire.Grant(ticket, 15, 2),
                new CreativeWire.Issued(ticket, 2, "{\"id\":\"minecraft:crafting_table\"}"))) {
            assertEquals(frame, CreativeWire.decode(CreativeWire.encode(frame)));
        }
    }

    @Test void rejectsTrailingPayloadAndOutOfBoundsGrant() {
        var grant = CreativeWire.encode(new CreativeWire.Grant(ticket, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> CreativeWire.decode(Arrays.copyOf(grant, grant.length + 1)));
        assertThrows(IllegalArgumentException.class, () -> CreativeWire.decode(
                CreativeWire.encode(new CreativeWire.Grant(ticket, CreativeWire.MAX_ENTRIES, 1))));
    }

    @Test void entryIconsCanReferencePreviewsOnLaterPages() {
        var page = new CreativeWire.Page(ticket, 2, "Активируемые предметы", CreativeWire.entryIcon(315), List.of());
        var decoded = (CreativeWire.Page) CreativeWire.decode(CreativeWire.encode(page));
        assertEquals(315, CreativeWire.iconEntry(decoded.icon()));
        assertEquals(-1, CreativeWire.iconEntry("minecraft:brewing_stand"));
        assertThrows(IllegalArgumentException.class, () -> CreativeWire.entryIcon(CreativeWire.MAX_ENTRIES));
    }
}
