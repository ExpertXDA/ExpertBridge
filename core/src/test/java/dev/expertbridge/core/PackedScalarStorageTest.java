package dev.expertbridge.core;

import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations;
import dev.expertbridge.api.Animations.*;
import java.lang.management.ManagementFactory;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PackedScalarStorageTest {
    private static volatile double sink;

    @Test void immutableListAndPrimitiveViewsPreserveTheRecordContract() {
        var expected = List.of(new ScalarKey(0, -0.0, -0.0), new ScalarKey(20, .1, .1234567890123));
        var input = new ArrayList<>(expected);
        var track = new ScalarTrack("test", ScalarUnit.UNITLESS, CurveInterpolation.HERMITE, input);
        input.clear();
        assertEquals(expected, track.keys());
        assertEquals(track.keys(), expected);
        assertEquals(expected.hashCode(), track.keys().hashCode());
        assertSame(track.keys(), new ScalarTrack("alias", track.unit(), track.interpolation(), track.keys()).keys());
        assertThrows(UnsupportedOperationException.class, () -> track.keys().clear());
        assertThrows(UnsupportedOperationException.class, () -> track.keys().set(0, new ScalarKey(0, 1)));
        assertThrows(UnsupportedOperationException.class, () -> track.keys().subList(0, 1).clear());
        assertThrows(UnsupportedOperationException.class, () -> track.keys().reversed().removeFirst());
        for (int i = 0; i < expected.size(); i++) {
            assertEquals(Double.doubleToLongBits(expected.get(i).timeMs()), Double.doubleToLongBits(track.keyTime(i)));
            assertEquals(Double.doubleToLongBits(expected.get(i).value()), Double.doubleToLongBits(track.keyValue(i)));
            assertEquals(Double.doubleToLongBits(expected.get(i).tangent()), Double.doubleToLongBits(track.keyTangent(i)));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> track.keyTime(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> track.keyValue(track.keyCount()));
    }

    @Test void packedInputIsDefensiveAndValidatedBeforeUse() {
        double[] input = {0, -0.0, -0.0, 10, 1, .1234567890123};
        var track = ScalarTrack.fromPacked("packed", ScalarUnit.UNITLESS, CurveInterpolation.HERMITE, input);
        input[1] = 100;
        assertEquals(Double.doubleToLongBits(-0.0), Double.doubleToLongBits(track.keyValue(0)));
        for (double[] invalid : List.of(new double[0], new double[2],
                new double[3 * (Animations.MAX_COMPACT_TRACK_KEYS + 1)],
                new double[]{0, Double.NaN, 0}, new double[]{0, 0, Double.POSITIVE_INFINITY},
                new double[]{0, 0, 0, 0, 1, 0}, new double[]{0, 0, 0, 1e-7, 1, 0},
                new double[]{0, 1_000_001, 0})) {
            assertThrows(IllegalArgumentException.class, () -> ScalarTrack.fromPacked(
                    "invalid", ScalarUnit.UNITLESS, CurveInterpolation.LINEAR, invalid));
        }
    }

    @Test void exactWireRoundtripAllInterpolationModesAndSignedZero() {
        var tracks = new ArrayList<ScalarTrack>();
        for (var interpolation : CurveInterpolation.values()) {
            tracks.add(ScalarTrack.fromPacked("mode." + interpolation.name(), ScalarUnit.DEGREES,
                    interpolation, new double[]{0, -0.0, -0.0, 10, 179.123456789, .1234567890123,
                            20, -179.987654321, -.0000123456789}));
        }
        var clip = new Clip(new ActionId("test:packed"), Animations.HUMANOID, 30, List.of(),
                List.of(), tracks, 0, 30, null, true);
        byte[] wire = AnimationWire.encodeClip(clip);
        var decoded = AnimationWire.decodeClip(wire);
        assertEquals(clip, decoded);
        assertEquals(clip.hashCode(), decoded.hashCode());
        assertArrayEquals(wire, AnimationWire.encodeClip(decoded));
        for (double time : new double[]{-1, 0, 1e-9, 9.999999, 10, 10.000001, 20, 30})
            assertEquals(AnimationMath.sampleScalars(clip, time), AnimationMath.sampleScalars(decoded, time));
    }

    @Test void warmedScalarSamplingDoesNotMaterializeKeys() {
        var track = ScalarTrack.fromPacked("sample", ScalarUnit.UNITLESS, CurveInterpolation.HERMITE,
                new double[]{0, 0, .1, 10, .9, -.1, 20, 0, 0});
        for (int i = 0; i < 100_000; i++) sink = AnimationMath.sampleScalar(track, (i % 19) + .5);
        if (ManagementFactory.getThreadMXBean() instanceof com.sun.management.ThreadMXBean bean
                && bean.isThreadAllocatedMemorySupported()) {
            bean.setThreadAllocatedMemoryEnabled(true);
            long id = Thread.currentThread().threadId(), before = bean.getThreadAllocatedBytes(id);
            for (int i = 0; i < 100_000; i++) sink = AnimationMath.sampleScalar(track, (i % 19) + .5);
            assertTrue(bean.getThreadAllocatedBytes(id) - before < 4096, "sampling must use primitive accessors");
        }
    }
}
