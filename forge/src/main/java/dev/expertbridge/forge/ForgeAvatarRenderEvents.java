package dev.expertbridge.forge;

import dev.expertbridge.client.ClientAvatarRenderEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;

/** Same living pre/post calls and arguments as the verified forge LivingEntityRenderer. */
@SuppressWarnings({"rawtypes","unchecked"})
final class ForgeAvatarRenderEvents implements ClientAvatarRenderEvents.Callbacks {
 public boolean before(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){
  return net.minecraftforge.client.event.ForgeEventFactoryClient.onRenderLivingPre(state,(LivingEntityRenderer)renderer,poses,collector,camera);
 }
 public void after(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){
  net.minecraftforge.client.event.ForgeEventFactoryClient.onRenderLivingPost(state,(LivingEntityRenderer)renderer,poses,collector,camera);
 }
}
