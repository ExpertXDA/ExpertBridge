package dev.expertbridge.core;
import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class UiWireTest {
    @Test
    void blockSceneRoundTripsAndOnlyVisibleKnownCellsCanOpenArticles() {
        var scene = new UiBlockScene("forge", UiBlockScene.View.NORTH_UP, new UiBlockScene.Footprint(0,1,0,0), List.of(
                new UiBlockScene.Cell(0, -1, 0, .75f, "example:frame", "Рама", true),
                new UiBlockScene.Cell(1, -1, 0, 1, "example:glass", "Стекло", false)));
        var node = UiNodes.node("scene", UiDocument.Kind.BLOCK_SCENE).size(140, 128)
                .blockScene(scene).action(new ActionId("demo:open")).build();
        var template = new ActionId("demo:forge");
        var document = new UiDocument(template, UiBlockScene.SCHEMA, node);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 42, 1, document);
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertEquals(UiBlockScene.SCHEMA, document.minimumSchema());
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, UiBlockScene.SCHEMA - 1));
        assertTrue(UiSupport.actionValue(node, "0,-1,0"));
        assertFalse(UiSupport.actionValue(node, "1,-1,0"));
        assertFalse(UiSupport.actionValue(node, "0,0,0"));
        assertFalse(UiSupport.components(UiDocument.Surface.WINDOW, 48).contains(UiDocument.Kind.BLOCK_SCENE));
    }

    @Test
    void voiceParticipantIsWindowOnlyAndCannotSendAnAction() {
        var control = new UiVoiceParticipant(UUID.randomUUID(), UUID.randomUUID());
        var node = UiNodes.node("voice", UiDocument.Kind.VOICE_PARTICIPANT).size(66, 14)
                .text("Guest").voiceParticipant(control).build();
        var template = new ActionId("demo:voice");
        var doc = new UiDocument(template, 36, node);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 42, 1, doc);
        assertEquals(36, doc.minimumSchema());
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, 35));
        assertThrows(IllegalArgumentException.class, () -> UiSupport.validate(
                new UiDocument(template, 36, node, UiDocument.Surface.HUD)));
        assertThrows(IllegalArgumentException.class, () -> UiNodes.node("voice", UiDocument.Kind.VOICE_PARTICIPANT)
                .size(66, 14).text("Guest").voiceParticipant(control).action(new ActionId("demo:change")).build());
    }

    @Test
    void floatingVideoRequiresSchema35AndPreservesThePlainViewer() {
        var view = new UiLiveVideo(UUID.randomUUID(), null, true);
        var node = UiNodes.node("video", UiDocument.Kind.LIVE_VIDEO).size(72, 40).liveVideo(view).build();
        var template = new ActionId("demo:live_video");
        var doc = new UiDocument(template, 35, node);
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 42, 1, doc);
        assertEquals(35, doc.minimumSchema());
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, 34));
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(template, 34, node));
    }

    @Test
    void liveVideoUsesSchema34WithoutChangingSchema33Controls() {
        var view = new UiLiveVideo(UUID.randomUUID(), UUID.randomUUID());
        var node = UiNodes.node("video", UiDocument.Kind.LIVE_VIDEO).size(72, 40)
                .text("Waiting for video").liveVideo(view).build();
        var template = new ActionId("demo:live_video");
        for (var surface : List.of(UiDocument.Surface.WINDOW, UiDocument.Surface.HUD)) {
            var doc = new UiDocument(template, 34, node, surface);
            var expected = new UiWire.Snapshot(UUID.randomUUID(), 42, 1, doc);
            assertEquals(expected, UiWire.decode(UiWire.encode(expected)));
            assertThrows(IllegalArgumentException.class, () -> UiWire.encode(expected, 33));
            assertFalse(UiSupport.components(surface, 33).contains(UiDocument.Kind.LIVE_VIDEO));
        }
        assertThrows(IllegalArgumentException.class, () -> new UiDocument(template, 33, node));
        assertThrows(IllegalArgumentException.class, () ->
                UiSupport.validate(new UiDocument(template, 34, node, UiDocument.Surface.PLAYER_INVENTORY)));
    }
 @Test void snapshotRoundTripAndEveryTruncation(){var doc=new UiDocument(new ActionId("demo:window"),UiDocument.SCHEMA,UiDocument.Node.leaf("label",UiDocument.Kind.TEXT,new UiDocument.Bounds(2,4,90,20),"Привет / Hello"));var snapshot=new UiWire.Snapshot(UUID.randomUUID(),42,1,doc);byte[] bytes=UiWire.encode(snapshot);assertEquals(snapshot,UiWire.decode(bytes));for(int i=0;i<bytes.length;i++){byte[] cut=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->UiWire.decode(cut));}assertThrows(IllegalArgumentException.class,()->UiWire.decode(Arrays.copyOf(bytes,bytes.length+1)));assertThrows(IllegalArgumentException.class,()->UiWire.decode(new byte[UiWire.MAX_BYTES+1]));}
}
