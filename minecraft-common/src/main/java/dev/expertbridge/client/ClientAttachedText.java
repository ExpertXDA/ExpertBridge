package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expertbridge.api.AttachedText;
import dev.expertbridge.api.Avatars;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.network.chat.Component;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.NpcBone;

/** Native glyph submission using the cached avatar frame and cached DAG channels only. */
public final class ClientAttachedText {
 public static void submit(PoseStack poses,SubmitNodeCollector collector,AvatarRenderState state,Avatars.Profile profile,ClientDeformableAvatarFrame frame){
  if(profile.glyphs().isEmpty())return;var mc=Minecraft.getInstance();var channels=ClientAvatarRuntime.channels(state);
  boolean own=mc.player!=null&&ClientAvatarRuntime.frame(mc.player.getUUID())==frame&&mc.options.getCameraType().isFirstPerson();
  for(AttachedText.Glyph glyph:profile.glyphs()){
   if(glyph.hideFirstPerson()&&own||glyph.hideWithHud()&&mc.options.hideGui||glyph.requireDistortion()&&mc.options.screenEffectScale().get()<=0)continue;
   var sampled=AttachedText.sample(glyph,channels);if(sampled.isEmpty())continue;var s=sampled.get();
   NpcBone bone=switch(glyph.anchor()){case ROOT->NpcBone.ROOT;case TORSO->NpcBone.CHEST;case HEAD->NpcBone.HEAD;case RIGHT_ARM->NpcBone.RIGHT_ARM;case LEFT_ARM->NpcBone.LEFT_ARM;case RIGHT_LEG->NpcBone.RIGHT_LEG;case LEFT_LEG->NpcBone.LEFT_LEG;};
   Matrix4f head=new Matrix4f(poses.last().pose()).mul(frame.body().pose().frame(bone).getPositionMatrix());
   Vector3f center=head.transformPosition(new Vector3f(glyph.anchorX(),glyph.anchorY(),glyph.anchorZ()));
   PoseStack at=new PoseStack();at.translate(center.x,center.y,center.z);at.mulPose(mc.getEntityRenderDispatcher().camera.rotation());
   float scale=state.scale*.9375F;at.scale(scale,scale,scale);at.translate(s.x(),s.y(),0);at.scale(s.size(),-s.size(),s.size());
   var text=Component.literal(glyph.text()).getVisualOrderText();collector.submitText(at,-mc.font.width(text)/2F,-4,text,false,Font.DisplayMode.NORMAL,15728880,s.argb(),0,0);
  }
 }
 private ClientAttachedText(){}
}
