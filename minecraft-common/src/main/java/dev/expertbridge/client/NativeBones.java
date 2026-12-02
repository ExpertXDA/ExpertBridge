package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;

import dev.expertbridge.api.Visuals.Bone;
import dev.expertbridge.mixin.LivingRendererAccess;

import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.HumanoidRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/** World visual anchors follow rendered geometry. Only explicit camera reads use the source
 * touchEye convention; nonreplacement actors retain native living-renderer transforms. */
final class NativeBones {
    private record Saved(
            ModelPart part,
            net.minecraft.client.model.geom.PartPose pose,
            boolean visible,
            boolean skipDraw,
            float bend) {}

    record Frame(Vec3 position, Quaternionf rotation, Vector3f scale) {}

    private static final boolean LAB = Boolean.getBoolean("expertbridge.lab");
    private record CacheKey(UUID actor, AvatarForegroundTransform.Space space) {}

    private static final Map<CacheKey, Map<Bone, Frame>> cache = new HashMap<>();
    private static final Set<Bone> reportedSockets = EnumSet.noneOf(Bone.class);

    static void begin() {
        cache.clear();
    }

    /** Generic visual attachments and ribbon body avoidance follow the WORLD mesh. */
    static Frame get(Entity entity, Bone bone, float alpha) {
        return get(entity, bone, alpha, AvatarForegroundTransform.Space.WORLD);
    }

    /** Source touchEye omits the dispatcher's crouch offset. Never use for world attachments. */
    static Frame camera(Entity entity, Bone bone, float alpha) {
        return get(entity, bone, alpha, AvatarForegroundTransform.Space.BONE_CAMERA);
    }

