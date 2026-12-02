package dev.expertbridge.api;

/** Bounded, non-item graph drag intent; the owner authorizes and publishes confirmed node bounds. */
public final class UiGraphs {
    private UiGraphs() {}

    public record Move(String key, int x, int y) {
        public Move {
            if (key == null
                    || !key.matches("[a-zA-Z0-9_.-]{1,96}")
                    || Math.abs((long) x) > 4096
                    || Math.abs((long) y) > 4096)
                throw new IllegalArgumentException("Invalid graph move");
        }

        public String value() {
            return key + ":" + x + ":" + y;
        }

        public static Move parse(String value) {
            if (value == null || value.length() > 120)
                throw new IllegalArgumentException("Invalid graph move");
            var parts = value.split(":", -1);
            if (parts.length != 3
                    || !parts[1].matches("-?[0-9]{1,4}")
                    || !parts[2].matches("-?[0-9]{1,4}"))
                throw new IllegalArgumentException("Invalid graph coordinates");
            return new Move(parts[0], Integer.parseInt(parts[1]), Integer.parseInt(parts[2]));
        }
    }
}
