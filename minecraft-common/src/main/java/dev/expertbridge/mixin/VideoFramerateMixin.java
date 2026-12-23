package dev.expertbridge.mixin;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import com.mojang.blaze3d.platform.FramerateLimitTracker.FramerateThrottleReason;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.expertbridge.client.ClientMultimediaVideo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(FramerateLimitTracker.class)
abstract class VideoFramerateMixin {
    @Shadow private int framerateLimit;
    @Shadow public abstract FramerateThrottleReason getThrottleReason();

    @ModifyReturnValue(method = "getFramerateLimit", at = @At("RETURN"))
    private int bridge$watchingVideo(int vanillaLimit) {
        if (vanillaLimit >= framerateLimit) return vanillaLimit;
        var reason = getThrottleReason();
        if (reason != FramerateThrottleReason.SHORT_AFK && reason != FramerateThrottleReason.LONG_AFK)
            return vanillaLimit;
        return Math.max(vanillaLimit, Math.min(framerateLimit, ClientMultimediaVideo.videoRenderLimit()));
    }
}
