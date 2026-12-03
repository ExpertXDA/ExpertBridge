package dev.expertbridge.core;

import dev.expertbridge.api.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

final class LocalDraftTest {
    private static UiDocument document(String scope) {
        var editor = UiNodes.node("draft", UiDocument.Kind.LOCAL_DRAFT)
                .action(new ActionId("chat:send"))
                .draft(new UiDraft(scope, 20, 10, true, "origin", List.of("media")))
                .build();
        return new UiDocument(new ActionId("chat:conversation"), 33, editor);
    }

    @Test void rejectsOldSchemasAndRoundTripsOnlyTheControlMetadata() {
        var doc = document("town");
        var snapshot = new UiWire.Snapshot(UUID.randomUUID(), 7, 1, doc);
        assertEquals(33, doc.minimumSchema());
        assertThrows(IllegalArgumentException.class, () -> UiWire.encode(snapshot, 32));
        assertEquals(snapshot, UiWire.decode(UiWire.encode(snapshot)));
        assertFalse(UiSupport.actionValue(doc.root(), "an ordinary edit"));
        assertFalse(UiSupport.actionValue(doc.root(), "S:" + "🍎".repeat(6)));
        assertTrue(UiSupport.actionValue(doc.root(), "S:🍎"));
    }

    @Test void routesOnlyExplicitSubmitAndReturnsTheSameReceiptOnRetry() {
        UUID player = UUID.randomUUID();
        var clock = new AtomicLong();
        var packets = new ArrayList<Wire.Packet>();
        var service = new ServerUis(id -> true, (id, bytes) -> packets.add(Wire.decode(bytes)),
                clock::get, error -> fail(error));
        service.negotiate(player, 7);
        var owner = service.register("chat");
        var events = new ArrayList<Uis.DraftActivity>();
        var submissions = new ArrayList<Uis.DraftSubmit>();
        owner.onAction(event -> fail("Draft used the generic action callback"));
        owner.onDraftActivity(events::add);
        owner.onDraftSubmit(request -> {
            submissions.add(request);
            return Uis.DraftReply.accepted("message-1");
        });
        UUID id = owner.open(player, document("town"));
        service.receive(player, new Wire.UiReady(7, id, 1));
        service.receive(player, new Wire.UiAction(7, id, 1, 0, "draft", "ordinary edit"));
        service.receive(player, new Wire.UiAction(7, id, 1, 1, "draft", "START"));
        service.receive(player, new Wire.UiAction(7, id, 1, 2, "draft", "START"));
        assertEquals(List.of(new Uis.DraftActivity(player, id, "town", Uis.DraftActivityState.START)), events);
        assertTrue(submissions.isEmpty());
        var request = new Wire.UiAction(7, id, 1, 3, "draft", "S:hello");
        service.receive(player, request);
        var reply = assertInstanceOf(Wire.UiResult.class, packets.getLast());
        assertEquals(Uis.DraftReply.accepted("message-1"), reply.draftReply());
        assertEquals(List.of(new Uis.DraftSubmit(player, id, 1, 3, new ActionId("chat:send"),
                "town", "hello", "origin", List.of("media"))), submissions);
        assertEquals(Uis.DraftActivityState.STOP, events.getLast().state());
        service.receive(player, request);
        assertEquals(reply, packets.getLast());
        assertEquals(1, submissions.size());

        service.receive(player, new Wire.UiAction(7, id, 1, 4, "draft", "START"));
        clock.set(5001);
        service.tick();
        assertEquals(Uis.DraftActivityState.STOP, events.getLast().state());
        assertTrue(owner.update(player, id, document("private")));
        service.receive(player, new Wire.UiAction(7, id, 1, 5, "draft", "S:stale"));
        assertEquals(1, submissions.size());
        service.receive(player, new Wire.UiReady(7, id, 2));
        service.receive(player, new Wire.UiAction(7, id, 2, 6, "draft", "START"));
        owner.close();
        assertEquals(new Uis.DraftActivity(player, id, "private", Uis.DraftActivityState.STOP), events.getLast());
    }
}
