package dev.expertbridge.mixin;
import net.minecraft.client.renderer.rendertype.*;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.*;
@Mixin(RenderType.class)
public interface RenderTypeLightingAccess {
 @Accessor("state") RenderSetup bridge$lightingState();
 @Invoker("create") static RenderType bridge$createLightingType(String name,RenderSetup state){throw new AssertionError("Mixin not applied");}
}
