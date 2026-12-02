package dev.expertbridge.api;

import java.util.Objects;
import java.util.List;

/** Hold-to-select window. Activation resolves the user's local binding, never a forced key.
 * Direct BUTTON children are sectors, clockwise from twelve o'clock. No click-to-select fallback.
 * Ratios are measured against the displayed diameter. */
public record UiRadial(ActionId activation, int diameter, double innerRadius,
                       double outerRadius, int timeoutMillis, Art art,Chrome chrome) implements UiDocument.Control {
    public UiRadial(ActionId activation,int diameter,double inner,double outer,int timeout,Art art){this(activation,diameter,inner,outer,timeout,art,null);}
    public record Chrome(String hint,List<String> buttons,UiStyledWindow.Slice panel){public Chrome{Objects.requireNonNull(hint);Objects.requireNonNull(panel);buttons=List.copyOf(buttons);if(hint.length()>512||buttons.size()>2||new java.util.HashSet<>(buttons).size()!=buttons.size()||buttons.stream().anyMatch(k->!k.matches("[a-zA-Z0-9_.-]{1,96}")))throw new IllegalArgumentException("Radial chrome");}}
    public int sectors(int children){return children-(chrome==null?0:chrome.buttons().size());}
    public UiRadial(ActionId activation) { this(activation, 220, .18, .49, 15000); }
    public UiRadial(ActionId activation, int diameter, double innerRadius, double outerRadius, int timeoutMillis) {
        this(activation, diameter, innerRadius, outerRadius, timeoutMillis, new Art("", "", 0));
    }
    /** Empty IDs select native generic rendering. Custom assets must already be resource-ready. */
    public record Art(String texture, String font, int appearMillis) {
        public Art {
            Objects.requireNonNull(texture); Objects.requireNonNull(font);
            if (!resource(texture) || !resource(font)
                    || !texture.isEmpty() && (!texture.split(":", 2)[1].startsWith("textures/") || !texture.endsWith(".png"))
                    || appearMillis < 0 || appearMillis > 1000)
                throw new IllegalArgumentException("Radial art limits");
        }
        private static boolean resource(String id) {
            return id.isEmpty() || id.length() <= 192
                    && id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")
                    && !id.contains("..") && !id.contains("//") && !id.endsWith("/");
        }
    }
    public UiRadial {
        Objects.requireNonNull(activation);
        Objects.requireNonNull(art);
        if (diameter < 64 || diameter > 1024 || !Double.isFinite(innerRadius)
                || !Double.isFinite(outerRadius) || innerRadius < 0 || innerRadius >= outerRadius
                || outerRadius > .5 || timeoutMillis < 250 || timeoutMillis > 30000)
            throw new IllegalArgumentException("Radial limits");
    }
}
