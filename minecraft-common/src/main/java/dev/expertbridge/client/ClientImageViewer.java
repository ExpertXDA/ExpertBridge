package dev.expertbridge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.function.BooleanSupplier;

import static org.lwjgl.glfw.GLFW.*;

public final class ClientImageViewer {
    private static ClientImageViewer current;

    record Navigation(Runnable previous, Runnable next, int index, int total) {}

    private final Screen owner;
    private final Identifier texture;
    private final int imageWidth, imageHeight;
    private final Component title;
    private final BooleanSupplier available;
    private final Runnable tickFrame, save;
    private final Navigation navigation;
    private double zoom = 1, offsetX, offsetY;

    private ClientImageViewer(Screen owner, Identifier texture, int width, int height, Component title,
                              BooleanSupplier available, Runnable tickFrame, Runnable save, Navigation navigation) {
        this.owner = owner;
        this.texture = texture;
        this.imageWidth = width;
        this.imageHeight = height;
        this.title = title;
        this.available = available;
        this.tickFrame = tickFrame;
        this.save = save;
        this.navigation = navigation;
    }

    static boolean show(Identifier texture, int width, int height, Component title, BooleanSupplier available,
                        Runnable tickFrame, Runnable save) {
        return show(texture, width, height, title, available, tickFrame, save, null);
    }

    static boolean show(Identifier texture, int width, int height, Component title, BooleanSupplier available,
                        Runnable tickFrame, Runnable save, Navigation navigation) {
        Screen screen = Minecraft.getInstance().screen;
        if (screen == null) return false;
        current = new ClientImageViewer(screen, texture, width, height, title, available, tickFrame, save, navigation);
        return true;
    }

    public static boolean active(Screen owner) {
        if (current == null || current.owner != owner) return false;
        if (current.available.getAsBoolean()) return true;
        current = null;
        return false;
    }

    public static void close(Screen owner) {
        if (current != null && current.owner == owner) current = null;
    }

    public static void render(Screen owner, GuiGraphics graphics, int mx, int my) {
        if (!active(owner)) return;
        var view = current;
        view.tickFrame.run();
        var remote = owner instanceof RemoteUiScreen screen ? screen : null;
        var style = remote == null ? dev.expertbridge.api.UiPresentation.DEFAULTS : remote.windowPresentation();
        var theme = style.theme();
        var font = remote == null ? Minecraft.getInstance().font : remote.uiFont();
        int width = owner.width, height = owner.height;
        graphics.fill(0, 0, width, height, (theme.background() & 0xFFFFFF) | 0xF2000000);
        graphics.fill(0, 0, width, 24, theme.panel());
        graphics.drawString(font, font.plainSubstrByWidth(view.title.getString(), Math.max(0, width - 122)),
                9, 8, theme.text(), false);
        var close = ClientBridge.text("close");
        drawButton(graphics, font, style, close, width - 56, width - 6, 3, mx, my);
        if (view.save != null) drawButton(graphics, font, style, ClientBridge.text("ui_media_save"), width - 153, width - 60, 3, mx, my);

        double scale = view.fit(owner) * view.zoom;
        int w = Math.max(1, (int) Math.round(view.imageWidth * scale));
        int h = Math.max(1, (int) Math.round(view.imageHeight * scale));
        view.clamp(owner, w, h);
        int x = (int) Math.round((width - w) / 2.0 + view.offsetX);
        int y = (int) Math.round((height - h) / 2.0 + view.offsetY);
        graphics.enableScissor(0, 25, width, height - 23);
        graphics.blit(RenderPipelines.GUI_TEXTURED, view.texture, x, y, 0, 0, w, h,
                view.imageWidth, view.imageHeight, view.imageWidth, view.imageHeight);
        graphics.disableScissor();
        var footer = ClientBridge.text("ui_image_viewer_help", (int) Math.round(view.zoom * 100)).getString();
        if (view.navigation != null) {
            footer = (view.navigation.index() + 1) + " / " + view.navigation.total() + "   ·   " + footer;
            if (view.navigation.previous() != null) drawButton(graphics, font, style, Component.literal("‹"), 6, 28, height / 2 - 9, mx, my);
            if (view.navigation.next() != null) drawButton(graphics, font, style, Component.literal("›"), width - 28, width - 6, height / 2 - 9, mx, my);
        }
        RemoteUiAppearance.centered(graphics, font, footer, 4, height - 15, width - 8, theme.muted());
    }

