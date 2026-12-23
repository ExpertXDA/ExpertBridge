package dev.expertbridge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;

enum ComposerIcon {
    PHOTO, MICROPHONE, EXPRESSIONS, SEND, FILE;

    static final String PREFIX = "bridge.icon/1:";
    static final String SEND_PREFIX = PREFIX + "send:";

    private static final int SIZE = 14;
    private static final int MAX_SCALE = 6;
    private static final int ATLAS_WIDTH = SIZE * MAX_SCALE * values().length;
    private static final int ATLAS_HEIGHT = SIZE * MAX_SCALE * (MAX_SCALE + 1) / 2;
    // Packed in enum order by tools/generate-composer-icons.py.
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("expertbridge", "textures/gui/composer-icons.png");

    static ComposerIcon from(String tooltip) {
        if (tooltip.startsWith(SEND_PREFIX) && tooltip.length() > SEND_PREFIX.length()) return SEND;
        return switch (tooltip) {
            case PREFIX + "photo" -> PHOTO;
            case PREFIX + "microphone" -> MICROPHONE;
            case PREFIX + "expressions" -> EXPRESSIONS;
            case PREFIX + "file" -> FILE;
            default -> null;
        };
    }

    void draw(GuiGraphics graphics, int x, int y, int color) {
        int scale = Math.clamp(Minecraft.getInstance().getWindow().getGuiScale(), 1, MAX_SCALE);
        int pixels = SIZE * scale;
        int row = pixels * (scale - 1) / 2;
        graphics.blit(RenderPipelines.GUI_TEXTURED, ATLAS, x, y, ordinal() * pixels, row,
                SIZE, SIZE, pixels, pixels, ATLAS_WIDTH, ATLAS_HEIGHT, color);
    }
}
