package dev.expertbridge.client;

import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;

import org.joml.Matrix4f;

import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Per-pose handoff to optional renderers which evaluate their skeleton after vanilla setup. */
public final class CustomModelAnimations {
    public interface Part {
        Binding expertbridge$binding();

        void expertbridge$binding(Binding value);

        String expertbridge$bone();

        void expertbridge$bone(String value);
    }

    public static final class Binding {
        private final WeakReference<HumanoidModel<?>> model;
        private final WeakReference<LivingEntityRenderState> state;
        HumanoidModel<?> projected;
        final Map<String, Matrix4f> base = new HashMap<>();
        boolean composed;

        Binding(HumanoidModel<?> model, LivingEntityRenderState state) {
            this.model = new WeakReference<>(model);
            this.state = new WeakReference<>(state);
        }

        public HumanoidModel<?> model() {
            return model.get();
        }

        public LivingEntityRenderState state() {
            return state.get();
        }

        public List<ClientAnimations.Sample> samples() {
            var value = state();
            return value == null ? List.of() : ClientAnimations.samples(value);
        }
    }

    private static boolean cpm, emf;

    private CustomModelAnimations() {}

    static void initialize(Predicate<String> installed) {
        cpm = installed.test("cpm");
        emf = installed.test("entity_model_features");
        if (emf) EmfAnimationAdapter.initialize();
    }

    static boolean defer(HumanoidModel<?> model, LivingEntityRenderState state) {
        if (!cpm && !emf) return false;
        boolean custom =
                cpm && CpmAnimationAdapter.bound(model)
                        || emf && EmfAnimationAdapter.animated(model);
        if (!custom) return false;
        var binding = new Binding(model, state);
        attach(model.root(), binding, "root");
        attach(model.head, binding, "head");
        attach(model.body, binding, "torso");
        attach(model.rightArm, binding, "right_arm");
        attach(model.leftArm, binding, "left_arm");
        attach(model.rightLeg, binding, "right_leg");
        attach(model.leftLeg, binding, "left_leg");
        return true;
    }

    private static void attach(ModelPart part, Binding binding, String bone) {
        var context = (Part) (Object) part;
        context.expertbridge$binding(binding);
        context.expertbridge$bone(bone);
        ((AnimationModelPose.BendPart) (Object) part).expertbridge$setBend(0);
    }

    public static float joint(String bone) {
        return bone != null && bone.endsWith("arm") ? 4 : 6;
    }
}
