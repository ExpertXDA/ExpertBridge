package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.io.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Transform admission stays compatible with every decoder; packed growth is scalar-only. */
final class TransformKeyEnvelopeTest {
    private static final int DURATION = MAX_COMPACT_TRACK_KEYS;
    private static final Rig RIG = AvatarRigSchema.rig();
    private static List<Track> transforms(int count) {
        var root = new ArrayList<Key>();
        for (int i = 0; i < count - 1; i++) root.add(new Key(i, Transform.rotate(Quaternion.IDENTITY)));
        return List.of(new Track("root", Interpolation.STEP, root),
                new Track("head", Interpolation.STEP, List.of(new Key(0, Transform.rotate(Quaternion.IDENTITY)))));
    }
    private static ScalarTrack scalar(String target, int count) {
        double[] keys = new double[count * 3];
        for (int i = 0; i < count; i++) { keys[i * 3] = i; keys[i * 3 + 1] = i % 2; }
        return ScalarTrack.fromPacked(target, ScalarUnit.DEGREES, CurveInterpolation.STEP, keys);
    }
    private static Binary32Track data(int count) {
        double[] times = new double[count]; int[] bits = new int[count];
        for (int i = 0; i < count; i++) { times[i] = i; bits[i] = Float.floatToRawIntBits(i % 2 == 0 ? 1e30f : -1e30f); }
        return new Binary32Track("raw", times, bits);
    }
    private static ScalarProgram literal() {
        return new ScalarProgram(List.of(ScalarNode.binary32(1)),
                List.of(new ScalarOutput("bone.root.height", ScalarUnit.PIXELS, 0, ValueType.BINARY32_DATA)));
    }
    private static ScalarProgram sampled(int count, boolean typed) {
        var nodes = new ArrayList<ScalarNode>(List.of(ScalarNode.time(), new ScalarNode(ScalarOp.SAMPLE_TRACK, 0, -1, -1, 0)));
        var outputs = new ArrayList<ScalarOutput>(List.of(new ScalarOutput("bone.head.rx", ScalarUnit.DEGREES, 1)));
        if (typed) {
            nodes.add(new ScalarNode(ScalarOp.BINARY32_SAMPLE_STEP, 0, -1, -1, 0));
            outputs.add(new ScalarOutput("bone.root.height", ScalarUnit.PIXELS, 2, ValueType.BINARY32_DATA));
        }
        return new ScalarProgram(nodes, outputs, List.of(scalar("sampled", count)), typed ? List.of(data(count)) : List.of());
    }
    private static Clip clip(int format, List<Track> tracks, List<ScalarTrack> scalars, ScalarProgram program) {
        return new Clip(new ActionId("test:transform_envelope"), RIG, DURATION, tracks, List.of(), scalars,
                0, DURATION, program, format >= 7, format == 8);
    }
    @Test void exactTransformBoundaryRoundTripsAllFourFormats() {
        List<Track> exact = transforms(MAX_KEYS);
        for (int format : new int[] {2, 7, 8, 9}) {
            Clip clip = clip(format, exact, List.of(), format == 9 ? literal() : null);
            byte[] bytes = AnimationWire.encodeClip(clip);
            assertEquals(format, bytes[0]);
            if (format >= 7) assertEquals(bytes.length, CompactScalarEncoding.encodedBytes(clip));
            assertEquals(clip, AnimationWire.decodeClip(bytes));
            assertArrayEquals(bytes, AnimationWire.encodeClip(AnimationWire.decodeClip(bytes)));
        }
    }
    @Test void oneMoreTransformAcrossTracksRejectsBeforeEncoding() {
        List<Track> over = transforms(MAX_KEYS + 1); // Each individual track remains valid.
        assertEquals(MAX_KEYS, over.getFirst().keys().size());
        for (int format : new int[] {2, 7, 8, 9}) {
            var error = assertThrows(IllegalArgumentException.class,
                    () -> clip(format, over, List.of(), format == 9 ? literal() : null));
            assertEquals("Clip track limits", error.getMessage());
        }
    }
    @Test void compactMixedScalarSectionsKeepTheirLargerSharedAllowance() {
        List<Track> exact = transforms(MAX_KEYS);
        for (int format : new int[] {7, 8, 9}) {
            Clip clip = clip(format, exact, List.of(scalar("bone.root.rx", 25_000)), sampled(25_000, format == 9));
            assertTrue(clip.estimatedDecodedBytes() < MAX_CLIP_DECODED_BYTES);
            assertEquals(clip, AnimationWire.decodeClip(AnimationWire.encodeClip(clip)));
            assertEquals(format, AnimationWire.encodeClip(clip)[0]);
        }
    }
    @Test void legacyCombinedAllowanceStillIncludesScalarKeys() {
        ScalarTrack scalar = scalar("bone.root.rx", 1);
        Clip exact = clip(2, transforms(MAX_KEYS - 1), List.of(scalar), null);
        assertEquals(exact, AnimationWire.decodeClip(AnimationWire.encodeClip(exact)));
        var error = assertThrows(IllegalArgumentException.class,
                () -> clip(2, transforms(MAX_KEYS), List.of(scalar), null));
        assertEquals("Clip track limits", error.getMessage());
    }
    @Test void mixedOrdinaryTypedAndTransformMemoryStillCombines() {
        assertEquals(349_525, MAX_PACKED_SCALAR_KEYS);
        var error = assertThrows(IllegalArgumentException.class,
                () -> clip(9, transforms(MAX_KEYS), List.of(scalar("bone.root.rx", 50_000)), sampled(50_000, true)));
        assertEquals("Decoded clip memory budget", error.getMessage());
    }
    @Test void everyDecoderStillRejectsOverageBeforeSecondTrackPayload() throws IOException {
        for (int format : new int[] {2, 7, 8, 9}) {
            var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
            out.writeByte(format); if (format == 9) out.writeByte(0);
            out.writeUTF("test:malformed"); out.writeInt(DURATION);
            out.writeUTF("test:rig"); out.writeInt(1); out.writeByte(2);
            for (String bone : List.of("root", "head")) {
                out.writeUTF(bone); out.writeUTF(bone.equals("root") ? "" : "root");
                out.writeByte(0); out.writeByte(2); // Empty bind transform; rotation channel.
            }
            out.writeByte(2); out.writeUTF("root"); out.writeByte(Interpolation.STEP.ordinal()); out.writeShort(MAX_KEYS);
            for (int i = 0; i < MAX_KEYS; i++) {
                out.writeInt(i); out.writeByte(2);
                out.writeFloat(0); out.writeFloat(0); out.writeFloat(0); out.writeFloat(1);
            }
            out.writeUTF("head"); out.writeByte(Interpolation.STEP.ordinal()); out.writeShort(1);
            // The over-limit second track has no payload. Count rejection must precede its allocation/read.
            var error = assertThrows(IllegalArgumentException.class, () -> AnimationWire.decodeClip(bytes.toByteArray()));
            assertEquals("Too many keys", error.getMessage());
        }
    }
}
