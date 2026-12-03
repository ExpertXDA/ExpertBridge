package dev.expertbridge.api;

/** Tint over the native blurred backdrop. The client can select an opaque fallback. */
public record GlassMaterial(int tint, int rim, int shadowAlpha, boolean blur, boolean pointerHighlight, int refractionPixels) {
    public GlassMaterial(int tint, int rim, int shadowAlpha, boolean blur, boolean pointerHighlight) {
        this(tint, rim, shadowAlpha, blur, pointerHighlight, 0);
    }
    public GlassMaterial {
        if ((tint >>> 24) < 144 || (rim >>> 24) > 160 || shadowAlpha < 0 || shadowAlpha > 110
                || refractionPixels < 0 || refractionPixels > 4 || !blur && refractionPixels != 0)
            throw new IllegalArgumentException("Glass material limits");
    }
}
