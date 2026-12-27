package dev.expertbridge.appearance.client;

import com.mojang.math.Axis;
import dev.expertbridge.client.ClientSceneExtensions;
import dev.expertbridge.appearance.common.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.world.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;

public final class FamiliarWorld {
 static final Map<UUID,Pet> pets=new LinkedHashMap<>();
 private static final Minecraft mc=Minecraft.getInstance();
 private static long revision;
 private static ClientLevel level;
 private static boolean ready;
 private static Frustum frustum;
 static void init(){
  WorldRenderEvents.END_EXTRACTION.register(c->frustum=c.frustum());
  WorldRenderEvents.BEFORE_ENTITIES.register(FamiliarWorld::render);
 }
 static void reset(){
  if(mc.screen instanceof FamiliarWheel)mc.setScreen(null);
  AuraWorld.reset();TrailWorld.reset();pets.values().forEach(p->p.audio.stop());pets.clear();level=mc.level;frustum=null;
 }
 static void disconnect(){reset();ready=false;revision=0;level=null;}
 static void send(FamiliarEvent.Request request){
  if(ClientPlayNetworking.canSend(AppearanceClient.Payload.TYPE))ClientPlayNetworking.send(new AppearanceClient.Payload(request.encode()));
 }
 static void accept(FamiliarEvent event){
  if(event.revision()<=revision||mc.level==null)return;
  if(level!=mc.level)reset();
  revision=event.revision();
  if(mc.screen instanceof FamiliarWheel wheel&&wheel.target.equals(event.id()))mc.setScreen(null);
  if(event.clip().equals("stop")){var gone=pets.remove(event.id());if(gone!=null)gone.audio.stop();}
  else if(pets.size()<256||pets.containsKey(event.id())){
   var pet=pets.computeIfAbsent(event.id(),k->new Pet(event));
   if(!pet.event.clip().equals(event.clip()))pet.idleClipSlot=-1;
   pet.event=event;pet.start=System.nanoTime()-event.age()*1_000_000L;pet.cache=null;
   if(pet.detached())pet.anchor(event);
  }
  if(Boolean.getBoolean("expertbridge.appearance.qa"))System.out.println("FAMILIAR_EVENT "+event.type()+" "+event.clip()+" age="+event.age()+" rev="+revision+" active="+pets.size());
 }
 static void tick(){
  if(mc.level!=level)reset();
  if(mc.player==null||level==null||!ClientSceneExtensions.connected()){if(!pets.isEmpty())reset();ready=false;return;}
  if(!ready&&ClientPlayNetworking.canSend(AppearanceClient.Payload.TYPE)){
   send(new FamiliarEvent.Request(FamiliarEvent.NONE,0,"ready",0));
   ClientPlayNetworking.send(new AppearanceClient.Payload(new byte[]{AuraEvent.VERSION}));
   ClientPlayNetworking.send(new AppearanceClient.Payload(new byte[]{TrailEvent.VERSION}));
   ClientPlayNetworking.send(new AppearanceClient.Payload(new byte[]{HoloEvent.VERSION}));
   ClientPlayNetworking.send(new AppearanceClient.Payload(new byte[]{AccessoryEvent.VERSION}));
   ClientPlayNetworking.send(new AppearanceClient.Payload(new byte[]{SkinEvent.VERSION}));ready=true;
  }
  long now=System.nanoTime();
  for(var it=pets.values().iterator();it.hasNext();){
   var f=it.next();f.tick(now);
   if(f.detached()&&f.age(now)>=f.duration()){f.audio.stop();it.remove();continue;}
   if(f.visible){var pose=f.pose(now,false);f.audio.update(f.def,pose.action(),pose.elapsed(),f.pos,f.event.sound());}else f.audio.stop();
   if(mc.screen instanceof FamiliarWheel wheel&&wheel.target.equals(f.event.id())&&
     (!f.visible||mc.player.hurtTime>0||mc.player.isDeadOrDying()||f.pos.distanceToSqr(mc.player.position())>12.25))mc.setScreen(null);
  }
 }
 static class Pet {
  FamiliarEvent event;
  final Familiars.Definition def;
  long start,stamp,firstIdle;
  final long born;
  Vec3 pos,prev,vel=Vec3.ZERO,lastOwner;
  double yaw,oldYaw,gait,turn,moveSpeed,space=1,side=1,angle,night,fade=1;
  final FamiliarMotion motion=new FamiliarMotion();
  boolean airborne,visible,logged,perched,restingOnShoulder,attached;
  Vec3 attachment=Vec3.ZERO;
  int idleClipSlot=-1;
  FamiliarArt.Frame cache;
  String cachedAction="";
  final FamiliarSound audio=new FamiliarSound();
  Pet(FamiliarEvent ev){born=System.nanoTime()-ev.age()*1_000_000L;event=ev;def=Familiars.get(ev.type());anchor(ev);}
  boolean detached(){return switch(event.clip()){case "recall","death","awakening"->true;default->false;};}
  void anchor(FamiliarEvent ev){
   Vec3 at=new Vec3(ev.x(),ev.y(),ev.z());
   if(ev.clip().equals("awakening")){
    Vec3 candidate=at.add(0,0,.94);
    pos=prev=level!=null&&free(candidate.add(0,.32,0),.35)?candidate:at;yaw=oldYaw=0;
   }else if(pos==null)pos=prev=at.add(0,1,0);
   lastOwner=at;
  }
  double age(long now){return max(0,(now-start)/1e9);}
  double duration(){return event.clip().equals("awakening")?20:def.duration(event.clip())/1000d;}
  AuraArt.Contact interaction;
  double dip,oldDip;
  void tick(long now){
   var actor=level.getPlayerByUUID(event.owner());
   prev=pos;oldYaw=yaw;oldDip=dip;dip*=.72;
   visible=level.hasChunkAt(BlockPos.containing(pos));
   if(detached()){
    if(event.clip().equals("awakening")){
     double room=1;
     for(int i=1;i<=10;i++)if(!free(pos.add(0,i*.5,0),.22)){room=max(.14,(i-.5)/10);break;}
     while(room>.18&&!level.noCollision(new AABB(pos.x-1.95*room,pos.y+.13,pos.z-1.95*room,
        pos.x+1.95*room,pos.y+3.1*room,pos.z+1.95*room)))room-=.085;
     space=room<space?room:min(room,space+.025);
    }
    return;
   }
   if(actor==null||actor.isInvisible()||actor.isSpectator()||actor.isDeadOrDying()){visible=false;return;}
   double t=age(now);
   Vec3 home=actor.position(),delta=home.subtract(lastOwner);
   lastOwner=home;
   boolean sneak=actor.isShiftKeyDown(),flight=actor.isFallFlying(),wet=actor.isInWater();
   boolean land=def.motion()==Familiars.Motion.GROUND&&actor.onGround()&&!wet;
   airborne=!land;night+=.08*(smooth(11800,13800,level.getDayTime()%24000)*(1-smooth(22000,23950,level.getDayTime()%24000))-night);
   motion.advance(delta.x,delta.z,actor.yBodyRot);
   if(motion.moving()||firstIdle==0)firstIdle=now;
   angle=motion.travel();
   interaction=HoloWorld.contact(event.owner(),event.type());
   if(interaction==null)interaction=TrailWorld.contact(event.owner(),event.type());
   boolean onTrail=interaction!=null;
   if(interaction==null)interaction=AuraWorld.contact(event.owner(),event.type());
   if(interaction!=null&&!(event.clip().equals("idle")||event.clip().equals("clock")))interaction=null;
   if(interaction!=null||motion.moving()||pos.distanceToSqr(home)>9){
    restingOnShoulder=false;
    if(motion.moving()&&!onTrail||pos.distanceToSqr(home)>9)interaction=null;
   }
   boolean held=event.clip().equals("hold");
   if(!event.clip().equals("idle")||wet||flight)restingOnShoulder=false;
   else if(def.motion()==Familiars.Motion.PERCH&&interaction==null){
    if(t%15>=10)restingOnShoulder=false;
    else if(t>4&&now-firstIdle>3_800_000_000L&&!sneak&&t%15<8)restingOnShoulder=true;
   }
   perched=event.clip().equals("shoulder")||restingOnShoulder;
   if(held||perched){
    carry(actor,home,held,sneak);
    return;
   }
   attached=false;
   Vec3 forward=new Vec3(-sin(angle),0,cos(angle)),right=new Vec3(cos(angle),0,sin(angle));
   double height=land?.21:wet?.63:flight?.76:sneak?.66:1.04;
   double lifetime=(now-born)*1e-9;
   double bob=sin(lifetime*1.35+event.seed()%31);
   double lateral=(sneak?.79:1.08)+.12*bob,back=(.30+.23*cos(lifetime*.81))*(1-motion.stride())-.50*motion.stride();
   if(wet){back=-.72;height=.96+.14*sin(t*2.7);}
   if(flight){back=-.76;height=.48;}
   if(event.clip().equals("nap")||event.clip().equals("sleep")&&def.motion()==Familiars.Motion.DRIFT)height=.30;
   if(event.clip().equals("eat"))lateral*=.7;
   if(event.clip().equals("pet")){
    double stroke=smooth(0,.52,t)*(1-smooth(1.44,2.1,t));
    lateral*=1-.39*stroke;
    height+=((land?.47:1.04)-height)*stroke;
   }
   Vec3 target=home.add(right.scale(lateral*side)).add(forward.scale(back)).add(0,height+(land?0:.092*bob),0);
   if(event.type().equals("familiar.void_shard")&&event.clip().equals("idle")&&!motion.moving()&&interaction==null&&!flight&&!wet&&!sneak){
    var a=AccessoryWorld.actors.get(event.owner());
    if(a!=null&&a.event.look().on(4)&&!a.event.combat()&&!a.event.clear()&&a.scene<0){
     for(var part:a.parts)if(part.end==0&&part.art!=null&&part.art.palm!=null&&now-part.stamp<250000000L&&now-part.start>3000000000L){
      V hand=part.art.palm;double an=toRadians(actor.yBodyRot);
      double cycle=((now-a.received)*1e-9+a.event.age()*.001)%14;
      double perch=a.event.pair()==9?1:smooth(1,2,cycle)*(1-smooth(5,6,cycle));
      target=target.lerp(home.add(hand.x()*cos(an)+hand.z()*sin(an),1.69+hand.y(),hand.x()*sin(an)-hand.z()*cos(an)),perch);
     }
    }
   }
   if(event.clip().equals("rewind")&&age(now)<4.5){
    target=home.add(right.scale(1.13*side)).add(forward.scale(.42)).add(0,1.04,0);
   }
   if(interaction!=null&&interaction.weight()>0){
    V pt=interaction.point();
    // Keep the collision probe clear of the floor while the shard passes beneath the surface.
    boolean diving=interaction.clip().equals("dive")||interaction.clip().equals("rest");
    double lift=diving?max(0,.32-pt.y()):0;
    dip+=.28*lift*interaction.weight();
    target=target.lerp(home.add(pt.x(),pt.y()+lift,pt.z()),interaction.weight());
    if(interaction.clip().equals("chase")||interaction.clip().equals("leap"))land=false;
   }
   if(mc.screen instanceof FamiliarWheel wheel&&wheel.target.equals(event.id()))target=prev;
   if(land){
    var floor=level.clip(new ClipContext(target.add(0,.78,0),target.add(0,-1.45,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,actor));
    if(floor.getType()!=HitResult.Type.MISS)target=floor.getLocation().add(0,.21,0);else{target=target.add(0,.48,0);airborne=true;}
   }
   double radius=def.motion()==Familiars.Motion.WING?.32:.17;
   if(!free(target,radius)||blocked(actor,home.add(0,.9,0),target)){
    Vec3 other=home.add(right.scale(-side*.82)).add(0,height,0);
    if(free(other,radius)&&!blocked(actor,home.add(0,.86,0),other)){side=-side;target=other;}
    else target=home.add(0,.69,0).add(forward.scale(-.43));
   }
   space+=.22*((free(target.add(0,.52,0),.24)?1:.44)-space);
   if((flight||abs(delta.y)>.46)&&delta.length()<3){
    Vec3 follow=target.add(delta.scale(1.16));
    if(free(follow,.18)&&!blocked(actor,target,follow))target=follow;
   }
   Vec3 gap=target.subtract(pos);
   double dist=gap.length();
   if(dist>8){pos=prev=target;vel=Vec3.ZERO;fade=0;}
   else{
    vel=vel.scale(.50).add(gap.scale(dist>3?.30:.168));
    double cap=flight||abs(delta.y)>.46?clamp(delta.length()*1.23,.67,2.4):.67;
    if(vel.length()>cap)vel=vel.normalize().scale(cap);
    Vec3 next=pos.add(vel);
    if(!free(next,.113)||blocked(actor,pos,next)){
     Vec3 step=next.add(0,.26,0);
     if(free(step,.13)&&!blocked(actor,pos,step))next=step;
     else{fade=max(0,fade-.25);if(fade==0&&free(target,.13)){pos=prev=target;vel=Vec3.ZERO;}return;}
    }
    fade=min(1,fade+.16);pos=next;
   }
   Vec3 travel=pos.subtract(prev);
   gait+=travel.horizontalDistance()*TAU/.52;
   moveSpeed+=.4*(travel.horizontalDistance()*20-moveSpeed);
   Vec3 direction=motion.moving()?forward:home.subtract(pos);
   if(dip>.015)direction=new Vec3(-sin(motion.body()),0,cos(motion.body()));
   double requested=direction.horizontalDistanceSqr()<.0025?yaw:atan2(-direction.x,-direction.z);
   double change=FamiliarMotion.difference(requested,yaw);
   yaw+=clamp(change*.25,-.30,.30);
   turn+=.20*(clamp(change,-.82,.82)-turn);
  }
  void carry(Player actor,Vec3 home,boolean held,boolean sneak){
   double rot=motion.body();
   double height=held?(sneak?.84:1.08):(sneak?1.39:1.65);
   if(actor.isSwimming()||actor.isFallFlying())height=held?.32:.54;
   if(!attached){
    attachment=pos.subtract(home);
    attached=true;
   }
   Vec3 offset=held?new Vec3(-.46*sin(rot),height,.46*cos(rot)):new Vec3(.43*cos(rot),height,.43*sin(rot));
   // Torso translation is exact, with a damped approach in the player's local frame.
   Vec3 goal=home.add(offset);
   if(!free(goal,.12)||blocked(actor,home.add(0,height,0),goal)){
    offset=offset.multiply(.58,1,.58);
    if(!free(home.add(offset),.10)){fade=max(0,fade-.22);return;}
   }
   double error=attachment.distanceTo(offset);
   attachment=attachment.lerp(offset,error>.4?.33:.79);
   pos=home.add(attachment);
   vel=Vec3.ZERO;moveSpeed=0;turn*=.62;airborne=false;fade=min(1,fade+.18);
   double heading=(held?PI*.5:PI)-rot;
   yaw+=clamp(FamiliarMotion.difference(heading,yaw)*.85,-.56,.56);
   if(Boolean.getBoolean("expertbridge.appearance.qa"))
    System.out.println("LAB_ATTACHED "+event.clip()+" distance="+attachment.horizontalDistance()+" height="+attachment.y+" yawStep="+(yaw-oldYaw));
  }
  static final double TAU=2*PI;
  boolean free(Vec3 pos,double r){return level.noCollision(new AABB(pos.x-r,pos.y-.11,pos.z-r,pos.x+r,pos.y+.17,pos.z+r));}
  boolean blocked(Player p,Vec3 from,Vec3 to){return level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,p)).getType()!=HitResult.Type.MISS;}
  FamiliarArt.Pose pose(long now,boolean low){
   double elapsed=age(now),clock=(now-born)*1e-9+abs(event.seed()%73);
   String action=event.clip();
   if(action.equals("idle")){
    Player owner=level.getPlayerByUUID(event.owner());
    if(perched)action="shoulder";
    else if(owner!=null&&owner.isInWater())action="swim";
    else if(owner!=null&&owner.isShiftKeyDown())action="sneak";
    else{
     int slot=(int)(elapsed/13);
     double offset=elapsed-slot*13-3-4*rand(event.seed(),slot,2);
     var clips=def.character();
     var clip=clips.get((int)(rand(event.seed(),slot,3)*clips.size()));
     boolean settled=moveSpeed<.72&&now-firstIdle>900_000_000L;
     if(offset>=0&&offset<clip.duration()/1000d&&(settled||idleClipSlot==slot)&&(!clip.id().equals("moon")||night>.5)){
      action=clip.id();elapsed=offset;idleClipSlot=slot;
     }
     else if(settled&&elapsed>34&&elapsed%53>40){action="sleep";elapsed=elapsed%53-40;}
    }
   }
   if(interaction==null&&event.clip().equals("idle")&&!perched){
    var theme=switch(event.type()){
     case "familiar.star_dragon"->EquipmentSkins.Theme.STAR_FORGE;
     case "familiar.time_keeper"->EquipmentSkins.Theme.IMPOSSIBLE_GEOMETRY;
     case "familiar.void_shard"->EquipmentSkins.Theme.VOID_LEGACY;
     default->null;
    };
    double inspecting=theme==null?-1:SkinWorld.reaction(event.owner(),theme);
    if(inspecting>=0&&inspecting<3){action=theme==EquipmentSkins.Theme.IMPOSSIBLE_GEOMETRY?"tilt":theme==EquipmentSkins.Theme.STAR_FORGE?"trick":"shadow";elapsed=inspecting;}
    var a=AccessoryWorld.actors.get(event.owner());
    if(a!=null&&!a.event.clear()&&a.event.look().on(4)&&!a.event.combat()){
     var e=a.event;
     double dt=(now-a.received)*1e-9,age=e.moodAge()*.001+dt;
     boolean reacting=e.gear().has(Accessories.Kind.ICON)&&age<e.duration()*.001;
     if(event.type().equals("familiar.black_axolotl")&&reacting){
      if(e.manual()&&e.mood()==Accessories.Mood.JOY.ordinal()){action="answer";elapsed=age;}
      if(e.mood()==Accessories.Mood.CONFUSION.ordinal()){action="tilt";elapsed=age;}
     }
     if(event.type().equals("familiar.lunar_fox")){
      double ownerTime=e.age()*.001+dt+floorMod(e.seed(),5000)*.001;
      if(reacting){action="echo";elapsed=age;clock=ownerTime;}
      else if(e.gear().has(Accessories.Kind.FOX)&&(e.pair()==5||ownerTime%14<4)){action="mirror";elapsed=ownerTime%14;clock=ownerTime;}
     }
    }
   }
   if(interaction!=null){
    if(def.motion()==Familiars.Motion.PERCH)clock=interaction.clock();
    if(event.clip().equals("idle")&&interaction.weight()>.16){
     elapsed=interaction.elapsed();
     action=interaction.action();
    }
   }
   return new FamiliarArt.Pose(def,action,elapsed,clock,event.seed(),gait,moveSpeed,turn,night,space,airborne,low,event.dim());
  }
 }
 static void render(WorldRenderContext ctx){
  if(!AppearanceClient.active()||level==null||mc.level!=level||mc.player==null)return;
  var camera=ctx.worldState().cameraRenderState;Vec3 eye=camera.pos;
  var stack=ctx.matrices();var out=ctx.commandQueue();
  double delta=mc.getDeltaTracker().getGameTimeDeltaPartialTick(false);long now=System.nanoTime();
  HoloWorld.render(ctx,frustum,now);
  TrailWorld.render(ctx,frustum,delta,now);
  AuraWorld.render(ctx,frustum,delta,now);
  int detailed=0;
  for(var f:pets.values()){
   if(!f.visible||f.fade<=0)continue;
   boolean own=f.event.owner().equals(mc.player.getUUID()),special=f.event.clip().equals("awakening");
   Vec3 at=f.prev.lerp(f.pos,delta).add(0,-f.oldDip-delta*(f.dip-f.oldDip),0);double d=eye.distanceToSqr(at);
   if(d>2304||(!special&&d<.16))continue;
   if(frustum!=null&&!frustum.isVisible(new AABB(at,at.add(0,special?4.8:0,0)).inflate(special?2.3:1.35)))continue;
   boolean low=f.event.quality()==Preferences.Quality.LOW||d>144||(!own&&detailed++>=8);
   double fps=low?(d>625?8:16):f.event.quality()==Preferences.Quality.MEDIUM?30:90;
   long sample=(long)(now*1e-9*fps);
   if(f.cache==null||f.stamp!=sample){
    var pose=f.pose(now,low);f.cache=!own&&!special&&d>256&&pets.size()>20?FamiliarArt.distant(pose):FamiliarArt.sample(pose);f.stamp=sample;
    f.cachedAction=pose.action();
   }
   if(!f.logged&&Boolean.getBoolean("expertbridge.appearance.qa")){f.logged=true;System.out.println("FAMILIAR_SUBMIT "+f.def.id()+" "+f.event.clip()+" "+f.cache.body().quads());}
   stack.pushPose();stack.translate(at.x-eye.x,at.y-eye.y,at.z-eye.z);
   stack.mulPose(Axis.YP.rotation((float)(f.oldYaw+delta*(f.yaw-f.oldYaw))));
   float scale=(float)(special?f.space:f.fade);
   stack.scale(scale,scale,scale);
   int light=LevelRenderer.getLightColor(level,BlockPos.containing(at));
   f.cache.submit(stack,out,light);
   if(!f.event.name().isEmpty()&&!f.detached()&&d<144&&!mc.options.hideGui)
    out.order(8).submitNameTag(stack,new Vec3(0,f.def.height()*.5+.09,0),0,Component.literal(f.event.name()),false,light,d,camera);
   stack.popPose();
  }
 }
 public static boolean use(){
  if(!AppearanceClient.active())return false;
  if(mc.player==null||level==null||mc.screen!=null||!mc.player.isShiftKeyDown()||mc.player.isSpectator())return false;
  Vec3 eye=mc.player.getEyePosition(),end=eye.add(mc.player.getLookAngle().scale(3.5));
  for(var f:pets.values()){
   if(!f.visible||f.detached()||!f.event.owner().equals(mc.player.getUUID())||(!f.event.clip().equals("idle")&&!Familiars.carried(f.event.clip())))continue;
   double r=clamp(f.def.width()*.4,.26,.42),h=max(.20,f.def.height()*.5);
   var hit=new AABB(f.pos.x-r,f.pos.y-h,f.pos.z-r,f.pos.x+r,f.pos.y+h,f.pos.z+r).clip(eye,end);
   if(hit.isEmpty()||f.blocked(mc.player,eye,hit.get()))continue;
   if(mc.hitResult!=null&&mc.hitResult.getType()!=HitResult.Type.MISS&&eye.distanceToSqr(mc.hitResult.getLocation())<eye.distanceToSqr(hit.get()))continue;
   send(new FamiliarEvent.Request(f.event.id(),f.event.revision(),"open",(float)eye.distanceTo(hit.get())));
   mc.setScreen(new FamiliarWheel(f.event,f.def,(float)eye.distanceTo(hit.get())));return true;
  }
  return false;
 }
}