    private static Frame get(Entity entity, Bone bone, float alpha, AvatarForegroundTransform.Space space) {
        Frame frame = cached(entity.getUUID(), bone, space,
                equipment -> extract(entity, alpha, equipment, space));
        if (LAB && frame != null && bone.equipmentSocket() && reportedSockets.add(bone))
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_EQUIPMENT_SOCKET bone={} world_pos={}",
                            bone,
                            frame.position());
        return frame;
    }

    // Keep the request space in the cache key even when camera extraction happens first. The
    // underlying evaluated avatar frame is still shared by ClientAvatarRuntime, not resampled.
    static Frame cached(UUID actor, Bone bone, AvatarForegroundTransform.Space space,
            java.util.function.Function<Boolean, Map<Bone, Frame>> extract) {
        var key = new CacheKey(actor, space);
        var frames = cache.computeIfAbsent(key, ignored -> extract.apply(bone.equipmentSocket()));
        if (bone.equipmentSocket() && !frames.isEmpty() && !frames.containsKey(bone)) {
            frames = extract.apply(true);
            cache.put(key, frames);
        }
        return frames.get(bone);
    }

    /** Same policy as LevelRenderer.extractVisibleEntities; no separate clock or tick advancement. */
    static float targetPartial(net.minecraft.client.DeltaTracker delta, boolean targetFrozen) {
        return delta.getGameTimeDeltaPartialTick(!targetFrozen);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static Map<Bone, Frame> extract(Entity entity, float alpha, boolean equipment,
            AvatarForegroundTransform.Space space) {
        var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(entity);
        if (!(renderer instanceof LivingEntityRenderer living)
                || !(living.getModel() instanceof HumanoidModel model)) return Map.of();
        var mc = Minecraft.getInstance();
        // Match LevelRenderer's per-target partial only for a registered live world entity.
        // Detached previews/non-live callers retain their explicit sampling alpha.
        if (mc.level != null && entity.level() == mc.level && !entity.isRemoved()
                && mc.level.getEntity(entity.getId()) == entity) {
            alpha = targetPartial(mc.getDeltaTracker(), mc.level.tickRateManager().isEntityFrozen(entity));
        }
        var state = (LivingEntityRenderState) living.createRenderState(entity, alpha);
        if(state instanceof AvatarRenderState avatar){
            var evaluated=ClientAvatarRuntime.frame(avatar);
            if(evaluated!=null)return imported(evaluated.body(),evaluated.transform(),space);
        }
        var saved = new ArrayList<Saved>();
        for (Object item : model.root().getAllParts()) {
            var part = (ModelPart) item;
            var pose =
                    new net.minecraft.client.model.geom.PartPose(
                            part.x,
                            part.y,
                            part.z,
                            part.xRot,
                            part.yRot,
                            part.zRot,
                            part.xScale,
                            part.yScale,
                            part.zScale);
            saved.add(
                    new Saved(
                            part,
                            pose,
                            part.visible,
                            part.skipDraw,
                            ((AnimationModelPose.BendPart) (Object) part).expertbridge$bend()));
        }
        try {
            PlayerAnimationCompat.prepare(state, alpha);
            model.setupAnim(state);
            Vec3 position = entity.getPosition(alpha).add(living.getRenderOffset(state));
            var stack = new PoseStack();
            if (state.hasPose(Pose.SLEEPING) && state.bedOrientation != null) {
                float eye = state.eyeHeight - .1f;
                stack.translate(
                        -state.bedOrientation.getStepX() * eye,
                        0,
                        -state.bedOrientation.getStepZ() * eye);
            }
            stack.scale(state.scale, state.scale, state.scale);
            ((LivingRendererAccess) living)
                    .bridge$rotations(state, stack, state.bodyRot, state.scale);
            stack.scale(-1, -1, 1);
            PlayerAnimationCompat.worldTransform(state, stack);
            ((LivingRendererAccess) living).bridge$scale(state, stack);
            stack.translate(0, -1.501f, 0);
            var result = new EnumMap<Bone, Frame>(Bone.class);
            var parts =
                    Map.of(
                            Bone.TORSO,
                            model.body,
                            Bone.BODY_CENTER,
                            model.body,
                            Bone.HEAD,
                            model.head,
                            Bone.LEFT_ARM,
                            model.leftArm,
                            Bone.RIGHT_ARM,
                            model.rightArm,
                            Bone.LEFT_LEG,
                            model.leftLeg,
                            Bone.RIGHT_LEG,
                            model.rightLeg);
            for (var entry : parts.entrySet()) {
                stack.pushPose();
                model.root().translateAndRotate(stack);
                ((ModelPart) entry.getValue()).translateAndRotate(stack);
                if (entry.getKey() == Bone.BODY_CENTER) stack.translate(0, .53125f, 0);
                // Vanilla model pixels point down and reverse X. The public asset space has
                // +Y up and +X to the wearer's right, so convert both axes at the socket.
                result.put((Bone) entry.getKey(), frame(position, stack));
                stack.popPose();
            }
            if (!equipment) return result;
            for (HumanoidArm arm : HumanoidArm.values()) {
                stack.pushPose();
                if (model instanceof PlayerModel player
                        && state instanceof AvatarRenderState avatar)
                    player.translateToHand(avatar, arm, stack);
                else model.translateToHand((HumanoidRenderState) state, arm, stack);
                stack.mulPose(Axis.XP.rotationDegrees(-90));
                stack.mulPose(Axis.YP.rotationDegrees(180));
                stack.translate((arm == HumanoidArm.LEFT ? -1 : 1) / 16f, .125f, -.625f);
                result.put(
                        arm == HumanoidArm.LEFT ? Bone.LEFT_HAND : Bone.RIGHT_HAND,
                        frame(position, stack));
                stack.popPose();
            }
            stack.pushPose();
            stack.translate(0, -.053125f, .06875f);
            model.root().translateAndRotate(stack);
            model.body.translateAndRotate(stack);
            stack.translate(0, 0, .125f);
            result.put(Bone.CAPE, frame(position, stack));
            stack.popPose();
            stack.pushPose();
            if (!ClientAnimations.samples(state).isEmpty()) AnimationModelPose.wings(model, stack);
            stack.translate(0, 0, .125f);
            result.put(Bone.ELYTRA, frame(position, stack));
            stack.popPose();
            return result;
        } finally {
            for (var savedPart : saved) {
                savedPart.part.loadPose(savedPart.pose);
                savedPart.part.visible = savedPart.visible;
                savedPart.part.skipDraw = savedPart.skipDraw;
                ((AnimationModelPose.BendPart) (Object) savedPart.part)
                        .expertbridge$setBend(savedPart.bend);
            }
        }
    }

    static Map<Bone,Frame> imported(ImportedHumanoidProfile.BodyFrame body,AvatarForegroundTransform transform,AvatarForegroundTransform.Space space){
        var root=transform.root();
        Vec3 position=new Vec3(root.worldX(),root.worldY(),root.worldZ());
        PoseStack stack=new PoseStack();transform.apply(stack,space);
        var result=new EnumMap<Bone,Frame>(Bone.class);
        var targets=Map.of(Bone.ROOT,dev.expertbridge.avatar.model.NpcBone.ROOT,Bone.BODY_ROOT,dev.expertbridge.avatar.model.NpcBone.BODY,Bone.TORSO,dev.expertbridge.avatar.model.NpcBone.CHEST,Bone.BODY_CENTER,dev.expertbridge.avatar.model.NpcBone.BODY,Bone.HEAD,dev.expertbridge.avatar.model.NpcBone.HEAD,Bone.LEFT_ARM,dev.expertbridge.avatar.model.NpcBone.LEFT_ARM,Bone.RIGHT_ARM,dev.expertbridge.avatar.model.NpcBone.RIGHT_ARM,Bone.LEFT_LEG,dev.expertbridge.avatar.model.NpcBone.LEFT_LEG,Bone.RIGHT_LEG,dev.expertbridge.avatar.model.NpcBone.RIGHT_LEG);
        for(var entry:targets.entrySet()){
            stack.pushPose();stack.mulPose(new Matrix4f(body.pose().frame(entry.getValue()).getPositionMatrix()));
            if(entry.getKey()==Bone.BODY_CENTER)stack.translate(0,.53125f,0);
            result.put(entry.getKey(),frame(position,stack));stack.popPose();
        }
        return result;
    }

    private static Frame frame(Vec3 position, PoseStack stack) {
        stack.scale(-1, -1, 1);
        Matrix4f matrix = stack.last().pose();
        Vector3f offset = matrix.getTranslation(new Vector3f());
        return new Frame(
                position.add(offset.x, offset.y, offset.z),
                matrix.getUnnormalizedRotation(new Quaternionf()).normalize(),
                matrix.getScale(new Vector3f()));
    }
}
