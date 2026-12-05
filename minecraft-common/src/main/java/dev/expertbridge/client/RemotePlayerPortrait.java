package dev.expertbridge.client;

import com.google.common.collect.ImmutableMultimap;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.*;

import dev.expertbridge.api.*;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;
import java.util.concurrent.CompletableFuture;

/**
 * Native profile/skin cache, including unloaded players. Never labels a default skin as resolved.
 */
final class RemotePlayerPortrait {
    private final Map<UiPlayerPortrait, CompletableFuture<Optional<PlayerSkin>>> pending =
            new LinkedHashMap<>();
    private final Map<UUID, String> diagnostics = new LinkedHashMap<>();

    void render(
            GuiGraphics g,
            UiPlayerPortrait portrait,
            int x,
            int y,
            int width,
            int height,
            UiPresentation style) {
        var client = Minecraft.getInstance();
        if (pending.size() > 48) pending.keySet().removeIf(key -> !key.equals(portrait));
        var local = client.player;
        boolean ownPortrait = local != null && local.getUUID().equals(portrait.player())
                && portrait.textures().isEmpty();
        var future = ownPortrait ? null : pending.computeIfAbsent(portrait, this::lookup);
        var skin = ownPortrait ? Optional.of(local.getSkin())
                : future.isCompletedExceptionally() ? Optional.<PlayerSkin>empty()
                : future.getNow(Optional.empty());
        if (skin.isEmpty()) {
            diagnostics.put(portrait.player(), future.isDone() ? "UNAVAILABLE" : "LOADING");
            ArcaneSurface.diamond(
                    g,
                    x + width * .5,
                    y + height * .4,
                    Math.min(width, height) * .16,
                    style.theme().muted());
            if (width >= 55 && height >= 56) g.drawWordWrap(
                    client.font,
                    net.minecraft.network.chat.Component.literal(
                            future.isDone() ? "Нет скина" : "…"),
                    x + 2,
                    y + height - 22,
                    Math.max(1, width - 4),
                    style.theme().muted());
            return;
        }
        diagnostics.put(portrait.player(), skin.get().body().texturePath().toString());
        if (height < 56) {
            PlayerFaceRenderer.draw(
                    g,
                    skin.get(),
                    x + (width - Math.min(width, height)) / 2,
                    y,
                    Math.min(width, height));
            return;
        }
        var state = new AvatarRenderState();
        state.entityType = EntityType.PLAYER;
        state.skin = skin.get();
        state.boundingBoxWidth = .6f;
        state.boundingBoxHeight = 1.8f;
        state.scale = 1;
        state.ageScale = 1;
        state.pose = Pose.STANDING;
        state.lightCoords = 15728880;
        state.bodyRot = 180;
        state.yRot = -8;
        state.xRot = 0;
        state.showHat =
                state.showJacket =
                        state.showLeftPants =
                                state.showRightPants =
                                        state.showLeftSleeve = state.showRightSleeve = true;
        float modelHeight = Math.min(width * 1.7f, height * .91f);
        g.submitEntityRenderState(
                state,
                modelHeight / 1.8f,
                new Vector3f(0, .9f, 0),
                new Quaternionf().rotationZ((float) Math.PI),
                new Quaternionf(),
                x,
                y,
                x + width,
                y + (int) modelHeight);
    }

    private CompletableFuture<Optional<PlayerSkin>> lookup(UiPlayerPortrait portrait) {
        var client = Minecraft.getInstance();
        var info =
                client.getConnection() == null
                        ? null
                        : client.getConnection().getPlayerInfo(portrait.player());
        if (!portrait.textures().isEmpty()) {
            var validated = TexturePropertyValidator.validate(
                    portrait.player(), portrait.textures(), portrait.signature(),
                    info == null ? null : info.getProfile());
            if (validated.isEmpty())
                return CompletableFuture.completedFuture(Optional.empty());
            if (validated.get().authenticated() && info != null)
                return CompletableFuture.completedFuture(
                        Optional.of(info.getSkin()).filter(RemotePlayerPortrait::real));
            var property = validated.get().property();
            var profile =
                    new GameProfile(
                            portrait.player(),
                            portrait.name(),
                            new PropertyMap(ImmutableMultimap.of("textures", property)));
            return client.getSkinManager()
                    .get(profile)
                    .thenApply(skin -> skin.filter(s -> real(s) && s.secure()));
        }
        if (info != null)
            return client.getSkinManager()
                    .get(info.getProfile())
                    .thenApply(
                            skin ->
                                    info.getProfile().properties().containsKey("textures")
                                            ? skin.filter(RemotePlayerPortrait::real)
                                            : skin);
        return client.playerSkinRenderCache()
                .lookup(ResolvableProfile.createUnresolved(portrait.player()))
                .thenApply(
                        infoResult ->
                                infoResult
                                        .map(i -> i.playerSkin())
                                        .filter(RemotePlayerPortrait::real))
                .exceptionally(error -> Optional.empty());
    }

    private static boolean real(PlayerSkin skin) {
        return skin.body().texturePath().getPath().startsWith("skins/");
    }

    Map<UUID, String> diagnostics() {
        return Map.copyOf(diagnostics);
    }

    void retain(java.util.Collection<UiPlayerPortrait> visible) {
        pending.keySet().retainAll(visible);
        var ids = new java.util.HashSet<UUID>();
        for (var profile : visible) ids.add(profile.player());
        diagnostics.keySet().retainAll(ids);
    }

    void clear() {
        pending.clear();
        diagnostics.clear();
    }
}
