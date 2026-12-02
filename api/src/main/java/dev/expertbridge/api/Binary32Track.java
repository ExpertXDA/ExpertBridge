package dev.expertbridge.api;

import java.util.Arrays;
import java.util.Objects;

/** Immutable typed binary32 STEP data sampled by the existing arithmetic DAG.
 * Payload bits are never ordinary unit values or an executable instruction stream. */
public final class Binary32Track {
    private final String target;
    private final double[] times;
    private final int[] bits;
    public Binary32Track(String target, double[] times, int[] bits) {
        if (target == null || !target.matches("[a-zA-Z0-9_./-]{1,96}"))
            throw new IllegalArgumentException("Binary32 data target");
        Objects.requireNonNull(times); Objects.requireNonNull(bits);
        if (times.length < 1 || times.length > Animations.MAX_COMPACT_TRACK_KEYS || times.length != bits.length)
            throw new IllegalArgumentException("Binary32 data key count");
        this.target = target;
        this.times = times.clone(); this.bits = bits.clone();
        double previous = -1;
        for (double time : this.times) {
            if (!Double.isFinite(time) || time < 0 || time > Animations.MAX_DURATION
                    || time <= previous || previous >= 0 && time - previous < 1e-6)
                throw new IllegalArgumentException("Binary32 data key time");
            previous = time;
        }
    }
    public String target() { return target; }
    public int keyCount() { return times.length; }
    public double keyTime(int index) { return times[index]; }
    public int keyBits(int index) { return bits[index]; }
    /** Deliberately retains the reviewed packed24-byte charge, including aliases. */
    public long estimatedDecodedBytes() { return 512L + 24L * times.length; }
    @Override public boolean equals(Object other) {
        return other instanceof Binary32Track track && target.equals(track.target)
                && Arrays.equals(times, track.times) && Arrays.equals(bits, track.bits);
    }
    @Override public int hashCode() { return 31 * (31 * target.hashCode() + Arrays.hashCode(times)) + Arrays.hashCode(bits); }
    @Override public String toString() { return "Binary32Track[target=" + target + ", keys=" + times.length + "]"; }
}
