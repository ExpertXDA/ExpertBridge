package dev.expertbridge.mixin;
import dev.expertbridge.client.ClientResourcePacks;
import java.util.List;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ReloadableResourceManager;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
@Mixin(ReloadableResourceManager.class)
public abstract class ClientResourcePacksMixin {
    @Shadow @Final private PackType type;
    @ModifyVariable(method="createReload", at=@At("HEAD"), argsOnly=true)
    private List<PackResources> bridge$sessionResources(List<PackResources> packs) {
        return type == PackType.CLIENT_RESOURCES
                ? ClientResourcePacks.appendForReload(packs, (ReloadableResourceManager) (Object) this) : packs;
    }
}
