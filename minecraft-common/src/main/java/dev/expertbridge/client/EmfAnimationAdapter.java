package dev.expertbridge.client;

import net.minecraft.client.model.HumanoidModel;

import traben.entity_model_features.models.parts.EMFModelPartRoot;

/** Runs Bridge after CEM expressions, without cancelling the pack's own animations. */
public final class EmfAnimationAdapter {
    private static boolean modern;
    private static long nextLabTrace;

    private EmfAnimationAdapter() {}

    static boolean animated(HumanoidModel<?> model) {
        return model.root() instanceof EMFModelPartRoot root && root.hasAnimation();
    }

    static void initialize() {
        try {
            Class.forName("traben.entity_model_features.EMFAnimationApi$EMFAnimationHook");
            EmfModernHooks.initialize();
            modern = true;
        } catch (ClassNotFoundException legacy) {
            modern = false;
        }
    }

    public static Runnable legacyAnimation(Object part, Runnable animation) {
        if (modern) return animation;
        return () -> {
            animation.run();
            finish(part);
        };
    }

    static void finish(Object part) {
        var binding = ((CustomModelAnimations.Part) part).expertbridge$binding();
        if (binding == null
                || binding.composed
                || binding.model() == null
                || binding.state() == null) return;
        binding.composed = true;
        AnimationModelPose.composeNative(binding.model(), binding.state());
        if (Boolean.getBoolean("expertbridge.lab") && System.nanoTime() >= nextLabTrace) {
            nextLabTrace = System.nanoTime() + 100_000_000;
            com.mojang.logging.LogUtils.getLogger()
                    .info(
                            "ANIMATION_EMF_POSE right_x={} bend={} layers={}",
                            binding.model().rightArm.xRot,
                            ((AnimationModelPose.BendPart) (Object) binding.model().rightArm)
                                    .expertbridge$bend(),
                            binding.samples().stream().map(s -> s.layer().id()).toList());
        }
    }
}
