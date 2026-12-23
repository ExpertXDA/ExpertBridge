package dev.expertbridge.client;

import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.expertbridge.api.UiMap;
import dev.expertbridge.mixin.GuiMeshAccess;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.render.TextureSetup;
import net.minecraft.client.gui.render.state.GuiElementRenderState;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import org.joml.Matrix3x2fc;
import org.lwjgl.glfw.GLFW;

/** Viewer-local viewport over a server-authorized, revisioned map node. */
final class RemoteMap extends AbstractWidget {
    private static final int BACKGROUND = 0xff101820, PANEL = 0xff1a2530;
    private static final int BORDER = 0xff43576a, TEXT = 0xfff0f4f8, MUTED = 0xffa6b5c3;
    private static final int ACCENT = 0xff78d4fa;
    private static final int LAYER_HEIGHT = 15, MARKER_RADIUS = 4;
    private final Font font;
    private final Consumer<String> submit;
    private final Map<String, Boolean> visibleLayers = new HashMap<>();
    private final Map<AreaKey, TimedArea> timedAreas = new HashMap<>();
    private UiMap.Scene scene;
    private Geometry geometry;
    private double centerX, centerY, zoom = 1;
    private boolean actionable, pointerDown, panning;
    private double pressX, pressY, lastX, lastY;
    private String selectedMarker;
    private BiPredicate<Double, Double> insideClip = (x, y) -> true;

    RemoteMap(Font font, Consumer<String> submit) {
        super(0, 0, 1, 1, Component.empty());
        this.font = font;
        this.submit = submit;
    }

    void update(UiMap.Scene next, String label, boolean actionable, long now) {
        this.actionable = actionable;
        setMessage(label.isBlank() ? ClientBridge.text("ui_map") : Component.literal(label));
        if (scene == next) return;
        cancelPointer();
        boolean reset = scene == null || !scene.id().equals(next.id());
        scene = next;
        geometry = null;
        if (reset) {
            visibleLayers.clear();
            timedAreas.clear();
            selectedMarker = null;
            resetView();
        }
        Set<String> layerKeys = new HashSet<>();
        Set<AreaKey> areaKeys = new HashSet<>();
        for (var layer : next.layers()) {
            layerKeys.add(layer.key());
            visibleLayers.putIfAbsent(layer.key(), layer.visibleInitially());
            for (var area : layer.areas()) {
                if (area.lifetimeMillis() == 0) continue;
                var key = new AreaKey(layer.key(), area.key());
                areaKeys.add(key);
                timedAreas.compute(key, (ignored, previous) -> previous != null && previous.area().equals(area)
                        ? previous : new TimedArea(area, now + area.lifetimeMillis()));
            }
        }
        visibleLayers.keySet().retainAll(layerKeys);
        timedAreas.keySet().retainAll(areaKeys);
    }

    void cancelPointer() {
        pointerDown = false;
        panning = false;
    }

    void clip(BiPredicate<Double, Double> insideClip) {
        this.insideClip = insideClip;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float frameTime) {
        var viewport = plot();
        if (viewport.width() < 1 || viewport.height() < 1) return;
        var view = projection(viewport);
        graphics.fill(getX(), getY(), getRight(), getBottom(), isFocused() ? ACCENT : BORDER);
        graphics.fill(getX() + 1, getY() + 1, getRight() - 1, getBottom() - 1, PANEL);
        renderLayers(graphics, mouseX, mouseY);
        graphics.enableScissor(viewport.x(), viewport.y(), viewport.right(), viewport.bottom());
        Component hint;
        try {
            graphics.fill(viewport.x(), viewport.y(), viewport.right(), viewport.bottom(), BACKGROUND);
            long now = System.nanoTime() / 1_000_000;
            renderTerrain(graphics, view, now);
            for (var layer : scene.layers()) {
                if (!visibleLayers.get(layer.key())) continue;
                for (var marker : layer.markers()) drawMarker(graphics, view, marker, mouseX, mouseY);
            }
            hint = viewport.contains(mouseX, mouseY) && !panning ? hint(view, mouseX, mouseY, now) : null;
        } finally {
            graphics.disableScissor();
        }
        if (hint != null) graphics.setTooltipForNextFrame(font, hint, mouseX, mouseY);
    }

