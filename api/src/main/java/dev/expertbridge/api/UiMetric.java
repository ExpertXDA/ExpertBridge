package dev.expertbridge.api;

import java.util.*;

/** Confirmed numeric value with a cosmetic local transition. No timer completion callback. */
public record UiMetric(double value, int precision, String unit, int transitionMillis)
        implements UiDocument.Control {
    public UiMetric {
        Objects.requireNonNull(unit);
        if (!Double.isFinite(value)
                || precision < 0
                || precision > 4
                || unit.length() > 32
                || transitionMillis < 0
                || transitionMillis > 500) throw new IllegalArgumentException("Invalid UI metric");
    }

    public String format(double number) {
        return String.format(
                Locale.ROOT,
                Math.abs(number) >= 1e9 ? "%." + precision + "e" : "%." + precision + "f",
                number);
    }

    public String label(String title) {
        return title + ": " + format(value) + (unit.isEmpty() ? "" : " " + unit);
    }

    public String transition(double sample) {
        return format(sample) + " → " + format(value);
    }
}
