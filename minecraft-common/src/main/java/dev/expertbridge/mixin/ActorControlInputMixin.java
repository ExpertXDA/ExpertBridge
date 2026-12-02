package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientActorControl;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.ClientInput;
import net.minecraft.client.player.KeyboardInput;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec2;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
/** Suppress only the current local player's vanilla keyboard result; never cancel the global client tick. */
@Mixin(KeyboardInput.class)
public abstract class ActorControlInputMixin extends ClientInput {
 @Inject(method="tick",at=@At("TAIL"))
 private void bridge$actorInput(CallbackInfo ci){var self=Minecraft.getInstance().player;if(self!=null&&self.input==(Object)this){if(ClientActorControl.inputLocked()){keyPresses=Input.EMPTY;moveVector=Vec2.ZERO;}else{float scale=ClientActorControl.inputScale();if(scale!=1)moveVector=new Vec2(moveVector.x*scale,moveVector.y*scale);}}}
}
