package dev.expertbridge.mixin;

import com.tom.cpl.math.MatrixStack;
import com.tom.cpl.render.VBuffers;

import dev.expertbridge.client.CpmAnimationAdapter;
import dev.expertbridge.client.CpmBendBuffer;

import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.tom.cpm.client.PlayerRenderManager$RedirectModelRenderer", remap = false)
abstract class CpmRendererMixin implements CpmBendBuffer.Part {
    @Unique private Matrix4f expertbridge$basis;

    public Matrix4f expertbridge$basis() {
        return expertbridge$basis;
    }

    public void expertbridge$basis(Matrix4f value) {
        expertbridge$basis = value;
    }

    // CPM implements this through a default interface method. The concrete override owns the final
    // pose.
    public void translateRotate(MatrixStack stack) {
        CpmAnimationAdapter.translate(this, stack);
    }

    @Inject(method = "getVBuffers", at = @At("RETURN"), cancellable = true)
    private void expertbridge$customMesh(CallbackInfoReturnable<VBuffers> ci) {
        ci.setReturnValue(CpmAnimationAdapter.buffers(this, ci.getReturnValue()));
    }
}
