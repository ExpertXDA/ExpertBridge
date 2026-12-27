package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.common.Accessories.*;
import static dev.expertbridge.appearance.common.Accessories.Kind.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import dev.expertbridge.appearance.client.AccessoryArt.Pose;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.AABB;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

public final class AccessoryWorld {
 static final Minecraft mc=Minecraft.getInstance();
 static final Map<UUID,Actor> actors=new HashMap<>();
 static final boolean QA=Boolean.getBoolean("expertbridge.appearance.qa");
 static long sequence,report,manualUntil;
 static Object level;
 public static void open(java.util.List<Integer> chord){
  if(!AppearanceClient.active())return;
  if(mc.screen==null&&mc.getOverlay()==null&&ready()&&!chord.isEmpty())mc.setScreen(new EmotionWheel(chord));
 }
 static void reset(){actors.clear();level=mc.level;if(mc.screen instanceof EmotionWheel)mc.setScreen(null);}
 static void disconnect(){reset();sequence=manualUntil=0;level=null;}
 static void accept(AccessoryEvent event){
  if(mc.level==null||event.sequence()<=sequence)return;
  if(level!=mc.level)reset();sequence=event.sequence();
  UUID id=event.owner();
  if(event.clear()&&event.change()==0)actors.remove(id);
  else if(!event.clear()||actors.containsKey(id)){
   var a=actors.computeIfAbsent(id,x->new Actor());a.update(event,System.nanoTime());
  }
  if(QA)System.out.println("ACCESSORY_EVENT owner="+id+" bits="+event.gear().bits()+" rev="+event.gear().revision()+" parts="+event.change()+" mood="+event.mood()+" scene="+event.scene()+"/"+event.code()+" clear="+event.clear()+" active="+actors.size());
 }
 static Actor mine(){return mc.player==null?null:actors.get(mc.player.getUUID());}
 static boolean ready(){var a=mine();return a!=null&&!a.event.clear()&&a.event.gear().has(ICON)&&mc.player!=null&&mc.player.isAlive()&&!mc.player.isInvisible();}
 static void choose(int mood){
  if(!ready()||mood<0||mood>=12||System.nanoTime()<manualUntil||!ClientPlayNetworking.canSend(AppearanceClient.Payload.TYPE))return;
  var packet=java.nio.ByteBuffer.allocate(10).put(AccessoryEvent.VERSION).put((byte)mood).putLong(mine().event.gear().revision()).array();
  ClientPlayNetworking.send(new AppearanceClient.Payload(packet));manualUntil=System.nanoTime()+3000000000L;
 }
 static void tick(){
  if(mc.level!=level)reset();
  if(mc.level==null||mc.player==null)return;
  long t=System.nanoTime();int visible=0,quads=0,components=0;
  for(var it=actors.entrySet().iterator();it.hasNext();){
   var e=it.next();var a=e.getValue();
   a.parts.removeIf(b->b.expired(t));
   if(a.parts.isEmpty()){it.remove();continue;}
   var player=mc.level.getPlayerByUUID(e.getKey());if(player==null)continue;
   a.tick(player,t);
   if(t-a.lastDraw<500000000L){visible++;components+=a.parts.size();quads+=a.quads;}
  }
  if(QA&&t>report){report=t+500000000L;System.out.println("ACCESSORY_COUNTS active="+actors.size()+" visible="+visible+" components="+components+" quads="+quads);}
 }
 static final class Part {
  final Kind kind;final int mask;final Gear gear;
  long start,end,stamp;
  AccessoryArt art;
  Part(Kind k,int mask,Gear g,long start){this.kind=k;this.mask=mask;gear=g;this.start=start;}
  boolean expired(long now){return end!=0&&now-end>=kind.exit*1000000L;}
 }
 static final class Actor {
  AccessoryEvent event;
  long received,lastDraw;
  int quads;
  final ArrayList<Part> parts=new ArrayList<>();
  final Pose motion=new Pose(),previous=new Pose(),rendered=new Pose();
  long sampleAt,origin;
  Vec3 last;
  double yaw,velocity,vy,sceneAge;
  int clip,scene=-1;
  boolean ground;long cancel;
  void update(AccessoryEvent e,long t){
   var old=event;if(old==null||old.seed()!=e.seed())origin=t-e.age()*1000000L;
   if(old!=null&&scene>=0&&cancel==0)sceneAge+=(t-received)*1e-9;event=e;received=t;
   var g=e.gear();
   if(e.scene()<0&&scene>=0&&cancel==0)cancel=t;
   if(e.scene()>=0){scene=e.scene();clip=e.code();sceneAge=e.sceneAge()*.001;cancel=0;}
   if(old==null||e.clear()||old.gear().revision()!=g.revision()||old.clear()){
    for(var b:parts)if(b.end==0&&(e.clear()||(g.bits()&b.mask)==0))b.end=t;
    for(var k:Kind.values())for(int bit=1;bit<=k.mask;bit<<=1){
     if(e.clear()||(bit&k.mask&g.bits())==0)continue;
     Part found=null;
     for(var b:parts)if(b.mask==bit&&b.end==0){found=b;break;}
     if(found!=null){found.stamp=0;continue;}
     long start=(e.change()&bit)==0?t-12000000000L:t-e.elapsed()*1000000L;
     for(var b:parts)if(b.end!=0&&k.slot==Slot.BACK&&b.kind.slot==Slot.BACK)start=max(start,b.end+b.kind.exit*1000000L);
     final int id=bit;parts.removeIf(b->b.mask==id);
     parts.add(new Part(k,bit,g,start));
    }
   }
   for(var b:parts)b.stamp=0;
   if(e.look().on(5)&&!e.clear()&&mc.player!=null&&mc.player.getUUID().equals(e.owner())&&e.elapsed()<240&&e.change()!=0&&(old==null||old.gear().revision()!=g.revision()))
    mc.player.playSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HARP.value(),.24f,1.35f);
  }
  void tick(Player player,long t){
   var m=motion;Vec3 cur=player.position();double angle=player.yBodyRot;
   previous.blend(m,m,0);sampleAt=t;
   boolean reset=last==null||last.distanceToSqr(cur)>9;
   if(reset){
    last=cur;yaw=angle;velocity=vy=m.turn=m.run=m.stop=m.land=m.fall=m.jump=0;ground=player.onGround();
   }
   Vec3 delta=cur.subtract(last);last=cur;
   double rate=clamp(delta.horizontalDistance()*3.87,0,1);
   m.stop=.71*m.stop+max(0,m.run-rate)*.32;
   m.run+=.34*(rate-m.run);m.step+=min(1,delta.horizontalDistance()*4.8);
   double impulse=clamp(IEEEremainder(angle-yaw,360)/60,-1,1);yaw=angle;
   velocity=.48*velocity+.19*(impulse-m.turn);m.turn=clamp(m.turn+velocity,-1,1);
   m.jump=.71*m.jump+.29*clamp(delta.y*3,0,1);m.fall=.65*m.fall+.35*clamp(-delta.y*2,0,1);
   m.land=player.onGround()&&!ground?min(1,-min(0,vy)*3):m.land*.68;ground=player.onGround();vy=delta.y;
   m.fly+=.31*((player.isFallFlying()?1:0)-m.fly);
   m.swim+=.38*((player.isSwimming()?1:0)-m.swim);m.sleep+=.36*((player.isSleeping()?1:0)-m.sleep);
   m.sneak+=.35*((player.isCrouching()?1:0)-m.sneak);
   m.attack+=.3*((player.swinging?1:0)-m.attack);m.eat+=.24*((player.isUsingItem()?1:0)-m.eat);
   m.hurt=clamp(player.hurtTime*.1,0,1);m.combat+=.37*((event.combat()?1:0)-m.combat);
   var torso=player.getItemBySlot(EquipmentSlot.CHEST);
   m.armor=torso.isEmpty()?0:torso.is(Items.ELYTRA)?.22:.091;
   m.helmet=player.getItemBySlot(EquipmentSlot.HEAD).isEmpty()?0:.095;
   if(player.distanceToSqr(mc.player)<256&&player.tickCount%3==0){
    var box=player.getBoundingBox().deflate(.05);
    boolean ceiling=mc.level.noCollision(player,box.move(0,.73,0));
    boolean open=mc.level.noCollision(player,box.inflate(1.09,0,1.09));
    double radians=toRadians(angle);
    boolean rear=open||mc.level.noCollision(player,box.move(sin(radians)*.72,0,-cos(radians)*.72));
    m.ceiling+=.58*((ceiling?1:.31)-m.ceiling);m.room+=.51*((open?1:.28)-m.room);m.rear+=.61*((rear?1:.18)-m.rear);
   }
   if(reset)previous.blend(m,m,0);
   if(cancel!=0&&t-cancel>435000000L){scene=-1;cancel=0;}
  }
  void sample(Player player,Part part,long t,Preferences.Quality q,boolean tiny){
   var m=rendered;m.blend(previous,motion,clamp((t-sampleAt)/50000000.,0,1));var e=event;var k=part.kind;double dt=(t-received)*1e-9;
   m.gear=part.end==0?e.gear():part.gear;m.parts=part.mask;m.kind=k;
   m.time=(t-origin)*1e-9+floorMod(e.seed(),5000)*.001;
   m.entry=(t-part.start)*1e-9;m.exit=part.end==0?-1:(t-part.end)*1e-9;
   m.scene=k.ordinal()==scene?clip:0;m.sceneAge=sceneAge+dt;
   if(cancel!=0)m.sceneAge=sceneAge;
   m.strength=(cancel==0?1:1-smooth(0,.43,(t-cancel)*1e-9))*smooth(.32,.96,min(m.room,m.ceiling));
   m.mood=e.mood()<0?null:Mood.values()[e.mood()];m.emotionAge=e.moodAge()*.001+dt;m.emotionLength=e.duration()*.001;
   m.effects=e.look().intensity()*.01;m.view=toRadians(player.yBodyRot-mc.gameRenderer.getMainCamera().yRot());
   m.pairs=0;m.wind=m.pet=m.beat=m.accent=0;
   if(e.pair()>0&&(e.pair()-1)/4==k.ordinal()){
    double phase=e.pairAge()*.001+dt;
    m.accent=smooth(0,.52,phase)*(1-smooth(4,5,phase));
   }
   if(e.look().on(4)){
    if(k==FOX&&SkinWorld.reaction(e.owner(),EquipmentSkins.Theme.ABSOLUTE_CUTENESS)>=0&&m.mood==null){
     m.mood=Mood.EXCITEMENT;m.emotionAge=SkinWorld.reaction(e.owner(),EquipmentSkins.Theme.ABSOLUTE_CUTENESS);m.emotionLength=6;
    }
    var aura=AuraWorld.type(e.owner());
    for(int i=0;i<k.partners.size();i++){
     var partner=k.partners.get(i);Kind other=Accessories.get(partner);
     boolean on=other!=null&&m.gear.has(other)||partner.equals(aura);
     if(partner.startsWith("familiar."))for(var f:FamiliarWorld.pets.values())if(e.owner().equals(f.event.owner())&&partner.equals(f.event.type())&&f.visible){on=true;if(f.event.clip().equals("pet"))m.pet=1;break;}
     if(partner.startsWith("hologram."))for(var n:HoloWorld.nodes.values()){
      if(!n.ghost&&n.e.state()==HoloEvent.State.SHOW&&n.e.owner().equals(e.owner())&&partner.equals(n.e.kind().id())&&player.distanceToSqr(n.e.x(),n.e.y(),n.e.z())<36){
       on=true;double clock=n.time(t);m.beat=sin(clock*2.5)+.295*sin(clock*5);m.wind=sin(atan2(n.e.z()-player.getZ(),n.e.x()-player.getX())-toRadians(player.yBodyRot)+PI/2);break;
      }
     }
     if(on&&(m.accent==0||(e.pair()-1)%4==i))m.pairs|=1<<i;
    }
    if(k==ANGEL)m.wind=max(0,AuraWorld.phase(e.owner(),t));
   }
   part.art=new AccessoryArt(m,q,tiny);part.art.build();
   double distance=mc.gameRenderer.getMainCamera().position().distanceTo(player.getEyePosition());
   double alpha=smooth(.29,.93,distance)*(1-smooth(e.look().range()-2,e.look().range(),distance));
   part.art.g.fade(alpha);part.art.light.fade(alpha);part.art.head.fade(alpha);part.art.signal.fade(alpha);
  }
 }

 public static boolean draw(AvatarRenderState state,PlayerModel model,PoseStack stack,SubmitNodeCollector out){
  if(!AppearanceClient.active())return false;
  if(mc.level==null||mc.player==null||state.isSpectator||state.isInvisible||!(mc.level.getEntity(state.id) instanceof Player player)||!player.isAlive()||player.isInvisible())return false;
  var a=actors.get(player.getUUID());if(a==null)return false;
  var eye=mc.gameRenderer.getMainCamera().position();
  double d=eye.distanceToSqr(player.getEyePosition());
  boolean own=player==mc.player;
  if(d>a.event.look().range()*a.event.look().range()||d<.08||own&&mc.options.getCameraType().isFirstPerson()&&mc.screen==null)return false;
  var quality=a.event.look().quality();
  boolean tiny=!own&&(d>529||actors.size()>30&&d>100);
  if(tiny||!own&&d>225)quality=Preferences.Quality.LOW;
  else if(!own&&d>64&&quality==Preferences.Quality.HIGH)quality=Preferences.Quality.MEDIUM;
  long now=System.nanoTime();boolean replace=false;
  a.lastDraw=now;a.quads=0;
  for(var part:a.parts){
   if(part.expired(now)||now<part.start)continue;
   if(part.art==null||part.art.q!=quality||now-part.stamp>=1000000000L/(tiny?9:quality.count(21,38,90))){
    a.sample(player,part,now,quality,tiny);part.stamp=now;
   }
   var art=part.art;a.quads+=art.quads();
   if(part.kind==ANGEL&&part.end==0&&now-part.start>450000000L)replace=true;
   if(part.kind==ICON||part.mask==2){
    stack.pushPose();model.head.translateAndRotate(stack);
    stack.scale(1,-1,1);
    art.head.submit(stack,out.order(5),Timeline.WHITE);
    if(part.kind==ICON){
     var matrix=stack.last().pose();var pos=matrix.getTranslation(new org.joml.Vector3f());
     var facing=mc.gameRenderer.getMainCamera().rotation();
     matrix.translation(pos).rotate(facing);
     stack.last().normal().rotation(facing);
     art.signal.submit(stack,out.order(7),Timeline.WHITE);
    }
    stack.popPose();
   }else{
    stack.pushPose();model.body.translateAndRotate(stack);stack.scale(1,-1,1);
    art.g.submit(stack,out.order(5),Timeline.WHITE);art.light.submit(stack,out.order(6),Timeline.WHITE,true);
    stack.popPose();
   }
  }
  return replace;
 }
 static boolean wardrobe(Scene s,dev.expertbridge.client.ClientSceneExtensions.Preview ctx,float zoom,float yaw,float pitch){
  Kind selected=Accessories.get(s.effect.id());if(selected==null)return false;
  var gear=Gear.unpack((int)(s.packet.seed()>>5)&2047,0);
  int mode=(int)s.packet.seed()&31;double t=clamp(s.age(),0,10);
  String label=selected.modes.get(mode%selected.modes.size());
  boolean run=mode==3,fly=mode==5,swim=mode==6;
  var pose=new BodyMesh.Pose(new TrailPath.Stance(0,.18*sin(t),0,run?.88*sin(t*9):.08*sin(t*2),fly||swim?1.26:mode==4?.45:0,mode==4?-.14:0));
  var body=new Mesh();
  for(var face:BodyMesh.surfaces(s.skin,s.parts,pose))BodyMesh.skin(body,face,1,0xffffff,ZERO,0);
  var layers=new ArrayList<AccessoryArt>();
  for(Kind k:Kind.values())if(gear.has(k)){
   var p=new Pose();p.kind=k;p.gear=gear;p.parts=gear.bits()&k.mask;p.time=t;p.view=yaw;
   p.run=run?1:0;p.sneak=mode==4?1:0;p.fly=fly?1:0;p.swim=swim?1:0;p.step=t*9;p.attack=mode==7?.6+.4*sin(t*5):0;
   if(k==selected){
    if(mode==1)p.entry=t;if(mode==2)p.exit=t;
    if(label.equals(k.scene))p.scene=1;
    if(k.rare.contains(label))p.scene=2+k.rare.indexOf(label);
    if(p.scene>0)p.sceneAge=t%(k.duration(p.scene)*.001);
   }
   for(Mood m:Mood.values())if(label.equals(m.title)){p.mood=m;p.emotionAge=t%3;p.emotionLength=3;}
   if(k==ICON&&p.mood==null&&p.scene==0&&mode!=2&&(mode!=1||t>=2)){
    p.mood=switch(mode){case 3,5->Mood.EXCITEMENT;case 4->Mood.EMBARRASSMENT;case 6->Mood.CURIOSITY;case 7->Mood.ANGER;default->Mood.values()[Math.floorMod((int)(t/2),Mood.values().length)];};
    p.emotionAge=t%2;p.emotionLength=2;
   }
   var art=new AccessoryArt(p,Preferences.Quality.HIGH,false);art.build();art.g.previewLighting();art.head.previewLighting();art.signal.previewLighting();layers.add(art);
  }
  ctx.render((stack,out,camera)->{
   body.submit(stack,out.order(0),s.skin.body().texturePath());
   for(var art:layers){
    for(int i=0;i<2;i++){
     stack.pushPose();var joint=pose.joint(i);V v=joint.pivot();stack.translate(v.x(),v.y(),v.z());
     stack.mulPose(joint.rotation());
     if(i==1){
      stack.translate(0,.75,0);stack.scale(1,1,-1);art.g.submit(stack,out.order(5),Timeline.WHITE);art.light.submit(stack,out.order(6),Timeline.WHITE,true);
     }else{
      stack.scale(1,1,-1);art.head.submit(stack,out.order(5),Timeline.WHITE);art.signal.submit(stack,out.order(7),Timeline.WHITE);
     }
     stack.popPose();
    }
   }
  },min(ctx.width()/4.66f,ctx.height()/(selected==ICON?3.72f:3.13f))*zoom,selected==ICON?1.4f:1.17f,yaw,pitch);
  return true;
 }
}
