package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.WorldVisuals.DisplayEmitter;
import dev.expertbridge.api.WorldVisuals.DisplayKind;
import dev.expertbridge.api.WorldVisuals.DisplayTemplate;
import dev.expertbridge.api.WorldVisuals.Expr;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NetworkProgramsTest {
    @Test
    void cargoFollowsBothLegsAndWaitsAtTheEnd() {
        var program = NetworkPrograms.cargo(new ActionId("test:cargo"),
                List.of(new DisplayTemplate(DisplayKind.ITEM, new byte[]{1})));
        var path = ((DisplayEmitter) program.emitters().getFirst()).position();
        var parameters = List.of(0d, 2d, 1d, 0d, 3d, 3d, 0d, 0d, 3d, 4d, 0d, 0d, -4d);

        assertEquals(2, at(path.x(), parameters, .5), 1e-8);
        assertEquals(0, at(path.z(), parameters, .5), 1e-8);
        assertEquals(3, at(path.x(), parameters, 2), 1e-8);
        assertEquals(-2, at(path.z(), parameters, 2), 1e-8);
        assertEquals(-4, at(path.z(), parameters, 20), 1e-8);
    }

    @Test
    void cargoDwellsAtEachWaypointAndThenContinuesAtTheSameSpeed() {
        var program = NetworkPrograms.cargo(new ActionId("test:cargo"),
                List.of(new DisplayTemplate(DisplayKind.ITEM, new byte[]{1})));
        var path = ((DisplayEmitter) program.emitters().getFirst()).position();
        var parameters = new ArrayList<>(List.of(0d, 2d, 0d,
                0d, 2d, 2d, 0d, 0d, 2d, 2d, 0d, 0d, 2d, 4d, 3d, -3d, 0d, 0d));
        while (parameters.size() < NetworkPrograms.CARGO_DWELL_OFFSET) parameters.add(0d);
        parameters.addAll(List.of(0d, 1.5d, 2.5d));

        assertEquals(2, at(path.x(), parameters, 2), 1e-8);
        assertEquals(0, at(path.z(), parameters, 2), 1e-8);
        assertEquals(1, at(path.z(), parameters, 3), 1e-8);
        assertEquals(2, at(path.x(), parameters, 4), 1e-8);
        assertEquals(2, at(path.z(), parameters, 4), 1e-8);
        assertEquals(1, at(path.x(), parameters, 5), 1e-8);
        assertEquals(2, at(path.z(), parameters, 5), 1e-8);
    }

    @Test
    void changingDirectionMovesThePulseAlongTheSameEdge() {
        var program = NetworkPrograms.energy(new ActionId("test:energy"),
                List.of(new DisplayTemplate(DisplayKind.BLOCK, new byte[]{1})));
        var pulse = (DisplayEmitter) program.emitters().get(1);
        var forward = List.of(8d, 0d, 0d, 0d, 1d, 1d, 0d, 1d);
        var reverse = List.of(8d, 0d, 0d, 0d, 1d, 1d, 1d, -1d);

        assertEquals(2, at(pulse.position().x(), forward, .25), 1e-8);
        assertEquals(6, at(pulse.position().x(), reverse, .25), 1e-8);
    }

    @Test
    void groupedEdgesKeepIndependentOriginsDirectionsAndVisibility() {
        var program = NetworkPrograms.energyGroup(new ActionId("test:conduits"),
                List.of(new DisplayTemplate(DisplayKind.BLOCK, new byte[]{1})));
        // Forward edge at the anchor, reverse edge offset by eight blocks.
        var parameters = List.of(
                0d, 0d, 0d, 8d, 0d, 0d, 0d, 1d, 1d, 0d, 1d, 1d,
                8d, 0d, 0d, 0d, 0d, 4d, 0d, .5, 1d, 1d, -1d, 1d);
        var firstPulse = (DisplayEmitter) program.emitters().get(1);
        var secondPulse = (DisplayEmitter) program.emitters().get(3);
        assertEquals(2, at(firstPulse.position().x(), parameters, .25), 1e-8);
        assertEquals(8, at(secondPulse.position().x(), parameters, .25), 1e-8);
        assertEquals(3, at(secondPulse.position().z(), parameters, .25), 1e-8);
        assertEquals(0, at(program.emitters().get(4).enabled(), parameters, 0), 1e-8);
        assertEquals(0, at(program.emitters().get(5).enabled(), parameters, 0), 1e-8);
    }

    private static double at(Expr expression, List<Double> parameters, double time) {
        return WorldMath.evaluate(expression, parameters, time, 0, 0);
    }
}
