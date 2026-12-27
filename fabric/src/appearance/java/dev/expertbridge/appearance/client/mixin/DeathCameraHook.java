package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.appearance.client.DeathCamera;
import net.minecraft.client.Camera;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
@Mixin(Camera.class)
abstract class DeathCameraHook {
 @Shadow private boolean detached;
 @Shadow public abstract Vec3 position();
 @Shadow public abstract float xRot();
 @Shadow public abstract float yRot();
 @Shadow protected abstract void setRotation(float yaw,float pitch);
 @Shadow protected abstract void setPosition(Vec3 p);
 @Shadow protected abstract void move(float f,float g,float h);
 @Shadow private float getMaxZoom(float f){throw new AssertionError();}
 @Inject(method="setup",at=@At("TAIL"))
 private void cosmetics$camera(Level level,Entity entity,boolean detached,boolean mirrored,float tick,CallbackInfo ci){
  var view=DeathCamera.view();boolean arrival=view==null;if(arrival)view=dev.expertbridge.appearance.client.ArrivalCamera.view();if(view==null)return;
  Vec3 old=position();float oldYaw=yRot(),oldPitch=xRot();boolean wasDetached=this.detached;this.detached=true;setPosition(view.target());setRotation(view.yaw(),view.pitch());float zoom=getMaxZoom(view.distance());if(arrival&&zoom<1.25f){setPosition(old);setRotation(oldYaw,oldPitch);this.detached=wasDetached;dev.expertbridge.appearance.client.ArrivalCamera.unsafeView();return;}move(-zoom,0,0);
 }
}