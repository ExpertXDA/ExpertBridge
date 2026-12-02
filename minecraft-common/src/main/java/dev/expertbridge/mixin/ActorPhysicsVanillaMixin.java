package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientActorControl;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;
@Mixin(Player.class)
public abstract class ActorPhysicsVanillaMixin {
 @Redirect(method="tick",at=@At(value="FIELD",target="Lnet/minecraft/world/entity/player/Player;noPhysics:Z",opcode=181),require=1,expect=1,allow=1)
 private void bridge$vanillaPhysics(Player actor,boolean value){
  boolean selected;
  try{selected=ClientActorControl.vanillaNoPhysicsWrite(actor,value);}
  catch(RuntimeException|Error failure){
   try{actor.noPhysics=value;}catch(RuntimeException|Error secondary){if(secondary!=failure)failure.addSuppressed(secondary);}
   throw failure;
  }
  actor.noPhysics=selected;
 }
}
