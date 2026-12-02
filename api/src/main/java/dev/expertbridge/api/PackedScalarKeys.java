package dev.expertbridge.api;

import dev.expertbridge.api.Animations.ScalarKey;
import java.util.AbstractList;
import java.util.List;
import java.util.Objects;
import java.util.RandomAccess;

/** Immutable scalar-key storage. Never exposes its primitive backing array. */
final class PackedScalarKeys extends AbstractList<ScalarKey> implements RandomAccess {
    private final double[] triples;

    private PackedScalarKeys(double[] ownedTriples) { triples = ownedTriples; }

    static PackedScalarKeys copyOf(List<ScalarKey> keys) {
        Objects.requireNonNull(keys);
        if (keys instanceof PackedScalarKeys packed) return packed;
        int size = keys.size();
        checkSize(size);
        double[] triples = new double[size * 3];
        int i = 0;
        for (ScalarKey key : keys) {
            Objects.requireNonNull(key);
            if (i >= triples.length) throw new IllegalArgumentException("Scalar keys changed while copying");
            triples[i++] = key.timeMs();
            triples[i++] = key.value();
            triples[i++] = key.tangent();
        }
        if (i != triples.length) throw new IllegalArgumentException("Scalar keys changed while copying");
        return new PackedScalarKeys(triples);
    }

    static PackedScalarKeys copyOf(double[] triples) {
        Objects.requireNonNull(triples);
        if (triples.length % 3 != 0) throw new IllegalArgumentException("Scalar key components");
        checkSize(triples.length / 3);
        return new PackedScalarKeys(triples.clone());
    }

    private static void checkSize(int size) {
        if (size < 1 || size > Animations.MAX_COMPACT_TRACK_KEYS)
            throw new IllegalArgumentException("Scalar keys");
    }

    @Override public int size() { return triples.length / 3; }
    double time(int index) { return triples[Objects.checkIndex(index, size()) * 3]; }
    double value(int index) { return triples[Objects.checkIndex(index, size()) * 3 + 1]; }
    double tangent(int index) { return triples[Objects.checkIndex(index, size()) * 3 + 2]; }
    @Override public ScalarKey get(int index) { return new ScalarKey(time(index), value(index), tangent(index)); }

    @Override public boolean equals(Object other) {
        if (other == this) return true;
        if (other instanceof PackedScalarKeys packed)
            return java.util.Arrays.equals(triples, packed.triples);
        return super.equals(other);
    }

    @Override public int hashCode() {
        int result = 1;
        for (int i = 0; i < triples.length; i += 3) {
            int keyHash = 31 * (31 * Double.hashCode(triples[i]) + Double.hashCode(triples[i + 1]))
                    + Double.hashCode(triples[i + 2]);
            result = 31 * result + keyHash;
        }
        return result;
    }
}
