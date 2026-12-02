package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;

import dev.expertbridge.api.Animations.*;
import dev.expertbridge.core.AnimationMath;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;

import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.List;
import java.util.function.Function;

public final class AnimationModelPose {
    private static final boolean LAB = Boolean.getBoolean("expertbridge.lab");
    private static final Transform EMPTY_ITEM = new Transform(null, null, null, null, null);
    private static final Quaternionf ITEM_TO_ARM =
            new Quaternionf().rotationX(-(float) Math.PI / 2).rotateY((float) Math.PI);
    private static final Quaternionf ARM_TO_ITEM = new Quaternionf(ITEM_TO_ARM).conjugate();
    private static final float FIRST_PERSON_MAX_ANGLE = (float) Math.toRadians(32);
    private static final float FIRST_PERSON_MAX_OFFSET = .16f;
    private static long nextWalkLog = System.nanoTime();
    private static long nextRigLog = System.nanoTime();
    private static long nextWolfLog = System.nanoTime();
    private static final List<String> WOLF_PARTS =
            List.of(
                    "root",
                    "torso",
                    "head",
                    "right_front_leg",
                    "left_front_leg",
                    "right_hind_leg",
                    "left_hind_leg",
                    "tail",
                    "upper_body");

    public interface BendPart {
        void expertbridge$setBend(float radians);

        float expertbridge$bend();
    }

    private record PartTransform(Vector3f position, Quaternionf rotation, Vector3f scale) {
        PartTransform(ModelPart part) {
            this(
                    new Vector3f(part.x, part.y, part.z),
                    AnimationModelPose.rotation(part),
                    new Vector3f(part.xScale, part.yScale, part.zScale));
        }
    }

    private AnimationModelPose() {}

    public static void humanoid(HumanoidModel<?> model, LivingEntityRenderState state) {
        if (CustomModelAnimations.defer(model, state)) return;
        composeNative(model, state);
    }

    public static void composeNative(HumanoidModel<?> model, LivingEntityRenderState state) {
        var samples = ClientAnimations.samples(state);
        if (samples.isEmpty()) return;
        float beforeArm = model.rightArm.xRot;
        float beforeRightLeg = model.rightLeg.xRot;
        float beforeLeftLeg = model.leftLeg.xRot;
        apply(model.root(), "root", samples);
        ModelPart body = model.body;
        var base = new PartTransform(body);
        apply(body, "torso", samples);
        apply(model.head, "head", samples);
        apply(model.rightArm, "right_arm", samples);
        apply(model.leftArm, "left_arm", samples);
        apply(model.rightLeg, "right_leg", samples);
        apply(model.leftLeg, "left_leg", samples);

        followTorso(base, body, model.head, model.rightArm, model.leftArm);
        inheritBend(model.rightArm, "right_sleeve");
        inheritBend(model.leftArm, "left_sleeve");
        inheritBend(model.rightLeg, "right_pants");
        inheritBend(model.leftLeg, "left_pants");
        inheritBend(body, "jacket");
        if (LAB && samples.stream().anyMatch(sample -> sample.layer().id().startsWith("qa_"))) {
            long now = System.nanoTime();
            if (now - nextRigLog >= 0) {
                nextRigLog = now + 200_000_000;
                var sleeve =
                        model.rightArm.hasChild("right_sleeve")
                                ? model.rightArm.getChild("right_sleeve")
                                : null;
                var socket = new com.mojang.blaze3d.vertex.PoseStack();
                int entityId = -1;
                String skin = "-";
                if (model instanceof net.minecraft.client.model.player.PlayerModel player
                        && state
                                instanceof
                                net.minecraft.client.renderer.entity.state.AvatarRenderState
                                        avatar) {
                    player.translateToHand(
                            avatar, net.minecraft.world.entity.HumanoidArm.RIGHT, socket);
                    entityId = avatar.id;
                    skin = avatar.skin.body().texturePath().toString();
                }
                var hand = socket.last().pose().getTranslation(new Vector3f());
                com.mojang.logging.LogUtils.getLogger()
                        .info(
                                "ANIMATION_RIG_MODEL layers={} model={} arm_x={} arm_bend={}"
                                    + " sleeve_bend={} leg_bend={} torso_bend={} right_pivot_y={}"
                                    + " entity={} hand={},{},{} scale={} arm_y={} arm_z={}"
                                    + " arm_scale={},{},{} left_arm_x={} skin={}",
                                samples.stream().map(sample -> sample.layer().id()).toList(),
                                model.getClass().getSimpleName(),
                                model.rightArm.xRot,
                                bend(model.rightArm).expertbridge$bend(),
                                sleeve == null ? 0f : bend(sleeve).expertbridge$bend(),
                                bend(model.rightLeg).expertbridge$bend(),
                                bend(body).expertbridge$bend(),
                                model.rightArm.getInitialPose().y(),
                                entityId,
                                hand.x,
                                hand.y,
                                hand.z,
                                state.scale,
                                model.rightArm.yRot,
                                model.rightArm.zRot,
                                model.rightArm.xScale,
                                model.rightArm.yScale,
                                model.rightArm.zScale,
                                model.leftArm.xRot,
                                skin);
            }
        }
        if (LAB
                && state.walkAnimationSpeed > .13f
                && Math.abs(beforeArm - model.rightArm.xRot) > .05f) {
            long now = System.nanoTime();
            if (now - nextWalkLog >= 0) {
                nextWalkLog = now + 500_000_000;
                com.mojang.logging.LogUtils.getLogger()
                        .info(
                                "ANIMATION_WALK speed={} arm_before={} arm_after={}"
                                        + " legs_before={},{} legs_after={},{}",
                                state.walkAnimationSpeed,
                                beforeArm,
                                model.rightArm.xRot,
                                beforeRightLeg,
                                beforeLeftLeg,
                                model.rightLeg.xRot,
                                model.leftLeg.xRot);
            }
        }
    }

