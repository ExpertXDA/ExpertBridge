package dev.expertbridge.client;

import com.google.gson.JsonParseException;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.util.FormattedCharSequence;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.screens.ProgressScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Util;

import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Supplier;

public final class ClientUpdateNotice {
    private static volatile ClientReleaseCheck.Offer available;
    private static boolean started;
    private static Supplier<Path> installedJar;

    private ClientUpdateNotice() {}

    public static synchronized void start(String loader, Supplier<Path> jar) {
        if (started || !Boolean.parseBoolean(System.getProperty("expertbridge.updateCheck", "true"))) return;
        started = true;
        installedJar = jar;
        String minecraft = SharedConstants.getCurrentVersion().name();
        Thread.ofVirtual().name("ExpertBridge-client-update").start(() -> {
            try {
                available = ClientReleaseCheck.check(ClientBuild.VERSION, loader, minecraft).orElse(null);
            } catch (IOException | JsonParseException ignored) {
                // An offline client or an unavailable release feed keeps its usual startup.
            }
        });
    }

    public static void tick(Minecraft minecraft) {
        var offer = available;
        if (offer == null || minecraft.getOverlay() != null || !(minecraft.screen instanceof TitleScreen title)) return;
        available = null;
        minecraft.setScreen(new NotesScreen(title, offer));
    }

    private static final class NotesScreen extends Screen {
        private final TitleScreen parent;
        private final ClientReleaseCheck.Offer offer;
        private final List<FormattedCharSequence> lines = new ArrayList<>();
        private int left, panelWidth, first, visible;
        private Button up, down;

        NotesScreen(TitleScreen parent, ClientReleaseCheck.Offer offer) {
            super(Component.translatable("expertbridge.update.title", offer.version()));
            this.parent = parent;
            this.offer = offer;
        }

        @Override protected void init() {
            panelWidth = Math.min(440, width - 16);
            left = (width - panelWidth) / 2;
            lines.clear();
            String notes = offer.notes().isBlank()
                    ? Component.translatable("expertbridge.update.no_notes").getString() : offer.notes();
            for (String line : notes.split("\n", -1)) {
                if (line.isEmpty()) lines.add(FormattedCharSequence.EMPTY);
                else lines.addAll(font.split(Component.literal(line), panelWidth - 36));
            }
            visible = Math.max(1, (height - 82) / 11);
            int actionWidth = (panelWidth - 8) / 2;
            addRenderableWidget(Button.builder(Component.translatable("expertbridge.update.download"),
                    button -> install(minecraft, parent, offer)).bounds(left, height - 31, actionWidth, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("expertbridge.update.later"),
                    button -> onClose()).bounds(left + actionWidth + 8, height - 31, actionWidth, 20).build());
            up = addRenderableWidget(Button.builder(Component.literal("↑"), button -> scroll(-visible))
                    .bounds(left + panelWidth - 24, 31, 18, 18).build());
            down = addRenderableWidget(Button.builder(Component.literal("↓"), button -> scroll(visible))
                    .bounds(left + panelWidth - 24, height - 68, 18, 18).build());
            scroll(0);
        }

        private void scroll(int delta) {
            first = Math.clamp(first + delta, 0, Math.max(0, lines.size() - visible));
            up.active = first > 0;
            down.active = first + visible < lines.size();
        }

        @Override public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
            if (vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
            scroll(vertical > 0 ? -3 : 3);
            return true;
        }

        @Override public void render(GuiGraphics graphics, int x, int y, float delta) {
            graphics.fill(left, 8, left + panelWidth, height - 36, 0xee101723);
            graphics.drawCenteredString(font, title, width / 2, 15, 0xff9ce5ff);
            graphics.fill(left + 6, 26, left + panelWidth - 6, 27, 0xff435166);
            for (int i = 0; i < visible && i + first < lines.size(); i++)
                graphics.drawString(font, lines.get(first + i), left + 9, 32 + 11 * i, 0xffe6ecf5, false);
            var info = Component.translatable("expertbridge.update.description");
            graphics.drawCenteredString(font, font.plainSubstrByWidth(info.getString(), panelWidth - 10),
                    width / 2, height - 47, 0xffabbccc);
            super.render(graphics, x, y, delta);
        }

        @Override public void onClose() { minecraft.setScreen(parent); }
    }

    private static void install(Minecraft minecraft, TitleScreen title, ClientReleaseCheck.Offer offer) {
        var progress = new ProgressScreen(false);
        progress.progressStartNoAbort(Component.translatable("expertbridge.update.progress", offer.version()));
        minecraft.setScreen(progress);
        Thread.ofVirtual().name("ExpertBridge-client-install").start(() -> {
            try {
                ClientUpdateInstall.prepare(minecraft.gameDirectory.toPath(), installedJar.get(), offer);
                minecraft.execute(minecraft::stop);
            } catch (IOException | RuntimeException | LinkageError failure) {
                minecraft.execute(() -> minecraft.setScreen(new ConfirmScreen(download -> {
                    minecraft.setScreen(title);
                    if (download) Util.getPlatform().openUri(offer.download());
                }, Component.translatable("expertbridge.update.failed"),
                        Component.translatable("expertbridge.update.manual"),
                        Component.translatable("expertbridge.update.manual_download"),
                        Component.translatable("expertbridge.update.later"))));
            }
        });
    }
}
