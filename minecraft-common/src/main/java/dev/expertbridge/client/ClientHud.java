package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.*;

/** Noninteractive HUD groups; rendering never opens a Screen or unlocks the mouse. */
public final class ClientHud {
    private record Hud(
            UiWire.Snapshot snapshot, Map<String, net.minecraft.world.item.ItemStack> icons,
            Map<String, HudText> texts,
            StyledUiController styled, ClientHudProgram program, HudAppearance appearance, RemoteVoiceRoster roster,
            LayoutMember member, int nodeCount) {}

    private static final class HudAppearance {
        final RemoteUiAppearance look = new RemoteUiAppearance();
        final UiPresentation style;
        private long checkedAt;

        HudAppearance(UiPresentation style) { this.style = style; }

        void prepare(Font font) {
            long now = System.nanoTime();
            if (look.body != null && now - checkedAt < 200_000_000L) return;
            checkedAt = now;
            look.apply(style.appearance(), font);
        }
    }

    private static final class HudText {
        private final String text;
        private final int width;
        private List<FormattedCharSequence> lines = List.of();
        private Font font;
        private Language language;
        private long generation;
        private String clipped;

        HudText(String text, int width) {
            this.text = text;
            this.width = width;
        }

        void draw(GuiGraphics graphics, Font currentFont, int x, int y, int height, int color, boolean shadow) {
            var currentLanguage = Language.getInstance();
            if (font != currentFont || generation != fontGeneration || language != currentLanguage) {
                lines = currentFont.split(Component.literal(text), width);
                clipped = currentFont.width(text) <= width ? text
                        : currentFont.plainSubstrByWidth(text, Math.max(0, width - currentFont.width("…"))) + "…";
                font = currentFont;
                language = currentLanguage;
                generation = fontGeneration;
            }
            if (!shadow && height < currentFont.lineHeight * 2) {
                graphics.drawString(currentFont, clipped, x, y, color, false);
                return;
            }
            int visibleLines = Math.min(lines.size(), Math.max(1, height / currentFont.lineHeight));
            for (int i = 0; i < (shadow ? lines.size() : visibleLines); i++) {
                graphics.drawString(currentFont, lines.get(i), x, y, color, shadow);
                y += currentFont.lineHeight;
            }
        }
    }

    private record LayoutMember(UiHudPlacement placement, UiHudLayout.Rect reserved, boolean inWorld) {}

    private record Layout(int width, int height, boolean normalHud, List<ActionId> fixed,
                          Map<ActionId, UiHudLayout.Rect> placed) {}
    private static final Map<ActionId, Hud> groups = new TreeMap<>();
    private static Layout layout;
    private static long fontGeneration;

    public static void fontResourcesReloaded() {
        fontGeneration++;
    }

    public static void clear() {
        groups.values().forEach(g->{if(g.styled!=null)g.styled.clear();if(g.program!=null)g.program.clear();});
        groups.clear();
        layout = null;
    }

    public static void close(UUID id) {
        boolean removed = groups.values().removeIf(group -> {
            if (!group.snapshot.session().equals(id)) return false;
            if (group.styled != null) group.styled.clear();
            if (group.program != null) group.program.clear();
            return true;
        });
        if (removed) layout = null;
    }

