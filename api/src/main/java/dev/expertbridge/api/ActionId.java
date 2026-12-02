package dev.expertbridge.api;

import java.util.Objects;

public record ActionId(String value) implements Comparable<ActionId> {
    public ActionId {
        Objects.requireNonNull(value);
        if (value.length() > 128 || !value.matches("[a-z0-9_.-]+:[a-z0-9/._-]+"))
            throw new IllegalArgumentException("Invalid ActionId: " + value);
    }

    public int compareTo(ActionId other) {
        return value.compareTo(other.value);
    }

    @Override
    public String toString() {
        return value;
    }
}
