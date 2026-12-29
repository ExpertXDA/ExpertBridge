package dev.expertbridge.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;

/** Opt-in filter. The server still owns the tag, its text and all vanilla visibility rules. */
public final class ClientLookNames {
    private static int reach;
    private static boolean resolved;
    private static int visibleId;

    private ClientLookNames() {}

    public static void reach(int blocks) {
        reach = Math.clamp(blocks, 0, 32);
        beginFrame();
    }

    static void beginFrame() {
        resolved = false;
        visibleId = -1;
    }

    public static boolean hide(int entityId) {
        if (reach == 0) return false;
        var mc = Minecraft.getInstance();
        var viewer = mc.player;
        if (viewer == null || mc.level == null || viewer.getId() == entityId) return false;
        if (!resolved) {
            visibleId = target(mc);
            resolved = true;
        }
        return visibleId != entityId;
    }

    private static int target(Minecraft mc) {
        var viewer = mc.player;
        float partial = mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);
        var start = viewer.getEyePosition(partial);
        var end = start.add(viewer.getViewVector(partial).scale(reach));
        var nearest = end;
        int selected = -1;
        double distance = Double.POSITIVE_INFINITY;
        for (var player : mc.level.players()) {
            if (player == viewer || player.isInvisible() || player.isSpectator()) continue;
            var bounds = player.getBoundingBox();
            if (bounds.distanceToSqr(start) > reach * reach) continue;
            var hit = bounds.clip(start, end);
            if (hit.isEmpty()) continue;
            double candidate = hit.get().distanceToSqr(start);
            if (candidate < distance) {
                distance = candidate;
                selected = player.getId();
                nearest = hit.get();
            }
        }
        if (selected == -1) return -1;
        var wall = mc.level.clip(new ClipContext(start, nearest, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, viewer));
        return wall.getType() == HitResult.Type.MISS ? selected : -1;
    }
}