    public static void update(UiWire.Snapshot snapshot) {
        var previous = groups.get(snapshot.document().template());
        if (previous != null
                && previous.snapshot.session().equals(snapshot.session())
                && previous.snapshot.revision() >= snapshot.revision()) return;
        var nodes = snapshot.document().index();
        int totalNodes = nodes.size();
        for (var group : groups.values())
            if (group != previous) totalNodes += group.nodeCount();
        if (totalNodes > 256) throw new IllegalArgumentException("HUD node limit");
        Map<String, net.minecraft.world.item.ItemStack> icons = null;
        Map<String, HudText> texts = null;
        var control = snapshot.document().root().control();
        boolean plain = !(control instanceof UiStyledWindow || control instanceof UiHudProgram);
        for (var node : nodes.values()) {
            if (node.kind() == UiDocument.Kind.ICON) {
                if (icons == null) icons = new HashMap<>();
                icons.put(node.key(), UiItemCodec.decode(node.text()));
            } else if (plain && node.kind() == UiDocument.Kind.TEXT) {
                if (texts == null) texts = new HashMap<>();
                int width = Math.max(1, (int) node.bounds().width());
                var old = previous == null ? null : previous.texts().get(node.key());
                texts.put(node.key(), old != null && old.width == width && old.text.equals(node.text())
                        ? old : new HudText(node.text(), width));
            }
        }
        StyledUiController styled=null;if(snapshot.document().root().control() instanceof UiStyledWindow){if(previous!=null&&previous.styled!=null&&previous.snapshot.session().equals(snapshot.session())){styled=previous.styled;styled.update(snapshot.document());}else styled=new StyledUiController(snapshot.session(),snapshot.document(),(n,v)->{},key->true);}else if(previous!=null&&previous.styled!=null)previous.styled.clear();
        ClientHudProgram program=null;if(snapshot.document().root().control() instanceof UiHudProgram p){if(previous!=null&&previous.program!=null&&previous.snapshot.session().equals(snapshot.session())){program=previous.program;program.update(p);}else program=new ClientHudProgram(p);}else if(previous!=null&&previous.program!=null)previous.program.clear();
        var member = layoutMember(snapshot.document());
        HudAppearance appearance = null;
        if (control instanceof UiPresentation style && style.appearance() != null) {
            appearance = previous != null && previous.appearance != null && previous.appearance.style.equals(style)
                    ? previous.appearance : new HudAppearance(style);
        }
        RemoteVoiceRoster roster = null;
        if (control instanceof UiVoiceRoster voice) {
            roster = previous == null || previous.roster() == null ? new RemoteVoiceRoster() : previous.roster();
            roster.update(voice);
        }
        groups.put(snapshot.document().template(), new Hud(snapshot, icons == null ? Map.of() : Map.copyOf(icons),
                texts == null ? Map.of() : Map.copyOf(texts), styled, program, appearance, roster, member, nodes.size()));
        boolean sizeChanged = control instanceof UiVoiceRoster voice
                && (previous == null || !(previous.snapshot().document().root().control() instanceof UiVoiceRoster old)
                    || old.members().size() != voice.members().size());
        if (!Objects.equals(previous == null ? null : previous.member(), member) || sizeChanged) layout = null;
    }

    public static void render(GuiGraphics graphics) {
        var mc = Minecraft.getInstance();
        if (mc.player == null
                || mc.level == null
                || mc.options.hideGui
                || mc.screen != null) return;
        if (!ClientMultimediaVideo.sharing()) ClientMultimediaVideo.VIEWS.renderOverlay(graphics);
        if (!mc.options.keyPlayerList.isDown() && !mc.gui.getDebugOverlay().showDebugScreen())
            BridgeVoiceLevelsScreen.renderHud(graphics);
        if (groups.isEmpty()) return;
        int width = graphics.guiWidth(), height = graphics.guiHeight();
        boolean normalHud = !mc.player.isSpectator() && !mc.player.isDeadOrDying()
                && !mc.options.keyPlayerList.isDown() && !mc.gui.getDebugOverlay().showDebugScreen();
        if (layout == null || layout.width() != width || layout.height() != height || layout.normalHud() != normalHud)
            layout = layout(width, height, normalHud);
        for (var template : layout.fixed()) render(groups.get(template), graphics, width, height);
        for (var entry : layout.placed().entrySet()) {
            var rect = entry.getValue();
            graphics.enableScissor(rect.x(), rect.y(), rect.right(), rect.bottom());
            graphics.pose().pushMatrix();
            try {
                graphics.pose().translate(rect.x(), rect.y());
                render(groups.get(entry.getKey()), graphics, rect.width(), rect.height());
            } finally {
                graphics.pose().popMatrix();
                graphics.disableScissor();
            }
        }
    }

    private static LayoutMember layoutMember(UiDocument document) {
        if (!document.root().enabled()) return null;
        var control = document.root().control();
        boolean inWorld = control instanceof UiStyledWindow style
                && style.presentation().hudVisibility() == UiWidgetPresentation.HudVisibility.IN_WORLD
                || control instanceof UiHudProgram program
                && program.visibility() == UiWidgetPresentation.HudVisibility.IN_WORLD;
        var placement = document.hudPlacement();
        UiHudLayout.Rect reserved = null;
        if (placement == null && !(control instanceof UiStyledWindow || control instanceof UiHudProgram)) {
            var bounds = document.root().bounds();
            reserved = new UiHudLayout.Rect((int) bounds.x(), (int) bounds.y(),
                    (int) bounds.width(), (int) bounds.height());
        }
        return new LayoutMember(placement, reserved, inWorld);
    }

