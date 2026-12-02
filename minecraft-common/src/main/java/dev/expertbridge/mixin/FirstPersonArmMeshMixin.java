package dev.expertbridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.client.FirstPersonArmMeshes;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.InteractionHand;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AvatarRenderer.class)
abstract class FirstPersonArmMeshMixin {
    @Inject(method = "renderHand", at = @At("RETURN"))
    private void bridge$submittedHand(PoseStack poses, SubmitNodeCollector collector, int light,
            Identifier skin, ModelPart arm, boolean sleeve, CallbackInfo info) {
        var model = ((AvatarRenderer<?>) (Object) this).getModel();
        if (arm == model.rightArm) FirstPersonArmMeshes.submitted(HumanoidArm.RIGHT, arm, poses, collector, light);
        if (arm == model.leftArm) FirstPersonArmMeshes.submitted(HumanoidArm.LEFT, arm, poses, collector, light);
    }
}

@Mixin(ItemInHandRenderer.class)
abstract class FirstPersonArmPassMixin implements FirstPersonArmMeshes.ItemHands {
    @Shadow private ItemStack mainHandItem;
    @Shadow private ItemStack offHandItem;
    @Shadow private float mainHandHeight, oMainHandHeight, offHandHeight, oOffHandHeight;
    @org.spongepowered.asm.mixin.gen.Invoker("renderPlayerArm")
    protected abstract void bridge$freeSkinArm(PoseStack poses,SubmitNodeCollector collector,int light,
                                               float equip,float swing,HumanoidArm arm);

    @Inject(method = "renderHandsWithItems", at = @At("HEAD"))
    private void bridge$beginHands(float partial, PoseStack poses, SubmitNodeCollector collector,
                                  LocalPlayer player, int light, CallbackInfo info) {
        FirstPersonArmMeshes.handPass(true);
    }

    @Inject(method = "renderHandsWithItems", at = @At("RETURN"))
    private void bridge$endHands(float partial, PoseStack poses, SubmitNodeCollector collector,
                                LocalPlayer player, int light, CallbackInfo info) {
        FirstPersonArmMeshes.handPass(false);
    }

    // Vanilla's own map hands and the two-handed attachment have both submitted by this point.
    // The same native arm model/sleeve and equip/swing path also serves an explicitly free hand.
    @Inject(method="renderHandsWithItems",at=@At(value="INVOKE",target="Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher;renderAllFeatures()V"))
    private void bridge$freeArms(float partial,PoseStack poses,SubmitNodeCollector collector,
                                LocalPlayer player,int light,CallbackInfo info) {
        for(var arm:HumanoidArm.values()) {
            if (!FirstPersonArmMeshes.needsNativeSkin(arm) || !bridge$freeArm(arm)) continue;
            boolean main=arm==player.getMainArm();
            var swinging=player.swingingArm==null?InteractionHand.MAIN_HAND:player.swingingArm;
            float swing=main==(swinging==InteractionHand.MAIN_HAND)?player.getAttackAnim(partial):0;
            float equip=1-Mth.lerp(partial,main?oMainHandHeight:oOffHandHeight,main?mainHandHeight:offHandHeight);
            poses.pushPose();
            try {bridge$freeSkinArm(poses,collector,light,equip,swing,arm);}
            finally {poses.popPose();}
        }
    }

    @Override public boolean bridge$freeArm(HumanoidArm arm) {
        var player=net.minecraft.client.Minecraft.getInstance().player;
        if(player==null || player.isInvisible() || player.isScoping())return false;
        boolean main=arm==player.getMainArm();
        boolean mainMasked=!mainHandItem.isEmpty() && dev.expertbridge.client.ClientVisuals.suppressHeld(player,mainHandItem);
        boolean offMasked=!offHandItem.isEmpty() && dev.expertbridge.client.ClientVisuals.suppressHeld(player,offHandItem);
        return FirstPersonArmMeshes.freeArm((main?mainHandItem:offHandItem).isEmpty(),
                main?mainMasked:offMasked,mainHandItem.isEmpty()&&offHandItem.isEmpty(),mainMasked||offMasked);
    }

    @Override public boolean bridge$skinVisible(HumanoidArm arm) {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player == null) return false;
        // The game may suppress the opposite hand while either held bow is being used.
        // Keep world attachments on the native equipment path throughout these transitions.
        if (player.getMainHandItem().is(Items.BOW) || player.getMainHandItem().is(Items.CROSSBOW)
                || player.getOffhandItem().is(Items.BOW) || player.getOffhandItem().is(Items.CROSSBOW)) return false;
        boolean main = arm == player.getMainArm();
        if (mainHandItem.has(DataComponents.MAP_ID) && offHandItem.isEmpty()) return true;
        return main ? mainHandItem.isEmpty() || mainHandItem.has(DataComponents.MAP_ID)
                : offHandItem.has(DataComponents.MAP_ID);
    }
}
