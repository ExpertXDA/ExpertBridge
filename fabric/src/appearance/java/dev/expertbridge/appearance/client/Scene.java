package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.resources.Identifier;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import com.mojang.math.Axis;
import java.util.*;

final class Scene {
 final EffectPacket packet;final Catalog.Cosmetic effect;final AvatarRenderState avatar;
 final EquipmentSnapshot equipmentSnapshot;final int entityId;final Vec3 origin;int parts=127,worldLight=15728880;PlayerSkin skin;Preferences preferences;boolean anchorSeen,finished;int rank,concurrent;boolean firstWorld=true;
 final UUID anchor;
 dev.expertbridge.appearance.common.SkinCue cue;
 private Timeline.Frame distantFrame;
 private long sampleNumber=-1;
 private static final boolean PROFILE=Boolean.getBoolean("expertbridge.appearance.qa")&&Boolean.getBoolean("expertbridge.appearance.profileGeometry");
 private int lastQuarter=-1;
 private boolean reportedInterior;
 // When a cinematic is skipped or disabled the vanilla eye may be inside the
 // local imprint. Do not remove the scene or interrupt audio for other viewers.
 static boolean insideOwnBody(boolean owner,boolean followingSelf,Vec3 eye,Vec3 anchorPosition){
  if(!owner||!followingSelf||anchorPosition==null)return false;
  double x=eye.x-anchorPosition.x,y=eye.y-anchorPosition.y,z=eye.z-anchorPosition.z;
  return x*x+z*z<.64&&y>-.25&&y<2.35;
 }
 private boolean interior(){
  var mc=Minecraft.getInstance();var player=mc.player;
  // The imprint stays where PLAY started, even when its owner walks away.
  return player!=null&&insideOwnBody(AppearanceOwner.mine(packet.subject()),mc.getCameraEntity()==player,
    mc.gameRenderer.getMainCamera().position(),origin);
 }
 private long start=System.nanoTime(),pausedAt=0;private int soundPhase=-1;
 Scene(EffectPacket p,Catalog.Cosmetic effect){
  this.packet=p;anchor=dev.expertbridge.client.ClientSceneExtensions.anchor(EffectPacket.logicalAnchor(p.instance()));this.effect=effect;preferences=p.preferences();avatar=Scenes.snapshot(p.subject());
  entityId=avatar==null?-1:avatar.id;worldLight=avatar==null?15728880:avatar.lightCoords;equipmentSnapshot=avatar==null?null:new EquipmentSnapshot(avatar);
  var mc=Minecraft.getInstance();var actor=mc.level==null?null:AppearanceOwner.find(mc.level,p.subject());origin=actor==null?null:actor.position();
  skin=avatar==null?DefaultPlayerSkin.get(p.subject()):avatar.skin;
  if(avatar!=null){parts=(avatar.showCape?1:0)|(avatar.showJacket?2:0)|(avatar.showLeftSleeve?4:0)|(avatar.showRightSleeve?8:0)|(avatar.showLeftPants?16:0)|(avatar.showRightPants?32:0)|(avatar.showHat?64:0);}
 }
 static int blendLight(int nativeLight,double blend){double u=Math.clamp(blend,0,1);return LightTexture.pack((int)Math.round(15+(LightTexture.block(nativeLight)-15)*u),(int)Math.round(15+(LightTexture.sky(nativeLight)-15)*u));}
 double age(){return ((pausedAt==0?System.nanoTime():pausedAt)-start)/1e9+packet.ageMs()/1000d;}
 boolean paused(){return pausedAt!=0;}
 double duration(){return effect.durationMs()/1000d;}
 void pause(boolean pause){if(pause&&pausedAt==0)pausedAt=System.nanoTime();else if(!pause&&pausedAt!=0){start+=System.nanoTime()-pausedAt;pausedAt=0;}}
 void draw(PoseStack pose,SubmitNodeCollector collector,CameraRenderState camera,boolean preview,double previewDensity){
  double t=age();if(preview&&paused())t=Math.min(t,duration()-.001);boolean settled=preview&&effect.category().equals("join")&&t>=duration();
  if(t<0||(t>=duration()&&!settled)||(!preview&&preferences.quality()==Preferences.Quality.OFF))return;
  if(settled)t=duration();
  var quality=preferences.quality()==Preferences.Quality.OFF?Preferences.Quality.LOW:preferences.quality();
  if(!preview){if(firstWorld&&Boolean.getBoolean("expertbridge.appearance.qa")){firstWorld=false;System.out.println("COSMETICS_WORLD_SUBMIT "+packet.instance()+" "+effect.id());}if(rank>=6)quality=Preferences.Quality.LOW;else if(rank>=3&&quality==Preferences.Quality.HIGH)quality=Preferences.Quality.MEDIUM;}
  pose.pushPose();
  if(!preview){
   pose.mulPose(Axis.YP.rotationDegrees(-packet.yaw()));
   // The custom imprint bypasses AvatarRenderer.scale. Keep skin, held items and effects in a common space.
   pose.scale(.9375f,.9375f,.9375f);
  }
  // The same deterministic sample is submitted from both native render paths.
  // Preserve continuous playback of the closest scenes. Distant crowds reuse an
  // immutable sample between updates. Stagger the sampling clock per instance.
  boolean far=!preview&&concurrent>=5&&origin!=null&&origin.distanceToSqr(Minecraft.getInstance().gameRenderer.getMainCamera().position())>16*16;
  boolean crowd=!preview&&(rank>=8||far);
  if(far)quality=Preferences.Quality.LOW;
  long sample=(long)(t*(rank>=22?12:rank>=12||far?18:24)+(packet.instance().hashCode()&255)/256d);
  Timeline.Frame data=crowd&&sample==sampleNumber?distantFrame:null;
  if(data==null){
   data=Timeline.sample(effect.id(),t,packet.seed(),new Timeline.Detail(quality,crowd,preferences.equipment()&&equipmentSnapshot!=null?equipmentSnapshot.heldMask():0,previewDensity),preferences.reducedFlicker(),preview?4:packet.clearance(),skin,parts);
   distantFrame=crowd?data:null;sampleNumber=sample;
  }
  if(PROFILE&&!preview&&(int)(t*4)!=lastQuarter){
   lastQuarter=(int)(t*4);
   System.out.println("COSMETICS_GEOMETRY "+effect.id()+" "+rank+" "+lastQuarter+" "+data.skin().quads()+" "+data.geometry().quads()+" "+data.pigment().quads()+" "+data.light().quads()+" "+data.halos().quads());
  }
  int bodyLight=15728880;
  if(!preview&&effect.category().equals("join")){
   // Ease light over the last part of the actual animation instead of cutting from full-bright to night.
   double blend=Geometry.smooth(duration()*.64,duration()*.985,t);
   bodyLight=blendLight(worldLight,blend);
  }
  boolean clipPool=preview&&effect.id().equals("death.void_consumption")&&t>=3.48;
  if(preview&&effect.id().equals("join.sands_of_time")){
   data.geometry().clipToFloor();data.light().clipToFloor();data.halos().clipToFloor();
  }
  if(clipPool){
   data.skin().clipToFloor();data.pigment().clipToFloor();data.geometry().clipToFloor();
   data.light().clipToFloor();data.halos().clipToFloor();
  }
  if(preview||!interior()){
   if(cue!=null&&!preview&&!crowd)SkinArt.sceneAccent(cue,effect.id(),t,duration(),pose,collector);
   data.submit(pose,collector,skin.body().texturePath(),false,bodyLight);
   if(preferences.equipment()&&equipmentSnapshot!=null)equipmentSnapshot.submit(pose,collector,effect.id(),t,preview?4:packet.clearance(),data,bodyLight,clipPool);
  }else if(!reportedInterior&&Boolean.getBoolean("expertbridge.appearance.qa")){
   reportedInterior=true;System.out.println("COSMETICS_LOCAL_INTERIOR "+packet.instance());
  }
  if(!settled&&pausedAt==0&&(preview||rank<8)&&preferences.sound()&&soundPhase!=data.phase()){
   soundPhase=data.phase();
   var mc=Minecraft.getInstance();
   var event=SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath("bridge_appearance",effect.id()+"."+soundPhase));
   if(preview)mc.getSoundManager().play(SimpleSoundInstance.forUI(event,1,.52f));
   else if(origin!=null)mc.getSoundManager().play(new SimpleSoundInstance(event,SoundSource.PLAYERS,.65f,1,RandomSource.create(),origin.x,origin.y,origin.z));
  }
  pose.popPose();
 }
}