    private static Layout layout(int width, int height, boolean normalHud) {
        var requests = new LinkedHashMap<ActionId, UiHudPlacement>();
        var reserved = new ArrayList<UiHudLayout.Rect>();
        var fixed = new ArrayList<ActionId>();
        for (var entry : groups.entrySet()) {
            var member = entry.getValue().member();
            if (member == null || !member.inWorld() && !normalHud) continue;
            if (member.placement() != null) {
                var roster = entry.getValue().roster();
                var request = roster == null ? member.placement() : roster.placement(member.placement(), width, height);
                if (request != null) requests.put(entry.getKey(), request);
            }
            else {
                fixed.add(entry.getKey());
                if (member.reserved() != null) reserved.add(member.reserved());
            }
        }
        var placed = UiHudLayout.place(width, height, requests, reserved);
        for (var entry : groups.entrySet()) {
            var roster = entry.getValue().roster();
            var key = entry.getKey();
            var request = requests.get(key);
            if (roster == null || request == null) continue;
            while (!placed.containsKey(key)) {
                request = roster.shrink(request);
                if (request == null) {
                    requests.remove(key);
                    break;
                }
                requests.put(key, request);
                placed = UiHudLayout.place(width, height, requests, reserved);
            }
        }
        return new Layout(width, height, normalHud, fixed, placed);
    }

    private static void render(Hud group, GuiGraphics graphics, int width, int height) {
        if (group.roster != null) group.roster.render(graphics, width, height);
        else if (group.program != null) group.program.render(graphics, width, height);
        else if (group.styled != null)
            group.styled.render(graphics, width, height, -10000, -10000, System.nanoTime() / 1000000);
        else {
            var root = group.snapshot.document().root();
            if (group.appearance != null) {
                group.appearance.prepare(Minecraft.getInstance().font);
                var style = group.appearance.style;
                var bounds = root.bounds();
                int x = (int) bounds.x(), y = (int) bounds.y(), w = (int) bounds.width(), h = (int) bounds.height();
                int radius = style.appearance().panelRadius();
                RemoteUiAppearance.rounded(graphics, x, y, w, h, radius, style.theme().border());
                RemoteUiAppearance.rounded(graphics, x + 1, y + 1, w - 2, h - 2, Math.max(0, radius - 1), style.theme().background());
            }
            node(graphics, root, 0, 0, width, height, group);
        }
    }

    private static void node(
            GuiGraphics graphics,
            UiDocument.Node node,
            int parentX,
            int parentY,
            int width,
            int height,
            Hud group) {
        var mc = Minecraft.getInstance();
        if (!node.enabled()) return;
        int x = parentX + (int) node.bounds().x(),
                y = parentY + (int) node.bounds().y(),
                w = (int) node.bounds().width(),
                h = (int) node.bounds().height();
        if (x < 0
                || y < 0
                || x + w > width
                || y + h > height) return;
        if (node.kind() == UiDocument.Kind.TEXT) {
            var appearance = group.appearance;
            group.texts().get(node.key()).draw(graphics, appearance == null ? mc.font : appearance.look.body,
                    x, y, h, appearance == null ? 0xffe9e4f4 : appearance.style.theme().text(), appearance == null);
        }
        if (node.kind() == UiDocument.Kind.PROGRESS) {
            double progress;
            try {
                progress = Double.parseDouble(node.text());
                if (!Double.isFinite(progress)) return;
            } catch (NumberFormatException e) {
                return;
            }
            graphics.fill(x, y, x + w, y + h, 0xff252333);
            graphics.fill(x, y, x + (int) (w * Math.clamp(progress, 0, 1)), y + h, 0xff79dfff);
        }
        if (node.control() instanceof UiLiveVideo video) {
            ClientMultimediaVideo.VIEWS.renderEmbedded(graphics, video, node.text(), true,
                    x, y, w, h, 0xc0111825, 0xffe9e4f4);
        }
        if (node.kind() == UiDocument.Kind.ICON) {
            var stack = group.icons().get(node.key());
            graphics.renderItem(stack, x, y);
            graphics.renderItemDecorations(mc.font, stack, x, y);
        }
        int flow = 0;
        for (var child : node.children()) {
            node(
                    graphics,
                    child,
                    x + (node.kind() == UiDocument.Kind.ROW ? flow : 0),
                    y + (node.kind() == UiDocument.Kind.COLUMN ? flow : 0),
                    width,
                    height,
                    group);
            if (node.kind() == UiDocument.Kind.ROW) flow += (int) child.bounds().width() + 4;
            else if (node.kind() == UiDocument.Kind.COLUMN)
                flow += (int) child.bounds().height() + 4;
        }
    }
}
