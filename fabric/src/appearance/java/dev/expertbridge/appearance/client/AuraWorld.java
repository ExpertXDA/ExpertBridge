package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;

final class AuraWorld {
 private static final Minecraft mc=Minecraft.getInstance();
 private static final Map<UUID,Instance> owners=new LinkedHashMap<>();
 private static final boolean QA=Boolean.getBoolean("expertbridge.appearance.qa");
 private static long revision;
 private static Object level;
 private static AuraEvent preview;
 private static AuraSound voice=new AuraSound();
 static void reset(){
  owners.values().forEach(x->x.sound.stop());owners.clear();level=mc.level;clearPreview();
 }
 static void clearPreview(){preview=null;voice.stop();voice=new AuraSound();}
 static void disconnect(){reset();revision=0;level=null;}
 static void accept(AuraEvent e){
  if(e.revision()<=revision||mc.level==null)return;
  if(level!=mc.level)reset();
  revision=e.revision();
  if(e.state()==AuraEvent.State.PREVIEW){clearPreview();preview=e;return;}
  var old=owners.get(e.owner());
  if(e.state()==AuraEvent.State.CLEAR){
   if(old!=null&&old.event.id().equals(e.id())){old.sound.stop();owners.remove(e.owner());}
  }else if(e.state()==AuraEvent.State.ACTIVE||old!=null&&old.event.id().equals(e.id())){
   if(old==null||!old.event.id().equals(e.id())){
    if(old!=null)old.sound.stop();
    if(owners.size()>=256)return;
    old=new Instance();owners.put(e.owner(),old);
   }
   old.event=e;old.received=System.nanoTime();old.frame=null;
  }
  if(QA)System.out.println("AURA_EVENT "+e.type()+" "+e.state()+" age="+e.age()+" phase="+e.sceneAge()+" pair="+e.rule()+" combat="+e.combat()+" quality="+e.look().quality()+" active="+owners.size());
 }
 static AuraArt.Contact contact(UUID owner,String pet){
  var a=owners.get(owner);
  if(a==null||a.frame==null||a.event.combat()||a.player==null||a.m.speed>.31||!a.event.look().synergy())return null;
  var r=CosmeticSynergyRegistry.DEFAULT.get(a.event.rule());
  return r==null||!r.required().contains(pet)?null:a.frame.contact();
 }
 static void tick(){
  if(level!=mc.level)reset();
  if(mc.level==null)return;
  long now=System.nanoTime();
  for(var it=owners.values().iterator();it.hasNext();){
   var a=it.next();if(a.exit(now)>=1){a.sound.stop();it.remove();continue;}
   Player p=AppearanceOwner.find(mc.level,a.event.owner());
   if(p==null||p.isInvisible()||p.isSpectator()||p.isDeadOrDying()){a.player=null;a.sound.stop();continue;}
   a.tick(p,now);
  }
 }
 record Snapshot(Vec3 pos,double body,double head,double pitch,double arm,double leg){}
 static final class Instance {
  AuraEvent event;long received,stamp;
  Player player;Vec3 last;
  final AuraSound sound=new AuraSound();
  final AuraArt.Motion m=new AuraArt.Motion();
  final Snapshot[] poses=new Snapshot[12];
  int index,ticks;
  boolean ground,logged;
  AuraArt.Frame frame;
  double elapsed(long now){return max(0,(now-received)*1e-9);}
  double exit(long now){return event.state()==AuraEvent.State.EXIT?elapsed(now)*1000/Auras.get(event.type()).out():0;}
  double bg(long now){return event.sceneAge()<0?-1:event.sceneAge()*.001+elapsed(now);}
  void tick(Player p,long now){
   Vec3 pos=p.position();
   if(player!=p||pos.distanceToSqr(last)>36){last=pos;Arrays.fill(poses,null);m.vx=m.vz=m.speed=0;frame=null;}
   player=p;Vec3 delta=pos.subtract(last);last=pos;
   double speed=clamp(delta.horizontalDistance()*3.65,0,1);
   m.impulse=max(m.impulse-.086,abs(speed-m.speed)>.53?1:0);
   m.speed+=(speed-m.speed)*.23;m.spin+=.032*m.speed-.045*m.sleep;
   m.vx+=.23*(clamp(delta.x*3.65,-1,1)-m.vx);m.vz+=.23*(clamp(delta.z*3.65,-1,1)-m.vz);
   m.jump+=.24*(clamp(delta.y*3,0,1)-m.jump);m.fall+=.18*(clamp(-delta.y*2,0,1)-m.fall);
   m.landing=!ground&&p.onGround()&&ticks>0?1:m.landing*.81;ground=p.onGround();
   m.air+=.27*((ground?0:1)-m.air);m.swim+=.19*((p.isInWater()?1:0)-m.swim);
   m.sneak+=.31*((p.isShiftKeyDown()?1:0)-m.sneak);m.sleep+=.16*((p.isSleeping()?1:0)-m.sleep);
   m.flight+=.21*((p.isFallFlying()?1:0)-m.flight);
   if(ticks++%4==0)probe(pos);
   double night=1-mc.level.getMaxLocalRawBrightness(p.blockPosition().above())/15d;
   m.night+=(night-m.night)*.08;
   m.echoes.clear();
   if(!TrailWorld.paired(event.owner(),event.type())&&event.look().echoes()&&!event.combat()&&event.type().equals("aura.temporal_paradox")&&m.eye==null){
    double gait=p.walkAnimation.position(1),stride=p.walkAnimation.speed(1);
    poses[index]=new Snapshot(pos,-toRadians(p.yBodyRot),-toRadians(p.getYHeadRot()),toRadians(p.getXRot()),
     cos(gait*.6662+PI)*stride,1.4*cos(gait*.6662)*stride);
    for(int k=1;k<=event.look().quality().count(0,1,3)&&m.impulse>0;k++){
     Snapshot snap=poses[(index+12-3*k)%12];if(snap==null)continue;
     var diff=snap.pos.subtract(pos);double length=diff.length();
     if(length<.1)continue;
     var offset=v(diff.x,diff.y,diff.z).mul(min(1,.93/length));
     m.echoes.add(new AuraArt.Motion.Echo(offset,snap.body,snap.head,snap.pitch,snap.arm,snap.leg,.22*m.impulse/k));
    }
    index=(index+1)%12;
   }
   double age=event.age()*.001+elapsed(now);
   sound.update(Auras.get(event.type()),age,bg(now),exit(now),pos,event.look().sound()&&!event.combat());
  }
  void probe(Vec3 pos){
   double space=1;
   var box=new AABB(pos.x-.01,pos.y+.21,pos.z-.01,pos.x+.01,pos.y+1.52,pos.z+.01);
   if(!mc.level.noCollision(box.inflate(1.23,0,1.23)))space=mc.level.noCollision(box.inflate(.79,0,.79))?.67:.38;
   m.radius+=(space-m.radius)*.47;
   double room=mc.level.noCollision(box.move(0,.91,0))?1:.71;m.height+=(room-m.height)*.48;
   m.uneven=false;
   if(event.type().equals("aura.celestial_orbit")||event.type().equals("aura.northern_lights")||!ground)return;
   for(int i=0;i<8;i++){
    var at=pos.add(cos(i*PI/4)*.88*m.radius,0,sin(i*PI/4)*.88*m.radius);
    var hit=mc.level.clip(new ClipContext(at.add(0,.77,0),at.add(0,-.8,0),ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
    double dy=hit.getType()==HitResult.Type.MISS?0:hit.getLocation().y-pos.y;
    m.floor[i]+=.65*(dy-m.floor[i]);m.uneven|=abs(m.floor[i])>.015;
   }
  }
 }
 static String type(UUID id){var a=owners.get(id);return a==null?"":a.event.type();}
 static double phase(UUID id,long now){var a=owners.get(id);return a==null?-1:a.bg(now);}
 static V planet(UUID id){var a=owners.get(id);return a==null?null:a.m.planet;}
 static int visible,quads,meshes;
 private static long report;
 static void render(WorldRenderContext ctx,Frustum frustum,double delta,long now){
  visible=quads=meshes=0;
  if(level==null||level!=mc.level)return;
  var eye=ctx.worldState().cameraRenderState.pos;var stack=ctx.matrices();var out=ctx.commandQueue();
  int detailed=0;boolean crowded=owners.size()+FamiliarWorld.pets.size()>36;
  for(var a:owners.values()){
   var p=a.player;if(p==null||p.isDeadOrDying()||p.isInvisible()||p.isSpectator())continue;
   Vec3 at=p.getPosition((float)delta);double d=eye.distanceToSqr(at);
   if(d>2304||frustum!=null&&!frustum.isVisible(new AABB(at,at.add(0,2.4,0)).inflate(1.56)))continue;
   var ev=a.event;var look=ev.look();var m=a.m;
   boolean own=p==mc.player,first=mc.getCameraEntity()==p&&mc.options.getCameraType().isFirstPerson();
   boolean tiny=!own&&(d>529||crowded&&d>72);
   var quality=look.quality();
   if(tiny||d>196||!own&&detailed++>=8)quality=Preferences.Quality.LOW;
   else if(!own&&(d>64||crowded)&&quality==Preferences.Quality.HIGH)quality=Preferences.Quality.MEDIUM;
   double fps=tiny?8:quality==Preferences.Quality.LOW?22:quality==Preferences.Quality.MEDIUM?35:75;
   long stamp=(long)(now*1e-9*fps);
   if(a.frame==null||a.stamp!=stamp||first!=(m.eye!=null)){
    m.eye=first?v(eye.x-at.x,eye.y-at.y,eye.z-at.z):null;
    var dir=mc.gameRenderer.getMainCamera().forwardVector();m.view=v(dir.x(),dir.y(),dir.z());
    m.flower=TrailWorld.flower(ev.owner());m.rewind=-1;
    if(ev.rule().equals("perch"))for(var pet:FamiliarWorld.pets.values())if(pet.event.owner().equals(ev.owner())&&pet.event.clip().equals("rewind"))m.rewind=pet.age(now);
    double dt=a.elapsed(now);
    var art=new AuraArt(Auras.get(ev.type()),ev.seed(),ev.age()*.001+dt,a.bg(now),a.exit(now),ev.rule(),
      ev.pairAge()<0?-1:ev.pairAge()*.001+dt,m,look,quality,tiny,ev.combat()||p.hurtTime>0);
    a.stamp=stamp;a.frame=art.sample();
   }
   visible++;quads+=a.frame.quads();meshes+=(a.frame.body().quads()>0?1:0)+(a.frame.light().quads()>0?1:0)+(a.frame.halo().quads()>0?1:0);
   if(QA&&!a.logged&&a.frame.quads()>0){a.logged=true;System.out.println("AURA_SUBMIT "+ev.type()+" quads="+quads);}
   stack.pushPose();stack.translate(at.x-eye.x,at.y-eye.y,at.z-eye.z);
   a.frame.submit(stack,out);stack.popPose();
  }
  if(QA&&now>report){
   report=now+1_000_000_000L;
   System.out.println("AURA_COUNTS visible="+visible+" quads="+quads+" meshes="+meshes+" instances="+owners.size());
  }
 }
 static boolean wardrobe(Scene s,dev.expertbridge.client.ClientSceneExtensions.Preview ctx,float zoom,float yaw,float pitch){
  var d=Auras.get(s.effect.id());if(d==null)return false;
  double age=min(s.duration(),s.age()),phase=age-d.in()*.001-3.5;
  double exit=max(0,1-(s.duration()-age)*1000/d.out());
  var e=preview!=null&&preview.id().equals(s.packet.instance())?preview:null;
  var look=e==null?Auras.Look.DEFAULT:e.look();
  var pet=e==null?null:Familiars.get(e.companion());
  var rule=pet==null?null:CosmeticSynergyRegistry.DEFAULT.select(Set.of(d.id(),pet.id()));
  var q=look.quality()==Preferences.Quality.OFF?Preferences.Quality.LOW:look.quality();
  var m=new AuraArt.Motion();
  var art=new AuraArt(d,s.packet.seed(),age,phase,exit,rule==null?"":rule.id(),age-2.5,m,look,q,false,false);
  var frame=art.sample();
  voice.update(d,age,phase,exit,null,!s.paused()&&!s.finished&&look.sound()&&s.preferences.sound());
  var body=new Mesh();
  for(var face:BodyMesh.surfaces(s.skin,s.parts,new BodyMesh.Pose(0,0,0,age)))BodyMesh.skin(body,face,1,0xffffff,ZERO,0);
  ctx.render((pose,out,camera)->{
   body.submit(pose,out.order(0),s.skin.body().texturePath());
   frame.submit(pose,out);
   if(pet!=null){
    var contact=frame.contact();
    V pos=v(.82,pet.motion()==Familiars.Motion.GROUND?.23:1.04,-.41);
    if(contact!=null)pos=pos.lerp(contact.point(),contact.weight());
    boolean engaged=contact!=null&&contact.weight()>.16;
    double clock=contact!=null&&pet.motion()==Familiars.Motion.PERCH?contact.clock():age;
    var model=FamiliarArt.sample(new FamiliarArt.Pose(pet,engaged?contact.action():"idle",engaged?contact.elapsed():age,clock,s.packet.seed(),0,0,0,.6,1,pet.motion()!=Familiars.Motion.GROUND,q==Preferences.Quality.LOW,look.dim()));
    pose.pushPose();pose.translate(pos.x(),pos.y(),pos.z());model.submit(pose,out,15728880);pose.popPose();
   }
  },min(ctx.width()/3.5f,ctx.height()/2.92f)*zoom,1.064f,yaw,pitch);
  return true;
 }
}
