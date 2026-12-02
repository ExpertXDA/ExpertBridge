package dev.expertbridge.client;

import net.minecraft.world.phys.Vec3;

import java.util.*;

/** Bounded fixed-step decorative cloth; never supplies gameplay collision data. */
final class RibbonDynamics {
    private static final int COUNT = 17;
    private final Vec3[] points = new Vec3[COUNT], previous = new Vec3[COUNT];
    private Vec3 socket;
    private double accumulator;

    List<Vec3> update(
            Vec3 root,
            Vec3 direction,
            double length,
            double dt,
            float inertia,
            java.util.function.UnaryOperator<Vec3> collision) {
        direction = direction.normalize();
        if (socket == null || socket.distanceTo(root) > 3 || !Double.isFinite(dt)) {
            for (int i = 0; i < COUNT; i++)
                points[i] = previous[i] = root.add(direction.scale(length * i / (COUNT - 1)));
            accumulator = 0;
        }
        if (socket != null && socket.distanceTo(root) > .2 && socket.distanceTo(root) <= 3) {
            Vec3 shift = root.subtract(socket);
            for (int i = 0; i < COUNT; i++) {
                points[i] = points[i].add(shift);
                previous[i] = previous[i].add(shift);
            }
        }
        socket = root;
        accumulator = Math.min(.1, accumulator + Math.clamp(dt, 0, .1));
        double step = 1. / 120, link = length / (COUNT - 1);
        while (accumulator >= step) {
            accumulator -= step;
            Vec3[] predicted = new Vec3[COUNT];
            for (int i = 1; i < COUNT; i++) {
                Vec3 at = points[i],
                        velocity =
                                at.subtract(previous[i])
                                        .scale(Math.exp(-step * (7 + 12 * (1 - inertia))));
                previous[i] = at;
                Vec3 rest = root.add(direction.scale(link * i));
                predicted[i] =
                        points[i] =
                                at.add(velocity)
                                        .add(0, -5 * step * step, 0)
                                        .add(rest.subtract(at).scale(step * step * 35));
            }
            points[0] = root;
            // Socket-to-tip constraints keep material ordering. A decorative tail
            // cannot accordion through itself when a collision slab moves into it.
            for (int i = 1; i < COUNT; i++) {
                Vec3 candidate = points[i];
                for (int pass = 0; pass < 4; pass++) {
                    Vec3 delta = candidate.subtract(points[i - 1]);
                    double distance = delta.length();
                    Vec3 axis = distance < 1e-8 ? direction : delta.scale(1 / distance);
                    double cosine = axis.dot(direction);
                    if (cosine < .75) {
                        Vec3 across = axis.subtract(direction.scale(cosine));
                        axis =
                                across.lengthSqr() < 1e-10
                                        ? direction
                                        : direction
                                                .scale(.75)
                                                .add(
                                                        across.normalize()
                                                                .scale(Math.sqrt(1 - .75 * .75)));
                    }
                    candidate = points[i - 1].add(axis.scale(link));
                    candidate = collision.apply(candidate);
                }
                points[i] = candidate;
                // Constraint displacement is not a new physical velocity.
                previous[i] = previous[i].add(candidate.subtract(predicted[i]));
            }
        }
        points[0] = root;
        return List.of(points.clone());
    }
}
