package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientCameras;
import net.minecraft.client.Camera;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Camera.class)
public abstract class CameraSessionMixin implements dev.expertbridge.client.AppliedCameraAccess {
    @Unique private final dev.expertbridge.client.AppliedCameraOrientation bridge$appliedCameraOrientation=
            new dev.expertbridge.client.AppliedCameraOrientation();
    @Override public dev.expertbridge.client.AppliedCameraOrientation bridge$appliedCameraOrientation(){return bridge$appliedCameraOrientation;}
    @Override public void bridge$finishCameraAngles(Quaternionf snapshot){
        bridge$appliedCameraOrientation.finishEvent(rotation,forwards,up,left,snapshot);
    }
    @Inject(method="setup",at=@At("HEAD"))
    private void bridge$beginCameraSetup(Level level,Entity entity,boolean detached,boolean reverse,float alpha,CallbackInfo ci){
        bridge$appliedCameraOrientation.beginSetup();
        ClientCameras.beginCameraSetup();
    }
    @Shadow protected abstract void setPosition(Vec3 position);
    @Shadow private float xRot;
    @Shadow private float yRot;
    @Shadow private boolean detached;
    @Shadow @Final private Quaternionf rotation;
    @Shadow @Final private Vector3f forwards;
    @Shadow @Final private Vector3f up;
    @Shadow @Final private Vector3f left;
    // Both initial-position branches follow rotation and precede front-view mirror/distance.
    // NeoForge uses a roll-aware rotation overload, so rotation ordinals are not portable.
    @Inject(method="setup",at={@At(value="INVOKE",target="Lnet/minecraft/client/Camera;setPosition(Lnet/minecraft/world/phys/Vec3;)V",shift=At.Shift.AFTER),@At(value="INVOKE",target="Lnet/minecraft/client/Camera;setPosition(DDD)V",shift=At.Shift.AFTER)},require=2,allow=2)
    private void bridge$thirdPersonOrbit(Level level,Entity entity,boolean detached,boolean reverse,float alpha,CallbackInfo ci){
        var angles=ClientCameras.thirdPersonAngles(entity,yRot,xRot);if(angles==null)return;
        // Do not call setRotation(FF): NeoForge resets its separate roll field to zero there.
        dev.expertbridge.client.CameraTransforms.reorientPreservingRoll(rotation,yRot,xRot,angles.yaw(),angles.pitch());
        xRot=angles.pitch();yRot=angles.yaw();
        forwards.set(0,0,-1).rotate(rotation);up.set(0,1,0).rotate(rotation);left.set(-1,0,0).rotate(rotation);
    }
    @Inject(method="setup",at=@At("TAIL"))
    private void bridge$camera(Level level,Entity entity,boolean detached,boolean reverse,float alpha,CallbackInfo ci){
        var frame=ClientCameras.frame(alpha);if(frame==null)return;
        setPosition(frame.position());rotation.set(frame.rotation());xRot=frame.pitch();yRot=frame.yaw();this.detached=true;
        forwards.set(0,0,-1).rotate(rotation);up.set(0,1,0).rotate(rotation);left.set(-1,0,0).rotate(rotation);
        bridge$appliedCameraOrientation.admit(rotation,yRot,xRot);
        ClientCameras.appliedCameraFrame();
    }
}
