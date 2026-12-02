package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import dev.expertbridge.client.AnimationBendMesh;
import dev.expertbridge.client.AnimationModelPose.BendPart;
import dev.expertbridge.client.CustomModelAnimations;
import dev.expertbridge.client.BendingVertexConsumer;

import net.minecraft.client.model.geom.ModelPart;

import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

@Mixin(ModelPart.class)
abstract class AnimationBendMixin implements BendPart, CustomModelAnimations.Part {
    @Shadow @Final private List<ModelPart.Cube> cubes;
    @Unique private float expertbridge$bend;
    @Unique private CustomModelAnimations.Binding expertbridge$binding;
    @Unique private String expertbridge$bone;

    public CustomModelAnimations.Binding expertbridge$binding() { return expertbridge$binding; }
    public void expertbridge$binding(CustomModelAnimations.Binding value) { expertbridge$binding = value; }
    public String expertbridge$bone() { return expertbridge$bone; }
    public void expertbridge$bone(String value) { expertbridge$bone = value; }

    @Override
    public void expertbridge$setBend(float radians) {
        expertbridge$bend = radians;
    }

    @Override
    public float expertbridge$bend() {
        return expertbridge$bend;
    }

    @Inject(method = "resetPose", at = @At("HEAD"))
    private void expertbridge$reset(CallbackInfo ci) {
        expertbridge$bend = 0;
    }

    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void expertbridge$compile(
            PoseStack.Pose pose,
            VertexConsumer out,
            int light,
            int overlay,
            int color,
            CallbackInfo ci) {
        if (Math.abs(expertbridge$bend) < .001f || out instanceof BendingVertexConsumer) return;
        for (ModelPart.Cube cube : cubes)
            AnimationBendMesh.compile(cube, expertbridge$bend, pose, out, light, overlay, color);
        ci.cancel();
    }
}
