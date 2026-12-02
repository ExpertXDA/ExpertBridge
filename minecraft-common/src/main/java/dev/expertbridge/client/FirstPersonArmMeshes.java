package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.Visuals.Bone;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** A marked arm mesh can share the exact native skin-hand submission, including the two map hands. */
public final class FirstPersonArmMeshes {
    private FirstPersonArmMeshes() {}

    public interface ItemHands {
        boolean bridge$skinVisible(HumanoidArm arm);
        boolean bridge$freeArm(HumanoidArm arm);
    }

    private record Mesh(VisualPose local, NativeVisualMesh.Draw draw) {}
    private static final EnumMap<HumanoidArm, List<Mesh>> pending = new EnumMap<>(HumanoidArm.class);
    private static final EnumSet<HumanoidArm> observed = EnumSet.noneOf(HumanoidArm.class);
    private static final EnumSet<HumanoidArm> previous = EnumSet.noneOf(HumanoidArm.class);
    private static boolean inPass;
    private static long submissions, leftSubmissions, rightSubmissions;

    static void reset() {
        inPass = false;
        observed.clear();
        previous.clear();
        pending.clear();
    }

    static void beginFrame() {
        previous.clear();
        previous.addAll(observed);
        observed.clear();
        pending.clear();
        inPass = false;
    }

    static HumanoidArm socket(String key, Bone bone) {
        if (!key.startsWith("fp_arm_")) return null;
        return switch (bone) {
            case RIGHT_ARM -> HumanoidArm.RIGHT;
            case LEFT_ARM -> HumanoidArm.LEFT;
            default -> null;
        };
    }

    static boolean available(HumanoidArm arm) {
        if (arm == null) return false;
        var mc = Minecraft.getInstance();
        if (mc == null) return false;
        var player = mc.player;
        if (player == null || player != mc.getCameraEntity() || player.isInvisible() || player.isSleeping()
                || player.isScoping() || player.isSpectator() || mc.options.hideGui || mc.gameRenderer.isPanoramicMode()
                || ClientAvatarRuntime.frame(player.getUUID()) != null) return false;
        if (VisualHeldPose.weight(player) > .001f) return true;
        var hands=(ItemHands) mc.gameRenderer.itemInHandRenderer;
        return hands.bridge$freeArm(arm) || previous.contains(arm) && hands.bridge$skinVisible(arm);
    }

    /** Remove the world-space bone and preserve all instance/node animation relative to that bone. */
    static VisualPose relative(VisualPose bone, VisualPose node) {
        var delta = node.position().subtract(bone.position());
        var inverse = new Quaternionf(bone.rotation()).conjugate();
        var position = inverse.transform(new Vector3f((float) delta.x, (float) delta.y, (float) delta.z))
                .div(bone.scale());
        return new VisualPose(new Vec3(position.x, position.y, position.z),
                inverse.mul(node.rotation()), new Vector3f(node.scale()).div(bone.scale()));
    }

    static boolean queue(HumanoidArm arm, VisualPose bone, VisualPose node, NativeVisualMesh.Draw draw) {
        if (bone == null || draw == null || bone.scale().x < 1e-5f || bone.scale().y < 1e-5f || bone.scale().z < 1e-5f)
            return false;
        pending.computeIfAbsent(arm, unused -> new ArrayList<>()).add(new Mesh(relative(bone, node), draw));
        return true;
    }

    static long submissions() { return submissions; }
    static long submissions(HumanoidArm arm) {return arm==HumanoidArm.LEFT?leftSubmissions:rightSubmissions;}

    public static boolean needsNativeSkin(HumanoidArm arm) {
        return inPass && pending.containsKey(arm) && !observed.contains(arm);
    }

    /** A floating, already rendered replacement leaves its two physical hands free. */
    public static boolean freeArm(boolean slotEmpty, boolean slotMasked, boolean bothEmpty, boolean anyMask) {
        return (slotEmpty || slotMasked) && (bothEmpty || anyMask);
    }

    public static void handPass(boolean active) { inPass = active; }

    public static void submitted(HumanoidArm arm, ModelPart part, PoseStack poses,
                                 SubmitNodeCollector collector, int light) {
        if (!inPass || !part.visible || part.skipDraw) return;
        observed.add(arm);
        var meshes = pending.remove(arm);
        if (meshes == null) return;
        poses.pushPose();
        try {
            part.translateAndRotate(poses);
            // Vanilla arm pixels point down, with +X to the wearer's left (see NativeBones.frame).
            poses.scale(-1, -1, 1);
            for (Mesh mesh : meshes) {
                poses.pushPose();
                try {
                    var local = mesh.local();
                    poses.translate(local.position().x, local.position().y, local.position().z);
                    poses.mulPose(local.rotation());
                    poses.scale(local.scale().x, local.scale().y, local.scale().z);
                    NativeVisualMesh.submitLocal(mesh.draw(), poses, collector, light);
                    submissions++;
                    if(arm==HumanoidArm.LEFT)leftSubmissions++;else rightSubmissions++;
                } finally {
                    poses.popPose();
                }
            }
        } finally {
            poses.popPose();
        }
    }
}
