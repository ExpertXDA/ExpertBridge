package dev.expertbridge.client;

import dev.expertbridge.api.*;
import dev.expertbridge.core.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;

import java.util.*;

/** Noninteractive HUD groups; rendering never opens a Screen or unlocks the mouse. */
public final class ClientHud {
    private record Hud(
            UiWire.Snapshot snapshot, Map<String, net.minecraft.world.item.ItemStack> icons, StyledUiController styled, ClientHudProgram program) {}

    private static final Map<ActionId, Hud> groups = new TreeMap<>();

    public static void clear() {
        groups.values().forEach(g->{if(g.styled!=null)g.styled.clear();if(g.program!=null)g.program.clear();});
        groups.clear();
    }

    public static void close(UUID id) {
        groups.values().removeIf(g -> {if(!g.snapshot.session().equals(id))return false;if(g.styled!=null)g.styled.clear();if(g.program!=null)g.program.clear();return true;});
    }

    public static void update(UiWire.Snapshot snapshot) {
        var previous = groups.get(snapshot.document().template());
        if (previous != null
                && previous.snapshot.session().equals(snapshot.session())
                && previous.snapshot.revision() >= snapshot.revision()) return;
        if (groups.values().stream()
                                .filter(
                                        g ->
                                                !g.snapshot
                                                        .document()
                                                        .template()
                                                        .equals(snapshot.document().template()))
                                .mapToInt(g -> g.snapshot.document().index().size())
                                .sum()
                        + snapshot.document().index().size()
                > 256) throw new IllegalArgumentException("HUD node limit");
        var icons = new HashMap<String, net.minecraft.world.item.ItemStack>();
        for (var node : snapshot.document().index().values())
            if (node.kind() == UiDocument.Kind.ICON)
                icons.put(node.key(), UiItemCodec.decode(node.text()));
        StyledUiController styled=null;if(snapshot.document().root().control() instanceof UiStyledWindow){if(previous!=null&&previous.styled!=null&&previous.snapshot.session().equals(snapshot.session())){styled=previous.styled;styled.update(snapshot.document());}else styled=new StyledUiController(snapshot.session(),snapshot.document(),(n,v)->{},key->true);}else if(previous!=null&&previous.styled!=null)previous.styled.clear();
        ClientHudProgram program=null;if(snapshot.document().root().control() instanceof UiHudProgram p){if(previous!=null&&previous.program!=null&&previous.snapshot.session().equals(snapshot.session())){program=previous.program;program.update(p);}else program=new ClientHudProgram(p);}else if(previous!=null&&previous.program!=null)previous.program.clear();
        groups.put(snapshot.document().template(), new Hud(snapshot, Map.copyOf(icons),styled,program));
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
        for (var group : groups.values()){
            boolean inWorld=group.snapshot.document().root().control() instanceof UiStyledWindow style&&style.presentation().hudVisibility()==UiWidgetPresentation.HudVisibility.IN_WORLD||group.snapshot.document().root().control() instanceof UiHudProgram p&&p.visibility()==UiWidgetPresentation.HudVisibility.IN_WORLD;
            if(!inWorld&&(mc.player.isSpectator()||mc.player.isDeadOrDying()||mc.options.keyPlayerList.isDown()||mc.gui.getDebugOverlay().showDebugScreen()))continue;
            if(group.program!=null)group.program.render(graphics);else if(group.styled!=null)group.styled.render(graphics,mc.getWindow().getGuiScaledWidth(),mc.getWindow().getGuiScaledHeight(),-10000,-10000,System.nanoTime()/1000000);else node(graphics, group.snapshot.document().root(), 0, 0, group.icons, true);
        }
    }

    private static void node(
            GuiGraphics graphics,
            UiDocument.Node node,
            int parentX,
            int parentY,
            Map<String, net.minecraft.world.item.ItemStack> icons,
            boolean parentEnabled) {
        var mc = Minecraft.getInstance();
        boolean enabled = parentEnabled && node.enabled();
        int x = parentX + (int) node.bounds().x(),
                y = parentY + (int) node.bounds().y(),
                w = (int) node.bounds().width(),
                h = (int) node.bounds().height();
        if (x < 0
                || y < 0
                || x + w > mc.getWindow().getGuiScaledWidth()
                || y + h > mc.getWindow().getGuiScaledHeight()) return;
        if (node.kind() == UiDocument.Kind.TEXT)
            graphics.drawWordWrap(
                    mc.font,
                    net.minecraft.network.chat.Component.literal(node.text()),
                    x,
                    y,
                    Math.max(1, w),
                    0xffe9e4f4);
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
            ClientMultimediaVideo.VIEWS.renderEmbedded(graphics, video, node.text(), enabled,
                    x, y, w, h, 0xc0111825, 0xffe9e4f4);
        }
        if (node.kind() == UiDocument.Kind.ICON) {
            var stack = icons.get(node.key());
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
                    icons,
                    enabled);
            if (node.kind() == UiDocument.Kind.ROW) flow += (int) child.bounds().width() + 4;
            else if (node.kind() == UiDocument.Kind.COLUMN)
                flow += (int) child.bounds().height() + 4;
        }
    }
}
