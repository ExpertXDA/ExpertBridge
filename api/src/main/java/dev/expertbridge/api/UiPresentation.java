package dev.expertbridge.api;

import java.util.Objects;

/** Window-local palette and decorative preferences. No gameplay or global client settings. */
public record UiPresentation(
        Theme theme, boolean reducedMotion, boolean sounds, double volume, int transitionMillis,
        GlassMaterial glass, UiTransition windowTransition)
        implements UiDocument.Control {
    public UiPresentation(Theme theme, boolean reducedMotion, boolean sounds, double volume, int transitionMillis) {
        this(theme, reducedMotion, sounds, volume, transitionMillis, null, null);
    }

    public boolean extended() { return glass != null || windowTransition != null; }
    public static final Theme DEFAULT =
            new Theme(
                    0xee101018,
                    0xff1b1a25,
                    0xff292637,
                    0xff48465c,
                    0xffeeeeff,
                    0xffb9b4c9,
                    0xff79dfff,
                    0xffff95c8,
                    0xffd1b8ff,
                    0xffff8585,
                    0xff8bd4b2);
    public static final UiPresentation DEFAULTS = new UiPresentation(DEFAULT, false, true, 1, 180);

    public record Theme(
            int background,
            int panel,
            int elevated,
            int border,
            int text,
            int muted,
            int interactive,
            int selected,
            int arcane,
            int error,
            int success) {
        public Theme {
            for (int color :
                    new int[] {
                        background,
                        panel,
                        elevated,
                        border,
                        text,
                        muted,
                        interactive,
                        selected,
                        arcane,
                        error,
                        success
                    })
                if ((color >>> 24) < 128)
                    throw new IllegalArgumentException("Theme colors must remain visible");
            if (contrast(text, panel) < 4.5 || contrast(text, background) < 4.5)
                throw new IllegalArgumentException("Theme text contrast below 4.5:1");
        }

        private static double luminance(int color) {
            double sum = 0;
            double[] weights = {.2126, .7152, .0722};
            for (int i = 0; i < 3; i++) {
                double v = ((color >> (16 - i * 8)) & 255) / 255.;
                sum += weights[i] * (v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4));
            }
            return sum;
        }

        private static double contrast(int a, int b) {
            double x = luminance(a), y = luminance(b);
            return (Math.max(x, y) + .05) / (Math.min(x, y) + .05);
        }
    }

    public UiPresentation {
        Objects.requireNonNull(theme);
        if (glass != null && Theme.contrast(theme.text(), glass.tint()) < 4.5)
            throw new IllegalArgumentException("Glass text contrast below 4.5:1");
        if (!Double.isFinite(volume)
                || volume < 0
                || volume > 1
                || transitionMillis < 0
                || transitionMillis > 500)
            throw new IllegalArgumentException("Presentation limits");
    }
}
