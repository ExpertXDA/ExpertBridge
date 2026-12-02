package dev.expertbridge.client;

import static org.junit.jupiter.api.Assertions.*;

import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

class BendGeometryTest {
    private static final float EPSILON = 1e-5f;

    private static BendGeometry.Vertex vertex(float x, float y, float z) {
        return new BendGeometry.Vertex(
                new Vector3f(x, y, z),
                new Vector3f(0, 0, 1),
                x,
                y,
                .2f,
                .4f,
                .6f,
                .8f,
                0x12345678,
                0x00f000f0);
    }

    private static List<BendGeometry.Vertex> side() {
        return List.of(
                vertex(-.125f, 0, 0),
                vertex(.125f, 0, 0),
                vertex(.125f, .75f, 0),
                vertex(-.125f, .75f, 0));
    }

    private static List<BendGeometry.Vertex> bend(
            Matrix4f basis, float radians, List<BendGeometry.Vertex> input) {
        var result = new ArrayList<BendGeometry.Vertex>();
        var geometry = new BendGeometry(basis, radians, 4, result::add);
        input.forEach(geometry::vertex);
        return result;
    }

    @Test
    void subdividesAcrossElbowAndPreservesUvAndMaterialData() {
        var result = bend(new Matrix4f(), 1, side());
        assertEquals(16, result.size());
        for (var v : result) {
            assertTrue(v.position().isFinite());
            assertEquals(1, v.normal().length(), EPSILON);
            assertEquals(v.position().x, v.u(), EPSILON);
            assertTrue(v.v() >= 0 && v.v() <= .75f);
            assertEquals(.2f, v.red());
            assertEquals(.4f, v.green());
            assertEquals(.6f, v.blue());
            assertEquals(.8f, v.alpha());
            assertEquals(0x12345678, v.overlay());
            assertEquals(0x00f000f0, v.light());
            if (v.v() == 0) assertEquals(0, v.position().z, EPSILON);
            if (v.v() == .75f) {
                assertEquals(.25f + .5f * Math.cos(1), v.position().y, EPSILON);
                assertEquals(.5f * Math.sin(1), v.position().z, EPSILON);
            }
        }
        // Every shared clipping edge must meet exactly after deformation.
        for (int i = 0; i < result.size(); i++)
            for (int j = i + 1; j < result.size(); j++) {
                var a = result.get(i);
                var b = result.get(j);
                if (a.u() == b.u() && a.v() == b.v())
                    assertTrue(a.position().distance(b.position()) < EPSILON);
            }
    }

    @Test
    void nestedRotatedScaledGeometryUsesOwningLimbSpace() {
        var basis =
                new Matrix4f().translation(2, -3, 7).rotateXYZ(.4f, -.7f, .2f).scale(2, .7f, 1.4f);
        var normal = new Matrix3f(basis).invert().transpose();
        var transformed =
                side().stream()
                        .map(
                                v ->
                                        new BendGeometry.Vertex(
                                                basis.transformPosition(new Vector3f(v.position())),
                                                normal.transform(new Vector3f(v.normal()))
                                                        .normalize(),
                                                v.u(),
                                                v.v(),
                                                v.red(),
                                                v.green(),
                                                v.blue(),
                                                v.alpha(),
                                                v.overlay(),
                                                v.light()))
                        .toList();
        var expected = bend(new Matrix4f(), -.8f, side());
        var actual = bend(basis, -.8f, transformed);
        assertEquals(expected.size(), actual.size());
        for (int i = 0; i < expected.size(); i++) {
            assertTrue(
                    basis.transformPosition(new Vector3f(expected.get(i).position()))
                                    .distance(actual.get(i).position())
                            < EPSILON);
            assertTrue(
                    normal.transform(new Vector3f(expected.get(i).normal()))
                                    .normalize()
                                    .distance(actual.get(i).normal())
                            < EPSILON);
        }
    }

    @Test
    void flatFaceOnClippingBoundaryIsEmittedOnce() {
        float y = .25f;
        var input = List.of(vertex(-1, y, -1), vertex(1, y, -1), vertex(1, y, 1), vertex(-1, y, 1));
        assertEquals(4, bend(new Matrix4f(), .8f, input).size());
    }

    @Test
    void collapsedModelScaleNeverProducesNan() {
        assertEquals(side(), bend(new Matrix4f().scale(0), .8f, side()));
    }
}
