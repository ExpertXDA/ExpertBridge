package dev.expertbridge.api;

import java.util.List;

/** Locally rendered item models assembled at block coordinates in a window. */
public record UiBlockScene(String id, View view, Footprint footprint, List<Cell> cells) implements UiDocument.Control {
    public static final int SCHEMA = 49;
    public static final int MAX_CELLS = 192;
    /** A window TEXT node may reserve its bounds for the locally selected cell's caption. */
    public static final String SELECTION_CAPTION = "bridge.block-scene/caption";
    /**
     * Add the model's positive Y quarter turns (0..3) to this tooltip on a single non-article
     * ORBIT scene. A click activates the existing button named "sceneKey.direction" in world
     * axes. Its first tooltip line supplies SELECTION_CAPTION. An optional "buttonKey.color"
     * canvas supplies the highlight from its first mark. No new server action or schema.
     */
    public static final String FACE_BUTTONS = "bridge.block-scene/faces/1:";
    public static final String RECIPE_BUTTON = "bridge.block-scene/recipe/";
    public static final String RECIPE_ACTION = "recipe:";

    public enum View { ORBIT, NORTH_UP }

    public record Footprint(int minX, int maxX, int minZ, int maxZ) {
        public Footprint {
            if (minX > maxX || minZ > maxZ || minX < -32 || minZ < -32 || maxX > 32 || maxZ > 32)
                throw new IllegalArgumentException("Invalid block scene footprint");
        }

        boolean contains(Cell cell) {
            return cell.x() >= minX && cell.x() <= maxX && cell.z() >= minZ && cell.z() <= maxZ;
        }
    }

    public record Cell(int x, int y, int z, float scale, String model, String label, boolean article) {
        public Cell {
            if (Math.abs((long) x) > 32 || Math.abs((long) y) > 32 || Math.abs((long) z) > 32
                    || !Float.isFinite(scale) || scale < .05f || scale > 4f
                    || model == null || model.length() > 128 || !model.matches("[a-z0-9_.-]+:[a-z0-9/_.-]+")
                    || label == null || label.isBlank() || label.length() > 96
                    || label.codePoints().anyMatch(Character::isISOControl))
                throw new IllegalArgumentException("Invalid scene cell");
        }

        public String key() { return x + "," + y + "," + z; }
    }

    public UiBlockScene {
        cells = List.copyOf(cells);
        if (id == null || !id.matches("[a-z0-9_.-]{1,64}") || view == null || footprint == null
                || cells.isEmpty() || cells.size() > MAX_CELLS
                || cells.stream().anyMatch(cell -> !footprint.contains(cell))
                || cells.stream().map(Cell::key).distinct().count() != cells.size())
            throw new IllegalArgumentException("Invalid block scene");
    }

    public boolean accepts(String key) {
        if (key == null) return false;
        String position = key.startsWith(RECIPE_ACTION) ? key.substring(RECIPE_ACTION.length()) : key;
        return position.length() <= 11 && cells.stream().anyMatch(cell -> cell.article() && cell.key().equals(position));
    }
}
