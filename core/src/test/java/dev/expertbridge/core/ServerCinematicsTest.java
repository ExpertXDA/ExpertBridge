package dev.expertbridge.core;

import dev.expertbridge.api.Cinematics;
import dev.expertbridge.api.Visuals;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ServerCinematicsTest {
    private static final String WORLD = "minecraft:overworld";
    private static final Cinematics.Caption TITLE = new Cinematics.Caption(0, 4, "Arrival",
            0xffffff, 25, Cinematics.Transition.SLIDE_UP);

    @Test
    void allNativeCueTypesRoundTripAndTruncationsFail() {
        var packet = new CinematicWire.Start(2, UUID.randomUUID(), 100, WORLD, 20, true, List.of(
                TITLE,
                new Cinematics.Audio(3, 10, "example:arrival", Cinematics.Channel.MUSIC, .5f, 1, true),
                new Cinematics.Screen(0, 10, 0x11223344, 0x44112233, Cinematics.Transition.FADE),
                new Cinematics.Environment(2, 10, 0, 0xff2288aa, Cinematics.Transition.CUT),
                new Cinematics.Particles(2, 8, new Visuals.Vec(1, 2, 3), Cinematics.ParticleShape.SPIRAL,
                        0xff2244, 4, 2, 1, 8, 2)));
        var bytes = CinematicWire.encode(packet);
        assertEquals(packet, CinematicWire.decode(bytes));
        var outer = (Wire.CinematicData) Wire.decode(Wire.encode(new Wire.CinematicData(bytes)));
        assertArrayEquals(bytes, outer.payload());
        for (int i = 0; i < bytes.length; i++) {
            byte[] truncated = Arrays.copyOf(bytes, i);
            assertThrows(IllegalArgumentException.class, () -> CinematicWire.decode(truncated));
        }
    }

    @Test
    void sharedStartOptionalPreferencesEventsAndEarlyCleanup() {
        var fixture = new Fixture();
        var owner = fixture.service.register("Cinema");
        var first = fixture.viewer(7, true, false);
        var second = fixture.viewer(9, true, false);
        var optedOut = fixture.viewer(11, false, false);
        var audience = Set.of(first, second, optedOut);
        var opened = new ArrayList<Cinematics.View>();
        var closed = new ArrayList<UUID>();
        var events = new ArrayList<Cinematics.Context>();
        var track = new Cinematics.Track(0, 8, view -> {
            opened.add(view);
            return () -> closed.add(view.viewer());
        });
        var program = new Cinematics.Program(WORLD, 12, true, List.of(TITLE), List.of(track),
                List.of(new Cinematics.Event(0, events::add), new Cinematics.Event(10, events::add)));
        var run = owner.play(program, audience, 4);
        fixture.tick(1);
        assertEquals(4, run.startTick());
        assertEquals(4, fixture.start(first).startTick());
        assertEquals(4, fixture.start(second).startTick());
        assertEquals(run.id(), fixture.start(second).id());
        assertFalse(fixture.frames.containsKey(optedOut));
        fixture.tick(4);
        assertEquals(Set.of(first, second), Set.copyOf(opened.stream().map(Cinematics.View::viewer).toList()));
        assertEquals(audience, events.getFirst().audience());
        assertEquals(1, events.size());

        fixture.service.negotiate(first, new CinematicWire.Features(7, Cinematics.VERSION, false, true));
        fixture.tick(5);
        assertEquals(List.of(first), closed);
        assertInstanceOf(CinematicWire.Stop.class, fixture.frames.get(first).getLast());
        fixture.service.negotiate(first, new CinematicWire.Features(7, Cinematics.VERSION, true, true));
        fixture.tick(6);
        assertEquals(2, opened.getLast().elapsedTicks());
        assertTrue(opened.getLast().reducedMotion());
        owner.close();
        run.close();
        fixture.tick(10);
        assertEquals(3, closed.size());
        assertEquals(1, events.size());
        assertFalse(run.active());
    }

    @Test
    void dimensionChangeDetachesViewerAndReplayHasFreshIdentity() {
        var fixture = new Fixture();
        var owner = fixture.service.register("cinema");
        var viewer = fixture.viewer(7, true, false);
        var retired = new ArrayList<UUID>();
        var program = new Cinematics.Program(WORLD, 6, false, List.of(TITLE),
                List.of(new Cinematics.Track(0, 6, view -> () -> retired.add(view.viewer()))), List.of());
        var run = owner.play(program, Set.of(viewer), 2);
        fixture.tick(2);
        fixture.dimensions.put(viewer, "minecraft:the_nether");
        fixture.tick(3);
        assertEquals(List.of(viewer), retired);
        assertInstanceOf(CinematicWire.Stop.class, fixture.frames.get(viewer).getLast());
        fixture.dimensions.put(viewer, WORLD);
        fixture.tick(8);
        assertFalse(run.active());
        var replay = owner.play(program, Set.of(viewer), 2);
        assertNotEquals(run.id(), replay.id());
        fixture.tick(10);
        fixture.tick(16);
        assertEquals(List.of(viewer, viewer), retired);
        assertFalse(replay.active());
    }

    private static final class Fixture {
        final Map<UUID, String> dimensions = new HashMap<>();
        final Map<UUID, List<CinematicWire.Message>> frames = new HashMap<>();
        long tick;
        final ServerCinematics service = new ServerCinematics(dimensions::containsKey, (viewer, bytes) -> {
            var data = (Wire.CinematicData) Wire.decode(bytes);
            frames.computeIfAbsent(viewer, ignored -> new ArrayList<>()).add(CinematicWire.decode(data.payload()));
        }, () -> tick, failure -> fail(failure));

        Fixture() { service.dimensions(dimensions::get); }

        UUID viewer(long epoch, boolean optional, boolean reducedMotion) {
            UUID id = UUID.randomUUID();
            dimensions.put(id, WORLD);
            service.negotiate(id, new CinematicWire.Features(epoch, Cinematics.VERSION, optional, reducedMotion));
            return id;
        }

        void tick(long tick) {
            this.tick = tick;
            service.tick();
        }

        CinematicWire.Start start(UUID viewer) {
            return (CinematicWire.Start) frames.get(viewer).getFirst();
        }
    }
}
