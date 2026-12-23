package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import java.util.ArrayList;

/** Retains independent matrix snapshots until the world renderer has consumed the frame. */
final class WorldItemPosePool {
    private static final int CAPACITY = 2048;
    private static final int IDLE_FRAMES = 60;
    private final ArrayList<PoseStack.Pose> poses = new ArrayList<>();
    private int used, idleFrames;

    PoseStack.Pose copy(PoseStack.Pose source) {
        if (used == CAPACITY) return null;
        if (used == poses.size()) {
            poses.add(source.copy());
            return poses.get(used++);
        }
        var target = poses.get(used++);
        target.set(source);
        return target;
    }

    void endFrame(boolean discard) {
        idleFrames = used == 0 ? idleFrames + 1 : 0;
        used = 0;
        if (discard || idleFrames == IDLE_FRAMES) clear();
    }

    void clear() {
        poses.clear();
        used = idleFrames = 0;
    }
}
