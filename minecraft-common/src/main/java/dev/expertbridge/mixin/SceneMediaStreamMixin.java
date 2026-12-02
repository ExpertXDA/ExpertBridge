package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientSceneMedia;
import net.minecraft.client.sounds.*;
import net.minecraft.resources.Identifier;
import java.util.concurrent.CompletableFuture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
/** Loader-independent hook, not a Fabric-only SoundInstance extension. */
@Mixin(SoundBufferLibrary.class)
public abstract class SceneMediaStreamMixin {
 @Inject(method="getStream",at=@At("HEAD"),cancellable=true)
 private void bridge$pcm(Identifier id,boolean looping,CallbackInfoReturnable<CompletableFuture<AudioStream>> ci){var stream=ClientSceneMedia.openStream(id,looping);if(stream!=null)ci.setReturnValue(stream);}
}
