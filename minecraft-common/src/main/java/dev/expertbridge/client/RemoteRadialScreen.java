package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import org.lwjgl.glfw.GLFW;
import java.util.*;

/** Modal hold-to-select surface. Buttons are data sectors, never native click widgets. */
final class RemoteRadialScreen extends Screen {
    private UiWire.Snapshot snapshot;
    private final UiRadial spec;
    private final List<Integer> keys;
    private final UiRadialHold hold = new UiRadialHold(now());
    private boolean detached;
    private final long opened = now();
    private Wire.UiAction pending;
    private long submitted, lastSent;
    private int retries;
    private Icon[] icons;
    private final float[] hover;
    private long lastFrame = opened;

    // Optional tooltip: bridge.radial.icon/1|namespace:textures/...png|localized caption[|selected|seconds]
    private record Icon(Identifier texture, String caption, boolean selected, int seconds) {
        static Icon parse(UiDocument.Node node) {
            String value = node.tooltip();
            if (!value.startsWith("bridge.radial.icon/1|")) return null;
            String[] fields = value.split("\\|", -1);
            if (fields.length != 3 && fields.length != 5 || fields[2].isBlank()) return null;
            String id = fields[1];
            if (id.length() > 192 || id.contains("..") || id.contains("//") || id.contains("/./")
                    || !id.matches("[a-z0-9_.-]+:textures/[a-z0-9_./-]+\\.png")) return null;
            boolean state = fields.length == 5;
            if (state && (!fields[3].matches("[01]") || !fields[4].matches("[0-9]{1,9}"))) return null;
            return new Icon(Identifier.parse(id), fields[2].strip(), state && fields[3].equals("1"),
                    state ? Integer.parseInt(fields[4]) : 0);
        }

        boolean ready() {
            return ClientResourcePacks.ready(texture.getNamespace()) && ClientResourcePacks.contains(texture);
        }
    }

