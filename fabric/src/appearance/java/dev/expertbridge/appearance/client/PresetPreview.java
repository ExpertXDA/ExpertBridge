package dev.expertbridge.appearance.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.expertbridge.api.UiDocument;
import dev.expertbridge.client.ClientSceneExtensions;
import dev.expertbridge.appearance.common.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.world.entity.player.PlayerModelPart;
import net.minecraft.world.entity.player.PlayerSkin;
import java.util.*;
import static java.lang.Math.*;
import static dev.expertbridge.appearance.client.Geometry.*;
import static dev.expertbridge.appearance.common.EquipmentSkins.*;

/** One local rig and one Bridge PIP. No fake entities, world events or changes to the player's stacks. */
final class PresetPreview {
 private static final int LIGHT=15728880;
 private static final Preferences.Quality QUALITY=Preferences.Quality.HIGH;
 private static final PlayerModelPart[] PARTS=PlayerModelPart.values();
 private static final UUID LOCAL=new UUID(0,1);
 private static final Mesh SHADOW=shadow();
 private static Mesh shadow(){
  // Keep the contact shadow at the rig's feet for every zoom and camera angle.
  var mesh=new Mesh();
  for(int slice=0;slice<20;slice++){
   double a=PI*.1*slice,b=a+PI*.1;
   var edge=v(.78*cos(a),-.014,.62*sin(a));
   var next=v(.78*cos(b),-.014,.62*sin(b));
   var center=v(0,-.014,0);
   mesh.quadColors(center,next,edge,center,new float[8],
     new int[]{0xad0c1424,0x000c1424,0x000c1424,0xad0c1424});
  }
  return mesh;
 }
 private static final class Cache {
  final UUID window;
  String key;
  PresetView model;
  long sampled=-1,turned;
  double startYaw,targetYaw;
  Frame frame;
  Cache(UUID window){this.window=window;}
  double yaw(long now){return startYaw+(targetYaw-startYaw)*smooth(0,.27,(now-turned)*1e-9);}
  void choose(String next,long now,boolean reduced){
   if(next.equals(key))return;
   var value=PresetView.decode(next);
   double target=PI+.33+value.angle()*PI*.25;
   startYaw=model==null||reduced?target:yaw(now);
   targetYaw=startYaw+IEEEremainder(target-startYaw,PI*2);
   turned=now;sampled=-1;key=next;model=value;
  }
 }
 private static Cache cache;
 static void clear(){cache=null;}
 static boolean render(ClientSceneExtensions.Preview ctx){
  if(!ctx.node().startsWith(PresetView.KEY))return false;
  var player=Minecraft.getInstance().player;
  if(player==null)return true;
  if(cache==null||!cache.window.equals(ctx.window()))cache=new Cache(ctx.window());
  long now=System.nanoTime();
  boolean reduced=ctx.style().reducedMotion();
  try{cache.choose(ctx.node(),now,reduced);}catch(IllegalArgumentException ex){return true;}
  var model=cache.model;
  double yaw=cache.yaw(now);
  var skin=player.getSkin();
  int parts=0;
  for(var part:PARTS)if(player.isModelPartShown(part))parts|=part.getMask();
  long tick=reduced?0:now/25_000_000L;
  if(cache.frame==null||cache.sampled!=tick||!skin.equals(cache.frame.skin)||cache.frame.parts!=parts){
   cache.sampled=tick;
   cache.frame=new Frame(model,skin,parts,3.8+tick*.025,yaw);
  }
  var frame=cache.frame;
  boolean high=model.gear().has(Accessories.Kind.ICON);
  float span=high?3.5f:model.aura()!=null||model.trail()!=null||model.gear().bits()!=0?3.11f:2.66f;
  float pivot=high?1.36f:model.trail()!=null?1.05f:1.13f;
  ctx.render((stack,out,camera)->frame.draw(stack,out),min(ctx.width()/4.9f,ctx.height()/span),pivot,(float)yaw,model.trail()!=null?-.26f:-.13f);
  return true;
 }
 private record Piece(int bone,SkinArt art){}
 private static final class Frame {
  final PlayerSkin skin;
  final int parts;
  final BodyMesh.Pose pose;
  final Mesh body=new Mesh();
  final List<Piece> armor=new ArrayList<>();
  final List<AccessoryArt> ornaments=new ArrayList<>();
  final FamiliarArt.Frame pet;
  final AuraArt.Frame aura;
  final TrailArt trail;
  final SkinArt hand;
  final V perch;
  Frame(PresetView v,PlayerSkin skin,int parts,double t,double yaw){
   this.skin=skin;this.parts=parts;
   var outfit=v.outfit();
   boolean walk=v.trail()!=null;
   double stride=walk?.31*sin(t*5.2):.056*sin(t*2.7);
   pose=new BodyMesh.Pose(new TrailPath.Stance(0,.09*sin(t),.036*sin(t*1.6),stride,0,0));
   for(var face:BodyMesh.surfaces(skin,parts,pose))BodyMesh.skin(body,face,1,0xffffff,ZERO,0);
   for(Type type:TYPES){
    if(type.hand()||outfit.skin(type)==null||type==Type.CHESTPLATE&&v.wings()||type==Type.ELYTRA&&!v.wings())continue;
    for(int bone:SkinWorld.bones(type)){
     var art=piece(v,type,t);art.worn(bone);art.g.previewLighting();armor.add(new Piece(bone,art));
    }
   }
   hand=v.hand()==null?null:piece(v,v.hand(),t);
   if(hand!=null){hand.held();hand.g.previewLighting();}
   for(var kind:Accessories.Kind.values())if(v.gear().has(kind)){
    var p=new AccessoryArt.Pose();
    p.kind=kind;p.gear=v.gear();p.parts=p.gear.bits()&kind.mask;p.time=t;p.view=yaw;
    p.step=t*5.2;p.run=walk?.4:0;
    p.helmet=outfit.skin(Type.HELMET)!=null?.095:0;
    p.armor=v.wings()?.22:outfit.skin(Type.CHESTPLATE)!=null?.091:0;
    if(kind==Accessories.Kind.ICON){p.mood=Accessories.Mood.JOY;p.emotionLength=4;p.emotionAge=2;}
    var art=new AccessoryArt(p,QUALITY,false);art.build();
    art.g.previewLighting();art.head.previewLighting();art.signal.previewLighting();ornaments.add(art);
   }
   var motion=new AuraArt.Motion();
   aura=v.aura()==null?null:new AuraArt(v.aura(),41,t,-1,0,"",-1,motion,Auras.Look.DEFAULT,QUALITY,false,false).sample();
   var petDef=v.pet();
   boolean grounded=petDef!=null&&petDef.motion()==Familiars.Motion.GROUND;
   perch=v(.91,grounded?.18:1.02+.06*sin(t*2),.34);
   pet=petDef==null?null:FamiliarArt.sample(new FamiliarArt.Pose(petDef,"idle",t,t,53,0,0,0,.62,1,!grounded,false,false));
   trail=walk?trail(v,skin,motion,t):null;
  }
  private static SkinArt piece(PresetView v,Type type,double t){
   var outfit=v.outfit();
   var theme=outfit.skin(type);
   double wave=!v.wings()&&theme==outfit.fullArmor()&&type.armor()?.35+.35*sin(t*2.7):0;
   return new SkinArt(theme,type,Material.DIAMOND.valid(type)?Material.DIAMOND:Material.FIXED,
      outfit.dye(type),QUALITY,t,type==Type.ELYTRA?.33:0,0,-1,wave,1,0);
  }
  private static TrailArt trail(PresetView v,PlayerSkin skin,AuraArt.Motion motion,double t){
   var path=new TrailPath(v.trail());
   var event=new TrailEvent(LOCAL,LOCAL,v.trail().id(),41,1,0,-1,false,TrailEvent.State.PREVIEW,Trails.Look.DEFAULT,
      v.aura()==null?"":v.aura().id(),v.pet()==null?"":v.pet().id(),Trails.Mode.WALK);
   // A moving strip of local floor gives the real trail its recent path without moving the camera.
   for(long i=(long)floor(t*20)-60;i<=floor(t*20);i++){
    double at=i*.05,d=t-at;
    V pos=v(-1.76*(1-cos(d*.61)),0,-1.47*sin(d*.72));
    path.step(null,at,pos,new TrailPath.Stance(d*.61,d*.61,0,.31*sin(at*5.2),0,0),false,false,false);
   }
   var art=new TrailArt(event,path,skin,ZERO,t,-1,-1,.45,QUALITY,false);
   art.sample(motion,1,motion.planet);return art;
  }
  private void joint(PoseStack stack,int index){
   var joint=pose.joint(index);var p=joint.pivot();
   stack.pushPose();stack.translate(p.x(),p.y(),p.z());stack.mulPose(joint.rotation());
   if(index==1)stack.translate(0,.75,0);
   stack.scale(1,1,-1);
  }
  void draw(PoseStack stack,SubmitNodeCollector out){
   SHADOW.submit(stack,out.order(0),Timeline.WHITE);
   body.submit(stack,out.order(0),skin.body().texturePath());
   for(var piece:armor){
    joint(stack,piece.bone());SkinWorld.submit(piece.art(),stack,out,LIGHT,false);stack.popPose();
   }
   if(hand!=null){
    joint(stack,4);stack.translate(-.055,-.095,-.08);
    stack.mulPose(Axis.ZP.rotation(.54f));stack.mulPose(Axis.XP.rotation(-.53f));
    SkinWorld.submit(hand,stack,out,LIGHT,false);stack.popPose();
   }
   for(var art:ornaments){
    joint(stack,1);art.g.submit(stack,out.order(5),Timeline.WHITE);art.light.submit(stack,out.order(6),Timeline.WHITE,true);stack.popPose();
    joint(stack,0);art.head.submit(stack,out.order(5),Timeline.WHITE);art.signal.submit(stack,out.order(7),Timeline.WHITE);stack.popPose();
   }
   if(trail!=null)trail.submit(stack,out);
   if(aura!=null)aura.submit(stack,out);
   if(pet!=null){
    stack.pushPose();stack.translate(perch.x(),perch.y(),perch.z());pet.submit(stack,out,LIGHT);stack.popPose();
   }
  }
 }

