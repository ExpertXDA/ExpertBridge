package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.Multimedia.BlockScreen;
import dev.expertbridge.api.UiLiveVideo;
import java.util.HashMap;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

/** Renders video in the depth-tested world pass only while its backing face is loaded. */
public final class ClientWorldVideoScreens {
    private static final double MAX_DISTANCE = 64;
    private static final double PLANE_OFFSET = 1.0 / 512;
    private static final double SHAPE_TOLERANCE = 1.0 / 1024;
    private static final HashMap<UUID, Surface> checked = new HashMap<>();
    private static ClientLevel previousLevel;
    private static long validationTick;

    private record Surface(BlockScreen placement, Vec3 corner, Vec3 right, Vec3 up, Vec3 normal, boolean backed) { }

    private ClientWorldVideoScreens() { }

    static void reset() {
        checked.clear();
        previousLevel = null;
    }

    public static void render(Vec3 camera, PoseStack poses, MultiBufferSource buffers) {
        var link = ClientMultimedia.video();
        var level = Minecraft.getInstance().level;
        if (level != previousLevel || level != null && level.getGameTime() / 4 != validationTick) {
            checked.clear();
            previousLevel = level;
            validationTick = level == null ? 0 : level.getGameTime() / 4;
        }
        if (link == null || level == null || !link.connected()) return;
        String dimension = level.dimension().identifier().toString();
        for (var screen : link.blockScreens()) {
            var placement = screen.placement();
            if (!placement.dimension().equals(dimension)
                    || !link.canReceive(screen.channel(), link.grantGeneration(screen.channel()))) continue;
            var surface = checked.get(screen.id());
            if (surface == null || !surface.placement().equals(placement)) {
                var middle = new Vec3(placement.x() + .5, placement.y() + .5, placement.z() + .5);
                double maximum = MAX_DISTANCE + Math.hypot(placement.width(), placement.height());
                if (camera.distanceToSqr(middle) > maximum * maximum) continue;
                surface = check(level, placement);
                checked.put(screen.id(), surface);
            }
            if (!surface.backed()) continue;
            var center = surface.corner().add(surface.right().scale(placement.width() * .5))
                    .add(surface.up().scale(placement.height() * .5));
            var difference = camera.subtract(center);
            if (difference.lengthSqr() > MAX_DISTANCE * MAX_DISTANCE || difference.dot(surface.normal()) <= 0) continue;
            var tile = ClientMultimediaVideo.VIEWS.request(new UiLiveVideo(screen.channel(), screen.source()));
            if (tile != null) renderTile(camera, poses, buffers, surface, tile);
        }
    }

    private static Surface check(ClientLevel level, BlockScreen placement) {
        var face = Direction.valueOf(placement.face().name());
        var rightDirection = Direction.valueOf(placement.face().right().name());
        var upDirection = Direction.valueOf(placement.face().up().name());
        var normal = face.getUnitVec3();
        var right = rightDirection.getUnitVec3();
        var up = upDirection.getUnitVec3();
        var base = new BlockPos(placement.x(), placement.y(), placement.z());
        var corner = Vec3.atCenterOf(base).subtract(right.scale(.5)).subtract(up.scale(.5))
                .add(normal.scale(placement.depth() - .5 + PLANE_OFFSET));
        boolean backed = backed(level, placement, base, face, rightDirection, upDirection);
        return new Surface(placement, corner, right, up, normal, backed);
    }

    private static boolean backed(ClientLevel level, BlockScreen placement, BlockPos base, Direction face,
                                  Direction right, Direction up) {
        boolean positive = face.getAxisDirection() == Direction.AxisDirection.POSITIVE;
        for (int h = 0; h < placement.height(); h++) {
            for (int w = 0; w < placement.width(); w++) {
                var pos = base.relative(right, w).relative(up, h);
                if (!level.hasChunkAt(pos)) return false;
                var shape = level.getBlockState(pos).getShape(level, pos);
                if (shape.isEmpty()) return false;
                double extent = positive ? shape.max(face.getAxis()) : 1 - shape.min(face.getAxis());
                if (Math.abs(extent - placement.depth()) > SHAPE_TOLERANCE
                        || shape.min(right.getAxis()) > SHAPE_TOLERANCE || shape.max(right.getAxis()) < 1 - SHAPE_TOLERANCE
                        || shape.min(up.getAxis()) > SHAPE_TOLERANCE || shape.max(up.getAxis()) < 1 - SHAPE_TOLERANCE)
                    return false;
            }
        }
        return true;
    }

    private static void renderTile(Vec3 camera, PoseStack poses, MultiBufferSource buffers,
                                   Surface surface, ClientVideoViews.Tile tile) {
        var placement = surface.placement();
        double scale = Math.min(placement.width() / (double) tile.width(), placement.height() / (double) tile.height());
        double width = tile.width() * scale, height = tile.height() * scale;
        var bottomLeft = surface.corner().subtract(camera).add(surface.right().scale((placement.width() - width) * .5))
                .add(surface.up().scale((placement.height() - height) * .5));
        var horizontal = surface.right().scale(width);
        var vertical = surface.up().scale(height);
        var pose = poses.last();
        var vertices = buffers.getBuffer(RenderTypes.entityCutoutNoCull(tile.texture()));
        for (int index = 0; index < 4; index++) {
            boolean right = index == 1 || index == 2;
            boolean top = index >= 2;
            var point = bottomLeft.add(right ? horizontal : Vec3.ZERO).add(top ? vertical : Vec3.ZERO);
            var normal = surface.normal();
            vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                    .setColor(0xffffffff).setUv(right ? 1 : 0, top ? 0 : 1)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                    .setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
        }
    }
}
