package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;

/** A UV paint pass over the very same posed player model, including its bent vertices. */
public final class ClientSkinOverlayLayer extends RenderLayer<AvatarRenderState, PlayerModel> {
    record Paint(Identifier wide, Identifier slim, int color) {}
    private static final boolean LAB = Boolean.getBoolean("expertbridge.lab");
    private long nextReport;

    public ClientSkinOverlayLayer(RenderLayerParent<AvatarRenderState, PlayerModel> parent) {
        super(parent);
    }

    @Override public void submit(PoseStack pose, SubmitNodeCollector collector, int light,
                                 AvatarRenderState state, float yaw, float pitch) {
        var paint = ClientVisuals.skinOverlay(state.id);
        if (paint == null || state.isInvisible || state.isSpectator || state.skin == null) return;
        var evaluated = ClientAvatarRuntime.frame(state);
        var profile = ClientAvatars.profile(state);
        boolean slim = evaluated == null ? state.skin.model() == PlayerModelType.SLIM
                : ClientAvatarArmStyle.slim(profile, state.skin);
        var atlas = slim ? paint.slim() : paint.wide();
        var type = RenderTypes.entityTranslucentEmissive(atlas, false);
        if (LAB && System.nanoTime() - nextReport >= 0) {
            nextReport = System.nanoTime() + 250_000_000;
            com.mojang.logging.LogUtils.getLogger().info("SKIN_OVERLAY_SUBMITTED entity={} native={} slim={} atlas={}",
                    state.id, evaluated == null, slim, atlas);
        }
        if (evaluated == null) {
            collector.order(2).submitModel(getParentModel(), state, pose, type, LightTexture.FULL_BRIGHT,
                    OverlayTexture.NO_OVERLAY, paint.color(), null, 0, null);
            return;
        }
        var avatar = evaluated.skin(ClientAvatarFirstPerson.worldView(state));
        var body = avatar.passes().getFirst();
        collector.order(2).submitCustomGeometry(pose, type, (draw, out) -> {
            for (var vertex : body.vertices()) {
                out.addVertex(draw, vertex.x(), vertex.y(), vertex.z()).setColor(paint.color())
                        .setUv(vertex.u(), vertex.v()).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(LightTexture.FULL_BRIGHT).setNormal(draw, vertex.nx(), vertex.ny(), vertex.nz());
            }
        });
    }
}
