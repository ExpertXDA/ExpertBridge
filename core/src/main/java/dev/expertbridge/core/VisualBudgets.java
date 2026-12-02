package dev.expertbridge.core;

import dev.expertbridge.api.Visuals;

/** Reserved peak drawables: invisible nodes may become visible through a local clip. */
public final class VisualBudgets {
    public static final int LEGACY_PARTS=2048, V9_PARTS=8192;
    public static int drawableParts(int version){return version>=9?V9_PARTS:LEGACY_PARTS;}
    public static int parts(Visuals.Asset asset) {
        return asset.parts().stream().mapToInt(part->part.kind()==Visuals.Kind.MODEL?1:part.segments()).sum();
    }
    private VisualBudgets() {}
}