    public static void wolf(Function<String, ModelPart> lookup, LivingEntityRenderState state) {
        var samples = ClientAnimations.samples(state);
        if (samples.isEmpty()) return;
        ModelPart body = lookup.apply("body");
        var base = new PartTransform(body);
        ModelPart head = lookup.apply("head"), tail = lookup.apply("tail");
        float headBefore = head.xRot, tailBefore = tail.yRot;
        for (String bone : WOLF_PARTS) {
            ModelPart part = lookup.apply(bone.equals("torso") ? "body" : bone);
            if (part != null) apply(part, bone, samples);
        }
        // The vanilla wolf stores these parts beside the torso. The public
        // wolf rig declares them as its children, while legs stay under root.
        followTorso(base, body, head, tail, lookup.apply("upper_body"));
        if (LAB
                && Math.abs(head.xRot - headBefore) > .03f
                && Math.abs(tail.yRot - tailBefore) > .05f) {
            long now = System.nanoTime();
            if (now - nextWolfLog >= 0) {
                nextWolfLog = now + 500_000_000;
                com.mojang.logging.LogUtils.getLogger()
                        .info(
                                "ANIMATION_WOLF head_x={},{} tail_y={},{} head_pivot={},{}"
                                        + " tail_pivot={},{}",
                                headBefore,
                                head.xRot,
                                tailBefore,
                                tail.yRot,
                                head.y,
                                head.z,
                                tail.y,
                                tail.z);
            }
        }
    }

    private static void inheritBend(ModelPart part, String child) {
        if (part.hasChild(child)) bend(part.getChild(child), bend(part).expertbridge$bend());
    }

    private static void followTorso(PartTransform base, ModelPart torso, ModelPart... children) {
        var current = new PartTransform(torso);
        if (current.equals(base)) return;
        var inverse = new Quaternionf(base.rotation).invert();
        var delta = new Quaternionf(current.rotation).mul(inverse);
        var scale = new Vector3f(current.scale).div(base.scale);
        for (ModelPart part : children) {
            var position =
                    new Vector3f(part.x, part.y, part.z)
                            .sub(base.position)
                            .rotate(inverse)
                            .mul(scale)
                            .rotate(current.rotation)
                            .add(current.position);
            part.setPos(position.x, position.y, position.z);
            setRotation(part, new Quaternionf(delta).mul(rotation(part)));
            part.xScale *= scale.x;
            part.yScale *= scale.y;
            part.zScale *= scale.z;
        }
    }

