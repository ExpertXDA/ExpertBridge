package dev.expertbridge.appearance.client;

import dev.expertbridge.appearance.common.*;
import net.minecraft.client.*;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.*;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.player.Player;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.*;
import static dev.expertbridge.appearance.client.Geometry.*;

public final class SkinWorld {
 private static final Minecraft mc=Minecraft.getInstance();
 private static long serial,report;
 private static Object level;
 private static final Map<UUID,Actor> actors=new HashMap<>();
 private static final EquipmentSlot[] ARMOR={EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET};
 private static final int[] HELM={0},TORSO={1,2,5},LEGS={8,11},BACK={1};
 private static final boolean QA=Boolean.getBoolean("expertbridge.appearance.qa");
 private static int firstDraw,thirdDraw,armorDraw,wingsDraw;
 static void disconnect(){actors.clear();serial=0;level=null;}
 static void accept(SkinEvent e){
  if(e.serial()<=serial||mc.level==null)return;
  serial=e.serial();if(level!=mc.level){actors.clear();level=mc.level;}
  if(e.clear())actors.remove(e.owner());else {
   var prior=actors.put(e.owner(),new Actor(e));
   if(prior!=null)actors.get(e.owner()).inheritFlight(prior);
   if(e.look().on(9)&&!e.combat()&&mc.player!=null&&AppearanceOwner.mine(e.owner())){
    if(e.hand()!=-1&&(prior==null||prior.e.hand()==-1))
     mc.player.playSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_CHIME.value(),.30f,.74f+.18f*e.outfit().skin(TYPES[e.type()]).ordinal());
    else if(prior!=null&&prior.e.outfit().revision()!=e.outfit().revision())
     mc.player.playSound(net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HARP.value(),.19f,1.15f);
   }
  }
  if(QA)System.out.println("SKIN_EVENT owner="+e.owner()+" active="+actors.size()+" outfit="+e.outfit()+" hand="+e.hand()+" clear="+e.clear());
 }
 static void tick(){
  if(mc.level!=level){actors.clear();level=mc.level;}
  if(QA&&System.nanoTime()>report){
   report=System.nanoTime()+1000000000L;
   System.out.println("SKIN_DRAWS active="+actors.size()+" first="+firstDraw+" third="+thirdDraw+" armor="+armorDraw+" wings="+wingsDraw);
   firstDraw=thirdDraw=armorDraw=wingsDraw=0;
  }
 }
 static Base base(ItemStack stack){
  if(stack==null||stack.isEmpty()||stack.has(DataComponents.CUSTOM_MODEL_DATA)||stack.has(DataComponents.CUSTOM_DATA)||stack.has(DataComponents.TRIM)||stack.has(DataComponents.DYED_COLOR))return null;
  var key=BuiltInRegistries.ITEM.getKey(stack.getItem());
  if(!key.getNamespace().equals("minecraft")||!Objects.equals(stack.get(DataComponents.ITEM_MODEL),stack.getItem().components().get(DataComponents.ITEM_MODEL)))return null;
  if(stack.is(Items.SHIELD)&&stack.has(DataComponents.BASE_COLOR))return null;
  return resolve(key.getPath());
 }
 static int[] bones(Type t){return switch(t){case HELMET->HELM;case CHESTPLATE->TORSO;case ELYTRA->BACK;default->LEGS;};}
 static final class Actor {
  final SkinEvent e;
  final long received=System.nanoTime();
  final Cache[] cache=new Cache[12];
  int frameTick=-1,lastLinks;
  double glide,previousGlide;
  long flightSample;
  void inheritFlight(Actor previous){
   glide=previous.glide;previousGlide=previous.previousGlide;
   frameTick=previous.frameTick;flightSample=previous.flightSample;full=previous.full;
  }
  double flight(){
   return previousGlide+(glide-previousGlide)*clamp((System.nanoTime()-flightSample)/50000000.,0,1);
  }
  Theme full;
  record Cache(long stamp,Base base,int bone,SkinArt art){}
  Actor(SkinEvent e){this.e=e;}
  boolean allowed(Type t){return e.outfit().skin(t)!=null&&e.look().on(t.hand()?3:t.armor()?2:4)&&!(e.combat()&&e.look().on(10));}
  double age(){return (System.nanoTime()-received)*1e-9;}
  double time(){return (e.clock()%86400000)*.001+age();}
  double inspecting(Base b,int hand){
   if(e.type()!=b.type().ordinal()||e.hand()!=hand)return -1;
   double s=e.elapsed()*.001+age();return s<e.outfit().skin(b.type()).duration?s:-1;
  }
  void tick(Player p){
   if(frameTick==p.tickCount)return;
   if(frameTick<0)glide=p.isFallFlying()?1:0;
   previousGlide=frameTick<0?glide:flight();flightSample=System.nanoTime();
   glide+=.26*((p.isFallFlying()?1:0)-glide);frameTick=p.tickCount;
   full=e.look().on(2)&&e.look().on(6)&&!e.combat()?e.outfit().fullArmor():null;
   if(full!=null)for(int j=0;j<4;j++){
    Base base=base(p.getItemBySlot(ARMOR[j]));
    if(base==null||base.type()!=TYPES[12+j]){full=null;break;}
   }
  }
  int pairs(Player player,Theme theme,double time){
   if(!e.look().on(7)||e.combat())return 0;
   var id=e.owner();int matches=0;
   for(int i=0;i<theme.partners.size();i++){
    String partner=theme.partners.get(i);
    if(partner.startsWith("accessory.")){
     var gear=AccessoryWorld.actors.get(id);
     if(gear!=null&&!gear.event.clear()&&gear.event.gear().has(Accessories.get(partner)))matches|=1<<i;
    }else if(partner.equals(AuraWorld.type(id)))matches|=1<<i;
    else if(partner.startsWith("trail.")){var t=TrailWorld.tracks.get(id);if(t!=null&&partner.equals(t.event.type()))matches|=1<<i;}
    else if(partner.startsWith("familiar.")){for(var pet:FamiliarWorld.pets.values())if(pet.visible&&pet.event.owner().equals(id)&&partner.equals(pet.event.type())){matches|=1<<i;break;}}
    else if(partner.startsWith("hologram."))for(var node:HoloWorld.nodes.values())if(!node.ghost&&node.e.state()==HoloEvent.State.SHOW&&player.distanceToSqr(node.e.x(),node.e.y(),node.e.z())<64&&node.e.owner().equals(id)&&node.e.kind().id().equals(partner)){matches|=1<<i;break;}
   }
   return matches;
  }
  SkinArt art(Player player,Base b,int bone,int hand,boolean first){
   tick(player);
   var t=b.type();var theme=e.outfit().skin(t);var q=e.look().quality();
   double distance=mc.gameRenderer.getMainCamera().position().distanceToSqr(player.position());
   if(distance>225||actors.size()>24&&distance>64)q=Preferences.Quality.LOW;
   else if(distance>64&&q==Preferences.Quality.HIGH)q=Preferences.Quality.MEDIUM;
   int slot=bone<0?hand+(first?2:0):switch(t){case HELMET->4;case CHESTPLATE->bone==1?5:bone==2?6:7;case LEGGINGS->bone==8?8:9;case BOOTS->bone==8?10:11;default->5;};
   long stamp=System.nanoTime()/(1000000000L/q.count(10,30,75));
   var c=cache[slot];if(c!=null&&c.stamp==stamp&&c.base.equals(b)&&c.bone==bone)return c.art;
   double s=time(),phase=s%(theme==Theme.SERAPH_SHARDS?15:20);
   double wave=full==theme?smooth(0,1.15,phase)*(1-smooth(2,3.8,phase)):0;
   double use=t==Type.ELYTRA?flight():player.isUsingItem()&&player.getUsedItemHand().ordinal()==hand?min(1,player.getTicksUsingItem()/15.):0;
   var ammo=t==Type.CROSSBOW?(hand==0?player.getMainHandItem():player.getOffhandItem()).get(DataComponents.CHARGED_PROJECTILES):null;
   if(ammo!=null&&!ammo.isEmpty())use=1;
   double strike=player.swinging&&player.swingingArm.ordinal()==hand?player.getAttackAnim(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false)):0;
   int links=q==Preferences.Quality.LOW||bone>1?0:pairs(player,theme,s);
   double rhythm=s;
   if(links!=0){
    var acc=AccessoryWorld.actors.get(e.owner());
    if(acc!=null&&(links&1)!=0)rhythm=acc.event.age()*.001+(System.nanoTime()-acc.received)*1e-9+floorMod(acc.event.seed(),5000)*.001;
    if((theme==Theme.IMPOSSIBLE_GEOMETRY||theme==Theme.SERAPH_SHARDS)&&(links&4)!=0&&AuraWorld.phase(e.owner(),System.nanoTime())>0)rhythm=-s;
    for(var node:HoloWorld.nodes.values())if(!node.ghost&&node.e.owner().equals(e.owner())&&theme.partners.contains(node.e.kind().id())&&player.distanceToSqr(node.e.x(),node.e.y(),node.e.z())<64){rhythm=node.time(System.nanoTime());break;}
   }
   var art=new SkinArt(theme,t,b.material(),e.outfit().dye(t),q,rhythm,use,strike,hand<0?-1:inspecting(b,hand),wave,e.combat()?0:e.look().intensity()*.01, links==0?0:.5+.5*cos(rhythm*2.5));
   art.loaded=ammo!=null&&!ammo.isEmpty();
   art.dive=t==Type.ELYTRA?use*smooth(22,76,player.getXRot()):0;
   art.links=links;art.trails=e.look().on(8);art.view=toRadians(player.yBodyRot-mc.gameRenderer.getMainCamera().yRot());
   if(QA&&links!=0&&bone==1&&lastLinks!=links){System.out.println("SKIN_LINK "+theme+" "+links);lastLinks=links;}
   if(bone<0)art.held();else art.worn(bone);
   cache[slot]=new Cache(stamp,b,bone,art);return art;
  }
 }
 private static Player player(AvatarRenderState state){
  return mc.level!=null&&!state.isInvisible&&!state.isSpectator&&mc.level.getEntity(state.id) instanceof Player p?p:null;
 }
 static double reaction(UUID id,Theme k){
  var a=actors.get(id);if(a==null||!a.e.look().on(7)||a.e.combat()||a.e.type()<0||a.e.outfit().skin(TYPES[a.e.type()])!=k)return -1;
  double t=a.e.elapsed()*.001+a.age();return t<k.duration?t:-1;
 }
 static Actor actor(Player p){
  if(p==null||p.isInvisible()||p.isSpectator()||p.isDeadOrDying()||p.level()!=mc.level)return null;
  return AppearanceOwner.actor(actors,p);
 }
 static void submit(SkinArt art,PoseStack stack,SubmitNodeCollector out,int light,boolean foil){
  art.g.submit(stack,out.order(4),Timeline.WHITE,false,light);
  if(foil)art.g.glint(stack,out.order(5));
  art.light.submit(stack,out.order(6),Timeline.WHITE,true);
 }
 public static boolean third(AvatarRenderState state,ItemStack held,HumanoidArm arm,PoseStack stack,SubmitNodeCollector out,int light){
  return hand(player(state),held,arm==HumanoidArm.LEFT,false,stack,out,light);
 }
 public static boolean hand(Player p,ItemStack held,boolean left,boolean first,PoseStack stack,SubmitNodeCollector out,int light){
  if(!AppearanceClient.active())return false;
  var a=actor(p);if(a==null)return false;
  var b=base(held);if(b==null||!b.type().hand()||!a.allowed(b.type()))return false;
  int hand=left==(p.getMainArm()==HumanoidArm.LEFT)?0:1;
  if(!ItemStack.isSameItemSameComponents(held,hand==0?p.getMainHandItem():p.getOffhandItem()))return false;
  if(b.type()==Type.FISHING_ROD&&p.fishing!=null)return false;
  if(b.type()==Type.CROSSBOW){
   var ammo=held.get(DataComponents.CHARGED_PROJECTILES);
   if(ammo!=null&&(ammo.getItems().size()>1||!ammo.isEmpty()&&!ammo.contains(Items.ARROW)))return false;
  }
  var art=a.art(p,b,-1,hand,first);
  double s=left?-1:1;
  stack.pushPose();
  if(first){
   if(QA)firstDraw++;
   double show=art.show;
   boolean wide=b.type()==Type.SHIELD||b.type()==Type.BOW;
   stack.translate(-s*(.067+.185*show),.104+(wide?.106:0)+.138*show,-.16-.11*show);
   stack.mulPose(Axis.YP.rotation((float)(s*(.33+.27*show))));
   stack.mulPose(Axis.ZP.rotation((float)(s*(-.26+.26*show))));
   stack.scale(.67f,.67f,.67f);
  }else{
   if(QA)thirdDraw++;
   if(b.type()==Type.SHIELD){
    stack.translate(0,.17,.04);stack.mulPose(Axis.XP.rotationDegrees(-90));
   }
   stack.mulPose(Axis.YP.rotation((float)(s*(b.type()==Type.SHIELD?.31:1.28))));
   stack.mulPose(Axis.ZP.rotation((float)(s*(b.type()==Type.SHIELD?0:.18))));
  }
  if(left)stack.scale(-1,1,1);
  submit(art,stack,out,light,held.hasFoil());stack.popPose();return true;
 }
 public static boolean wings(AvatarRenderState state,PlayerModel model,PoseStack stack,SubmitNodeCollector out,int light){
  var p=player(state);if(p==null||!p.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA))return false;
  return armor(state,model,p.getItemBySlot(EquipmentSlot.CHEST),EquipmentSlot.CHEST,stack,out,light);
 }
 public static boolean armor(AvatarRenderState state,PlayerModel model,ItemStack stackItem,EquipmentSlot slot,PoseStack stack,SubmitNodeCollector out,int light){
  if(!AppearanceClient.active())return false;
  var p=player(state);var a=actor(p);if(a==null)return false;
  var b=base(stackItem);if(b==null||b.type().hand()||!a.allowed(b.type()))return false;
  var t=b.type();
  if(t==Type.ELYTRA?slot!=EquipmentSlot.CHEST:slot!=ARMOR[t.ordinal()-12])return false;
  if(!ItemStack.isSameItemSameComponents(stackItem,p.getItemBySlot(slot)))return false;
  if(QA){if(t==Type.ELYTRA)wingsDraw++;else armorDraw++;}
  for(int bone:bones(t)){
   ModelPart joint=switch(bone){case 0->model.head;case 1->model.body;case 2->model.rightArm;case 5->model.leftArm;case 8->model.rightLeg;default->model.leftLeg;};
   stack.pushPose();joint.translateAndRotate(stack);stack.scale(1,-1,1);
   submit(a.art(p,b,bone,-1,false),stack,out,light,stackItem.hasFoil());stack.popPose();
  }
  return true;
 }
 static boolean wardrobe(Scene scene,dev.expertbridge.client.ClientSceneExtensions.Preview ctx,float zoom,float yaw,float pitch){
  var theme=theme(scene.effect.id());if(theme==null)return false;
  long seed=scene.packet.seed();int id=(int)(seed>>>51)&31,mat=(int)(seed>>>56)&15;
  if(id>=TYPES.length||mat>=Material.values().length)return false;
  var t=TYPES[id];var material=Material.values()[mat];var outfit=Outfit.preview(seed);
  double time=clamp(scene.age(),0,10);int mode=(int)(seed>>>60)%t.modes().size();
  double progress=time%3/3,strike=mode==2?progress:0,use=t==Type.ELYTRA?mode==1?.86:mode==2?1:0:mode==2?sin(PI*progress):0;
  if(t.hand()){
   var art=new SkinArt(theme,t,material,outfit.dye(t),Preferences.Quality.HIGH,time,use,strike,mode==1?time:-1,0,1,mode==5?1:0);
   if(mode==5)art.links=1;art.held();art.g.previewLighting();
   ctx.render((stack,out,camera)->{
    stack.pushPose();stack.translate(0,t==Type.SHIELD||t==Type.BOW?.84:.49,0);
    stack.mulPose(Axis.ZP.rotation((float)(-.26-.95*sin(PI*strike)+.075*sin(time*1.5))));
    double f=mode==3?smooth(0,1.3,time):mode==4?1-smooth(.4,1.8,time):1;
    stack.scale((float)f,(float)f,(float)f);
    submit(art,stack,out,15728880,false);stack.popPose();
   },min(ctx.width()/2.51f,ctx.height()/1.78f)*zoom,.83f,yaw,pitch);
   return true;
  }
  var pose=new BodyMesh.Pose(new TrailPath.Stance(0,.12*sin(time),0,.05*sin(time*3),0,0));
  var skin=new Mesh();
  for(var f:BodyMesh.surfaces(scene.skin,scene.parts,pose))BodyMesh.skin(skin,f,1,0xffffff,ZERO,0);
  Map<Integer,List<SkinArt>> pieces=new HashMap<>();
  for(var part:TYPES){
   if(t.armor()&&mode<=2&&part!=t)continue;
   var k=outfit.skin(part);if(k==null||part.hand()||part==Type.CHESTPLATE&&t==Type.ELYTRA||part==Type.ELYTRA&&t!=Type.ELYTRA)continue;
   for(int bone:bones(part)){
    var a=new SkinArt(k,part,material.valid(part)?material:Material.IRON,outfit.dye(part),Preferences.Quality.HIGH,time,use,0,-1,outfit.fullArmor()==k&&t!=Type.ELYTRA&&mode>=3?.5+.5*sin(time*2.7):0,1,mode==4?1:0);
    a.dive=t==Type.ELYTRA&&mode==2?1:0;
    if(mode==(t==Type.ELYTRA?3:4))a.links=1;a.worn(bone);a.g.previewLighting();
    if(part==t&&part.armor()&&(mode==1||mode==2)){
     double fade=mode==1?smooth(0,1.4,time):1-smooth(.3,1.7,time);
     a.g.fade(fade);a.light.fade(fade);
    }
    pieces.computeIfAbsent(bone,x->new ArrayList<>()).add(a);
   }
  }
  ctx.render((stack,out,camera)->{
   skin.submit(stack,out.order(0),scene.skin.body().texturePath());
   pieces.forEach((bone,list)->{
    var joint=pose.joint(bone);V v=joint.pivot();stack.pushPose();stack.translate(v.x(),v.y(),v.z());stack.mulPose(joint.rotation());
    if(bone==1)stack.translate(0,.75,0);stack.scale(1,1,-1);
    for(var mesh:list)submit(mesh,stack,out,15728880,false);stack.popPose();
   });
  },min(ctx.width()/(t==Type.ELYTRA?4.1f:2.41f),ctx.height()/2.52f)*zoom,1.07f,yaw+(t==Type.ELYTRA?0:(float)PI),pitch);
  return true;
 }
}
