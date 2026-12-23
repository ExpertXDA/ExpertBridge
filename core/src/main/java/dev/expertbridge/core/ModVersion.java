package dev.expertbridge.core;

import java.math.BigInteger;
import java.util.regex.Pattern;

/** SemVer ordering including numeric prerelease identifiers; build metadata is ignored. */
public final class ModVersion {
    /** Default admission floor within the supported client major. */
    public static final String DEFAULT_CLIENT_MINIMUM = "2.0.0";
    private static final String COMPATIBLE_CLIENT_PREFIX = "2.1.0+expertbridge.";

    private static final Pattern FORMAT =
            Pattern.compile(
                    "(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?");

    private ModVersion() {}

    public static String clientHelloVersion(String actual) {
        if (!supportsCatalog(actual)) return actual;
        return COMPATIBLE_CLIENT_PREFIX + actual.split("\\+", 2)[0];
    }

    public static String clientReleaseVersion(String hello) {
        if (!hello.startsWith(COMPATIBLE_CLIENT_PREFIX)) return hello;
        String actual = hello.substring(COMPATIBLE_CLIENT_PREFIX.length());
        if (supportsCatalog(actual) && FORMAT.matcher(actual).matches()) return actual;
        return hello;
    }

    static boolean supportsCatalog(String version) {
        return version != null && (version.startsWith("3.") || supportsMultimedia(version));
    }

    static boolean supportsMultimedia(String version) {
        return version != null && (version.startsWith("4.") || version.startsWith("5."));
    }

    public static int compare(String left, String right) {
        if (left == null || right == null || left.length() > 128 || right.length() > 128)
            throw new IllegalArgumentException("Invalid semantic version");
        var a = FORMAT.matcher(left);
        var b = FORMAT.matcher(right);
        if (!a.matches() || !b.matches())
            throw new IllegalArgumentException("Invalid semantic version");
        for (var version : java.util.List.of(a, b))
            if (version.group(4) != null)
                for (String part : version.group(4).split("\\."))
                    if (part.matches("[0-9]+") && part.length() > 1 && part.startsWith("0"))
                        throw new IllegalArgumentException("Leading zero in prerelease");
        for (int i = 1; i <= 3; i++) {
            int c = new BigInteger(a.group(i)).compareTo(new BigInteger(b.group(i)));
            if (c != 0) return c;
        }
        String x = a.group(4), y = b.group(4);
        if (x == null || y == null) return x == y ? 0 : x == null ? 1 : -1;
        String[] xs = x.split("\\."), ys = y.split("\\.");
        for (int i = 0; i < Math.min(xs.length, ys.length); i++) {
            boolean xn = xs[i].matches("[0-9]+"), yn = ys[i].matches("[0-9]+");
            if (xn && xs[i].length() > 1 && xs[i].startsWith("0")
                    || yn && ys[i].length() > 1 && ys[i].startsWith("0"))
                throw new IllegalArgumentException("Leading zero in prerelease");
            int c =
                    xn && yn
                            ? new BigInteger(xs[i]).compareTo(new BigInteger(ys[i]))
                            : xn != yn ? (xn ? -1 : 1) : xs[i].compareTo(ys[i]);
            if (c != 0) return c;
        }
        return Integer.compare(xs.length, ys.length);
    }

    public static boolean older(String actual, String recommended) {
        try {
            return compare(actual, recommended) < 0;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
