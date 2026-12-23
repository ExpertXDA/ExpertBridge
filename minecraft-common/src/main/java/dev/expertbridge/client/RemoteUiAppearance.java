package dev.expertbridge.client;

import dev.expertbridge.api.UiPresentation;
import dev.expertbridge.mixin.FontProviderAccessor;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GlyphSource;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.font.glyphs.EffectGlyph;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;

import java.util.Objects;

/** Local render state for a window. The base Minecraft font is never replaced globally. */
final class RemoteUiAppearance {
    private static final int[][] CORNERS = corners();
    private UiPresentation.Appearance active;
    private boolean ready;
    private Font base;
    Font body, control, heading, strong;

    boolean apply(UiPresentation.Appearance next, Font vanilla) {
        boolean available = next != null && next.fonts().stream().allMatch(RemoteUiAppearance::available);
        if (base == vanilla && ready == available && Objects.equals(active, next)) return false;
        active = next;
        ready = available;
        base = vanilla;
        body = available ? font(vanilla, next.bodyFont()) : vanilla;
        control = available ? font(vanilla, next.controlFont()) : vanilla;
        heading = available ? font(vanilla, next.headingFont()) : vanilla;
        strong = available ? font(vanilla, next.strongFont()) : vanilla;
        return true;
    }

    static boolean available(String id) {
        if (id.isEmpty()) return true;
        Identifier font = Identifier.parse(id);
        Identifier resource = Identifier.fromNamespaceAndPath(font.getNamespace(), "font/" + font.getPath() + ".json");
        return ClientResourcePacks.contains(resource)
                || net.minecraft.client.Minecraft.getInstance().getResourceManager().getResource(resource).isPresent();
    }

    static Font font(Font vanilla, String id) {
        if (id.isEmpty()) return vanilla;
        var delegate = ((FontProviderAccessor) vanilla).bridge$provider();
        var selected = new FontDescription.Resource(Identifier.parse(id));
        return new Font(new Font.Provider() {
            @Override
            public GlyphSource glyphs(FontDescription description) {
                return delegate.glyphs(FontDescription.DEFAULT.equals(description) ? selected : description);
            }

            @Override
            public EffectGlyph effect() { return delegate.effect(); }
        });
    }

    static void field(GuiGraphics graphics, int x, int y, int width, int height, boolean focused, UiPresentation style) {
        int radius = style.appearance().controlRadius();
        var theme = style.theme();
        rounded(graphics, x, y, width, height, radius, focused ? theme.interactive() : theme.border());
        rounded(graphics, x + 1, y + 1, width - 2, height - 2, Math.max(0, radius - 1), theme.elevated());
    }

    static void rounded(GuiGraphics graphics, int x, int y, int width, int height, int requested, int color) {
        if (width <= 0 || height <= 0) return;
        int radius = Math.min(requested, Math.min(width, height) / 2);
        if (radius == 0) {
            graphics.fill(x, y, x + width, y + height, color);
            return;
        }
        for (int row = 0; row < radius; row++) {
            int cut = CORNERS[radius][row];
            graphics.fill(x + cut, y + row, x + width - cut, y + row + 1, color);
            graphics.fill(x + cut, y + height - row - 1, x + width - cut, y + height - row, color);
        }
        if (height > radius * 2) graphics.fill(x, y + radius, x + width, y + height - radius, color);
    }

    static void centered(GuiGraphics graphics, Font font, String text, int x, int y, int width, int color) {
        String clipped = font.plainSubstrByWidth(text, Math.max(1, width - 6));
        graphics.drawString(font, clipped, x + (width - font.width(clipped)) / 2, y, color, false);
    }

    private static int[][] corners() {
        int[][] result = new int[25][];
        for (int radius = 1; radius < result.length; radius++) {
            result[radius] = new int[radius];
            for (int row = 0; row < radius; row++) {
                double height = radius - row - .5;
                result[radius][row] = (int) Math.round(radius - Math.sqrt(radius * radius - height * height));
            }
        }
        return result;
    }
}
