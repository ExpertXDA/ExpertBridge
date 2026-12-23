package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.NetworkVisuals;
import dev.expertbridge.api.WorldVisuals.*;
import java.util.ArrayList;
import java.util.List;

import static dev.expertbridge.api.WorldVisuals.Op.*;
import static dev.expertbridge.api.WorldVisuals.Term.constant;
import static dev.expertbridge.api.WorldVisuals.Term.operation;
import static dev.expertbridge.api.WorldVisuals.Term.parameter;

/** Evaluates energy motion and cargo routes on the client from compact server state. */
final class NetworkPrograms {
    static final int CARGO_DWELL_OFFSET = 3 + NetworkVisuals.MAX_ROUTE_LEGS * 5;

    private NetworkPrograms() {}

    static Program energy(ActionId id, List<DisplayTemplate> palette) {
        var end = new Point(Expr.parameter(0), Expr.parameter(1), Expr.parameter(2));
        var width = new Expr(List.of(parameter(4), constant(.09), operation(MULTIPLY),
                constant(.02), operation(ADD)));
        var line = new LineEmitter(1, Expr.constant(1), Expr.parameter(3), Point.fixed(0, 0, 0), end, width, 0);
        var pulseSize = new Expr(List.of(parameter(4), constant(.2), operation(MULTIPLY),
                constant(.05), operation(ADD)));
        var pulse = new DisplayEmitter(1, Expr.parameter(5), Expr.parameter(3),
                new Point(pulse(0), pulse(1), pulse(2)),
                new Pose(Point.fixed(0, 0, 0), Quaternion.identity(), new Point(pulseSize, pulseSize, pulseSize),
                        Quaternion.identity(), true), 1);
        return new Program(id, List.of(), palette, List.of(line, pulse));
    }

    private static Expr pulse(int axis) {
        return new Expr(List.of(
                parameter(axis), parameter(6), operation(TIME), parameter(5), operation(MULTIPLY),
                constant(1), operation(MODULO), parameter(7), operation(MULTIPLY), operation(ADD),
                operation(MULTIPLY)));
    }

    static final int ENERGY_GROUP_PARAMETERS = 12;

    static Program energyGroup(ActionId id, List<DisplayTemplate> palette) {
        var emitters = new ArrayList<Emitter>();
        for (int slot = 0; slot < NetworkVisuals.MAX_ENERGY_GROUP_EDGES; slot++) {
            int base = slot * ENERGY_GROUP_PARAMETERS;
            var enabled = Expr.parameter(base + 11);
            var color = Expr.parameter(base + 6);
            var from = new Point(Expr.parameter(base), Expr.parameter(base + 1), Expr.parameter(base + 2));
            var to = new Point(edgeEnd(base, 0), edgeEnd(base, 1), edgeEnd(base, 2));
            var width = scaled(base + 7, .09, .02);
            emitters.add(new LineEmitter(1, enabled, color, from, to, width, 0));
            var pulsePosition = new Point(groupPulse(base, 0), groupPulse(base, 1), groupPulse(base, 2));
            var pulseSize = scaled(base + 7, .2, .05);
            var pose = new Pose(Point.fixed(0, 0, 0), Quaternion.identity(),
                    new Point(pulseSize, pulseSize, pulseSize), Quaternion.identity(), true);
            emitters.add(new DisplayEmitter(1, Expr.parameter(base + 8), color, pulsePosition, pose, 1));
        }
        return new Program(id, List.of(), palette, emitters);
    }

    private static Expr scaled(int parameterIndex, double multiplier, double offset) {
        return new Expr(List.of(parameter(parameterIndex), constant(multiplier), operation(MULTIPLY),
                constant(offset), operation(ADD)));
    }

    private static Expr edgeEnd(int base, int axis) {
        return new Expr(List.of(parameter(base + axis), parameter(base + 3 + axis), operation(ADD)));
    }

    private static Expr groupPulse(int base, int axis) {
        return new Expr(List.of(parameter(base + axis), parameter(base + 3 + axis), parameter(base + 9),
                operation(TIME), parameter(base + 8), operation(MULTIPLY), constant(1), operation(MODULO),
                parameter(base + 10), operation(MULTIPLY), operation(ADD), operation(MULTIPLY), operation(ADD)));
    }

    static Program cargo(ActionId id, List<DisplayTemplate> palette) {
        var item = new DisplayEmitter(1, Expr.constant(1), Expr.parameter(0),
                new Point(route(0), route(1), route(2)),
                new Pose(Point.fixed(0, 0, 0), Quaternion.identity(), Point.fixed(.28, .28, .28),
                        Quaternion.identity(), true), 1);
        return new Program(id, List.of(), palette, List.of(item));
    }

    private static Expr route(int axis) {
        var terms = new ArrayList<Term>();
        terms.add(constant(0));
        for (int leg = 0; leg < NetworkVisuals.MAX_ROUTE_LEGS; leg++) {
            int base = 3 + leg * 5;
            terms.addAll(List.of(operation(TIME), parameter(CARGO_DWELL_OFFSET + leg), operation(SUBTRACT),
                    parameter(1), operation(MULTIPLY), parameter(2), operation(ADD),
                    parameter(base), operation(SUBTRACT), parameter(base + 1), operation(DIVIDE),
                    constant(0), constant(1), operation(CLAMP),
                    parameter(base + 2 + axis), operation(MULTIPLY), operation(ADD)));
        }
        return new Expr(terms);
    }
}
