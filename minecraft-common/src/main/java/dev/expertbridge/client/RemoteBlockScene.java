package dev.expertbridge.client;

import dev.expertbridge.api.UiBlockScene;
import dev.expertbridge.api.UiCanvas;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.api.UiPresentation;
import dev.expertbridge.mixin.GuiMeshAccess;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import org.joml.Matrix3x2f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Client-owned camera and hit testing in the same coordinate system as the native block scene. */
final class RemoteBlockScene {
    private static final float TOP = (float) (Math.PI / 2);
    private static final long DOUBLE_CLICK_MS = 420;
    private UiBlockScene scene;
    private UiDocument.Node sceneNode;
    private Map<String, UiDocument.Node> bindings;
    private int turns;
    private boolean faceMode;
    private Direction hoveredFace, pressedFace;
    private UiDocument.Node hoveredButton;
    private int accent;
    private record Hit(UiBlockScene.Cell cell, Direction normal) {}
    private Object modelGeneration;
    private final Map<String, Model> models = new HashMap<>();
    private List<BlockSceneRenderer.Part> parts = List.of();
    private List<AABB> modelBounds = List.of();
    private Vector3f center = new Vector3f();
    private Quaternionf fittedCamera;
    private float spanX, spanY;
    private float yaw, pitch, zoom = 1;
    private boolean north, pressed, dragged;
    private double downX, downY;
    private UiBlockScene.Cell selected;
    private long lastClick;
    private int x, y, width, height;

    static int faceTurns(UiBlockScene target, String hint) {
        var prefix = UiBlockScene.FACE_BUTTONS;
        if (target.view() != UiBlockScene.View.ORBIT || target.cells().size() != 1
                || target.cells().getFirst().article() || hint.length() != prefix.length()+1
                || !hint.startsWith(prefix)) return -1;
        int rotation = hint.charAt(prefix.length()) - '0';
        return rotation >= 0 && rotation < 4 ? rotation : -1;
    }

    static Direction worldSide(Direction normal, int turns) {
        if (normal.getAxis().isVertical()) return normal;
        for (int i = 0; i < turns; i++) normal = normal.getCounterClockWise();
        return normal;
    }

    private UiDocument.Node button(Direction side) {
        if (side == null) return null;
        var node = bindings.get(sceneNode.key() + "." + side.getSerializedName());
        return node != null && node.kind() == UiDocument.Kind.BUTTON && node.action() != null ? node : null;
    }

    boolean faceMode() { return faceMode; }

    String hoveredKey() { return hoveredButton == null ? null : hoveredButton.key(); }

    private static final class Model extends ItemStackRenderState {
        final List<LayerRenderState> active = new ArrayList<>();
        @Override public LayerRenderState newLayer() {
            var layer = super.newLayer();
            active.add(layer);
            return layer;
        }
    }

    void update(UiBlockScene next, UiDocument.Node node, Map<String, UiDocument.Node> nodes) {
        if (node == sceneNode && (!faceMode || nodes == bindings)) return;
        int rotation = faceTurns(next, node.tooltip());
        faceMode = rotation >= 0;
        turns = Math.max(0,rotation);
        sceneNode = node;
        bindings = faceMode ? nodes : Map.of();
        cancel();
        hoveredFace = null;
        hoveredButton = null;
        if (faceMode) { selected = null; lastClick = 0; }
        if (next.equals(scene)) return;
        boolean changedStructure = scene == null || !scene.id().equals(next.id());
        if (changedStructure) {
            models.clear();
            selected = null;
        }
        if (changedStructure || scene.view() != next.view()) reset(next.view());
        if (scene == null || !scene.cells().equals(next.cells())) {
            parts = List.of();
            cancel();
            if (selected != null && !next.cells().contains(selected)) selected = null;
            lastClick = 0;
        }
        if (scene == null || !scene.footprint().equals(next.footprint())) fittedCamera = null;
        scene = next;
    }