    private void renderLayers(GuiGraphics graphics, int mouseX, int mouseY) {
        for (int i = 0; i < scene.layers().size(); i++) {
            var layer = scene.layers().get(i);
            var button = layerButton(i);
            boolean shown = visibleLayers.get(layer.key());
            boolean hover = button.contains(mouseX, mouseY);
            graphics.fill(button.x(), button.y(), button.right(), button.bottom(),
                    hover && active ? 0xff324457 : 0xff223140);
            graphics.fill(button.x() + 4, button.y() + 4, button.x() + 9, button.y() + 9,
                    shown ? ACCENT : BORDER);
            if (!shown) graphics.fill(button.x() + 5, button.y() + 5, button.x() + 8, button.y() + 8, PANEL);
            String text = font.plainSubstrByWidth(layer.label(), Math.max(0, button.width() - 15));
            graphics.drawString(font, text, button.x() + 13, button.y() + 3, shown ? TEXT : MUTED);
            if (hover && !text.equals(layer.label())) graphics.setTooltipForNextFrame(
                    font, Component.literal(layer.label()), mouseX, mouseY);
        }
    }

    private void renderTerrain(GuiGraphics graphics, Projection view, long now) {
        var access = (GuiMeshAccess) graphics;
        // The native snapshot includes both the current transform and the parent clip.
        var parameters = access.bridge$drawParameters(1);
        ScreenRectangle scissor = parameters.scissor();
        if (scissor == null || scissor.width() <= 0 || scissor.height() <= 0) return;
        if (geometry == null || !geometry.view().equals(view) || now >= geometry.expiresAt()) {
            var quads = new Quads();
            long expiresAt = drawTerrain(quads, view, now);
            geometry = new Geometry(view, expiresAt, quads.overflow ? null : quads);
        }
        var quads = geometry.quads();
        if (quads == null) {
            drawTerrain(graphics::fill, view, now);
        } else if (quads.used != 0) {
            var viewport = view.viewport();
            var bounds = new ScreenRectangle(viewport.x(), viewport.y(), viewport.width(), viewport.height())
                    .transformMaxBounds(parameters.pose()).intersection(scissor);
            if (bounds != null) {
                access.bridge$renderState()
                        .submitGuiElement(new TileAreaState(parameters.pose(), quads, scissor, bounds));
            }
        }
    }

    private long drawTerrain(Fill fill, Projection view, long now) {
        long expiresAt = Long.MAX_VALUE;
        for (var layer : scene.layers()) {
            if (!visibleLayers.get(layer.key())) continue;
            for (var tile : layer.tiles()) drawTile(fill, view, tile);
            for (var area : layer.areas()) {
                long until = area.lifetimeMillis() == 0 ? Long.MAX_VALUE
                        : timedAreas.get(new AreaKey(layer.key(), area.key())).until();
                if (now < until) {
                    drawArea(fill, view, area);
                    expiresAt = Math.min(expiresAt, until);
                }
            }
        }
        return expiresAt;
    }

    private static void drawTile(Fill graphics, Projection view, UiMap.Tile tile) {
        var bounds = tile.extent();
        double dx = bounds.width() / tile.columns(), dy = bounds.height() / tile.rows();
        var viewport = view.viewport();
        if (view.x(bounds.right()) <= viewport.x() || view.x(bounds.left()) >= viewport.right()
                || view.y(bounds.bottom()) <= viewport.y() || view.y(bounds.top()) >= viewport.bottom()) return;
        for (int row = 0; row < tile.rows(); row++) {
            int y = view.y(bounds.top() + dy * row), bottom = view.y(bounds.top() + dy * (row + 1));
            if (y == bottom || bottom <= viewport.y() || y >= viewport.bottom()) continue;
            for (int column = 0; column < tile.columns(); column++) {
                int color = tile.colors().get(row * tile.columns() + column);
                if ((color >>> 24) == 0) continue;
                int x = view.x(bounds.left() + dx * column), right = view.x(bounds.left() + dx * (column + 1));
                if (x < right && right > viewport.x() && x < viewport.right())
                    graphics.fill(x, y, right, bottom, color);
            }
        }
    }

