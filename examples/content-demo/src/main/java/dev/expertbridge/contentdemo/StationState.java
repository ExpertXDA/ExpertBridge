package dev.expertbridge.contentdemo;

import org.bukkit.Material;

/** Persistent demo storage and a server-owned processing timer. */
record StationState(int copper, int quartz, int output, int outputRecipe, int recipe,
                    int amount, int pending, long completeAt) {
    static final int CAPACITY = 64;
    static final int MAX_BATCH = 8;
    static final long PROCESSING_MILLIS = 2400;
    static final StationState EMPTY = new StationState(0, 0, 0, 0, 0, 1, 0, 0);

    enum Recipe {
        COIL("Copper coil", Material.LIGHTNING_ROD, 2, 1),
        PRISM("Quartz prism", Material.AMETHYST_SHARD, 1, 2);

        final String label;
        final Material result;
        final int copper, quartz;

        Recipe(String label, Material result, int copper, int quartz) {
            this.label = label;
            this.result = result;
            this.copper = copper;
            this.quartz = quartz;
        }
    }

    static StationState read(long[] data) {
        if (data == null || data.length != 8 || !count(data[0]) || !count(data[1]) || !count(data[2])
                || !validRecipe(data[3]) || !validRecipe(data[4]) || data[5] < 1 || data[5] > MAX_BATCH
                || data[6] < 0 || data[6] > MAX_BATCH || data[2] + data[6] > CAPACITY
                || data[7] < 0 || (data[7] != 0) != (data[6] != 0)
                || data[6] > 0 && data[2] > 0 && data[3] != data[4])
            return EMPTY;
        return new StationState((int) data[0], (int) data[1], (int) data[2], (int) data[3],
                (int) data[4], (int) data[5], (int) data[6], data[7]);
    }

    Recipe selected() { return Recipe.values()[recipe]; }
    Recipe product() { return Recipe.values()[outputRecipe]; }
    boolean working() { return pending > 0; }

    String refusal() {
        if (working()) return "The current batch is processing";
        if (output > 0 && outputRecipe != recipe) return "Collect the other recipe first";
        if (output + amount > CAPACITY) return "Collect the output first";
        if (copper < amount * selected().copper || quartz < amount * selected().quartz)
            return "Load enough copper and quartz";
        return "";
    }

    StationState select(int next) {
        return new StationState(copper, quartz, output, outputRecipe, next, amount, pending, completeAt);
    }

    StationState amount(int count) {
        return new StationState(copper, quartz, output, outputRecipe, recipe, count, pending, completeAt);
    }

    StationState slot(String key, int count) {
        return switch (key) {
            case "copper" -> new StationState(count, quartz, output, outputRecipe, recipe, amount, pending, completeAt);
            case "quartz" -> new StationState(copper, count, output, outputRecipe, recipe, amount, pending, completeAt);
            case "output" -> new StationState(copper, quartz, count, outputRecipe, recipe, amount, pending, completeAt);
            default -> throw new IllegalArgumentException("Invalid demo slot");
        };
    }

    StationState start(long now) {
        if (!refusal().isEmpty()) return this;
        return new StationState(copper - amount * selected().copper, quartz - amount * selected().quartz,
                output, outputRecipe, recipe, amount, amount, now + PROCESSING_MILLIS);
    }

    StationState finish(long now) {
        if (!working() || now < completeAt) return this;
        return new StationState(copper, quartz, output + pending, recipe, recipe, amount, 0, 0);
    }

    double progress(long now) {
        return working() ? Math.clamp(1 - (completeAt - now) / (double) PROCESSING_MILLIS, 0, 1)
                : output > 0 ? 1 : 0;
    }

    private static boolean count(long count) { return count >= 0 && count <= CAPACITY; }
    private static boolean validRecipe(long recipe) { return recipe >= 0 && recipe < Recipe.values().length; }
}
