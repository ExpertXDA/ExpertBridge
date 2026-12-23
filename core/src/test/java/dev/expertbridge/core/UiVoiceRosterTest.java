package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiHudPlacement;
import dev.expertbridge.api.UiNodes;
import dev.expertbridge.api.UiPresentation;
import dev.expertbridge.api.UiVoiceRoster;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class UiVoiceRosterTest {
    private static UiVoiceRoster roster(int members) {
        return new UiVoiceRoster(UUID.randomUUID(), 3661, UiVoiceRoster.State.DISABLED, UiVoiceRoster.State.ENABLED,
                IntStream.range(0, members).mapToObj(index -> new UiVoiceRoster.Member(
                        new UUID(0, index), "Player" + index, index % 2 == 0, index % 2 == 0)).toList(),
                new UiPresentation(UiPresentation.DEFAULT, false, false, 0, 0));
    }

    @Test
    void retainsTwoColumnRowsAndReservesSpaceForOverflow() {
        for (int count = 1; count <= 8; count++) {
            int rows = Math.ceilDiv(count, 2);
            assertEquals(rows, roster(count).visibleRows(200));
            assertEquals(UiVoiceRoster.HEADER + rows * UiVoiceRoster.ROW_HEIGHT, roster(count).height(200));
        }
        assertEquals(2, roster(12).visibleRows(100));
        assertEquals(94, roster(12).height(100));
        assertEquals("00:59", UiVoiceRoster.formatTime(59));
        assertEquals("59:59", UiVoiceRoster.formatTime(3599));
        assertEquals("01:00:00", UiVoiceRoster.formatTime(3600));
    }

    @Test
    void voiceRosterRoundTripsBothLocalStatesAndMemberActivity() {
        var roster = roster(3);
        int height = roster.height(240);
        var root = UiNodes.node("roster", UiDocument.Kind.PANEL).size(190, height).voiceRoster(roster).build();
        var placement = new UiHudPlacement(UiHudPlacement.Anchor.TOP_LEFT, 25, 190, height, 8);
        var document = new UiDocument(new ActionId("example:roster"), 48, root, UiDocument.Surface.HUD, placement);
        var frame = new UiWire.Snapshot(UUID.randomUUID(), 1, 1, document);
        assertEquals(frame, UiWire.decode(UiWire.encode(frame)));
        assertEquals(48, document.minimumSchema());
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(frame, 47));
    }
}
