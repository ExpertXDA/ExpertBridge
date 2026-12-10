package dev.expertbridge.forge;

import dev.expertbridge.client.ClientBridge;
import dev.expertbridge.client.ClientUpdateNotice;
import dev.expertbridge.client.AppliedCameraAccess;
import dev.expertbridge.minecraft.BridgePayload;

import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.ViewportEvent;
import net.minecraftforge.eventbus.api.listener.Priority;
import net.minecraftforge.eventbus.api.listener.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

@Mod.EventBusSubscriber(modid = "expertbridge", value = Dist.CLIENT)
public final class ForgeClient {
    @SubscribeEvent
    public static void setup(FMLClientSetupEvent e) {
        ClientUpdateNotice.start("forge", () -> net.minecraftforge.fml.ModList.get()
                .getModFileById("expertbridge").getFile().getFilePath());
        dev.expertbridge.client.ClientAvatarRenderEvents.install(new ForgeAvatarRenderEvents());
        ClientBridge.animationCompatibility(net.minecraftforge.fml.ModList.get()::isLoaded);
        ForgeBridge.clientReceiver = ClientBridge::receive;
        ClientBridge.sender(
                bytes ->
                        ForgeBridge.CHANNEL.send(
                                new BridgePayload(bytes),
                                Minecraft.getInstance().getConnection().getConnection()));
        // Seed the admitted scene roll before ordinary listeners. Later explicit mod overrides win.
        ViewportEvent.ComputeCameraAngles.BUS.addListener(Priority.HIGHEST, event -> {
            if(event.getCamera() instanceof AppliedCameraAccess access){
                var applied=access.bridge$appliedCameraOrientation();
                if(applied.admitted())event.setRoll(applied.addToEventRoll(event.getRoll()));
            }
        });
        ClientPlayerNetworkEvent.LoggingOut.BUS.addListener(event -> ClientBridge.departure());
    }
}
