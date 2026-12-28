package dev.expertbridge.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.client.gui.navigation.ScreenRectangle;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import net.minecraft.client.gui.render.state.pip.PictureInPictureRenderState;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.item.ItemStackRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.joml.Matrix3x2f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;

/** Runs native item model rendering in a separate depth-tested GUI surface. */
public final class BlockSceneRenderer extends PictureInPictureRenderer<BlockSceneRenderer.Frame> {
    private final SubmitNodeCollector submissions;
    private final FeatureRenderDispatcher features;
    private Frame lastFrame;

    public BlockSceneRenderer(MultiBufferSource.BufferSource buffers, SubmitNodeCollector submissions,
                              FeatureRenderDispatcher features) {
        super(buffers);
        this.submissions = submissions;
        this.features = features;
    }

    record Part(ItemStackRenderState model, List<BakedQuad> quads, float x, float y, float z, float scale) {}

    public record Frame(int x0, int y0, int x1, int y1, float scale, Matrix3x2f pose,
                        ScreenRectangle scissorArea, ScreenRectangle bounds, Quaternionf camera,
                        Vector3f center, List<Part> parts, int selected, Direction face, int accent) implements PictureInPictureRenderState {}

    @Override public Class<Frame> getRenderStateClass() { return Frame.class; }
    @Override protected String getTextureLabel() { return "bridge block scene"; }
    @Override protected float getTranslateY(int height, int guiScale) { return height * .5f; }

    @Override protected boolean textureIsReadyToBlit(Frame frame) {
        return lastFrame != null && lastFrame.parts() == frame.parts() && lastFrame.selected() == frame.selected()
                && lastFrame.face() == frame.face() && lastFrame.accent() == frame.accent()
                && lastFrame.scale() == frame.scale()
                && lastFrame.camera().equals(frame.camera()) && lastFrame.center().equals(frame.center())
                && frame.parts().stream().noneMatch(part -> part.model().isAnimated());
    }

    @Override protected void renderToTexture(Frame frame, PoseStack pose) {
        Minecraft.getInstance().gameRenderer.getLighting().setupFor(Lighting.Entry.ITEMS_3D);
        pose.scale(1, -1, -1);
        pose.mulPose(frame.camera());
        pose.translate(-frame.center().x, -frame.center().y, -frame.center().z);
        for (var part : frame.parts()) {
            pose.pushPose();
            pose.translate(part.x(), part.y(), part.z());
            pose.scale(part.scale(), part.scale(), part.scale());
            part.model().submit(pose, submissions, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 0);
            pose.popPose();
        }
        features.renderAllFeatures();
        if (frame.selected() >= 0) highlight(frame,pose,frame.parts().get(frame.selected()));
        else if (frame.face() != null) highlight(frame,pose,frame.parts().getFirst());
        lastFrame = frame;
    }

    private void highlight(Frame frame, PoseStack pose, Part part) {
        bufferSource.endBatch();
        pose.pushPose();
        pose.translate(part.x(),part.y(),part.z());
        pose.scale(part.scale(),part.scale(),part.scale());
        if (frame.face() != null) {
            // Draw only the actual model surfaces facing the selected direction. The depth
            // buffer hides recessed or occluded quads, even on ports with protruding arms.
            var fill = bufferSource.getBuffer(RenderTypes.debugQuads());
            int tint = (frame.accent() & 0xffffff) | 0x55000000;
            var offset = frame.face().step().mul(.002f);
            for (var quad : part.quads()) {
                if (quad.direction() != frame.face()) continue;
                for (int i = 0; i < 4; i++) {
                    var p = quad.position(i);
                    fill.addVertex(pose.last(),p.x()-.5f+offset.x,p.y()-.5f+offset.y,p.z()-.5f+offset.z).setColor(tint);
                }
            }
            bufferSource.endBatch(RenderTypes.debugQuads());
        }
        var ink = bufferSource.getBuffer(RenderTypes.lines());
        var normal = new Vector3f();
        var direction = new Vector3f();
        var cameraNormal = new Vector3f();
        for (var face : part.quads()) {
            if (frame.face() != null && face.direction() != frame.face()) continue;
            normal.set(face.position1()).sub(face.position0())
                    .cross(direction.set(face.position2()).sub(face.position0()));
            if (normal.lengthSquared() < .000001f) continue;
            normal.normalize();
            if (frame.camera().transform(normal,cameraNormal).z < .035f) continue;
            normal.mul(.005f);
            for (int i = 0; i < 4; i++) {
                var a = face.position(i);
                var b = face.position((i + 1) % 4);
                direction.set(b).sub(a);
                if (direction.lengthSquared() < .000001f) continue;
                direction.normalize();
                for (var point : List.of(a,b)) {
                    ink.addVertex(pose.last(),point.x()-.5f+normal.x,point.y()-.5f+normal.y,point.z()-.5f+normal.z)
                            .setColor(frame.face() == null ? 0xffffd66b : frame.accent()).setNormal(pose.last(),direction).setLineWidth(2.2f);
                }
            }
        }
        bufferSource.endBatch(RenderTypes.lines());
        pose.popPose();
    }
}