 private static final int TEXT=0xffeff6ff,MUTED=0xffa0b1c7,ICE=0xff79e6fa,MINT=0xff80ebc1,GOLD=0xffffd78c;
 private static void box(GuiGraphics g,int x,int y,int w,int h,int color){g.fill(x,y,x+w,y+h,color);}
 private static void center(GuiGraphics g,Font f,String label,int x,int y,int color){
  g.drawString(f,label,x-f.width(label)/2,y-4,color,false);
 }
 static boolean surface(GuiGraphics g,Map<String,UiDocument.Node> nodes,int x,int y,Font font){
  if(!nodes.containsKey("preset-title")){cache=null;return false;}
  box(g,x+345,y-1,313,303,0xff1d2534);
  g.fillGradient(x+352,y+24,x+652,y+173,0xff101827,0xff304362);
  for(int j=0;j<21;j++)box(g,x+359+j*83%285,y+32+j*31%102,1,1,0x8094d6ff);
  if(nodes.containsKey("preset-warning"))box(g,x+352,y+208,300,51,0xff40333a);
  return true;
 }
 static boolean paint(GuiGraphics g,UiDocument.Node n,String key,int x,int y,int w,int h,boolean sel,float hover,boolean focus,Font font){
  if(!key.startsWith("preset-")||n.kind()!=UiDocument.Kind.BUTTON)return false;
  boolean active=n.enabled();int mid=y+h/2;
  String s=n.text();
  if(key.startsWith("preset-slot-")){
   boolean locked=s.endsWith("×"),saved=s.endsWith("✓");
   if(locked||saved)s=s.substring(0,s.length()-3);
   int fill=sel?0xff23435b:0xff000000|mix(locked?0x1b2230:0x222b3b,0x35435b,hover);
   box(g,x,y,w,h,fill);if(sel)box(g,x,y,2,h,ICE);
   box(g,x+7,y+6,25,h-12,0xff141e2e);
   center(g,font,key.substring(12),x+19,mid,sel?ICE:MUTED);
   g.drawString(font,font.plainSubstrByWidth(s,w-64),x+41,mid-4,locked?MUTED:sel?ICE:saved?TEXT:MUTED,false);
   if(locked){
    int left=x+w-18;
    box(g,left+1,mid-6,7,6,MUTED);box(g,left+3,mid-4,3,4,fill);
    box(g,left,mid-1,9,7,MUTED);box(g,left+4,mid+1,1,3,fill);
   }else if(saved)center(g,font,"✓",x+w-15,mid,MINT);
  }else{
   boolean primary=key.equals("preset-apply")||key.equals("preset-confirm")||key.equals("preset-save")&&s.startsWith("Сохранить");
   boolean danger=s.equals("Удалить");
   int base=primary?(danger?0xfc9b95:0x62d5bb):0x2b374b;
   int fill=0xff000000|mix(base,primary?(danger?0xffc7c1:0x87f1d4):0x405977,hover);
   box(g,x,y,w,h,active?fill:0xff222c3c);
   center(g,font,s,x+w/2,mid,!active?0xff90a0b8:primary?0xff0c2731:danger?0xffffa69f:TEXT);
  }
  if(focus){
   box(g,x,y,w,1,GOLD);box(g,x,y+h-1,w,1,GOLD);box(g,x,y,1,h,GOLD);box(g,x+w-1,y,1,h,GOLD);
  }
  return true;
 }
}
