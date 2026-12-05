package dev.expertbridge.client;

import net.minecraft.client.gui.GuiGraphics;

enum ComposerIcon {
    PHOTO, MICROPHONE, EXPRESSIONS, SEND;

    static final String PREFIX = "bridge.icon/1:";
    static final String SEND_PREFIX = PREFIX + "send:";

    static ComposerIcon from(String tooltip) {
        if (tooltip.startsWith(SEND_PREFIX) && tooltip.length() > SEND_PREFIX.length()) return SEND;
        return switch (tooltip) {
            case PREFIX + "photo" -> PHOTO;
            case PREFIX + "microphone" -> MICROPHONE;
            case PREFIX + "expressions" -> EXPRESSIONS;
            default -> null;
        };
    }

    void draw(GuiGraphics g, int x, int y, int color) {
        switch (this) {
            case PHOTO -> {
                fill(g,x,y,1,1,13,2,color); fill(g,x,y,1,12,13,13,color);
                fill(g,x,y,1,2,2,12,color); fill(g,x,y,12,2,13,12,color);
                fill(g,x,y,4,4,6,6,color); fill(g,x,y,4,9,10,11,color);
                fill(g,x,y,6,7,9,9,color); fill(g,x,y,9,8,11,11,color);
            }
            case MICROPHONE -> {
                fill(g,x,y,5,1,9,2,color); fill(g,x,y,4,2,10,7,color);
                fill(g,x,y,5,7,9,8,color); fill(g,x,y,2,6,3,9,color);
                fill(g,x,y,11,6,12,9,color); fill(g,x,y,3,9,11,10,color);
                fill(g,x,y,6,10,8,12,color); fill(g,x,y,4,12,10,13,color);
            }
            case SEND -> {
                fill(g,x,y,1,6,12,8,color);
                fill(g,x,y,6,3,8,5,color);
                fill(g,x,y,8,5,10,6,color);
                fill(g,x,y,10,6,13,8,color);
                fill(g,x,y,8,8,10,9,color);
                fill(g,x,y,6,9,8,11,color);
            }
            case EXPRESSIONS -> {
                fill(g,x,y,4,1,10,2,color); fill(g,x,y,2,2,4,4,color);
                fill(g,x,y,10,2,12,4,color); fill(g,x,y,1,4,2,10,color);
                fill(g,x,y,12,4,13,10,color); fill(g,x,y,2,10,4,12,color);
                fill(g,x,y,10,10,12,12,color); fill(g,x,y,4,12,10,13,color);
                fill(g,x,y,4,5,6,7,color); fill(g,x,y,8,5,10,7,color);
                fill(g,x,y,4,8,5,9,color); fill(g,x,y,9,8,10,9,color);
                fill(g,x,y,5,9,9,10,color);
            }
        }
    }

    private static void fill(GuiGraphics graphics, int x, int y, int left, int top, int right, int bottom, int color) {
        graphics.fill(x + left, y + top, x + right, y + bottom, color);
    }
}
