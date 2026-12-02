package dev.expertbridge.client;

import dev.expertbridge.api.Visuals.*;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.world.entity.LivingEntity;

import java.util.*;

/** Only extracted render state/model rotations. Never edits an entity or item stack. */
public final class VisualHeldPose {
    private VisualHeldPose() {}

    private record Blend(float from, float target, long began, int duration, HeldPose cue) {
        float value(long now) {
            float t = duration == 0 ? 1 : Math.clamp((float) (now - began) / duration, 0, 1);
            t = t * t * (3 - 2 * t);
            return from + (target - from) * t;
        }
    }

    private static final Map<UUID, Blend> blends = new HashMap<>();
    private static final Map<HumanoidRenderState, Float> extracted = new WeakHashMap<>();
    private static long posed, handDraws;
    private static float rightArm, leftArm;

    public static void handDrawn() {
        handDraws++;
    }

    public static Map<String, Long> diagnostics() {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        return Map.of(
                "heldPoseCalls",
                posed,
                "nativeSkinHands",
                handDraws,
                "heldRightArmMilliRad",
                (long) (rightArm * 1000),
                "heldLeftArmMilliRad",
                (long) (leftArm * 1000),
                "twoHandWeight",
                player == null ? 0L : (long) (weight(player) * 1000));
    }

    public static void clear() {
        blends.clear();
        extracted.clear();
    }

    public static void retain(Set<UUID> ids) {
        blends.keySet().retainAll(ids);
    }

    public static void update(UUID id, HeldPose cue, long now) {
        var old = blends.get(id);
        if (old != null && old.cue().equals(cue)) return;
        blends.put(
                id,
                new Blend(
                        old == null ? 0 : old.value(now),
                        cue.grip() == Grip.TWO_HANDS ? 1 : 0,
                        now,
                        cue.transitionMillis(),
                        cue));
    }

    public static float weight(LivingEntity entity) {
        var blend = blends.get(entity.getUUID());
        return blend == null ? 0 : blend.value(System.nanoTime() / 1_000_000);
    }

    public static void extract(LivingEntity entity, ArmedEntityRenderState state) {
        if (state instanceof PreviewAvatarState preview) {
            extracted.remove(preview);
            return;
        }
        if (state instanceof HumanoidRenderState humanoid) {
            float weight = weight(entity);
            if (weight > .001) extracted.put(humanoid, weight);
            else extracted.remove(humanoid);
        }
    }

    public static void pose(HumanoidRenderState state, HumanoidModel<?> model) {
        var weight = extracted.get(state);
        if (weight == null) return;
        float w = weight;
        model.rightArm.xRot = lerp(model.rightArm.xRot, -.92f, w);
        model.leftArm.xRot = lerp(model.leftArm.xRot, -.92f, w);
        model.rightArm.yRot = lerp(model.rightArm.yRot, -.16f, w);
        model.leftArm.yRot = lerp(model.leftArm.yRot, .16f, w);
        model.rightArm.zRot = lerp(model.rightArm.zRot, 0, w);
        model.leftArm.zRot = lerp(model.leftArm.zRot, 0, w);
        posed++;
        rightArm = model.rightArm.xRot;
        leftArm = model.leftArm.xRot;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }
}
