package dev.expertbridge.client;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Visuals;
import dev.expertbridge.api.WorldVisuals.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class WorldProgramRuntimeTest {
    @Test
    void displayIdsStayStableAcrossSkippedEmittersAndPaletteChanges() {
        UUID instance = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var programId = new ActionId("test:display_ids");
        var origin = Point.fixed(0, 0, 0);
        var off = Expr.constant(0);
        var on = Expr.constant(1);
        var program = new Program(programId, List.of(),
                List.of(new DisplayTemplate(DisplayKind.BLOCK, new byte[]{1}),
                        new DisplayTemplate(DisplayKind.ITEM, new byte[]{1})),
                List.of(new ParticleEmitter(3, 5, off, off, origin, null, null, null),
                        new DisplayEmitter(2, on, off, origin, Pose.identity(), 3),
                        new LineEmitter(1, on, Expr.parameter(0), origin, Point.fixed(0, 1, 0), on, 0, 2)));
        var block = new NativeWorldPackets.Template(DisplayKind.BLOCK, null, 1, null, null, null);
        var item = new NativeWorldPackets.Template(DisplayKind.ITEM, null, 1, null, null, null);
        var compiled = new WorldProgramRuntime.Compiled(program, List.of(), List.of(block, item), 3, 0);
        var anchor = new VisualPose(Vec3.ZERO, new Quaternionf(), new Vector3f(1));
        var ids = new UUID[compiled.displayCost()];

        var first = WorldProgramRuntime.expand(compiled, state(instance, programId, 0), 0, 10, anchor, Map.of(), ids);
        assertEquals(List.of(id(instance, 1, 0), id(instance, 1, 1), id(instance, 2, 0)),
                first.displays().stream().map(WorldProgramRuntime.Draw::id).toList());
        var line = first.displays().getLast();
        assertSame(block, line.template());
        assertEquals(new Vec3(0, 0.5, 0), line.position());

        var second = WorldProgramRuntime.expand(compiled, state(instance, programId, 1), 0.1, 12, anchor,
                Map.of(0, 10L, 1, 10L, 2, 10L), ids);
        assertEquals(1, second.displays().size());
        assertSame(line.id(), second.displays().getFirst().id());
        assertSame(item, second.displays().getFirst().template());
    }

    private static State state(UUID instance, ActionId program, double palette) {
        return new State(instance, 1, program, "minecraft:overworld", new Visuals.Vec(0, 0, 0),
                Visuals.Rotation.IDENTITY, 0, 1, Clock.SERVER_TICKS, 0, List.of(palette), 1_000);
    }

    private static UUID id(UUID instance, int emitter, int point) {
        return UUID.nameUUIDFromBytes((instance + "/" + emitter + "/" + point).getBytes(StandardCharsets.UTF_8));
    }
}
