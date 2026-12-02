package dev.expertbridge.api;

/** Fixed IEEE binary32 operations on explicitly typed opaque data. Literal payloads
 * are transported as ints; arithmetic NaNs have one deterministic quiet encoding. */
public final class Binary32Data {
    private Binary32Data() {}
    public static float value(int bits) { return Float.intBitsToFloat(bits); }
    public static int bits(float value) { return Float.floatToIntBits(value); }
    public static boolean isFinite(int bits) { return (bits & 0x7f800000) != 0x7f800000; }
    public static int add(int a, int b) { return bits(value(a) + value(b)); }
    public static int subtract(int a, int b) { return bits(value(a) - value(b)); }
    public static int multiply(int a, int b) { return bits(value(a) * value(b)); }
    public static int divide(int a, int b) { return bits(value(a) / value(b)); }
    public static int min(int a, int b) { return bits(Math.min(value(a), value(b))); }
    public static int max(int a, int b) { return bits(Math.max(value(a), value(b))); }
    public static int wrapDegrees(int a) {
        float v = value(a) % 360.0f;
        if (v >= 180.0f) v -= 360.0f;
        if (v < -180.0f) v += 360.0f;
        return bits(v);
    }
    /** Literal source lerp, including its endpoint and nonfinite behavior. */
    public static int lerp(int from, int to, float weight) {
        return add(from, multiply(subtract(to, from), bits(weight)));
    }
}
