package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Blueprints;
import dev.expertbridge.api.Subscription;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

import static dev.expertbridge.api.Blueprints.Status.*;
import static org.junit.jupiter.api.Assertions.*;

class ServerBlueprintsTest {
    private static final UUID VIEWER = UUID.randomUUID();
    private static final ActionId ID = new ActionId("demo:tank");
    private static final Blueprints.Offset LOWER = new Blueprints.Offset(1, 0, 0);
    private static final Blueprints.Offset UPPER = new Blueprints.Offset(0, 1, 2);
    private static final Blueprints.Placement EAST = new Blueprints.Placement(
            "minecraft:overworld", 10, 64, 20, Blueprints.Rotation.EAST, OptionalInt.empty());

    @Test
    void rotatingAndFilteringUsesStableCellsAndSendsOnlyChangedVisibleStatus() {
        var renderer = new Renderer();
        try (var service = new ServerBlueprints(renderer, name -> true, viewer -> "minecraft:overworld");
             var owner = service.owner("Demo")) {
            owner.register(definition(1));
            var view = owner.open(VIEWER, ID, EAST, Map.of(LOWER, MISSING, UPPER, INCORRECT)).orElseThrow();
            var first = renderer.frames.getFirst();
            assertTrue(first.replace());
            var lower = first.displays().stream()
                    .filter(display -> display.position().equals(new Visuals.Vec(10, 64, 21)))
                    .findFirst().orElseThrow();
            assertTrue(view.update(1, Map.of(LOWER, CORRECT)));
            var delta = renderer.frames.getLast();
            assertFalse(delta.replace());
            assertEquals(List.of(lower.id()), delta.displays().stream().map(WorldVisuals.Display::id).toList());
            assertArrayEquals(new byte[]{3}, delta.displays().getFirst().template().metadata());
            assertFalse(view.update(1, Map.of(LOWER, MISSING)));

            var onlyUpper = new Blueprints.Placement(EAST.dimension(), 10, 64, 20,
                    Blueprints.Rotation.EAST, OptionalInt.of(1));
            assertTrue(view.place(2, onlyUpper));
            assertTrue(renderer.frames.getLast().replace());
            assertEquals(List.of(new Visuals.Vec(8, 65, 20)),
                    renderer.frames.getLast().displays().stream().map(WorldVisuals.Display::position).toList());
            assertTrue(view.update(3, Map.of(LOWER, INCORRECT)));
            assertEquals(3, renderer.frames.size());
            assertEquals(4, view.revision());
        }
        assertEquals(1, renderer.cleared.size());
    }

    @Test
    void repaintFailurePreservesRevisionAndWorldChangeClosesTheView() {
        var renderer = new Renderer();
        var dimension = new java.util.concurrent.atomic.AtomicReference<>(EAST.dimension());
        try (var service = new ServerBlueprints(renderer, "Demo"::equals, viewer -> dimension.get());
             var owner = service.owner("Demo")) {
            owner.register(definition(1));
            var view = owner.open(VIEWER, ID, EAST, Map.of(LOWER, MISSING, UPPER, CORRECT)).orElseThrow();
            renderer.accept = false;
            assertFalse(view.update(1, Map.of(LOWER, CORRECT)));
            assertEquals(1, view.revision());
            renderer.accept = true;
            assertTrue(view.update(1, Map.of(LOWER, CORRECT)));
            dimension.set("minecraft:the_nether");
            service.refresh();
            assertFalse(view.update(2, Map.of(LOWER, MISSING)));
            assertEquals(List.of(renderer.frames.getFirst().scope()), renderer.cleared);
        }
    }

    @Test
    void definitionsAreOwnedAndClosingAnOwnerRetiresItsViews() {
        var renderer = new Renderer();
        try (var service = new ServerBlueprints(renderer, name -> true, viewer -> EAST.dimension());
             var owner = service.owner("Demo");
             var other = service.owner("Other")) {
            owner.register(definition(1));
            assertThrows(IllegalArgumentException.class, () -> owner.register(definition(1)));
            assertThrows(IllegalArgumentException.class, () -> other.register(definition(2)));
            owner.open(VIEWER, ID, EAST, Map.of(LOWER, MISSING, UPPER, MISSING)).orElseThrow();
            service.release("demo");
            assertTrue(service.definitions().isEmpty());
            assertEquals(1, renderer.cleared.size());
            other.register(definition(2));
        }
    }