    private static void drawButton(GuiGraphics graphics, net.minecraft.client.gui.Font font,
                                   dev.expertbridge.api.UiPresentation style, Component text,
                                   int left, int right, int top, int mx, int my) {
        boolean hot = mx >= left && mx < right && my >= top && my < top + 18;
        var theme = style.theme();
        int radius = style.appearance() == null ? 3 : style.appearance().controlRadius();
        RemoteUiAppearance.rounded(graphics, left, top, right - left, 18, radius, hot ? theme.border() : theme.elevated());
        RemoteUiAppearance.centered(graphics, font, text.getString(), left, top + 5, right - left, theme.text());
    }

    public static boolean click(Screen owner, MouseButtonEvent event, boolean repeated) {
        if (!active(owner)) return false;
        if (event.button() == 0) {
            double x = event.x(), y = event.y();
            if (y >= 3 && y < 21 && x >= owner.width - 56 && x < owner.width - 6) close(owner);
            else if (current.save != null && y >= 3 && y < 21 && x >= owner.width - 153 && x < owner.width - 60)
                current.save.run();
            else if (current.navigation != null && Math.abs(y - owner.height / 2) <= 9 && x >= 6 && x < 28)
                navigate(current.navigation.previous());
            else if (current.navigation != null && Math.abs(y - owner.height / 2) <= 9 && x >= owner.width - 28 && x < owner.width - 6)
                navigate(current.navigation.next());
            else if (repeated && y >= 24) current.reset();
        }
        return true;
    }

    public static boolean drag(Screen owner, MouseButtonEvent event, double dx, double dy) {
        if (!active(owner)) return false;
        if (event.button() == 0 && event.y() >= 24) {
            current.offsetX += dx;
            current.offsetY += dy;
        }
        return true;
    }

    private static void navigate(Runnable direction) { if (direction != null) direction.run(); }

    public static boolean scroll(Screen owner, double x, double y, double vertical) {
        if (!active(owner)) return false;
        if (vertical != 0) current.zoom(owner, x, y, Math.pow(1.2, Math.clamp(vertical, -4, 4)));
        return true;
    }

    public static boolean key(Screen owner, KeyEvent event) {
        if (!active(owner)) return false;
        var view = current;
        switch (event.key()) {
            case GLFW_KEY_ESCAPE -> close(owner);
            case GLFW_KEY_0, GLFW_KEY_HOME -> view.reset();
            case GLFW_KEY_EQUAL, GLFW_KEY_KP_ADD -> view.zoom(owner, owner.width / 2.0, owner.height / 2.0, 1.2);
            case GLFW_KEY_MINUS, GLFW_KEY_KP_SUBTRACT -> view.zoom(owner, owner.width / 2.0, owner.height / 2.0, 1 / 1.2);
            case GLFW_KEY_LEFT -> view.offsetX += 32;
            case GLFW_KEY_RIGHT -> view.offsetX -= 32;
            case GLFW_KEY_UP -> view.offsetY += 32;
            case GLFW_KEY_DOWN -> view.offsetY -= 32;
            case GLFW_KEY_PAGE_UP -> { if (view.navigation != null) navigate(view.navigation.previous()); }
            case GLFW_KEY_PAGE_DOWN -> { if (view.navigation != null) navigate(view.navigation.next()); }
            default -> { }
        }
        return true;
    }

    private void zoom(Screen screen, double x, double y, double factor) {
        double next = Math.clamp(zoom * factor, 1, 5);
        double ratio = next / zoom;
        offsetX = (offsetX + screen.width / 2.0 - x) * ratio - screen.width / 2.0 + x;
        offsetY = (offsetY + screen.height / 2.0 - y) * ratio - screen.height / 2.0 + y;
        zoom = next;
    }

    private void reset() {
        zoom = 1;
        offsetX = offsetY = 0;
    }

    private double fit(Screen screen) {
        return Math.min(Math.max(1, screen.width - 20) / (double) imageWidth,
                Math.max(1, screen.height - 58) / (double) imageHeight);
    }

    private void clamp(Screen screen, int width, int height) {
        double maxX = Math.max(0, (width - screen.width + 20) / 2.0);
        double maxY = Math.max(0, (height - screen.height + 58) / 2.0);
        offsetX = Math.clamp(offsetX, -maxX, maxX);
        offsetY = Math.clamp(offsetY, -maxY, maxY);
    }
}