    private static void drawArea(Fill graphics, Projection view, UiMap.Area area) {
        var points = area.vertices();
        int count = points.size();
        int[] xs = new int[count], ys = new int[count];
        int last = Integer.MIN_VALUE, first = Integer.MAX_VALUE;
        for (int i = 0; i < count; i++) {
            xs[i] = view.x(points.get(i).x());
            ys[i] = view.y(points.get(i).y());
            first = Math.min(first, ys[i]);
            last = Math.max(last, ys[i]);
        }
        var viewport = view.viewport();
        if (last < viewport.y() || first >= viewport.bottom()) return;
        if ((area.fill() >>> 24) != 0) {
            int[] edges = new int[count];
            for (int y = Math.max(viewport.y(), first); y < Math.min(viewport.bottom(), last); y++) {
                int intersections = 0;
                for (int i = 0, j = count - 1; i < count; j = i++) {
                    if ((ys[i] <= y) == (ys[j] <= y)) continue;
                    double fraction = (y + 0.5 - ys[i]) / (ys[j] - (double) ys[i]);
                    edges[intersections++] = (int) Math.round(xs[i] + fraction * (xs[j] - (double) xs[i]));
                }
                Arrays.sort(edges, 0, intersections);
                for (int i = 0; i + 1 < intersections; i += 2) {
                    int left = Math.max(viewport.x(), edges[i]);
                    int right = Math.min(viewport.right(), edges[i + 1]);
                    if (left >= right) continue;
                    if (area.pattern() == UiMap.Pattern.SOLID) {
                        graphics.fill(left, y, right, y + 1, area.fill());
                    } else {
                        int stripe = left - Math.floorMod(left + y, 8);
                        for (; stripe < right; stripe += 8) {
                            if (stripe + 2 > left)
                                graphics.fill(Math.max(left, stripe), y, Math.min(right, stripe + 2), y + 1, area.fill());
                        }
                    }
                }
            }
        }
        if ((area.outline() >>> 24) != 0)
            for (int i = 0, j = count - 1; i < count; j = i++)
                line(graphics, viewport, xs[j], ys[j], xs[i], ys[i], area.outline());
    }

    private static void line(Fill graphics, Rect rect, int x1, int y1, int x2, int y2, int color) {
        boolean horizontal = Math.abs(x2 - x1) >= Math.abs(y2 - y1);
        int start = horizontal ? x1 : y1, end = horizontal ? x2 : y2;
        int otherStart = horizontal ? y1 : x1, otherEnd = horizontal ? y2 : x2;
        int min = Math.max(Math.min(start, end), horizontal ? rect.x() : rect.y());
        int max = Math.min(Math.max(start, end), (horizontal ? rect.right() : rect.bottom()) - 1);
        for (int pixel = min; pixel <= max; pixel++) {
            double fraction = start == end ? 0 : (pixel - (double) start) / (end - (double) start);
            int other = (int) Math.round(otherStart + (otherEnd - (double) otherStart) * fraction);
            int x = horizontal ? pixel : other, y = horizontal ? other : pixel;
            if (rect.contains(x, y)) graphics.fill(x, y, x + 1, y + 1, color);
        }
    }

    private void drawMarker(GuiGraphics graphics, Projection view, UiMap.Marker marker, int mx, int my) {
        int x = view.x(marker.point().x()), y = view.y(marker.point().y());
        if (!view.viewport().contains(x, y)) return;
        boolean highlighted = marker.key().equals(selectedMarker) || markerHit(x, y, mx, my);
        int outline = highlighted ? TEXT : BACKGROUND;
        int color = marker.color() | 0xff000000;
        for (int dy = -MARKER_RADIUS; dy <= MARKER_RADIUS; dy++) {
            int width = MARKER_RADIUS - Math.abs(dy);
            graphics.fill(x - width, y + dy, x + width + 1, y + dy + 1, outline);
            if (width > 0) graphics.fill(x - width + 1, y + dy, x + width, y + dy + 1, color);
        }
        if (highlighted && !marker.label().isBlank()) {
            int labelWidth = font.width(marker.label());
            int labelX = x + 8 + labelWidth < view.viewport().right() ? x + 7 : x - labelWidth - 7;
            graphics.fill(labelX - 2, y - 6, labelX + labelWidth + 2, y + 6, BACKGROUND);
            graphics.drawString(font, marker.label(), labelX, y - 4, TEXT);
        }
    }

