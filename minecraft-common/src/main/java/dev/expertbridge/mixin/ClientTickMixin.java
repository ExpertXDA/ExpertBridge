package dev.expertbridge.mixin;

import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.client.ClientHud;
import dev.expertbridge.client.ClientUpdateNotice;
import dev.expertbridge.client.ClientWorldVisuals;

import net.minecraft.client.Minecraft;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class ClientTickMixin {
    @Inject(method="tick",at=@At("HEAD"))
    private void bridge$worldTick(CallbackInfo ci){ClientWorldVisuals.beforeTick();}
    @Inject(method = "close", at = @At("HEAD"))
    private void bridge$shutdown(CallbackInfo ci) {
        ClientBridge.shutdown();
    }

    @Inject(method = "tick", at = @At("TAIL"))
    private void bridge$tick(CallbackInfo ci) {
        ClientUpdateNotice.tick((Minecraft) (Object) this);
        ClientBridge.tick();
    }

    @Inject(method = "onResourceLoadFinished", at = @At("TAIL"))
    private void bridge$fontResourcesReloaded(CallbackInfo ci) {
        ClientHud.fontResourcesReloaded();
    }
}
