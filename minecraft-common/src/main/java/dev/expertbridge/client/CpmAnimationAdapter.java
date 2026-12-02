package dev.expertbridge.client;

import com.tom.cpl.math.Mat3f;
import com.tom.cpl.math.Mat4f;
import com.tom.cpl.math.MatrixStack;
import com.tom.cpl.math.Rotation;
import com.tom.cpl.render.VBuffers;
import com.tom.cpm.client.PlayerRenderManager;
import com.tom.cpm.shared.model.PlayerModelParts;
import com.tom.cpm.shared.model.RootModelElement;
import com.tom.cpm.shared.model.render.ModelRenderManager.RedirectRenderer;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;

import org.joml.Matrix3f;
import org.joml.Matrix4f;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Applies a pose to CPM's evaluated roots, including roots which disable vanilla animation. */
public final class CpmAnimationAdapter {
    private static long nextLabTrace;

    private CpmAnimationAdapter() {}

    static boolean bound(HumanoidModel<?> model) {
        return model.body instanceof PlayerRenderManager.RedirectModelRenderer renderer
                && renderer.getHolder().def != null;
    }

    public static void translate(Object value, MatrixStack stack) {
        var renderer = (RedirectRenderer<?>) value;
        var part = (ModelPart) value;
        var context = (CustomModelAnimations.Part) value;
        var binding = context.expertbridge$binding();
        ModelPart posed = part;
        if (binding != null && !binding.samples().isEmpty()) {
            if (binding.projected == null) binding.projected = project(renderer, binding);
            posed = bone(binding.projected, context.expertbridge$bone());
            // CPM can have several independently animated roots for one vanilla bone. Apply
            // the Bridge delta to each current root instead of replacing all of them by the main
            // one.
            Matrix4f delta =
                    pose(binding.projected.root())
                            .mul(pose(posed))
                            .mul(
                                    new Matrix4f(binding.base.get(context.expertbridge$bone()))
                                            .invert());
            multiply(stack, delta);
        }
        RedirectRenderer.translateRotate(
                part.x,
                part.y,
                part.z,
                new Rotation(part.xRot, part.yRot, part.zRot, false),
                stack);
        stack.scale(part.xScale, part.yScale, part.zScale);
        ((AnimationModelPose.BendPart) value)
                .expertbridge$setBend(
                        ((AnimationModelPose.BendPart) (Object) posed).expertbridge$bend());
        CpmBendBuffer.basis(value, stack);
        if (Boolean.getBoolean("expertbridge.lab")
                && "right_arm".equals(context.expertbridge$bone())
                && System.nanoTime() >= nextLabTrace) {
            nextLabTrace = System.nanoTime() + 100_000_000;
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_CPM_POSE right_x={} bend={} layers={}",
                            posed.xRot,
                            ((AnimationModelPose.BendPart) (Object) posed).expertbridge$bend(),
                            binding == null
                                    ? List.of()
                                    : binding.samples().stream().map(s -> s.layer().id()).toList());
        }
    }

    public static VBuffers buffers(Object renderer, VBuffers buffers) {
        return CpmBendBuffer.wrap(renderer, buffers);
    }

    private static HumanoidModel<?> project(
            RedirectRenderer<?> renderer, CustomModelAnimations.Binding binding) {
        var source = binding.model();
        if (source == null || binding.state() == null)
            throw new IllegalStateException("CPM pose expired during render");
        var children = new LinkedHashMap<String, ModelPart>();
        var definition = renderer.getHolder().def;
        for (var entry :
                Map.of(
                                "head",
                                PlayerModelParts.HEAD,
                                "body",
                                PlayerModelParts.BODY,
                                "right_arm",
                                PlayerModelParts.RIGHT_ARM,
                                "left_arm",
                                PlayerModelParts.LEFT_ARM,
                                "right_leg",
                                PlayerModelParts.RIGHT_LEG,
                                "left_leg",
                                PlayerModelParts.LEFT_LEG)
                        .entrySet()) {
            String name = entry.getKey();
            ModelPart target =
                    new ModelPart(
                            List.of(),
                            name.equals("head")
                                    ? Map.of("hat", new ModelPart(List.of(), Map.of()))
                                    : Map.of());
            ModelPart original = bone(source, name.equals("body") ? "torso" : name);
            PartPose rest = original.getInitialPose();
            var roots = definition.getModelElementFor(entry.getValue());
            RootModelElement root = roots == null ? null : roots.getMainRoot();
            if (root != null) {
                target.setInitialPose(
                        new PartPose(
                                rest.x() + root.posN.x,
                                rest.y() + root.posN.y,
                                rest.z() + root.posN.z,
                                rest.xRot() + root.rotN.x,
                                rest.yRot() + root.rotN.y,
                                rest.zRot() + root.rotN.z,
                                rest.xScale(),
                                rest.yScale(),
                                rest.zScale()));
                var p = root.getPos();
                var q = root.getRot();
                target.setPos(p.x, p.y, p.z);
                target.setRotation(q.x, q.y, q.z);
            } else {
                target.setInitialPose(rest);
                target.loadPose(original.storePose());
            }
            children.put(name, target);
            binding.base.put(name.equals("body") ? "torso" : name, pose(target));
        }
        var root = new ModelPart(List.of(), children);
        root.setInitialPose(source.root().getInitialPose());
        var projected = new HumanoidModel<>(root);
        AnimationModelPose.composeNative(projected, binding.state());
        return projected;
    }

    private static Matrix4f pose(ModelPart part) {
        return new Matrix4f()
                .translation(part.x / 16, part.y / 16, part.z / 16)
                .rotateZYX(part.zRot, part.yRot, part.xRot)
                .scale(part.xScale, part.yScale, part.zScale);
    }

    private static void multiply(MatrixStack stack, Matrix4f matrix) {
        stack.getLast()
                .getMatrix()
                .mul(new Mat4f(new Matrix4f(matrix).transpose().get(new float[16])));
        Matrix3f n = new Matrix3f(matrix).invert().transpose();
        stack.getLast()
                .getNormal()
                .mul(
                        new Mat3f(
                                n.m00(), n.m10(), n.m20(), n.m01(), n.m11(), n.m21(), n.m02(),
                                n.m12(), n.m22()));
    }

    private static ModelPart bone(HumanoidModel<?> model, String bone) {
        return switch (bone) {
            case "root" -> model.root();
            case "head" -> model.head;
            case "torso" -> model.body;
            case "right_arm" -> model.rightArm;
            case "left_arm" -> model.leftArm;
            case "right_leg" -> model.rightLeg;
            case "left_leg" -> model.leftLeg;
            default -> throw new IllegalArgumentException("Unknown CPM mapped bone " + bone);
        };
    }
}