    private Component hint(Projection view, int mx, int my, long now) {
        var marker = markerAt(view, mx, my);
        if (marker != null) {
            String text = marker.tooltip().isBlank() ? marker.label() : marker.tooltip();
            if (!text.isBlank()) return Component.literal(text);
        }
        double x = view.worldX(mx), y = view.worldY(my);
        for (var layer : scene.layers().reversed()) {
            if (!visibleLayers.get(layer.key())) continue;
            for (var area : layer.areas().reversed()) {
                if (!area.tooltip().isBlank() && present(layer, area, now) && contains(area, x, y))
                    return Component.literal(area.tooltip());
            }
        }
        return null;
    }

    private static boolean contains(UiMap.Area area, double x, double y) {
        boolean inside = false;
        var vertices = area.vertices();
        for (int i = 0, j = vertices.size() - 1; i < vertices.size(); j = i++) {
            var a = vertices.get(i);
            var b = vertices.get(j);
            if ((a.y() > y) != (b.y() > y) && x < a.x() + (y - a.y()) * (b.x() - a.x()) / (b.y() - a.y()))
                inside = !inside;
        }
        return inside;
    }

    private boolean present(UiMap.Layer layer, UiMap.Area area, long now) {
        return area.lifetimeMillis() == 0 || now < timedAreas.get(new AreaKey(layer.key(), area.key())).until();
    }

    private UiMap.Marker markerAt(Projection view, double x, double y) {
        for (var layer : scene.layers().reversed()) {
            if (!visibleLayers.get(layer.key())) continue;
            for (var marker : layer.markers().reversed()) {
                int mx = view.x(marker.point().x()), my = view.y(marker.point().y());
                if (view.viewport().contains(mx, my) && markerHit(mx, my, x, y)) return marker;
            }
        }
        return null;
    }

    private static boolean markerHit(int mx, int my, double x, double y) {
        return Math.abs(mx - x) + Math.abs(my - y) <= MARKER_RADIUS + 2;
    }

