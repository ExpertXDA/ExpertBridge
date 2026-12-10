package dev.expertbridge.client;

import com.google.gson.JsonParseException;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ConfirmScreen;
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
        minecraft.setScreen(new ConfirmScreen(install -> {
            if (install) install(minecraft, title, offer);
            else minecraft.setScreen(title);
        }, Component.translatable("expertbridge.update.title", offer.version()),
                Component.translatable("expertbridge.update.description"),
                Component.translatable("expertbridge.update.download"),
                Component.translatable("expertbridge.update.later")));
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