    private void reset(UiBlockScene.View view) {
        north = view == UiBlockScene.View.NORTH_UP;
        yaw = north ? 0 : -.57f;
        pitch = north ? TOP : .57f;
        zoom = 1;
        lastClick = 0;
    }

    private void bake() {
        var client = Minecraft.getInstance();
        var generation = client.getModelManager().getMissingBlockStateModel();
        if (generation != modelGeneration) {
            modelGeneration = generation;
            models.clear();
            parts = List.of();
        }
        if (!parts.isEmpty()) return;
        var all = new ArrayList<BlockSceneRenderer.Part>(scene.cells().size());
        var boxes = new ArrayList<AABB>(scene.cells().size());
        for (var cell : scene.cells()) {
            var model = models.computeIfAbsent(cell.model(), id -> {
                var stack = new ItemStack(Items.PAPER);
                stack.set(DataComponents.ITEM_MODEL, Identifier.parse(id));
                var resolved = new Model();
                client.getItemModelResolver().updateForTopItem(resolved, stack, ItemDisplayContext.NONE,
                        client.level, null, 0);
                return resolved;
            });
            var quads = model.active.stream().flatMap(layer -> layer.prepareQuadList().stream()).toList();
            all.add(new BlockSceneRenderer.Part(model,quads,cell.x(),cell.y(),cell.z(),cell.scale()));
            var aabb = model.getModelBoundingBox();
            float scale = cell.scale();
            var placed = new AABB(cell.x() + aabb.minX * scale, cell.y() + aabb.minY * scale,
                    cell.z() + aabb.minZ * scale, cell.x() + aabb.maxX * scale,
                    cell.y() + aabb.maxY * scale, cell.z() + aabb.maxZ * scale);
            boxes.add(placed);
        }
        parts = List.copyOf(all);
        modelBounds = List.copyOf(boxes);
        fittedCamera = null;
    }

    private Quaternionf camera() { return new Quaternionf().rotationX(pitch).rotateY(yaw + turns * TOP); }