    @Override
    public void onClick(MouseButtonEvent event, boolean twice) {
        pointerDown = true;
        panning = false;
        lastX = pressX = event.x();
        lastY = pressY = event.y();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (!active || !pointerDown || event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
        var viewport = plot();
        if (viewport.width() < 1 || viewport.height() < 1) return false;
        if (viewport.contains(pressX, pressY) && (panning || Math.hypot(event.x() - pressX, event.y() - pressY) > 3)) {
            pan(viewport, lastX - event.x(), lastY - event.y());
            lastX = event.x();
            lastY = event.y();
            panning = true;
        }
        return true;
    }

    @Override
    public void onRelease(MouseButtonEvent event) {
        boolean click = active && pointerDown && !panning
                && insideClip.test(event.x(), event.y())
                && Math.hypot(event.x() - pressX, event.y() - pressY) <= 3;
        cancelPointer();
        if (!click) return;
        for (int i = 0; i < scene.layers().size(); i++) {
            var button = layerButton(i);
            if (button.contains(pressX, pressY) && button.contains(event.x(), event.y())) {
                toggle(i);
                return;
            }
        }
        var viewport = plot();
        if (viewport.contains(pressX, pressY) && viewport.contains(event.x(), event.y())) {
            var view = projection(viewport);
            var marker = markerAt(view, event.x(), event.y());
            if (marker != null && marker == markerAt(view, pressX, pressY)) activate(marker);
        }
    }

    boolean scroll(double x, double y, double amount) {
        var viewport = plot();
        if (!active || !viewport.contains(x, y) || amount == 0) return false;
        cancelPointer();
        zoom(viewport, x, y, Math.pow(1.25, Math.clamp(amount, -4, 4)));
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (!active || !isFocused()) return false;
        int key = event.key();
        var viewport = plot();
        if (viewport.width() < 1 || viewport.height() < 1) return false;
        if (key >= GLFW.GLFW_KEY_1 && key < GLFW.GLFW_KEY_1 + scene.layers().size()) {
            toggle(key - GLFW.GLFW_KEY_1);
            return true;
        }
        switch (key) {
            case GLFW.GLFW_KEY_LEFT -> pan(viewport, -18, 0);
            case GLFW.GLFW_KEY_RIGHT -> pan(viewport, 18, 0);
            case GLFW.GLFW_KEY_UP -> pan(viewport, 0, -18);
            case GLFW.GLFW_KEY_DOWN -> pan(viewport, 0, 18);
            case GLFW.GLFW_KEY_EQUAL, GLFW.GLFW_KEY_KP_ADD -> zoom(viewport, viewport.centerX(), viewport.centerY(), 1.25);
            case GLFW.GLFW_KEY_MINUS, GLFW.GLFW_KEY_KP_SUBTRACT -> zoom(viewport, viewport.centerX(), viewport.centerY(), 0.8);
            case GLFW.GLFW_KEY_HOME -> resetView();
            case GLFW.GLFW_KEY_LEFT_BRACKET -> selectMarker(-1);
            case GLFW.GLFW_KEY_RIGHT_BRACKET -> selectMarker(1);
            case GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> {
                for (var marker : selectableMarkers()) {
                    if (marker.key().equals(selectedMarker)) {
                        activate(marker);
                        return true;
                    }
                }
                return false;
            }
            default -> { return false; }
        }
        return true;
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
        if (isFocused()) {
            output.add(NarratedElementType.USAGE, ClientBridge.text("ui_map_keys"));
            for (var marker : selectableMarkers())
                if (marker.key().equals(selectedMarker))
                    output.add(NarratedElementType.HINT, Component.literal(marker.label()));
        }
    }

    private void toggle(int index) {
        String key = scene.layers().get(index).key();
        visibleLayers.computeIfPresent(key, (ignored, shown) -> !shown);
        geometry = null;
    }

    private List<UiMap.Marker> selectableMarkers() {
        var markers = new ArrayList<UiMap.Marker>();
        if (actionable)
            for (var layer : scene.layers())
                if (visibleLayers.get(layer.key()))
                    for (var marker : layer.markers())
                        if (marker.selectable()) markers.add(marker);
        return markers;
    }

    private void selectMarker(int direction) {
        var markers = selectableMarkers();
        if (markers.isEmpty()) return;
        int at = direction > 0 ? -1 : 0;
        for (int i = 0; i < markers.size(); i++)
            if (markers.get(i).key().equals(selectedMarker)) at = i;
        var marker = markers.get(Math.floorMod(at + direction, markers.size()));
        selectedMarker = marker.key();
        centerX = marker.point().x();
        centerY = marker.point().y();
    }

    private void activate(UiMap.Marker marker) {
        if (active && actionable && marker.selectable()) {
            selectedMarker = marker.key();
            submit.accept(marker.key());
        }
    }

    private int columns() {
        return Math.clamp((getWidth() - 6) / 52, 1, scene.layers().size());
    }

    private Rect layerButton(int index) {
        int columns = columns(), column = index % columns, row = index / columns;
        int width = (getWidth() - 6) / columns;
        return new Rect(getX() + 3 + width * column, getY() + 3 + LAYER_HEIGHT * row, width - 2, 13);
    }

    private Rect plot() {
        int rows = Math.ceilDiv(scene.layers().size(), columns());
        int header = 3 + LAYER_HEIGHT * rows;
        return new Rect(getX() + 2, getY() + header, getWidth() - 4, getHeight() - header - 2);
    }

    private void resetView() {
        var extent = scene.extent();
        centerX = extent.left() + extent.width() / 2;
        centerY = extent.top() + extent.height() / 2;
        zoom = 1;
    }

    private Projection projection(Rect viewport) {
        var extent = scene.extent();
        double scale = zoom * Math.min(viewport.width() / extent.width(), viewport.height() / extent.height());
        double halfX = viewport.width() / (2 * scale), halfY = viewport.height() / (2 * scale);
        centerX = extent.width() / 2 <= halfX ? extent.left() + extent.width() / 2
                : Math.clamp(centerX, extent.left() + halfX, extent.right() - halfX);
        centerY = extent.height() / 2 <= halfY ? extent.top() + extent.height() / 2
                : Math.clamp(centerY, extent.top() + halfY, extent.bottom() - halfY);
        return new Projection(viewport, centerX, centerY, scale);
    }

    private void pan(Rect viewport, double dx, double dy) {
        double scale = projection(viewport).scale();
        centerX += dx / scale;
        centerY += dy / scale;
        projection(viewport);
    }

    private void zoom(Rect viewport, double x, double y, double multiplier) {
        var before = projection(viewport);
        double previousZoom = zoom;
        zoom = Math.clamp(zoom * multiplier, 1, 16);
        double scale = before.scale() * zoom / previousZoom;
        centerX = before.worldX(x) - (x - viewport.centerX()) / scale;
        centerY = before.worldY(y) - (y - viewport.centerY()) / scale;
        projection(viewport);
    }

    @FunctionalInterface
    private interface Fill {
        void fill(int left, int top, int right, int bottom, int color);
    }

    private record Geometry(Projection view, long expiresAt, Quads quads) {}

    /** Keep one bounded set of map quads. Dense scenes can use the native fill path directly. */
    private static final class Quads implements Fill {
        private static final int WORDS = 5, LIMIT = 16_384 * WORDS;
        private int[] data = new int[256 * WORDS];
        private int used;
        private boolean overflow;

        @Override
        public void fill(int left, int top, int right, int bottom, int color) {
            if (overflow) return;
            if (used == LIMIT) {
                overflow = true;
                return;
            }
            if (used == data.length) data = Arrays.copyOf(data, Math.min(LIMIT, data.length * 2));
            data[used++] = left;
            data[used++] = top;
            data[used++] = right;
            data[used++] = bottom;
            data[used++] = color;
        }
    }

    private record TileAreaState(Matrix3x2fc pose, Quads quads, ScreenRectangle scissorArea,
                                 ScreenRectangle bounds) implements GuiElementRenderState {
        @Override
        public RenderPipeline pipeline() { return RenderPipelines.GUI; }

        @Override
        public TextureSetup textureSetup() { return TextureSetup.noTexture(); }

        @Override
        public void buildVertices(VertexConsumer vertices) {
            int[] data = quads.data;
            for (int i = 0; i < quads.used; i += Quads.WORDS) {
                int left = data[i], top = data[i + 1], right = data[i + 2], bottom = data[i + 3];
                int color = data[i + 4];
                vertices.addVertexWith2DPose(pose, left, top).setColor(color);
                vertices.addVertexWith2DPose(pose, left, bottom).setColor(color);
                vertices.addVertexWith2DPose(pose, right, bottom).setColor(color);
                vertices.addVertexWith2DPose(pose, right, top).setColor(color);
            }
        }
    }

    private record AreaKey(String layer, String area) {}
    private record TimedArea(UiMap.Area area, long until) {}

    private record Rect(int x, int y, int width, int height) {
        int right() { return x + width; }
        int bottom() { return y + height; }
        double centerX() { return x + width / 2.0; }
        double centerY() { return y + height / 2.0; }
        boolean contains(double px, double py) { return px >= x && px < right() && py >= y && py < bottom(); }
    }

    private record Projection(Rect viewport, double centerX, double centerY, double scale) {
        int x(double x) { return (int) Math.round(viewport.centerX() + (x - centerX) * scale); }
        int y(double y) { return (int) Math.round(viewport.centerY() + (y - centerY) * scale); }
        double worldX(double x) { return centerX + (x - viewport.centerX()) / scale; }
        double worldY(double y) { return centerY + (y - viewport.centerY()) / scale; }
    }
}