    private static void apply(ModelPart part, String bone, List<ClientAnimations.Sample> samples) {
        ((CustomModelAnimations.Part) (Object) part).expertbridge$bone(bone);
        var initial = part.getInitialPose();
        for (var sample : samples) {
            Transform transform = sample.values().get(bone);
            if (transform == null) continue;
            if (!sample.layer().mask().isEmpty())
                transform =
                        AnimationMath.filter(
                                transform,
                                sample.layer().mask().getOrDefault(bone, java.util.Set.of()));
            float weight = sample.weight();
            boolean additive = sample.layer().blend() == Blend.ADDITIVE;
            var t = transform.translation();
            if (t != null) {
                // The vanilla living renderer flips X and Y. Pivots are expressed in sixteenths of
                // a block.
                part.x = mix(part.x, (additive ? part.x : initial.x()) - 16 * t.x(), weight);
                part.y = mix(part.y, (additive ? part.y : initial.y()) - 16 * t.y(), weight);
                part.z = mix(part.z, (additive ? part.z : initial.z()) + 16 * t.z(), weight);
                if (bone.equals("root")) {
                    part.x = Math.clamp(part.x, initial.x() - 16, initial.x() + 16);
                    part.y = Math.clamp(part.y, initial.y() - 16, initial.y() + 16);
                    part.z = Math.clamp(part.z, initial.z() - 16, initial.z() + 16);
                }
            }
            var q = transform.rotation();
            if (q != null) {
                var current = rotation(part);
                var target =
                        additive
                                ? new Quaternionf(current)
                                : new Quaternionf()
                                        .rotationZYX(
                                                initial.zRot(), initial.yRot(), initial.xRot());
                target.mul(new Quaternionf(-q.x(), -q.y(), q.z(), q.w()));
                setRotation(part, current.slerp(target, weight));
            }
            var s = transform.scale();
            if (s != null) {
                part.xScale =
                        Math.clamp(
                                mix(
                                        part.xScale,
                                        (additive ? part.xScale : initial.xScale()) * s.x(),
                                        weight),
                                .125f,
                                4);
                part.yScale =
                        Math.clamp(
                                mix(
                                        part.yScale,
                                        (additive ? part.yScale : initial.yScale()) * s.y(),
                                        weight),
                                .125f,
                                4);
                part.zScale =
                        Math.clamp(
                                mix(
                                        part.zScale,
                                        (additive ? part.zScale : initial.zScale()) * s.z(),
                                        weight),
                                .125f,
                                4);
            }
            if (transform.bend() != null) {
                float current = bend(part).expertbridge$bend();
                float target = (additive ? current : 0) - transform.bend();
                bend(
                        part,
                        Math.clamp(
                                mix(current, target, weight),
                                -(float) Math.PI / 2,
                                (float) Math.PI / 2));
            }
        }
    }

    public static void hand(
            HumanoidModel<?> model,
            LivingEntityRenderState state,
            HumanoidArm arm,
            PoseStack pose) {
        float radians = bend(model.getArm(arm)).expertbridge$bend();
        if (Math.abs(radians) >= .001f) {
            pose.translate(0, .25f, 0);
            pose.mulPose(new Quaternionf().rotationX(radians));
            pose.translate(0, -.25f, 0);
        }
        boolean left = arm == HumanoidArm.LEFT;
        Transform wrist = itemSocket(ClientAnimations.samples(state), arm);
        if (wrist == EMPTY_ITEM) return;
        var offset = wrist.translation();
        if (offset != null) pose.translate(-offset.x(), -offset.y(), offset.z());
        var q = wrist.rotation();
        if (q == null) return;
        // In shoulder-space this is the vanilla third-person item's origin, after
        // ItemInHandLayer's two fixed rotations and side-dependent translation.
        float x = left ? .0625f : -.0625f;
        pose.translate(x, .625f, -.125f);
        pose.mulPose(modelRotation(q));
        pose.translate(-x, -.625f, .125f);
    }