    String recipeSelection(String tooltip) {
        if (scene == null || selected == null || !selected.article() || !tooltip.startsWith(UiBlockScene.RECIPE_BUTTON)) return null;
        String mask = tooltip.substring(UiBlockScene.RECIPE_BUTTON.length());
        if (!mask.matches("[A-Za-z0-9_-]{1,32}")) return null;
        try {
            var recipes = java.util.BitSet.valueOf(java.util.Base64.getUrlDecoder().decode(mask));
            int position = scene.cells().indexOf(selected);
            return position >= 0 && recipes.get(position) ? UiBlockScene.RECIPE_ACTION + selected.key() : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }

    private float scale() {
        return zoom * .84f * Math.min(width / Math.max(1.2f, spanX), height / Math.max(1.2f, spanY));
    }

    private void fit(Quaternionf camera) {
        if (camera.equals(fittedCamera)) return;
        var min = new Vector3f(Float.POSITIVE_INFINITY);
        var max = new Vector3f(Float.NEGATIVE_INFINITY);
        var point = new Vector3f();
        for (var bounds : modelBounds) {
            for (int corner = 0; corner < 8; corner++) {
                point.set((float) ((corner & 1) == 0 ? bounds.minX : bounds.maxX),
                        (float) ((corner & 2) == 0 ? bounds.minY : bounds.maxY),
                        (float) ((corner & 4) == 0 ? bounds.minZ : bounds.maxZ));
                camera.transform(point);
                min.min(point);
                max.max(point);
            }
        }
        if (north) {
            var footprint = scene.footprint();
            min.x = footprint.minX() - .5f;
            max.x = footprint.maxX() + .5f;
            min.y = -footprint.maxZ() - .5f;
            max.y = -footprint.minZ() + .5f;
        }
        spanX = max.x - min.x;
        spanY = max.y - min.y;
        center = camera.transformInverse(min.add(max).mul(.5f));
        fittedCamera = camera;
    }

    void render(GuiGraphics g, Font font, UiPresentation.Theme theme, int x, int y, int width, int height,
                ScreenRectangle clip, int mx, int my) {
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        bake();
        var camera = camera();
        fit(camera);
        float scale = scale();
        var pose = new Matrix3x2f(g.pose());
        var viewport = new ScreenRectangle(x, y, width, height);
        var scissor = clip.transformMaxBounds(pose);
        var area = viewport.transformMaxBounds(pose).intersection(scissor);
        if (area == null) return;
        g.fill(x, y, x + width, y + height, theme.panel());
        g.fill(x, y, x + width, y + 1, theme.border());
        g.fill(x, y + height - 1, x + width, y + height, theme.border());
        if (north) drawGrid(g, font, theme, scale);
        Direction localSide = null;
        if (faceMode) {
            var hit = !dragged && contains(mx,my) && clip.containsPoint(mx,my) ? pick(mx,my) : null;
            localSide = hit == null ? null : hit.normal();
            hoveredFace = localSide == null ? null : worldSide(localSide, turns);
            hoveredButton = button(hoveredFace);
            accent = theme.interactive();
            if (hoveredButton != null) {
                var marker = bindings.get(hoveredButton.key() + ".color");
                if (marker != null && marker.control() instanceof UiCanvas.Scene canvas && !canvas.marks().isEmpty())
                    accent = canvas.marks().getFirst().color() | 0xff000000;
            }
        }
        ((GuiMeshAccess) g).bridge$renderState().submitPicturesInPictureState(
                new BlockSceneRenderer.Frame(x, y, x + width, y + height, scale, pose, scissor, area,
                        camera, center, parts, selected == null ? -1 : scene.cells().indexOf(selected),
                        hoveredButton == null ? null : localSide, accent));
    }

    private void drawGrid(GuiGraphics g, Font font, UiPresentation.Theme theme, float scale) {
        int midX = x + width / 2, midY = y + height / 2;
        int ink = 0x40866840;
        var footprint = scene.footprint();
        g.enableScissor(x, y, x + width, y + height);
        for (int ix = footprint.minX(); ix <= footprint.maxX() + 1; ix++) {
            int line = Math.round(midX + (ix - .5f - center.x) * scale);
            g.fill(line, y + 1, line + 1, y + height - 1, ink);
        }
        for (int iz = footprint.minZ(); iz <= footprint.maxZ() + 1; iz++) {
            int line = Math.round(midY + (iz - .5f - center.z) * scale);
            g.fill(x, line, x + width, line + 1, ink);
        }
        g.drawString(font, "С ↑", x + 5, y + 5, theme.muted(), false);
        g.disableScissor();
    }

    void caption(GuiGraphics g, Font font, UiPresentation.Theme theme, String placeholder,
                 int left, int top, int width, int height) {
        if (faceMode && hoveredButton != null) {
            String text = hoveredButton.tooltip();
            int lineEnd = text.indexOf('\n');
            if (lineEnd >= 0) text = text.substring(0,lineEnd);
            if (text.isBlank()) text = hoveredButton.text();
            g.fill(left,top,left+width,top+height,theme.elevated());
            g.fill(left,top,left+2,top+height,accent);
            g.drawString(font,font.plainSubstrByWidth(text,width-10),left+6,top+3,accent,false);
            return;
        }
        var lines = font.split(Component.literal(selected == null ? placeholder : selected.label()), width - 10);
        if (selected != null) {
            g.fill(left,top,left+width,top+height,theme.elevated());
            g.fill(left,top,left+2,top+height,0xffa87327);
        }
        int lineY = top + 3;
        for (var line : lines) {
            if (lineY + font.lineHeight > top + height) break;
            g.drawString(font,line,left+6,lineY,theme.text(),false);
            lineY += font.lineHeight;
        }
        if (selected != null && selected.article() && lineY + font.lineHeight <= top+height) {
            String hint = font.plainSubstrByWidth("Двойной клик · статья",width-10);
            g.drawString(font,hint,left+6,lineY,theme.muted(),false);
        }
    }

    boolean contains(double mx, double my) {
        return mx >= x && my >= y && mx < x + width && my < y + height;
    }

    void press(double mx, double my) {
        pressed = true;
        dragged = false;
        downX = mx;
        downY = my;
        var hit = faceMode ? pick(mx,my) : null;
        pressedFace = hit == null ? null : worldSide(hit.normal(), turns);
    }

    void drag(double mx, double my, double dx, double dy) {
        if (!pressed || !dragged && Math.hypot(mx - downX, my - downY) < 3) return;
        dragged = true;
        if (north) return;
        lastClick = 0;
        yaw = (float) Math.IEEEremainder(yaw + dx * .018, 2 * Math.PI);
        pitch = (float) Math.clamp(pitch + dy * .018, -TOP, TOP);
    }

    void zoom(double scroll) {
        zoom = (float) Math.clamp(zoom * Math.pow(1.14, scroll), .6, 2.2);
        lastClick = 0;
    }

    void cancel() { pressed = dragged = false; pressedFace = null; }

    String release(double mx, double my, long now) {
        boolean click = pressed && !dragged && contains(mx, my) && Math.hypot(mx - downX, my - downY) < 3;
        Direction started = pressedFace;
        cancel();
        if (!click) return null;
        var point = pick(mx, my);
        if (faceMode) {
            if (point == null || started != worldSide(point.normal(), turns)) return null;
            var target = button(started);
            return target == null ? null : target.key();
        }
        var hit = point == null ? null : point.cell();
        boolean twice = hit != null && hit.equals(selected) && now - lastClick <= DOUBLE_CLICK_MS;
        selected = hit;
        lastClick = now;
        return twice && hit.article() ? hit.key() : null;
    }

    private Hit pick(double mx, double my) {
        float scale = scale();
        float sx = (float) (mx - x - width * .5) / scale;
        float sy = (float) (y + height * .5 - my) / scale;
        var camera = camera();
        var a = new Vector3f();
        var b = new Vector3f();
        var c = new Vector3f();
        var d = new Vector3f();
        float nearest = Float.NEGATIVE_INFINITY;
        UiBlockScene.Cell hit = null;
        Direction normal = null;
        for (int i = 0; i < parts.size(); i++) {
            var part = parts.get(i);
            for (var quad : part.quads()) {
                project(part, quad, 0, camera, a);
                project(part, quad, 1, camera, b);
                project(part, quad, 2, camera, c);
                project(part, quad, 3, camera, d);
                float depth = Math.max(depth(a, b, c, sx, sy), depth(a, c, d, sx, sy));
                if (depth > nearest) {
                    nearest = depth;
                    hit = scene.cells().get(i);
                    normal = quad.direction();
                }
            }
        }
        return hit == null ? null : new Hit(hit,normal);
    }

    private void project(BlockSceneRenderer.Part part, BakedQuad quad, int index, Quaternionf camera, Vector3f out) {
        out.set(quad.position(index)).sub(.5f, .5f, .5f).mul(part.scale())
                .add(part.x(), part.y(), part.z()).sub(center);
        camera.transform(out);
    }

    private static float depth(Vector3f a, Vector3f b, Vector3f c, float x, float y) {
        float cross = (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
        if (Math.abs(cross) < .00001f) return Float.NEGATIVE_INFINITY;
        float u = ((x - a.x) * (c.y - a.y) - (y - a.y) * (c.x - a.x)) / cross;
        float v = ((b.x - a.x) * (y - a.y) - (b.y - a.y) * (x - a.x)) / cross;
        if (u < 0 || v < 0 || u + v > 1) return Float.NEGATIVE_INFINITY;
        return a.z + u * (b.z - a.z) + v * (c.z - a.z);
    }
}
