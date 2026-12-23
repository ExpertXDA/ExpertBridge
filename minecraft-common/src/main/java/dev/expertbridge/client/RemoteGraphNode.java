package dev.expertbridge.client;

import dev.expertbridge.api.UiGraphs;

import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.function.Consumer;

/** Defers pointer activation until release, separating a click from non-item node dragging. */
final class RemoteGraphNode extends BridgeButton {
    private final String key;
    private final int worldX, worldY;
    private final double zoom;
    private final boolean movable;
    private final Runnable click;
    private final Consumer<UiGraphs.Move> move;
    private boolean down;
    private double pointerX, pointerY;
    private int originalX, originalY;

    RemoteGraphNode(
            String key,
            int x,
            int y,
            int width,
            int height,
            Component label,
            int worldX,
            int worldY,
            double zoom,
            boolean movable,
            Runnable click,
            Consumer<UiGraphs.Move> move) {
        super(x, y, width, height, label, 0xff79dfff, b -> click.run());
        this.key = key;
        this.worldX = worldX;
        this.worldY = worldY;
        this.zoom = zoom;
        this.movable = movable;
        this.click = click;
        this.move = move;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean twice) {
        down = true;
        pointerX = event.x();
        pointerY = event.y();
        originalX = getX();
        originalY = getY();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!down || event.button() != 0) return false;
        if (movable)
            setPosition(
                    originalX + (int) Math.round(event.x() - pointerX),
                    originalY + (int) Math.round(event.y() - pointerY));
        return true;
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        if (!down) return;
        down = false;
        double dx = event.x() - pointerX, dy = event.y() - pointerY;
        if (movable) setPosition(originalX, originalY);
        if (Math.hypot(dx, dy) > 3) {
            if (movable) {
                int x = (int) Math.clamp(Math.round(worldX + dx / zoom), -4096, 4096),
                        y = (int) Math.clamp(Math.round(worldY + dy / zoom), -4096, 4096);
                move.accept(new UiGraphs.Move(key, x, y));
            }
        } else if (isMouseOver(event.x(), event.y()) && active) click.run();
    }
}