    RemoteRadialScreen(UiWire.Snapshot snapshot) {
        super(Component.literal(snapshot.document().root().text()));
        this.snapshot = snapshot;
        spec = (UiRadial) snapshot.document().root().control();
        icons = sectors().stream().map(Icon::parse).toArray(Icon[]::new);
        hover = new float[icons.length];
        var action = ClientBridge.actions.get(spec.activation());
        keys = action == null || ClientBridge.hidden(action) ? List.of()
                : List.copyOf(ClientBridge.binding(action));
    }
    UUID session() { return snapshot.session(); }
    long nextSequence() { return pending == null ? 0 : pending.sequence() + 1; }
    private static long now() { return System.nanoTime() / 1_000_000; }
    private List<UiDocument.Node> sectors() { return snapshot.document().root().children().subList(0,spec.sectors(snapshot.document().root().children().size())); }
    private int diameter() { return Math.min(spec.diameter(), (int)(Math.min(width, height) * .66)); }
    private int sector(double x, double y) {
        return UiRadialHold.sector(x, y, width / 2.0, height / 2.0, diameter(),
                sectors().size(), spec.innerRadius(), spec.outerRadius());
    }
    private boolean bindingValid() {
        var action = ClientBridge.actions.get(spec.activation());
        return action != null && !ClientBridge.hidden(action) && !keys.isEmpty()
                && keys.equals(ClientBridge.binding(action))
                && keys.stream().allMatch(k -> k != GLFW.GLFW_KEY_ESCAPE
                        && (k >= 32 && k <= 348 || k >= -8 && k <= -1));
    }
    private boolean down() {
        long window = minecraft.getWindow().handle();
        return keys.stream().allMatch(k -> k < 0
                ? GLFW.glfwGetMouseButton(window, -k - 1) == GLFW.GLFW_PRESS
                : GLFW.glfwGetKey(window, k) == GLFW.GLFW_PRESS);
    }
    private boolean assetsReady() {
        if(spec.chrome()!=null){var id=Identifier.parse(spec.chrome().panel().texture());if(!ClientResourcePacks.ready(id.getNamespace())||!ClientResourcePacks.contains(id))return false;}
        if (!spec.art().texture().isEmpty()) {
            var id = Identifier.parse(spec.art().texture());
            if (!ClientResourcePacks.ready(id.getNamespace()) || !ClientResourcePacks.contains(id)) return false;
        }
        if (!spec.art().font().isEmpty()) {
            var id = Identifier.parse(spec.art().font());
            var resource = Identifier.fromNamespaceAndPath(id.getNamespace(), "font/" + id.getPath() + ".json");
            if (!ClientResourcePacks.ready(id.getNamespace()) || !ClientResourcePacks.contains(resource)) return false;
        }
        return true;
    }
    private Component label(String text) {
        return spec.art().font().isEmpty() ? Component.literal(text)
                : Component.literal(text).withStyle(Style.EMPTY.withFont(
                        new FontDescription.Resource(Identifier.parse(spec.art().font()))));
    }
    @Override protected void init() {
        // A delayed server open after release must not execute a stale selection.
        if (!bindingValid() || !down() || !assetsReady()) onClose();
    }
    boolean update(UiWire.Snapshot next) {
        if (next.revision() <= snapshot.revision()) return true;
        var root = next.document().root();
        // A new gesture or changed sector identity must be opened as a new session.
        if (!spec.equals(root.control()) || root.children().size() != snapshot.document().root().children().size()) return false;
        for (int i = 0; i < sectors().size(); i++)
            if (!sectors().get(i).key().equals(root.children().get(i).key())
                    || !Objects.equals(sectors().get(i).action(), root.children().get(i).action()))
                return false;
        snapshot = next;
        icons = sectors().stream().map(Icon::parse).toArray(Icon[]::new);
        if (!root.enabled()) onClose();
        return true;
    }
    @Override public void tick() {
        if (detached || minecraft.screen != this) { hold.cancel(); return; }
        boolean valid = ClientBridge.active() && ClientBridge.uiEnabled()
                && minecraft.player != null && minecraft.player.isAlive() && minecraft.level != null
                && minecraft.isWindowActive() && minecraft.getOverlay() == null
                && snapshot.document().root().enabled() && bindingValid() && assetsReady();
        if (!valid) { onClose(); return; }
        long time = now();
        if (pending != null) {
            if (time - submitted >= 6000) { onClose(); return; }
            if (time - lastSent >= 1500 && retries < 2) {
                retries++; lastSent = time; ClientBridge.uiSend(pending);
            }
            return;
        }
        double x = minecraft.mouseHandler.xpos() * width / minecraft.getWindow().getScreenWidth();
        double y = minecraft.mouseHandler.ypos() * height / minecraft.getWindow().getScreenHeight();
        int selected = sector(x, y);
        boolean enabled = selected >= 0 && snapshot.document().enabled(sectors().get(selected).key());
        int result = hold.poll(down(), selected, sectors().size(), enabled, valid, time, spec.timeoutMillis());
        if (result == UiRadialHold.CANCEL) onClose();
        else if (result >= 0) {
            var node = sectors().get(result);
            if (node.action() == null) { onClose(); return; }
            pending = new Wire.UiAction(snapshot.epoch(), session(), snapshot.revision(), 0, node.key(), "");
            submitted = lastSent = time;
            ClientBridge.uiSend(pending);
        }
    }
    void result(Wire.UiResult result) {
        if (pending != null && result.sequence() == pending.sequence()) onClose();
    }
    @Override public boolean keyPressed(KeyEvent event) {
        if (event.key() == GLFW.GLFW_KEY_ESCAPE) onClose();
        return true;
    }
    @Override public boolean keyReleased(KeyEvent event) { return true; }
    private UiStyledLayout.Rect auxiliary(int index){int count=spec.chrome().buttons().size(),w=count==1?132:Math.min(132,(width-24)/2),x=count==1?width/2-66:index==0?width/2-w-3:width/2+3;return new UiStyledLayout.Rect(x,Math.max(6,height/2-diameter()/2-27),w,20);}
    @Override public boolean mouseClicked(MouseButtonEvent event, boolean twice) {if(event.button()==0&&pending==null&&spec.chrome()!=null)for(int i=0;i<spec.chrome().buttons().size();i++)if(auxiliary(i).hit(event.x(),event.y())){var node=snapshot.document().index().get(spec.chrome().buttons().get(i));if(node.action()!=null&&snapshot.document().enabled(node.key())){hold.cancel();pending=new Wire.UiAction(snapshot.epoch(),session(),snapshot.revision(),0,node.key(),"");submitted=lastSent=now();ClientBridge.resetInput();ClientBridge.uiSend(pending);}break;}return true;}
    @Override public boolean mouseReleased(MouseButtonEvent event) { return true; }
    @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) { return true; }
    @Override public boolean isPauseScreen() { return false; }
    @Override public void onClose() {
        if (detached) return;
        detached = true; hold.cancel(); ClientBridge.resetInput();
        ClientBridge.uiClose(session());
        if (minecraft != null && minecraft.screen == this) minecraft.setScreen(null);
    }
    void closeRemote() {
        detached = true; hold.cancel(); ClientBridge.resetInput();
        if (minecraft != null && minecraft.screen == this) minecraft.setScreen(null);
    }
    @Override public void removed() {
        hold.cancel(); ClientBridge.resetInput();
        if (!detached) { detached = true; ClientBridge.uiClose(session()); }
    }
    private void drawIcon(GuiGraphics g, Icon icon, int i, int d, boolean enabled) {
        double angle = i * 2 * Math.PI / icons.length;
        double radius = (spec.innerRadius() + spec.outerRadius()) * .5 * d;
        int x = width / 2 + (int)Math.round(Math.sin(angle) * radius);
        int y = height / 2 - (int)Math.round(Math.cos(angle) * radius);
        // Keep icons distinct on denser wheels. Scale along with the panel as it opens.
        double fit = Math.min(d * .158, 1.44 * radius * Math.sin(Math.PI / icons.length));
        float glow = enabled ? hover[i] : 0;
        int size = Math.max(1, (int)Math.round(fit * (1 + .125 * glow)));
        int left = x - size / 2, top = y - size / 2;
        if (glow > .02f) {
            int margin = Math.max(1, size / 16);
            g.blit(RenderPipelines.GUI_TEXTURED, icon.texture(), left - margin, top - margin, 0, 0,
                    size + 2 * margin, size + 2 * margin, 1, 1, 1, 1, ((int)(92 * glow) << 24) | 0xbceaff);
        }
        int light = !enabled ? 110 : icon.selected() ? 255 : 220 + Math.round(35 * glow);
        g.blit(RenderPipelines.GUI_TEXTURED, icon.texture(), left, top, 0, 0,
                size, size, 1, 1, 1, 1, 0xff000000 | light * 0x010101);
        if (icon.selected()) {
            int mark = top + size + 2;
            g.fill(x - 3, mark, x + 4, mark + 1, 0xffffdc8d);
            g.fill(x - 1, mark - 1, x + 2, mark + 2, 0xfffff3c5);
        }
        if (icon.seconds() > 0) {
            String digits = Integer.toString(icon.seconds());
            g.drawString(font, digits, left + size - font.width(digits), top + size - font.lineHeight, 0xffffe2a8);
        }
    }

    private void caption(GuiGraphics g, Icon icon, int d) {
        Component text = label(icon.caption());
        int bottom = height / 2 + d / 2;
        int y = bottom + 10;
        if (spec.chrome() != null && !spec.chrome().hint().isBlank()) {
            y = bottom + 24 + font.lineHeight <= height ? bottom + 23 : bottom;
        }
        float scale = Math.min(1f, (float)Math.max(1, width - 18) / Math.max(1, font.width(text)));
        g.pose().pushMatrix();
        g.pose().translate(width / 2, Math.min(height - font.lineHeight - 1, y));
        g.pose().scale(scale, scale);
        g.drawCenteredString(font, text, 0, 0, 0xfffff4d8);
        g.pose().popMatrix();
    }

    @Override public void render(GuiGraphics g, int mx, int my, float delta) {
        int d = diameter(), cx = width / 2, cy = height / 2;
        int hovered = pending == null ? sector(mx, my) : -1;
        double appear = spec.art().appearMillis() == 0 ? 1
                : Math.min(1, (double)(now() - opened) / spec.art().appearMillis());
        int drawn = (int)(d * (1 - .18 * Math.pow(1 - appear, 3)));
        if (!spec.art().texture().isEmpty()) {
            g.blit(Identifier.parse(spec.art().texture()), cx - drawn / 2, cy - drawn / 2,
                    cx - drawn / 2 + drawn, cy - drawn / 2 + drawn, 0, 1, 0, 1);
        } else {
        // Bounded scanline runs form an annulus with actual radial sectors, not a button grid.
        for (int y = -d / 2; y <= d / 2; y++) {
            int run = -d / 2, previous = -1;
            for (int x = -d / 2; x <= d / 2 + 1; x++) {
                int current = x > d / 2 ? -1 : sector(cx + x, cy + y);
                if (current != previous) {
                    if (previous >= 0) {
                        boolean enabled = snapshot.document().enabled(sectors().get(previous).key());
                        int color = !enabled ? 0xc8323238 : previous == hovered ? 0xe8a66b32
                                : (previous % 2 == 0 ? 0xdd333345 : 0xdd404054);
                        g.fill(cx + run, cy + y, cx + x, cy + y + 1, color);
                    }
                    run = x; previous = current;
                }
            }
        }
        }
        long frame = now();
        float blend = (float)(1 - Math.exp(-(frame - lastFrame) / 55.0));
        lastFrame = frame;
        for (int i = 0; i < sectors().size(); i++) {
            var node = sectors().get(i);
            hover[i] += ((i == hovered ? 1f : 0f) - hover[i]) * blend;
            Icon icon = icons[i];
            if (icon != null && icon.ready()) {
                drawIcon(g, icon, i, spec.art().texture().isEmpty() ? d : drawn, snapshot.document().enabled(node.key()));
                if (i == hovered) caption(g, icon, d);
                continue;
            }
            var layout = UiRadialLabels.layout(node.text(), d, i, sectors().size(),
                    spec.innerRadius(), spec.outerRadius(), text -> font.width(label(text)));
            if (layout.lines().isEmpty()) continue;
            g.pose().pushMatrix();
            g.pose().translate(cx + layout.x(), cy + layout.y());
            g.pose().scale(layout.scale(), layout.scale());
            int count = layout.lines().size();
            for (int row = 0; row < count; row++)
                g.drawCenteredString(font, label(layout.lines().get(row)), 0,
                        row * 9 - count * 9 / 2,
                        !snapshot.document().enabled(node.key()) ? -8095870
                                : i == hovered ? -9353 : -599835);
            g.pose().popMatrix();
        }
        g.drawCenteredString(font,label(font.plainSubstrByWidth(snapshot.document().root().text(),Math.max(1,d/3))),cx,cy-4,-11039);
        if(spec.chrome()!=null){String binding=keys.stream().map(ClientBridge::keyName).collect(java.util.stream.Collectors.joining(" + "));g.drawCenteredString(font,label(spec.chrome().hint().replace("%s",binding)),cx,cy+d/2+10,-2377784);for(int i=0;i<spec.chrome().buttons().size();i++){var node=snapshot.document().index().get(spec.chrome().buttons().get(i));var r=auxiliary(i);var panel=spec.chrome().panel();for(var b:UiStyledLayout.slices(panel,r))g.blit(Identifier.parse(panel.texture()),b.x(),b.y(),b.x()+b.width(),b.y()+b.height(),(float)b.u()/panel.textureWidth(),(float)(b.u()+b.sourceWidth())/panel.textureWidth(),(float)b.v()/panel.textureHeight(),(float)(b.v()+b.sourceHeight())/panel.textureHeight());g.drawCenteredString(font,label(node.text()),r.x()+r.width()/2,r.y()+6,!snapshot.document().enabled(node.key())?-8095870:r.hit(mx,my)?-9353:-599835);}}
    }
}
