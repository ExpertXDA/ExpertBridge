package dev.expertbridge.api;

import dev.expertbridge.api.WorkbenchActions.Button;
import dev.expertbridge.api.WorkbenchActions.Click;
import dev.expertbridge.api.WorkbenchActions.Menu;
import dev.expertbridge.api.WorkbenchActions.Offer;
import dev.expertbridge.api.WorkbenchActions.Provider;
import dev.expertbridge.api.WorkbenchActions.Query;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static dev.expertbridge.api.WorkbenchActions.decode;
import static dev.expertbridge.api.WorkbenchActions.encode;
import static org.junit.jupiter.api.Assertions.*;

class WorkbenchActionsTest {
    private static Provider<String> provider(String namespace, Menu menu) {
        return new Provider<>(namespace, (viewer, bytes) -> menu.accept((Offer) decode(bytes)));
    }

    @Test void boundedStrictWire() {
        var id = UUID.randomUUID();
        var query = new Query(id);
        assertEquals(18, encode(query).length);
        assertEquals(query, decode(encode(query)));
        var buttons = new ArrayList<Button>();
        for (int i = 0; i < WorkbenchActions.MAX_ACTIONS; i++)
            buttons.add(new Button("x".repeat(31) + i, "🌕".repeat(24)));
        var offer = new Offer(id, "a".repeat(32), id, buttons);
        byte[] wire = encode(offer);
        assertTrue(wire.length <= WorkbenchActions.MAX_BYTES);
        assertEquals(offer, decode(wire));
        assertThrows(IllegalArgumentException.class, () -> decode(Arrays.copyOf(wire, wire.length - 1)));
        assertThrows(IllegalArgumentException.class, () -> decode(Arrays.copyOf(wire, wire.length + 1)));
        assertThrows(IllegalArgumentException.class, () -> decode(new byte[WorkbenchActions.MAX_BYTES + 1]));
        wire[19] = (byte) 0xff;
        assertThrows(IllegalArgumentException.class, () -> decode(wire));
        wire[0]++;
        assertThrows(IllegalArgumentException.class, () -> decode(wire));
        for (String invalid : List.of("", "\n", "§cTest", "X\u202eY", "x".repeat(25)))
            assertThrows(IllegalArgumentException.class, () -> new Button("a", invalid));
        assertThrows(IllegalArgumentException.class, () -> new Button("/run", "OK"));
        assertThrows(IllegalArgumentException.class, () -> new Offer(id, "a", id, List.of(buttons.getFirst(), buttons.getFirst())));
    }

    @Test void pluginsWithIdenticalLocalIdsAndLabelsRemainIndependent() {
        var menu = new Menu();
        var one = provider("one", menu);
        var two = provider("two", menu);
        var hits = new ArrayList<String>();
        var first = one.register("same", "Show", user -> true, user -> hits.add("one"));
        two.register("same", "Show", user -> true, user -> hits.add("two"));
        byte[] query = encode(menu.query());
        two.receive("viewer", query);
        one.receive("viewer", query);
        assertEquals(2, menu.choices().size());
        byte[] click = encode(menu.choices().getFirst().click());
        two.receive("viewer", click);
        one.receive("viewer", click);
        one.receive("viewer", click);
        assertEquals(List.of("one"), hits);
        first.close();
        first.close();
        assertEquals(1, menu.choices().size());
        assertEquals("two", menu.choices().getFirst().click().namespace());
        two.close();
        assertTrue(menu.choices().isEmpty());
    }

    @Test void forgedStaleOrUnauthorizedClicksCannotExecute() {
        var menu = new Menu();
        var api = provider("alpha", menu);
        var allowed = new AtomicBoolean(true);
        var hits = new AtomicInteger();
        api.register("tools", "Tools", viewer -> allowed.get(), viewer -> hits.incrementAndGet());
        api.register("hidden", "Other", viewer -> false, viewer -> fail("Invisible action"));
        api.receive("viewer", encode(menu.query()));
        Click click = menu.choices().getFirst().click();
        api.receive("other", encode(click));
        api.receive("viewer", encode(new Click(click.screen(), "alpha", click.ticket(), "hidden")));
        api.receive("viewer", encode(new Click(UUID.randomUUID(), "alpha", click.ticket(), "tools")));
        api.receive("viewer", encode(new Click(click.screen(), "alpha", UUID.randomUUID(), "tools")));
        api.receive("viewer", new byte[1234]);
        allowed.set(false);
        api.receive("viewer", encode(click));
        assertTrue(menu.choices().isEmpty());
        allowed.set(true);
        api.refresh("viewer");
        var fresh = menu.choices().getFirst().click();
        api.forget("viewer");
        api.receive("viewer", encode(fresh));
        assertEquals(0, hits.get());
    }

    @Test void oldScreensAndExcessNamespacesCannotLeakIntoOtherViews() {
        var menu = new Menu();
        var stale = new Menu();
        var buttons = List.of(new Button("edit", "Edit"));
        menu.accept(new Offer(stale.query().screen(), "plugin", UUID.randomUUID(), buttons));
        assertTrue(menu.choices().isEmpty());
        for (int i = 0; i < WorkbenchActions.MAX_PROVIDERS + 1; i++)
            menu.accept(new Offer(menu.query().screen(), "p" + i, UUID.randomUUID(), buttons));
        assertEquals(WorkbenchActions.MAX_PROVIDERS, menu.choices().size());
        menu.accept(new Offer(menu.query().screen(), "p0", UUID.randomUUID(), List.of()));
        assertEquals(WorkbenchActions.MAX_PROVIDERS - 1, menu.choices().size());
    }
}
