package dev.expertbridge.neoforge;

import dev.expertbridge.client.ClientAvatarRenderEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.CameraRenderState;

/** Same living pre/post calls and arguments as the verified neoforge LivingEntityRenderer. */
@SuppressWarnings({"rawtypes","unchecked"})
final class NeoAvatarRenderEvents implements ClientAvatarRenderEvents.Callbacks {
 public boolean before(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){
  return net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.client.event.RenderLivingEvent.Pre(state,(LivingEntityRenderer)renderer,state.partialTick,poses,collector)).isCanceled();
 }
 public void after(LivingEntityRenderer<?,?,?> renderer,LivingEntityRenderState state,PoseStack poses,SubmitNodeCollector collector,CameraRenderState camera){
  net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.client.event.RenderLivingEvent.Post(state,(LivingEntityRenderer)renderer,state.partialTick,poses,collector));
 }
}
