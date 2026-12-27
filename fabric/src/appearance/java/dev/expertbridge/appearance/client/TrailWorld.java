package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.client.TrailPath.*;

final class TrailWorld {
 static final Minecraft mc=Minecraft.getInstance();
 static final Map<UUID,Track> tracks=new LinkedHashMap<>();
 static final boolean QA=Boolean.getBoolean("expertbridge.appearance.qa");
 static TrailEvent preview;
 static long revision,report;
 static Object level;
 static void clearPreview(){preview=null;}
 static void reset(){tracks.clear();level=mc.level;clearPreview();}
 static void disconnect(){reset();revision=0;level=null;}
 static class Track{
  final TrailPath path;
  TrailEvent event;
  double since,forced=-10;
  AbstractClientPlayer player;
  int warmup;V network;
  long stamp;
  TrailArt frame;
  AuraArt.Contact contact;
  V flower;String logged="";
  Track(TrailEvent e){path=new TrailPath(Trails.get(e.type()));}
  double age(double now){return event.age()*.001+now-since;}
  double phase(double now){return event.phase()<0?-1:event.phase()*.001+now-since;}
 }
 static void accept(TrailEvent e){
  if(e.revision()<=revision||mc.level==null)return;
  revision=e.revision();
  if(level!=mc.level)reset();
  if(e.state()==TrailEvent.State.PREVIEW){preview=e;return;}
  Track a=tracks.get(e.owner());
  if(a==null||!a.event.id().equals(e.id())){
   if(e.state()!=TrailEvent.State.ACTIVE)return;
   a=new Track(e);tracks.put(e.owner(),a);
  }
  if(e.state()==TrailEvent.State.CLEAR){
   tracks.remove(e.owner());
   if(QA)System.out.println("TRAIL_EVENT "+e.type()+" CLEAR instances="+tracks.size());
   return;
  }
  double time=System.nanoTime()*1e-9;
  if(e.phase()>=0&&a.path.freeze<0&&a.path.size>0)a.path.freeze(time,false);
  if(e.phase()<0&&a.path.freeze>=0&&!a.path.reverse)a.path.reset();
  if(e.mode()==Trails.Mode.STOP&&(a.event==null||a.event.mode()!=e.mode()))a.forced=time;
  a.event=e;a.since=time;a.frame=null;
  if(QA)System.out.println("TRAIL_EVENT "+e.type()+" "+e.state()+" phase="+e.phase()+" held="+a.path.size+" pet="+e.pet()+" aura="+e.aura());
 }
 static boolean paired(UUID owner,String aura){
  Track a=tracks.get(owner);
  return a!=null&&a.path.size>0&&a.event.aura().equals(aura)&&CosmeticSynergyRegistry.DEFAULT.interaction(a.event.type(),aura)!=null;
 }
 static AuraArt.Contact contact(UUID owner,String type){
  Track a=tracks.get(owner);return a==null||!a.event.pet().equals(type)?null:a.contact;
 }
 static V flower(UUID owner){Track a=tracks.get(owner);return a==null?null:a.flower;}
 static AuraArt.Contact companion(TrailPath path,TrailEvent e,V center,double time,double elapsed){
  var rule=CosmeticSynergyRegistry.DEFAULT.interaction(e.type(),e.pet());
  if(rule==null||!e.look().synergy()||e.combat()||path.freeze>=0||elapsed<0)return null;
  String clip=rule.clip(e.seed(),(long)(elapsed*1000));
  if(clip.isEmpty())return null;
  var k=path.nearby(center,2.38,time);if(k==null)return null;
  double u=elapsed%(rule.period()*.001);
  V pt=k.at().sub(center);
  if(clip.equals("catch"))pt=pt.add(v(0,.14*AuraArt.wave(u),0));
  if(path.d.shape()==Trails.Shape.COSMOS){
   pt=pt.add(k.side().mul(Geometry.rand(e.seed(),k.id(),5)*.62-.31)).add(v(0,Geometry.rand(e.seed(),k.id(),0)*.35,0));
   if(clip.equals("dive"))pt=pt.add(v(0,.22+.24*cos(u*3.1),0));
  }
  if(clip.equals("leap"))pt=pt.add(v(0,.41*sin(PI*u/4.2),0));
  if(clip.equals("surf"))pt=pt.add(k.dir().mul(.21*sin(u*3.2))).add(v(0,.224,0));
  if(clip.equals("chase"))pt=pt.add(AuraArt.polar(u,.21,.32));
  return new AuraArt.Contact(clip.equals("surf")?"brush_swim":clip,pt,AuraArt.span(u,0,.81,3.35,4.2)*(1-smooth(k.life()-.51,k.life(),time-k.born())),u,time);
 }
 static void tick(){
  if(level!=mc.level)reset();
  if(mc.level==null)return;
  long now=System.nanoTime();double time=now*1e-9;
  for(var it=tracks.values().iterator();it.hasNext();){
   Track a=it.next();var e=a.event;var path=a.path;
   a.contact=null;a.flower=null;
   if(e.state()==TrailEvent.State.EXIT){if(time-a.since>.55)it.remove();continue;}
   if(!(AppearanceOwner.find(mc.level,e.owner()) instanceof AbstractClientPlayer p)||p.isInvisible()||p.isSpectator()||p.isDeadOrDying()){
    path.reset();a.player=null;a.frame=null;continue;
   }
   if(a.player!=p){a.frame=null;path.reset();a.player=p;a.warmup=p==mc.player?0:6;a.network=null;}
   V pos=pt(p.position());
   // A tracking restart may arrive while RemotePlayer is still interpolating the teleport.
   V network=p.isInterpolating()?pt(p.getInterpolation().position()):pos;
   if(a.network!=null&&network.sub(a.network).len()>5){
    path.reset();a.frame=null;a.warmup=6;
   }
   a.network=network;
   if(a.warmup>0){a.warmup--;continue;}

   boolean wet=p.isInWater(),flight=p.isFallFlying(),air=!p.onGround()&&!wet;
   double bg=AuraWorld.phase(e.owner(),now);
   boolean reverse=paired(e.owner(),"aura.temporal_paradox")&&bg>=0&&bg<10;
   if(path.reverse&&!reverse||path.freeze>=0&&(p.isShiftKeyDown()||p.hurtTime>0||time-path.freeze>10.25||
     !path.reverse&&(a.phase(time)>path.d.duration()*.001||path.last!=null&&pos.sub(path.last).len()>.06))){
    path.reset();a.frame=null;
   }
   if(reverse&&path.freeze<0)path.freeze(time,true);
   double lean=flight||p.isSwimming()?PI*.5+toRadians(p.getXRot()):0;
   var pose=new Stance(-toRadians(p.yBodyRot),-toRadians(p.getYHeadRot()),toRadians(p.getXRot()),
     cos(p.walkAnimation.position(1)*.6662)*p.walkAnimation.speed(1),lean,lean!=0?-.36:0);
   path.step(p,time,pos,pose,air,wet,p.isShiftKeyDown()||p.isSleeping());
   if(path.size==0){a.frame=null;continue;}
   if(paired(e.owner(),"aura.eternal_spring")){
    var k=path.nearby(pos,1.66,time);
    if(k!=null&&!k.air()&&time-k.born()>1.3)a.flower=k.at().sub(pos).add(v(0,.33,0));
   }
   if(bg<0)a.contact=companion(path,e,pos,time,time-a.forced<3.8?time-a.forced:a.age(time));
   if(QA){
    String tag=a.contact!=null&&a.contact.weight()>.16?a.contact.clip():a.flower!=null?"perch":path.reverse?"reverse":"";
    if(!tag.isEmpty()&&!tag.equals(a.logged))System.out.println("TRAIL_CONTACT "+e.type()+" "+tag);
    a.logged=tag;
   }
  }
 }
 static int visible,quads,points;
 static void render(WorldRenderContext ctx,Frustum frustum,double delta,long now){
  visible=quads=points=0;if(level!=mc.level||level==null)return;
  double time=now*1e-9;var eye=ctx.worldState().cameraRenderState.pos;
  var stack=ctx.matrices();var out=ctx.commandQueue();
  boolean crowd=tracks.size()+FamiliarWorld.pets.size()>32;
  int detailed=0;
  for(var a:tracks.values()){
   var p=a.player;var path=a.path;points+=path.size;
   if(p==null||path.size==0||p.isInvisible()||p.isSpectator())continue;
   var at=p.getPosition((float)delta);double range=eye.distanceToSqr(at);
   if(range>2304||frustum!=null&&!frustum.isVisible(new AABB(at,at.add(0,2,0)).inflate(path.length()+2)))continue;
   boolean own=p==mc.player,first=mc.getCameraEntity()==p&&mc.options.getCameraType().isFirstPerson();
   var e=a.event;var q=e.look().quality();
   boolean tiny=!own&&(range>484||crowd&&range>64);
   if(tiny||!own&&(range>196||detailed++>=6))q=Preferences.Quality.LOW;
   else if(!own&&(range>55||crowd)&&q==Preferences.Quality.HIGH)q=Preferences.Quality.MEDIUM;
   long stamp=(long)(time*(tiny?7:q.count(19,34,65)));
   if(a.frame==null||a.stamp!=stamp){
    var view=new AuraArt.Motion();
    if(first){
     view.eye=pt(eye.subtract(at));var dir=mc.gameRenderer.getMainCamera().forwardVector();view.view=v(dir.x(),dir.y(),dir.z());
    }
    double night=1-mc.level.getMaxLocalRawBrightness(p.blockPosition().above())/15d;
    a.frame=new TrailArt(e,path,p.getSkin(),pt(at),time,path.freeze<0?-1:a.phase(time),AuraWorld.phase(e.owner(),now),night,q,tiny);
    if(!e.combat()&&e.look().synergy()&&path.freeze<0)a.frame.link=HoloWorld.linked(e.owner(),e.type());
    a.frame.touch=a.contact;
    a.frame.sample(view,e.state()==TrailEvent.State.EXIT?1-smooth(0,.55,time-a.since):1,AuraWorld.planet(e.owner()));
    a.stamp=stamp;
   }
   visible++;quads+=a.frame.quads();V off=a.frame.origin.sub(pt(eye));
   stack.pushPose();stack.translate(off.x(),off.y(),off.z());a.frame.submit(stack,out);stack.popPose();
  }
  if(QA&&now>=report){
   report=now+1000000000L;
   System.out.println("TRAIL_COUNTS visible="+visible+" points="+points+" quads="+quads+" instances="+tracks.size());
  }
 }
 static boolean wardrobe(Scene s,dev.expertbridge.client.ClientSceneExtensions.Preview ctx,float zoom,float yaw,float pitch){
  var d=Trails.get(s.effect.id());if(d==null)return false;
  var e=preview!=null&&preview.id().equals(s.packet.instance())?preview:new TrailEvent(s.packet.instance(),s.packet.subject(),d.id(),s.packet.seed(),1,0,-1,false,TrailEvent.State.PREVIEW,Trails.Look.DEFAULT,"","",Trails.Mode.RUN);
  var q=e.look().quality()==Preferences.Quality.OFF?Preferences.Quality.LOW:e.look().quality();
  double age=min(s.duration(),s.age()),run=min(9,age),phase=age-9;
  var path=new TrailPath(d);V here=ZERO;Stance stance=null;
  double speed=e.mode()==Trails.Mode.WALK?.87:1.55;
  for(int j=0;j<=ceil(run*20);j++){
   double t=min(j*.05,run),z=(t-run)*speed;
   boolean glide=e.mode()==Trails.Mode.GLIDE;
   double jump=e.mode()==Trails.Mode.JUMP?max(0,sin(t*4.19))*smooth(0,.61,9-t):0;
   double lift=glide?smooth(0,1.3,9-t)*(.66+.31*sin(t*3)):jump;
   double lean=glide?1.32*smooth(0,1.3,9-t):0;
   here=v(1.28*(1-cos(z*.59)),lift,1.89*sin(z*.59));
   stance=new Stance(z*.59,z*.59,0,cos(t*6.2*speed)*.65*smooth(0,.32,9-t),lean,-.2*lean);
   path.step(null,t,here,stance,lift>.01,false,false);
  }
  if(phase>=0){path.freeze=9;}
  var art=new TrailArt(e,path,s.skin,here,age,phase,-1,.4,q,false);
  var m=new AuraArt.Motion();
  var aura=Auras.get(e.aura());var pet=Familiars.get(e.pet());
  var auraFrame=aura==null?null:new AuraArt(aura,e.seed(),age,-1,0,"",-1,m,Auras.Look.DEFAULT,q,false,false).sample();
  var contact=companion(path,e,here,age,age);
  art.touch=contact;art.sample(m,1,m.planet);
  var body=new Mesh();
  for(var face:BodyMesh.surfaces(s.skin,s.parts,new BodyMesh.Pose(stance)))BodyMesh.skin(body,face,1,0xffffff,ZERO,0);
  ctx.render((pose,out,camera)->{
   body.submit(pose,out.order(0),s.skin.body().texturePath());
   art.submit(pose,out);
   if(auraFrame!=null)auraFrame.submit(pose,out);
   if(pet!=null){
    V pos=v(.82,pet.motion()==Familiars.Motion.GROUND?.23:1.04,-.41);
    if(contact!=null)pos=pos.lerp(contact.point(),contact.weight());
    var model=FamiliarArt.sample(new FamiliarArt.Pose(pet,contact==null?"idle":contact.action(),contact==null?age:contact.elapsed(),age,e.seed(),0,0,0,.6,1,pet.motion()!=Familiars.Motion.GROUND,q==Preferences.Quality.LOW,e.look().dim()));
    pose.pushPose();pose.translate(pos.x(),pos.y(),pos.z());model.submit(pose,out,15728880);pose.popPose();
   }
  },min(ctx.width()/6.28f,ctx.height()/4.16f)*zoom,1.18f,yaw,pitch);
  return true;
 }
}
