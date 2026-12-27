package dev.expertbridge.appearance.client;

import dev.expertbridge.client.ClientSceneExtensions;
import dev.expertbridge.appearance.common.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.world.entity.Entity;
import java.util.*;

public final class Scenes implements ClientSceneExtensions.Extension {
 private static Scenes current;

 private final Map<UUID,Scene> world=new LinkedHashMap<>();
 private record Pending(ArrivalNotice notice,long start){}
 private final Map<Integer,Pending> pending=new HashMap<>();
 void notice(ArrivalNotice n){
  var mc=Minecraft.getInstance();
  if(mc.level!=level||mc.player==null||AppearanceOwner.mine(n.player())||preferences.quality()==Preferences.Quality.OFF||pending.size()>=50)return;
  pending.put(n.entityId(),new Pending(n,System.nanoTime()));
  if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_PENDING "+n.entityId());
 }
 private boolean awaiting(int id){
  Pending state=pending.get(id);if(state==null)return false;
  var mc=Minecraft.getInstance();
  Entity e=mc.level==null?null:mc.level.getEntity(id);
  if(e instanceof AbstractClientPlayer actor&&actor!=mc.player&&!actor.isSpectator()&&!actor.isDeadOrDying()&&actor.hurtTime==0
    &&state.notice.matches(e.getUUID(),id,e.getX(),e.getY(),e.getZ(),(System.nanoTime()-state.start)/1_000_000L))return true;
  pending.remove(id);return false;
 }
 private final FamiliarSound previewSound=new FamiliarSound();
 private Scene preview;
 public static double playback(){
  Scene s=current==null?null:current.preview;
  return s==null?0:Math.clamp(s.age()/s.duration(),0,1);
 }
 private UUID window;
 private ClientSceneExtensions.Preview last;
 private float cameraYaw=3.40f,cameraPitch=-.08f,zoom=1;
 private Preferences preferences=Preferences.DEFAULT;
 private Object level;
 Scenes(){current=this;}
 private static Scene suppressedScene(AvatarRenderState state){
  if(current==null)return null;
  for(Scene s:current.world.values())if(s.entityId==state.id&&s.anchorSeen&&!s.finished&&s.age()<s.duration()&&s.age()>=0){
   if(s.packet.death()&&state.deathTime>0)return s;
   if(!s.packet.death()&&s.origin!=null){var mc=Minecraft.getInstance();var e=mc.level==null?null:mc.level.getEntity(state.id);if(e!=null&&e.position().distanceToSqr(s.origin)<.04)return s;}
  }return null;
 }
 public static boolean replacesDeath(Entity actor){
  if(!AppearanceClient.active())return false;
  if(current==null)return false;
  for(var s:current.world.values()){
   if(s.packet.death()&&AppearanceOwner.find(Minecraft.getInstance().level,s.packet.subject())==actor&&s.entityId==actor.getId()
     &&s.anchorSeen&&!s.finished&&s.age()<s.duration())return true;
  }
  return false;
 }
 public static boolean suppress(AvatarRenderState state){
  if(!AppearanceClient.active())return false;
  var s=suppressedScene(state);if(s==null)return current!=null&&current.awaiting(state.id);
  if(s.effect.category().equals("join"))s.worldLight=state.lightCoords;
  return true;
 }
 public static float arrivalShadow(AvatarRenderState state){
  if(!AppearanceClient.active())return -1;
  var s=suppressedScene(state);if(s==null)return current!=null&&current.awaiting(state.id)?0:-1;
  if(!s.effect.category().equals("join"))return 0;
  double material=ArrivalTimeline.materialization(s.effect.id(),s.age());
  return (float)Geometry.smooth(.03,.92,material);
 }
 void receive(EffectPacket p){
  switch(p.kind()){
   case SETTINGS->{preferences=p.preferences();if(preferences.quality()==Preferences.Quality.OFF)world.values().removeIf(s->!s.packet.subject().equals(p.subject()));if(preview!=null)preview.preferences=preferences;}
   case RESET->{previewSound.stop();AuraWorld.clearPreview();TrailWorld.clearPreview();if(preview!=null&&preview.packet.instance().equals(p.instance()))preview=null;}
   case VIEW_RESET->{recommendedView();}
   case STOP->{world.remove(p.instance());DeathCamera.stop(p.instance());ArrivalCamera.stop(p.instance());}
   case PAUSE->{if(preview!=null&&preview.packet.instance().equals(p.instance()))preview.pause(true);}
   case RESUME->{if(preview!=null&&preview.packet.instance().equals(p.instance()))preview.pause(false);}
   case PREVIEW,PLAY->{
    var effect=Catalog.current().find(p.effect()).orElse(null);if(effect==null||!effect.enabled())return;
    if(effect.category().equals("join")&&!net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.canSend(AppearanceClient.ArrivalPayload.TYPE))return;
    var s=new Scene(p,effect);
    if(p.kind()==EffectPacket.Kind.PREVIEW){boolean fresh=preview==null||!preview.effect.id().equals(s.effect.id());preview=s;if(fresh)recommendedView();}
    else{if(world.size()>=50||p.preferences().quality()==Preferences.Quality.OFF)return;world.put(p.instance(),s);DeathCamera.offer(s);ArrivalCamera.offer(s);}
   }
  }
 }
 void cue(SkinCue cue){
  Scene s=world.get(cue.instance());
  if(s!=null&&cue.theme().partners.contains(s.effect.id())){
   s.cue=cue;
   if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("SKIN_CUE "+s.effect.id()+" "+cue.theme());
  }
 }
 void prepareLevel(){
  var next=Minecraft.getInstance().level;
  if(level==next)return;
  level=next;AppearanceOwner.reset();
  pending.clear();world.clear();previewSound.stop();preview=null;last=null;window=null;
  FamiliarWorld.reset();
  PresetPreview.clear();
 }
 void tick(){DeathCamera.tick();ArrivalCamera.tick();
  var mc=Minecraft.getInstance();
  if(!pending.isEmpty())pending.values().removeIf(p->System.nanoTime()-p.start>=1_750_000_000L||preferences.quality()==Preferences.Quality.OFF);
  world.values().removeIf(s->s.finished||s.age()>s.duration()+.75);
  if(mc.player!=null&&!world.isEmpty()){var ranked=new ArrayList<>(world.values());var at=mc.player.position();ranked.sort(Comparator.comparingDouble(s->AppearanceOwner.mine(s.packet.subject())?-1:s.origin==null?Double.MAX_VALUE:s.origin.distanceToSqr(at)));for(int i=0;i<ranked.size();i++){ranked.get(i).rank=i;ranked.get(i).concurrent=ranked.size();}}
  if(preview!=null&&preview.age()>=preview.duration()&&!preview.paused())preview.finished=true;
 }
 @Override public ClientSceneExtensions.Renderer world(ClientSceneExtensions.Imprint imprint){
  for(Scene s:world.values())if(s.anchor.equals(imprint.anchor())){
   if(!s.anchorSeen&&Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("COSMETICS_WORLD_ANCHOR "+s.packet.instance());
   if(!s.anchorSeen&&s.effect.category().equals("join"))pending.remove(s.entityId);
   s.anchorSeen=true;s.skin=imprint.skin();if(s.avatar==null)s.parts=imprint.clip().skin().parts();
   // Returning null hands the imprint to the vanilla fallback for a frame.
   return (pose,collector,camera)->{if(!s.finished)s.draw(pose,collector,camera,false,0);};
  }
  return null;
 }
 private void recommendedView(){
  boolean join=preview!=null&&preview.effect.category().equals("join");
  if(preview!=null&&preview.effect.category().equals(Familiars.GROUP)){
   cameraYaw=.62f;cameraPitch=-.12f;zoom=1;return;
  }
  if(preview!=null&&preview.effect.category().equals(Accessories.GROUP)){cameraYaw=.31f;cameraPitch=-.12f;zoom=1;return;}
  if(preview!=null&&preview.effect.category().equals(EquipmentSkins.GROUP)){cameraYaw=.28f;cameraPitch=-.08f;zoom=1;return;}
  if(preview!=null&&preview.effect.category().equals(Holograms.GROUP)){cameraYaw=.16f;cameraPitch=-.19f;zoom=1;return;}
  if(preview!=null&&preview.effect.category().equals(Trails.GROUP)){cameraYaw=2.61f;cameraPitch=-.33f;zoom=1;return;}
  if(preview!=null&&preview.effect.category().equals(Auras.GROUP)){cameraYaw=3.55f;cameraPitch=-.29f;zoom=1;return;}
  cameraYaw=join?3.53f:3.40f;
  cameraPitch=join?-.06f:-.08f;
  if(join&&preview.effect.id().equals("join.sands_of_time"))cameraPitch=.05f;
  zoom=1;
 }
 // Logical camera envelope, independent of resolution. ground is the fraction
 // below the stage centre, measured in units of viewport height.
 private record Framing(float height,float width,float ground){}
 private static Framing framing(String id){
  return switch(id){
   case "death.void_consumption"->new Framing(3.60f,3.0f,.371f);
   case "death.reality_error"->new Framing(4.56f,4.0f,.269f);
   case "death.lunar_ascension"->new Framing(4.62f,3.6f,.421f);
   case "death.crystallization"->new Framing(3.68f,4.8f,.355f);
   case "join.silk_weaving"->new Framing(2.78f,3.6f,.415f);
   case "join.void_awakening"->new Framing(3.50f,3.6f,.378f);
   case "join.falling_star"->new Framing(4.96f,4.1f,.354f);
   case "join.blossom"->new Framing(4.25f,7.46f,.356f);
   case "join.sands_of_time"->new Framing(3.92f,4.8f,.325f);
   default->new Framing(3.0f,4.1f,.398f);
  };
 }
 @Override public boolean preview(ClientSceneExtensions.Preview ctx){
  if(!AppearanceClient.active())return false;
  if(PresetPreview.render(ctx))return true;
  if(!ctx.node().equals("cosmetics-scene"))return false;
  last=ctx;window=ctx.window();
  if(preview!=null&&SkinWorld.wardrobe(preview,ctx,zoom,cameraYaw,cameraPitch))return true;
  if(preview!=null&&AccessoryWorld.wardrobe(preview,ctx,zoom,cameraYaw,cameraPitch))return true;
  if(preview!=null&&HoloWorld.wardrobe(preview,ctx,zoom,cameraYaw,cameraPitch))return true;
  if(preview!=null&&TrailWorld.wardrobe(preview,ctx,zoom,cameraYaw,cameraPitch))return true;
  if(preview!=null&&AuraWorld.wardrobe(preview,ctx,zoom,cameraYaw,cameraPitch))return true;
  if(preview!=null&&preview.effect.category().equals(Familiars.GROUP)){
   var def=Familiars.get(preview.effect.id());
   double t=preview.age()%10;
   var clips=def.character();var clip=clips.get(Math.floorMod(preview.packet.seed(),clips.size()));
   String action="idle";double start=0;
   if(t<def.intro()/1000d)action="summon";
   else if(t>10-def.outro()/1000d){action="recall";start=10-def.outro()/1000d;}
   else if(t>=3&&t<3+clip.duration()/1000d){action=clip.id();start=3;}
   previewSound.update(def,action,t-start,null,!preview.paused()&&preview.preferences.sound());
   var sample=FamiliarArt.sample(new FamiliarArt.Pose(def,action,t-start,t,preview.packet.seed(),10*t,0,0,.7,1,
     def.motion()!=Familiars.Motion.GROUND,preview.preferences.quality()==Preferences.Quality.LOW,preview.preferences.reducedFlicker()));
   float scale=(float)(ctx.height()/switch(def.motion()){case WING->1.62;case PERCH->1.16;case GROUND->1.02;case SWIM->.83;default->1.05;})*zoom;
   float pivot=def.motion()==Familiars.Motion.WING?.21f:.065f;
   ctx.render((pose,out,camera)->sample.submit(pose,out,15728880),scale,pivot,cameraYaw,cameraPitch);
   return true;
  }
  if(preview==null||(preview.finished&&!preview.effect.category().equals("join")))return false;
  var selected=preview;
  var frame=framing(selected.effect.id());
  float scale=Math.min(ctx.width()/frame.width(),ctx.height()/frame.height())*zoom;
  // Frame the release without shrinking the opening bud or the woven cocoon.
  // Keep the ground fixed through playback, scrubbing and the settled pose.
  float pullback=switch(selected.effect.id()){
   case "join.blossom"->.28f*(float)Geometry.smooth(6.52,8.64,selected.age());
   case "join.silk_weaving"->.53f*(float)Geometry.smooth(4.36,6.27,selected.age());
   default->0;
  };
  float pivot=frame.height()*frame.ground()*(1+pullback);
  if(selected.effect.id().equals("join.blossom"))pivot=ctx.height()*frame.ground()*zoom*(1+pullback)/scale;
  scale/=1+pullback;
  // Capture the logical-to-framebuffer transform here, before the deferred
  // preview draw. It includes the wardrobe scale as well as manual zoom.
  var ui=ctx.graphics().pose();
  double density=scale*Math.hypot(ui.m00(),ui.m01())*Minecraft.getInstance().getWindow().getGuiScale();
  ctx.render((pose,collector,camera)->selected.draw(pose,collector,camera,true,density),scale,pivot,cameraYaw,cameraPitch);
  return true;
 }
 @Override public boolean drag(UUID window,double x,double y,int button,double dx,double dy){
  if(button!=0||last==null||!window.equals(this.window)||!last.contains(x,y)||preview==null)return false;
  if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("QA_PREVIEW_ORBIT "+dx+" "+dy);
  cameraYaw+=(float)dx*.012f;cameraPitch=Math.clamp(cameraPitch+(float)dy*.009f,-1.1f,1.1f);return true;
 }
 @Override public boolean scroll(UUID window,double x,double y,double d){
  if(last==null||!window.equals(this.window)||!last.contains(x,y)||preview==null)return false;
  if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("QA_PREVIEW_ZOOM "+d);
  zoom=Math.clamp(zoom*(d>0?1.08f:.925f),.6f,1.55f);return true;
 }
 @Override public void close(UUID window){if(window.equals(this.window)){AuraWorld.clearPreview();TrailWorld.clearPreview();previewSound.stop();preview=null;last=null;this.window=null;}}
 @Override public void disconnect(){
  AppearanceSession.reset();AppearanceOwner.reset();
  if(!AppearanceClient.active() && level==null)return;
  AppearanceClient.endSession();
  level=null;
  preferences=Preferences.DEFAULT;
  previewSound.stop();FamiliarWorld.disconnect();AuraWorld.disconnect();TrailWorld.disconnect();HoloWorld.disconnect();AccessoryWorld.disconnect();SkinWorld.disconnect();DeathCamera.disconnect();ArrivalCamera.disconnect();pending.clear();world.clear();preview=null;last=null;window=null;}
 static AvatarRenderState snapshot(UUID player){
  var mc=Minecraft.getInstance();if(mc.level==null)return null;
  Entity entity=AppearanceOwner.find(mc.level,player);
  if(!(entity instanceof AbstractClientPlayer actor))return null;
  var state=dev.expertbridge.client.ClientNativeAppearance.capture(actor,1);
  state.nameTag=null;state.shadowPieces.clear();state.outlineColor=0;state.displayFireAnimation=false;
  state.deathTime=0;state.hasRedOverlay=false;state.isInvisible=false;state.isInvisibleToPlayer=false;
  state.walkAnimationSpeed=0;state.walkAnimationPos=0;state.isCrouching=false;state.isFallFlying=false;state.isVisuallySwimming=false;
  return state;
 }
}
