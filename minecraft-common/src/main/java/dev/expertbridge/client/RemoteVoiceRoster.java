package dev.expertbridge.client;

import com.mojang.authlib.GameProfile;
import dev.expertbridge.api.UiHudPlacement;
import dev.expertbridge.api.UiVoiceRoster;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class RemoteVoiceRoster {
    private static final int FACE = 20, FRAME = 24, GAP = 7;
    private static final int GREEN = 0xff57e8a1, BLUE = 0xff75b7f5, MUTED = 0xfff27c9a;
    private static final int CYAN = 0xff68d6f0, LAVENDER = 0xffa6a1f4, PINK = 0xffe69ad8;
    private static final long RELEASE_NANOS = 200_000_000L;
    private static final int TILE = 26, MAX_SCALE = 6, ATLAS_WIDTH = 7 * TILE * MAX_SCALE;
    private static final int ATLAS_HEIGHT = TILE * MAX_SCALE * (MAX_SCALE + 1) / 2;
    private static final int PANEL = 0, FACE_RING = 1, PHONE = 2, MIC = 3, MIC_OFF = 4, SOUND = 5, SOUND_OFF = 6;
    private static final Identifier ATLAS = Identifier.fromNamespaceAndPath("expertbridge", "textures/gui/voice-roster.png");
    private final RemoteUiAppearance appearance = new RemoteUiAppearance();
    private final Map<UUID, Cell> cells = new HashMap<>();
    private UiVoiceRoster snapshot;
    private String timer;
    private long nextFontCheck;

    private static final class Cell {
        final PlayerSkin fallback;
        long speakingUntil;
        boolean speaking;
        Font font;
        int width;
        String name, label;

        Cell(UUID id, String name) { fallback = DefaultPlayerSkin.get(new GameProfile(id, name)); }

        String label(Font renderer, String value, int max) {
            if (font != renderer || width != max || !value.equals(name)) {
                font = renderer;
                width = max;
                name = value;
                label = max < 9 ? "" : font.width(value) <= max ? value
                        : font.plainSubstrByWidth(value, Math.max(0, max - font.width("…"))) + "…";
            }
            return label;
        }
    }

    void update(UiVoiceRoster next) {
        if (snapshot == null || !snapshot.session().equals(next.session())) cells.clear();
        if (snapshot == null || !snapshot.style().equals(next.style())) nextFontCheck = 0;
        if (snapshot == null || snapshot.elapsedSeconds() != next.elapsedSeconds()) timer = UiVoiceRoster.formatTime(next.elapsedSeconds());
        snapshot = next;
        var present = new java.util.HashSet<UUID>();
        long now = System.nanoTime();
        for (var member : next.members()) {
            present.add(member.id());
            var cell = cells.computeIfAbsent(member.id(), id -> new Cell(id, member.name()));
            boolean active = member.transmitting() && member.speaking();
            if (!member.transmitting()) cell.speakingUntil = 0;
            else if (cell.speaking && !active) cell.speakingUntil = now + RELEASE_NANOS;
            cell.speaking = active;
        }
        cells.keySet().retainAll(present);
    }

    UiHudPlacement placement(UiHudPlacement requested, int width, int height) {
        int w = Math.min(requested.width(), width - 2 * requested.margin());
        int h = snapshot.height(height - 2 * requested.margin());
        if (w < 94 || h < UiVoiceRoster.HEADER) return null;
        var position = requested.position();
        if (position == null) position = switch (requested.anchor()) {
            case TOP_LEFT -> new UiHudPlacement.Position(0, 0);
            case TOP_CENTER -> new UiHudPlacement.Position(50, 0);
            case TOP_RIGHT -> new UiHudPlacement.Position(100, 0);
            case BOTTOM_LEFT -> new UiHudPlacement.Position(0, 100);
            case BOTTOM_CENTER -> new UiHudPlacement.Position(50, 100);
            case BOTTOM_RIGHT -> new UiHudPlacement.Position(100, 100);
        };
        return new UiHudPlacement(requested.anchor(), requested.priority(), w, h, requested.margin(), position);
    }

    UiHudPlacement shrink(UiHudPlacement previous) {
        if (previous.height() <= UiVoiceRoster.HEADER) return null;
        int maxHeight = previous.height() - 1;
        int height = maxHeight < UiVoiceRoster.HEADER + UiVoiceRoster.FOOTER
                ? UiVoiceRoster.HEADER : snapshot.height(maxHeight);
        return new UiHudPlacement(previous.anchor(), previous.priority(), previous.width(), height,
                previous.margin(), previous.position());
    }

    void render(GuiGraphics graphics, int width, int height) {
        Minecraft client = Minecraft.getInstance();
        long now = System.nanoTime();
        if (now >= nextFontCheck || appearance.body == null) {
            appearance.apply(snapshot.style().appearance(), client.font);
            nextFontCheck = now + 250_000_000L;
        }
        var theme = snapshot.style().theme();
        int scale = Math.clamp(client.getWindow().getGuiScale(), 1, MAX_SCALE);
        panel(graphics, scale, width, height, theme.background());
        if (height > UiVoiceRoster.HEADER) graphics.fill(1, 21, width - 1, 22, 0x50445169);
        int micX = width - 41;
        int timerWidth = appearance.strong.width(timer);
        int timerX = timerWidth + 29 <= micX ? 25 : 7;
        if (timerX == 25) sprite(graphics, scale, PHONE, 8, 4, 14, GREEN);
        graphics.drawString(appearance.strong, timer, timerX, 7, theme.text(), false);
        icon(graphics, scale, micX, snapshot.microphone(), true, theme.muted());
        icon(graphics, scale, width - 22, snapshot.listening(), false, theme.muted());
        int rows = snapshot.visibleRows(height);
        int cellWidth = (width - GAP * 3) / 2;
        int shown = Math.min(snapshot.members().size(), rows * 2);
        for (int i = 0; i < shown; i++) {
            var member = snapshot.members().get(i);
            var cell = cells.get(member.id());
            int x = GAP + i % 2 * (cellWidth + GAP), y = UiVoiceRoster.HEADER + i / 2 * UiVoiceRoster.ROW_HEIGHT + 2;
            var local = client.player;
            var info = client.getConnection() == null ? null : client.getConnection().getPlayerInfo(member.id());
            var skin = local != null && local.getUUID().equals(member.id()) ? local.getSkin()
                    : info == null ? cell.fallback : info.getSkin();
            float energy = cell.speaking ? 1f : Math.clamp((float) (cell.speakingUntil - now) / RELEASE_NANOS, 0f, 1f);
            int border = energy == 0 ? 0xff4a5c79 : RemoteMediaView.blend(0xff4a5c79, GREEN, energy);
            sprite(graphics, scale, FACE_RING, x, y, FRAME, border);
            PlayerFaceRenderer.draw(graphics, skin, x + 2, y + 2, FACE);
            String label = cell.label(appearance.control, member.name(), cellWidth - FRAME - 5);
            if (!label.isEmpty()) graphics.drawString(appearance.control, label, x + FRAME + 5, y + 8, theme.text(), false);
        }
        if (shown < snapshot.members().size()) {
            String overflow = "+" + (snapshot.members().size() - shown);
            if (height >= UiVoiceRoster.HEADER + UiVoiceRoster.FOOTER)
                graphics.drawString(appearance.body, overflow, 7, height - 11, theme.muted(), false);
            else {
                int countX = micX - appearance.body.width(overflow) - 5;
                if (countX >= timerX + timerWidth + 5)
                    graphics.drawString(appearance.body, overflow, countX, 7, theme.muted(), false);
            }
        }
    }

    private static void panel(GuiGraphics g, int scale, int width, int height, int color) {
        int right = width - 6, bottom = height - 6;
        tile(g, scale, PANEL, 0, 0, 6, 6, 0, 0, 6, 6, color);
        tile(g, scale, PANEL, right, 0, 6, 6, 8, 0, 6, 6, color);
        tile(g, scale, PANEL, 0, bottom, 6, 6, 0, 8, 6, 6, color);
        tile(g, scale, PANEL, right, bottom, 6, 6, 8, 8, 6, 6, color);
        g.fill(6, 0, right, height, color);
        g.fill(0, 6, 6, bottom, color);
        g.fill(right, 6, width, bottom, color);
        tile(g, scale, PANEL, 0, 0, 6, 2, 0, 0, 6, 2, CYAN);
        tile(g, scale, PANEL, right, 0, 6, 2, 8, 0, 6, 2, PINK);
        g.pose().pushMatrix().translate(6, 0).rotate((float) (-Math.PI / 2));
        try {
            int middle = (width - 12) / 2;
            g.fillGradient(-2, 0, 0, middle, CYAN, LAVENDER);
            g.fillGradient(-2, middle, 0, width - 12, LAVENDER, PINK);
        } finally {
            g.pose().popMatrix();
        }
    }

    private static void icon(GuiGraphics g, int scale, int x, UiVoiceRoster.State state, boolean microphone, int neutral) {
        int ink = switch (state) {
            case UNKNOWN -> neutral;
            case ENABLED -> BLUE;
            case DISABLED -> MUTED;
        };
        int glyph = microphone ? MIC : SOUND;
        if (state == UiVoiceRoster.State.DISABLED) glyph = microphone ? MIC_OFF : SOUND_OFF;
        sprite(g, scale, glyph, x, 4, 14, ink);
    }

    private static void sprite(GuiGraphics g, int scale, int index, int x, int y, int size, int color) {
        tile(g, scale, index, x, y, size, size, 0, 0, size, size, color);
    }

    private static void tile(GuiGraphics g, int scale, int index, int x, int y, int width, int height,
                             int u, int v, int sourceWidth, int sourceHeight, int color) {
        int pixels = TILE * scale;
        int row = pixels * (scale - 1) / 2;
        g.blit(RenderPipelines.GUI_TEXTURED, ATLAS, x, y, index * pixels + u * scale, row + v * scale,
                width, height, sourceWidth * scale, sourceHeight * scale, ATLAS_WIDTH, ATLAS_HEIGHT, color);
    }
}