    @Test
    void formationRevealsLatestStatusAndRotatedPortWithoutChangingViewRevision() {
        var renderer = new Renderer();
        var base = definition(1);
        var port = new Blueprints.Port(UPPER, Blueprints.Face.NORTH, Blueprints.PortKind.OUTPUT);
        var marker = new WorldVisuals.DisplayTemplate(WorldVisuals.DisplayKind.ITEM, new byte[]{8});
        var active = Map.of(MISSING, block(4), INCORRECT, block(5), CORRECT, block(6));
        try (var service = new ServerBlueprints(renderer, name -> true, viewer -> EAST.dimension());
             var owner = service.owner("Demo")) {
            owner.register(new Blueprints.Definition(ID, 1, base.cells(), Set.of(port),
                    base.palette(), Map.of(Blueprints.PortKind.OUTPUT, marker), Map.of("working", active)));
            var view = owner.open(VIEWER, ID, EAST, Map.of(LOWER, MISSING, UPPER, INCORRECT), 10).orElseThrow();
            var first = renderer.frames.getFirst();
            assertEquals(1, first.displays().size());
            assertTrue(view.update(1, Map.of(UPPER, CORRECT)));
            assertEquals(1, renderer.frames.size());
            assertTrue(view.setAppearance(2, Optional.of("working")));
            var repaint = renderer.frames.getLast();
            assertEquals(first.displays().getFirst().id(), repaint.displays().getFirst().id());
            assertArrayEquals(new byte[]{4}, repaint.displays().getFirst().template().metadata());

            renderer.tickMillis = 499;
            service.advanceFormations();
            assertEquals(2, renderer.frames.size());
            renderer.tickMillis = 500;
            renderer.accept = false;
            service.advanceFormations();
            assertEquals(2, renderer.frames.size());
            renderer.accept = true;
            service.advanceFormations();
            var reveal = renderer.frames.getLast();
            assertFalse(reveal.replace());
            assertEquals(repaint.tick() + 1, reveal.tick());
            assertEquals(2, reveal.displays().size());
            assertArrayEquals(new byte[]{6}, reveal.displays().getFirst().template().metadata());
            var arrow = reveal.displays().getLast();
            assertEquals(marker, arrow.template());
            assertEquals(new Visuals.Vec(8.5, 65.5, 20.5), arrow.position());
            assertEquals(270, arrow.yaw());
            assertEquals(3, view.revision());
            assertFalse(view.setAppearance(2, Optional.empty()));
            assertTrue(view.setAppearance(3, Optional.empty()));
            assertEquals(2, renderer.frames.getLast().displays().size());
            assertFalse(renderer.frames.getLast().displays().stream().anyMatch(display -> display.id().equals(arrow.id())));
        }
    }

    private static WorldVisuals.DisplayTemplate block(int marker) {
        return new WorldVisuals.DisplayTemplate(WorldVisuals.DisplayKind.BLOCK, new byte[]{(byte) marker});
    }

    private static Blueprints.Definition definition(long revision) {
        var kind = WorldVisuals.DisplayKind.BLOCK;
        return new Blueprints.Definition(ID, revision, Set.of(LOWER, UPPER), Set.of(),
                Map.of(MISSING, new WorldVisuals.DisplayTemplate(kind, new byte[]{1}),
                        INCORRECT, new WorldVisuals.DisplayTemplate(kind, new byte[]{2}),
                        CORRECT, new WorldVisuals.DisplayTemplate(kind, new byte[]{3})), Map.of());
    }

    private static final class Renderer implements WorldVisuals {
        private final List<Frame> frames = new ArrayList<>();
        private final List<UUID> cleared = new ArrayList<>();
        private boolean accept = true;
        private long tickMillis;

        @Override public boolean ready(UUID viewer) { return true; }
        @Override public long serverTickMillis() { return tickMillis; }
        @Override public boolean submit(UUID viewer, Frame frame) { if (accept) frames.add(frame); return accept; }
        @Override public boolean register(Program program) { throw new UnsupportedOperationException(); }
        @Override public void unregister(ActionId program) { throw new UnsupportedOperationException(); }
        @Override public boolean prepare(UUID viewer, ActionId program) { throw new UnsupportedOperationException(); }
        @Override public boolean ready(UUID viewer, ActionId program) { throw new UnsupportedOperationException(); }
        @Override public boolean state(UUID viewer, State state) { throw new UnsupportedOperationException(); }
        @Override public void stop(UUID viewer, UUID instance) { throw new UnsupportedOperationException(); }
        @Override public void clear(UUID viewer, UUID scope) { cleared.add(scope); }
        @Override public boolean lease(UUID viewer, Collection<UUID> scopes, int timeoutMillis) { return true; }
        @Override public Subscription onFailure(Consumer<Failure> listener) { throw new UnsupportedOperationException(); }
        @Override public Map<String, Long> diagnostics() { return Map.of(); }
    }
}
