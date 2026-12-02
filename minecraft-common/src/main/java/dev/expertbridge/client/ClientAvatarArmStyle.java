package dev.expertbridge.client;

import dev.expertbridge.api.AvatarArmStyle;
import dev.expertbridge.api.Avatars;
import java.util.UUID;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;

/** One effective model choice for draw, native hands, picking and peer IK. No skin identity mutation. */
public final class ClientAvatarArmStyle {
    private ClientAvatarArmStyle() {}

    public static boolean slim(UUID boundActor, PlayerSkin skin) {
        return slim(ClientBridge.active() ? ClientAvatars.profile(boundActor) : null, skin);
    }

    public static boolean slim(Avatars.Profile profile, PlayerSkin skin) {
        return AvatarArmStyle.slim(profile, skin != null && skin.model() == PlayerModelType.SLIM);
    }

    /** Reuses the skin when automatic/already correct and preserves every non-model field otherwise. */
    public static PlayerSkin skin(Avatars.Profile profile, PlayerSkin skin) {
        if (skin == null) return null;
        PlayerModelType model = slim(profile, skin) ? PlayerModelType.SLIM : PlayerModelType.WIDE;
        return skin.model() == model ? skin : new PlayerSkin(skin.body(), skin.cape(), skin.elytra(), model, skin.secure());
    }

    /** Only the two vanilla first-person arm/map lookup sites call this; world/entity identity is untouched. */
    @SuppressWarnings("unchecked")
    public static AvatarRenderer<AbstractClientPlayer> handRenderer(EntityRenderDispatcher dispatcher, AbstractClientPlayer actor) {
        PlayerSkin original = actor.getSkin();
        PlayerSkin effective = skin(ClientBridge.active() ? ClientAvatars.profile(actor) : null, original);
        if (effective == original) return dispatcher.getPlayerRenderer(actor);
        // The state's skin model selects the already-owned native renderer, without extracting or animating a body.
        var state = new AvatarRenderState();
        state.skin = effective;
        var renderer = dispatcher.getRenderer(state);
        return renderer instanceof AvatarRenderer<?> selected
                ? (AvatarRenderer<AbstractClientPlayer>) selected : dispatcher.getPlayerRenderer(actor);
    }
}