    public static void firstPersonItem(LivingEntity entity, HumanoidArm arm, PoseStack pose) {
        Transform wrist = itemSocket(ClientAnimations.firstPersonSamples(entity), arm);
        var offset = wrist.translation();
        if (offset != null) {
            var local =
                    new Vector3f(-offset.x(), -offset.y(), offset.z()).rotate(ARM_TO_ITEM).mul(.5f);
            float length = local.length();
            if (length > FIRST_PERSON_MAX_OFFSET) local.mul(FIRST_PERSON_MAX_OFFSET / length);
            pose.translate(local.x, local.y, local.z);
        }
        if (wrist.rotation() != null) {
            var delta =
                    new Quaternionf(ARM_TO_ITEM)
                            .mul(modelRotation(wrist.rotation()))
                            .mul(ITEM_TO_ARM);
            double angle = 2 * Math.acos(Math.clamp(Math.abs(delta.w()), 0, 1));
            float fraction =
                    angle < .001 ? .55f : Math.min(.55f, (float) (FIRST_PERSON_MAX_ANGLE / angle));
            pose.mulPose(new Quaternionf().slerp(delta, fraction));
        }
    }

    public static boolean replacesItemRotation(LivingEntityRenderState state, HumanoidArm arm) {
        String bone = itemBone(arm);
        for (var sample : ClientAnimations.samples(state)) {
            if (sample.weight() <= 0 || sample.layer().blend() != Blend.REPLACE_REST) continue;
            Transform transform = sample.values().get(bone);
            if (transform == null || transform.rotation() == null) continue;
            var mask = sample.layer().mask();
            var channels = mask.get(bone);
            if (mask.isEmpty() || channels != null && channels.contains(Channel.ROTATION)) return true;
        }
        return false;
    }

    private static String itemBone(HumanoidArm arm) {
        return arm == HumanoidArm.LEFT ? "left_item" : "right_item";
    }

    private static Transform itemSocket(List<ClientAnimations.Sample> samples, HumanoidArm arm) {
        String bone = itemBone(arm);
        Transform wrist = EMPTY_ITEM;
        for (var sample : samples) {
            Transform delta = sample.values().get(bone);
            if (delta == null) continue;
            if (!sample.layer().mask().isEmpty())
                delta =
                        AnimationMath.filter(
                                delta,
                                sample.layer().mask().getOrDefault(bone, java.util.Set.of()));
            if (delta.translation() != null || delta.rotation() != null)
                wrist =
                        AnimationMath.compose(
                                wrist, delta, sample.weight(), sample.layer().blend());
        }
        return wrist;
    }

    private static Quaternionf modelRotation(Quaternion q) {
        return new Quaternionf(-q.x(), -q.y(), q.z(), q.w());
    }

    public static void wings(HumanoidModel<?> model, com.mojang.blaze3d.vertex.PoseStack pose) {
        model.root().translateAndRotate(pose);
        model.body.translateAndRotate(pose);
        var rest = model.body.getInitialPose();
        // Wings are defined in root coordinates. Undo the torso bind transform
        // before applying the usual vanilla offset and the wing-specific pose.
        pose.scale(1 / rest.xScale(), 1 / rest.yScale(), 1 / rest.zScale());
        pose.mulPose(new Quaternionf().rotationZYX(rest.zRot(), rest.yRot(), rest.xRot()).invert());
        pose.translate(-rest.x() / 16, -rest.y() / 16, -rest.z() / 16);
    }

    private static BendPart bend(ModelPart part) {
        return (BendPart) (Object) part;
    }

    private static void bend(ModelPart part, float radians) {
        bend(part).expertbridge$setBend(radians);
    }

    private static float mix(float a, float b, float weight) {
        return a + (b - a) * weight;
    }

    private static Quaternionf rotation(ModelPart part) {
        return new Quaternionf().rotationZYX(part.zRot, part.yRot, part.xRot);
    }

    private static void setRotation(ModelPart part, Quaternionf q) {
        var euler = q.getEulerAnglesZYX(new Vector3f());
        part.setRotation(euler.x, euler.y, euler.z);
    }
}
