package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.*;
import com.mojang.math.Axis;
import java.util.*;
import static dev.expertbridge.appearance.common.Holograms.*;
import static dev.expertbridge.appearance.common.HoloEvent.State.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static java.lang.Math.*;
import static org.lwjgl.glfw.GLFW.*;

final class HoloWorld {
 static final Minecraft mc=Minecraft.getInstance();
 static final Map<UUID,Node> nodes=new HashMap<>();
 static final boolean QA=Boolean.getBoolean("expertbridge.appearance.qa");
 static long sequence,report,lastClick;
 static Object level;
 static final int[] keys={GLFW_KEY_UP,GLFW_KEY_DOWN,GLFW_KEY_LEFT,GLFW_KEY_RIGHT,GLFW_KEY_ENTER,GLFW_KEY_BACKSPACE,GLFW_KEY_INSERT};
 static final boolean[] pressed=new boolean[keys.length];
 static class Node {
  HoloEvent e;Schedule plan;long since,last,step;double dist;
  HoloArt frame;int previous=-5;boolean ghost;
  double seconds(long now){return (now-since)*1e-9;}
  V pt(){return v(e.x(),e.y(),e.z());}
  double time(long now){return max(0,e.age()*.001+seconds(now)-5);}
  Phase phase(long now){
   double t=time(now),elapsed=e.elapsed()*.001+seconds(now);var p=plan.at(t);
   if(ghost||e.state()==EXIT||!e.look().events())return new Phase(-1,0,t);
   if(e.forced()>=0&&elapsed<e.kind().duration(e.forced()))return new Phase(e.forced(),elapsed,p.clock()+(e.kind()==Kind.CHRONOSPHERE?shift(e.forced(),elapsed):0));
   return p;
  }
 }
 static void disconnect(){nodes.clear();sequence=0;level=null;}
 static void accept(HoloEvent e){
  if(sequence>=e.sequence()||mc.level==null)return;
  sequence=e.sequence();if(level!=mc.level){nodes.clear();level=mc.level;}
  if(e.state()==CLEAR)nodes.remove(e.id());
  else{
   Node n=nodes.computeIfAbsent(e.id(),i->new Node());
   if(n.e!=null&&n.e.revision()>e.revision())return;
   n.e=e;n.frame=null;n.since=System.nanoTime();n.ghost=e.state()==PREVIEW||e.state()==INVALID;
   if(n.plan==null)n.plan=new Schedule(e.kind(),e.seed());
  }
  if(QA)System.out.println("HOLO_EVENT "+e.kind()+" "+e.state()+" rev="+e.revision()+" age="+e.age()+" special="+e.forced()+" pairs="+e.pairs()+" size="+nodes.size());
 }
 static void control(int key){
  for(Node n:nodes.values())if(n.ghost&&ClientPlayNetworking.canSend(AppearanceClient.Payload.TYPE)){
   ClientPlayNetworking.send(new AppearanceClient.Payload(new HoloEvent.Input(n.e.id(),++n.step,key).encode()));break;
  }
 }
 static void tick(){
  if(mc.level!=level){nodes.clear();level=mc.level;}
  if(nodes.isEmpty()||mc.screen!=null||nodes.values().stream().noneMatch(n->n.ghost))return;
  for(int i=0;i<keys.length;i++){
   boolean down=glfwGetKey(mc.getWindow().handle(),keys[i])==GLFW_PRESS;
   if(down&&!pressed[i])control(i+1);
   pressed[i]=down;
  }
 }
 static AuraArt.Contact contact(UUID owner,String type){
  if(mc.level==null)return null;var p=AppearanceOwner.find(mc.level,owner);if(p==null)return null;
  for(Node n:nodes.values()){
   var e=n.e;var k=e.kind();
   if(!e.owner().equals(owner)||(e.pairs()&1)==0||!k.partners.getFirst().equals(type)||e.state()!=SHOW)continue;
   long now=System.nanoTime();double t=n.time(now);if(n.phase(now).event()>=0)continue;
   V center=n.pt().sub(v(p.getX(),p.getY(),p.getZ()));if(center.len()>5.5)continue;
   V point=switch(k){
    case POCKET_UNIVERSE->HoloArt.planet(2,t,e.seed()).add(v(0,.28,0));
    case VOID_HEART->AuraArt.polar(t*.9,.85,.16*sin(t));
    case CLOUD_GARDEN->center.mul(-1).norm().mul(.86);
    case IMPOSSIBLE_WINDOW->v(.31,-.4,1.03);
    case CHRONOSPHERE->HoloArt.axis(v(1.16,0,0),1.15+t*.098,t*.13);
   };
   if(!clearSegment(n,n.pt().sub(center),n.pt().add(point.rotY(-toRadians(e.yaw())))))continue;
   String clip=switch(k){case VOID_HEART,POCKET_UNIVERSE->"dive";case CLOUD_GARDEN->"sniff";case IMPOSSIBLE_WINDOW->"watch";default->"check";};
   double a=n.seconds(now);return new AuraArt.Contact(clip,center.add(point.rotY(-toRadians(e.yaw()))),smooth(0,.88,a)*(1-smooth(5,6,a)),a,n.phase(now).clock());
  }
  return null;
 }
 static Node linked(UUID owner,String id){
  for(Node n:nodes.values()){
   var e=n.e;
   if(!e.owner().equals(owner)||e.pairs()==0||n.ghost||n.phase(System.nanoTime()).event()>=0)continue;
   int i=e.kind().partners.indexOf(id);
   if(i>=0&&(e.pairs()&(1<<i))!=0)return n;
  }
  return null;
 }
 static boolean clearSegment(Node source,V p,V q){
  for(Node n:nodes.values())if(n!=source&&!n.ghost){
   V ab=q.sub(p);double u=clamp(n.pt().sub(p).dot(ab)/max(.00001,ab.dot(ab)),0,1);
   if(p.lerp(q,u).sub(n.pt()).len()<(n.e.kind()==Kind.IMPOSSIBLE_WINDOW?2.26:n.e.kind().radius))return false;
  }
  return true;
 }
 static void render(WorldRenderContext ctx,Frustum frustum,long now){
  if(nodes.isEmpty())return;
  var eye=ctx.worldState().cameraRenderState.pos;var stack=ctx.matrices();var out=ctx.commandQueue();
  int visible=0,quads=0;List<Node> sorted=new ArrayList<>();
  for(Node n:nodes.values()){
   var e=n.e;var pos=new Vec3(e.x(),e.y(),e.z());n.dist=eye.distanceTo(pos);
   if(n.dist>e.look().range()||frustum!=null&&!frustum.isVisible(new AABB(pos,pos).inflate(2.6)))continue;
   sorted.add(n);
  }
  sorted.sort(Comparator.comparingDouble(a->a.dist));
  for(Node n:sorted){
   var e=n.e;var k=e.kind();double age=e.age()*.001+n.seconds(now),exit=e.state()==EXIT?e.elapsed()*.001+n.seconds(now):0;
   if(age<0||exit>=4)continue;
   double r=n.dist;boolean crowd=nodes.size()+FamiliarWorld.pets.size()+TrailWorld.tracks.size()>32;
   boolean tiny=r>24||visible>=20||crowd&&r>13;
   var q=e.look().quality();
   if(tiny||visible>=8||r>14)q=Preferences.Quality.LOW;
   else if(q==Preferences.Quality.HIGH&&(r>8||visible>=4))q=Preferences.Quality.MEDIUM;
   var ph=n.phase(now);
   int pairs=ph.event()<0?e.pairs():0;
   double bg=pairs==0?-1:AuraWorld.phase(e.owner(),now);
   if((pairs&2)!=0&&(k==Kind.CHRONOSPHERE||k==Kind.IMPOSSIBLE_WINDOW)&&bg>=0)
    ph=new Phase(-1,0,AuraArt.localTime(ph.clock(),bg));
   if(k==Kind.CLOUD_GARDEN&&bg<0)pairs&=~2;
   if(n.frame==null||now-n.last>1000000000L/(tiny?6:q.count(16,30,60))){
    n.last=now;double alpha=n.ghost?.39:smooth(.15,k.radius+.35,r)*(1-smooth(e.look().range()-3,e.look().range(),r));
    if(!n.ghost){
     if(mc.player.hurtTime>0)alpha*=.19;
     else if(r<12){
      Vec3 dir=new Vec3(e.x()-eye.x,e.y()-eye.y,e.z()-eye.z).normalize();
      for(var player:mc.level.players()){
       if(player==mc.getCameraEntity()||player.isSpectator()||player.isInvisible())continue;
       Vec3 rel=player.position().add(0,1,0).subtract(eye);
       double depth=dir.dot(rel);
       if(depth>0&&abs(depth-r)<k.radius+1&&rel.subtract(dir.scale(depth)).length()<k.radius+.32){
        alpha*=player.hurtTime>0?.14:.43;break;
       }
      }
     }
    }
    n.frame=new HoloArt(k,e.seed(),e.look(),q,tiny,n.ghost?12+n.seconds(now):n.time(now),ph,age,exit,pairs,atan2(eye.x-e.x(),eye.z-e.z())+toRadians(e.yaw()));
    if((pairs&2)!=0&&k==Kind.POCKET_UNIVERSE){
     var player=AppearanceOwner.find(mc.level,e.owner());var planet=AuraWorld.planet(e.owner());
     if(player!=null&&planet!=null){
      V start=v(player.getX(),player.getY(),player.getZ()).add(planet);
      V a=start.sub(n.pt()).rotY(toRadians(e.yaw()));
      V target=a.norm().mul(1.89);
      if(a.sub(target).len()<2.75&&clearSegment(n,start,n.pt().add(target.rotY(-toRadians(e.yaw()))))){
       V mid=a.lerp(target,.48).add(v(0,.19,0));
       n.frame.star(mid,.061,0xffe9be,.95);n.frame.star(target,.05,0xb7eaff,.95);
       n.frame.stroke(a,mid,.008,color(0xb7eaff,.78));n.frame.stroke(mid,target,.008,color(0xffdfae,.8));
      }
     }
    }
    n.frame.build(alpha,n.ghost?(e.state()==INVALID?0xff5158:0x53ffc2):0);
    int cue=e.state()==EXIT?4:age<5?3:ph.event();
    if(n.previous!=cue&&cue>=0&&k==Kind.CHRONOSPHERE&&e.look().sound()&&!n.ghost&&r<12&&now>lastClick+500000000L){
     lastClick=now;
     mc.getSoundManager().play(new net.minecraft.client.resources.sounds.SimpleSoundInstance(net.minecraft.sounds.SoundEvents.TRIPWIRE_CLICK_ON,net.minecraft.sounds.SoundSource.PLAYERS,.21f,.86f,net.minecraft.util.RandomSource.create(),e.x(),e.y(),e.z()));
    }
    n.previous=cue;
   }
   visible++;quads+=n.frame.quads();
   stack.pushPose();stack.translate(e.x()-eye.x,e.y()-eye.y,e.z()-eye.z);stack.mulPose(Axis.YP.rotationDegrees(-e.yaw()));n.frame.submit(stack,out);stack.popPose();
  }
  if(QA&&now>report){report=now+1000000000L;System.out.println("HOLO_COUNTS visible="+visible+" quads="+quads+" instances="+nodes.size());}
 }
 static boolean wardrobe(Scene s,dev.expertbridge.client.ClientSceneExtensions.Preview ctx,float zoom,float yaw,float pitch){
  var k=Holograms.get(s.effect.id());if(k==null)return false;
  int mode=(int)(s.packet.seed()&15);double age=min(s.duration(),s.age()),t=age+13;
  int ev=mode>=4&&mode<7?mode-4:-1;
  if(k==Kind.CLOUD_GARDEN)t=age+(mode==6?80:mode>=7&&mode<=10?new double[]{0,25,60,85}[mode-7]:21);
  if(k==Kind.IMPOSSIBLE_WINDOW)t=age+(mode>=7?36*(mode-7):18);
  if(k==Kind.CHRONOSPHERE&&mode==7)t*=3;
  if(mode==1)t=max(0,age-5);
  var phase=new Phase(ev>=0&&age<k.duration(ev)?ev:-1,age,t+(k==Kind.CHRONOSPHERE&&ev>=0?shift(ev,age):0));
  var art=new HoloArt(k,s.packet.seed(),Look.DEFAULT,Preferences.Quality.HIGH,false,t,phase,mode==1?age:5,mode==2?min(4,age):0,0,yaw);
  art.build(1,mode==3?0x7bffda:0);
  art.g.previewLighting();art.light.previewLighting();art.h.previewLighting();
  ctx.render((pose,out,camera)->art.submit(pose,out),(float)(min(ctx.width(),ctx.height())/(k.radius*2.42))*zoom,0,yaw,pitch);
  return true;
 }
}
