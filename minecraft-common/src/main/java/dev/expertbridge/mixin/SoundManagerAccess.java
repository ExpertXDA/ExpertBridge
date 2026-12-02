package dev.expertbridge.mixin;

import java.util.Map;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.client.sounds.WeighedSoundEvents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(SoundManager.class)
public interface SoundManagerAccess {
    @Accessor("registry") Map<Identifier, WeighedSoundEvents> bridge$registry();
    @Accessor("soundCache") Map<Identifier, Resource> bridge$soundCache();
}
