package dev.expertbridge.appearance.client.mixin;
import dev.expertbridge.client.ClientAvatarHands;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
/** Reuse Bridge's native equipment layer renderer. No new armor renderer. */
@Mixin(value=ClientAvatarHands.class,remap=false)
public interface EquipmentAccessor {
 @Accessor(value="equipment",remap=false)
 static EquipmentLayerRenderer appearance$renderer(){throw new AssertionError();}
}