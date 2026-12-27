package dev.expertbridge.appearance.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.expertbridge.appearance.client.mixin.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import static dev.expertbridge.appearance.client.Geometry.*;

/** Native slot-specific baked cuboids; no separated pauldron/forearm plates.
 * Equipment texture layer and UVs come from the client's registered vanilla/Bridge asset manager. */
final class EquipmentSnapshot {
 record Face(int bone,V[] vertices,float[] uv,Identifier texture,int rgb){}
 private final AvatarRenderState state;
 private final List<Face> faces;
 int heldMask(){return (state.rightHandItemState.isEmpty()?0:1)|(state.leftHandItemState.isEmpty()?0:2);}
 static V grip(BodyMesh.Pose pose,int side,boolean slim){
  // Vanilla 1.21.11 PlayerModel.translateToHand and ItemInHandLayer, after the
  // model-to-world X half-turn. The wrist already accounts for 8/16 down
  // and 1/16 lateral; apply the remaining offset in wrist space.
  return pose.transform(side==0?4:7,v(slim?(side==0?.03125:-.03125):0,-.125,.125));
 }
 EquipmentSnapshot(AvatarRenderState source){state=source;faces=capture(source);}
 private static List<Face> capture(AvatarRenderState state){
  var out=new ArrayList<Face>();
  var renderer=EquipmentAccessor.appearance$renderer();if(renderer==null)return List.of();
  var assets=((EquipmentAssetsAccessor)renderer).cosmetics$assets();
  var models=Minecraft.getInstance().getEntityModels();
  var catalog=state.skin.model()==PlayerModelType.SLIM?ModelLayers.PLAYER_SLIM_ARMOR:ModelLayers.PLAYER_ARMOR;
  for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET)){
   ItemStack item=switch(slot){case HEAD->state.headEquipment;case CHEST->state.chestEquipment;case LEGS->state.legsEquipment;case FEET->state.feetEquipment;default->ItemStack.EMPTY;};
   var eq=item.get(DataComponents.EQUIPPABLE);if(item.isEmpty()||eq==null||eq.assetId().isEmpty()||eq.slot()!=slot)continue;
   var type=slot==EquipmentSlot.LEGS?EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS:EquipmentClientInfo.LayerType.HUMANOID;
   var info=assets.get(eq.assetId().get());
   var model=new HumanoidModel<>(models.bakeLayer(catalog.get(slot)));
   for(var layer:info.getLayers(type)){
    Identifier texture=layer.usePlayerTexture()?state.skin.body().texturePath():layer.getTextureLocation(type);
    int rgb=0xffffff;var dyed=item.get(DataComponents.DYED_COLOR);
    if(dyed!=null&&layer.dyeable().isPresent())rgb=dyed.rgb();
    if(slot==EquipmentSlot.HEAD){part(out,model.head,0,0,texture,rgb);part(out,model.hat,0,0,texture,rgb);}
    if(slot==EquipmentSlot.CHEST){part(out,model.body,1,12,texture,rgb);part(out,model.rightArm,2,0,texture,rgb);part(out,model.leftArm,5,0,texture,rgb);}
    if(slot==EquipmentSlot.LEGS){part(out,model.body,1,12,texture,rgb);part(out,model.rightLeg,8,0,texture,rgb);part(out,model.leftLeg,11,0,texture,rgb);}
    if(slot==EquipmentSlot.FEET){part(out,model.rightLeg,8,0,texture,rgb);part(out,model.leftLeg,11,0,texture,rgb);}
   }
  }return List.copyOf(out);
 }
 private static void part(List<Face> out,ModelPart part,int bone,float offset,Identifier texture,int rgb){
  part.visit(new PoseStack(),(ignored,path,index,cube)->{
   if(!path.isEmpty())return;
   for(var poly:cube.polygons){
    V[] p=new V[4];float[] uv=new float[8];var verts=poly.vertices();if(verts.length!=4)continue;
    for(int i=0;i<4;i++){var z=verts[i];p[i]=v(z.x()/16,(offset-z.y())/16,-z.z()/16);uv[i*2]=z.u();uv[i*2+1]=z.v();}
    out.add(new Face(bone,p,uv,texture,rgb));
   }
  });
 }
 private record ArmorShard(Face face,BodyMesh.Poly polygon){}
 // Each snapshot only owns fragments of the equipment it captured. A volume belongs to exactly one limb.
 private final Map<BodyMesh.Volume,List<ArmorShard>> pieces=new IdentityHashMap<>();
 private static final BodyMesh.Pose REST=new BodyMesh.Pose(0,0,0,0);
 private List<ArmorShard> clipArmor(BodyMesh.Volume volume){
  V c=volume.center(),h=volume.half();
  var result=new ArrayList<ArmorShard>();
  for(Face face:faces){
   if(BodyMesh.region(face.bone())!=volume.region())continue;
   List<BodyMesh.UVertex> poly=new ArrayList<>(4);
   for(int j=0;j<4;j++)poly.add(new BodyMesh.UVertex(REST.transform(face.bone(),face.vertices()[j]),face.uv()[j*2],face.uv()[j*2+1]));
   V n=poly.get(1).p().sub(poly.get(0).p()).cross(poly.get(2).p().sub(poly.get(0).p())).norm();
   for(int ax=0;ax<3&&poly.size()>=3;ax++){
    double mid=ax==0?c.x():ax==1?c.y():c.z(),half=ax==0?h.x():ax==1?h.y():h.z();
    if(Math.abs(ax==0?n.x():ax==1?n.y():n.z())>.9)half+=.085;
    poly=BodyMesh.clip(BodyMesh.clip(poly,ax,mid-half,true),ax,mid+half,false);
   }
   if(poly.size()>=3)result.add(new ArmorShard(face,new BodyMesh.Poly(List.copyOf(poly))));
  }
  return List.copyOf(result);
 }
 void submit(PoseStack stack,SubmitNodeCollector collector,String effect,double time,double clearance,Timeline.Frame frame,int bodyLight,boolean clipPool){
  double start=.65,end=1.44,vanish=2.36;
  switch(effect){
   case "death.void_consumption"->{start=2.5;end=3.45;vanish=3.88;}
   case "death.crystallization"->{start=.35;end=1.8;vanish=2.72;}
   case "death.lunar_ascension"->{start=1.80;end=2.75;vanish=3.14;}
   case "death.reality_error"->{start=.48;end=1.4;vanish=2.75;}
  }
  double conversion=smooth(start,end,time),opacity=1-smooth(end,vanish,time);if(effect.startsWith("join.")){conversion=0;opacity=ArrivalTimeline.materialization(effect,time);}
  String texture=switch(effect){case "death.void_consumption"->"void";case "death.crystallization"->"crystal";case "death.lunar_ascension"->"soul";case "death.reality_error"->"white";default->"cosmic";};
  int tint=switch(effect){case "death.void_consumption"->0x9a82bb;case "death.crystallization"->0xb9acf0;case "death.lunar_ascension"->0xd2e7ff;case "death.reality_error"->0x65dfff;default->0xb3c8ff;};
  var nativeLayers=new HashMap<Identifier,Mesh>();var changed=new Mesh();var highlights=new Mesh();highlights.compact=frame.geometry().compact;
  boolean fragmented=!frame.fragments().isEmpty();
  boolean stars=effect.equals("death.star_disintegration");
  if(stars)opacity=1-Timeline.starBreak(time);
  Mesh detached=stars&&fragmented?new Mesh():null;
  if(fragmented){
   boolean original=effect.equals("death.reality_error")||effect.equals("join.sands_of_time");
   for(var f:frame.fragments()){
    if(f.alpha()<=.001||f.scale()<=.001)continue;
    for(var shard:pieces.computeIfAbsent(f.piece(),this::clipArmor)){
     var mesh=original?nativeLayers.computeIfAbsent(shard.face.texture(),k->new Mesh()):detached!=null?detached:changed;
     BodyMesh.drawPoly(mesh,shard.polygon,f.piece().center(),f.offset(),f.rotation(),f.scale(),original?shard.face.rgb():tint,f.alpha(),0);
    }
   }
  }
  // Keep the outgoing strips during the crossfade to detached pieces.
  boolean coated=effect.equals("join.void_awakening")&&time>1.12&&opacity<1;
  if((!fragmented||frame.scan()!=null||stars)&&(opacity>.001||coated)){
   BodyMesh.Pose pose=frame.bodyPose();
   for(Face face:faces){
    V[] points=new V[4];for(int j=0;j<4;j++)points[j]=pose.transform(face.bone(),face.vertices()[j]);
    if(frame.scan()!=null){
     var panel=new BodyMesh.Surface(points,face.uv(),ZERO,face.bone(),0);
     frame.scan().render(List.of(panel),nativeLayers.computeIfAbsent(face.texture(),k->new Mesh()),highlights,face.rgb(),true);
     continue;
    }
    if(effect.equals("join.sands_of_time")){
     ArrivalTimeline.deposit(nativeLayers.computeIfAbsent(face.texture(),k->new Mesh()),highlights,points,face.uv(),face.rgb(),time);
     continue;
    }
    if(effect.startsWith("join.")){
     var poly=new ArrayList<BodyMesh.UVertex>();for(int j=0;j<4;j++)poly.add(new BodyMesh.UVertex(points[j],face.uv()[j*2],face.uv()[j*2+1]));
     if((effect.equals("join.falling_star")||effect.equals("join.blossom"))&&opacity<1){
        int[] cols=new int[4];double h=ArrivalArt.revealHeight(opacity);
        for(int i=0;i<4;i++){
         double y=ArrivalCinematics.frontY(points[i].y(),effect.equals("join.blossom"));
         cols[i]=color(face.rgb(),smooth(y-.22,y+.23,h));
        }
        nativeLayers.computeIfAbsent(face.texture(),k->new Mesh()).quadColors(points[0],points[1],points[2],points[3],face.uv(),cols);
       }else{
        if(coated){
         // Native alpha is essential here. Painting the baked cuboids white
         // would seal the visor and connect the two sides of the chestplate.
         var immersed=BodyMesh.clip(poly,1,.019,true);
         var wet=opacity>0?CinematicArt.drainClip(immersed,opacity,false):immersed;
         if(wet.size()>=3){
          V n=points[1].sub(points[0]).cross(points[2].sub(points[0])).norm();
          CinematicArt.coatArmor(nativeLayers.computeIfAbsent(face.texture(),k->new Mesh()),wet,n,time,opacity,frame.geometry().compact);
         }
        }
        var revealed=opacity>=1?poly:effect.equals("join.void_awakening")?CinematicArt.drainClip(poly,opacity,true):BodyMesh.clip(poly,1,ArrivalArt.revealHeight(opacity),false);
        BodyMesh.drawPoly(nativeLayers.computeIfAbsent(face.texture(),k->new Mesh()),new BodyMesh.Poly(revealed),ZERO,ZERO,ZERO,1,face.rgb(),1,0);
       }
    }else nativeLayers.computeIfAbsent(face.texture(),k->new Mesh()).quad(points[0],points[1],points[2],points[3],face.uv(),color(face.rgb(),(1-smooth(.40,1,conversion))*opacity));
    if(texture.equals("void")&&conversion>.04){
     V normal=points[1].sub(points[0]).cross(points[2].sub(points[0])).norm();
     double reflected=.14+.24*Math.abs(normal.x())+.16*Math.max(0,normal.y());
     CinematicArt.voidReflection(highlights,points,normal,face.bone(),pose,time,reflected,opacity*smooth(.04,.67,conversion),true);
    }
    if(!effect.equals("death.reality_error"))changed.quad(points[0],points[1],points[2],points[3],face.uv(),color(tint,smooth(.01,.70,conversion)*opacity));
   }
   double itemScale=effect.startsWith("join.")?(effect.equals("join.sands_of_time")?smooth(5.80,6.35,time):smooth(.53,1,opacity)):1-smooth(.20,.72,conversion);
   if(conversion<.72&&(effect.startsWith("join.")?itemScale>.002:opacity>.85)){
    for(int i=0;i<2;i++){
     var item=i==0?state.rightHandItemState:state.leftHandItemState;
     if(item.isEmpty())continue;
     V hand=grip(pose,i,state.skin.model()==PlayerModelType.SLIM);stack.pushPose();
     stack.translate(hand.x(),hand.y(),hand.z());stack.mulPose(pose.joint(i==0?4:7).rotation());stack.mulPose(Axis.XP.rotationDegrees(90));stack.mulPose(Axis.YP.rotationDegrees(180));stack.scale((float)itemScale,(float)itemScale,(float)itemScale);
     item.submit(stack,collector,bodyLight,OverlayTexture.NO_OVERLAY,0);stack.popPose();
    }
   }
  }
  if(clipPool){
   nativeLayers.values().forEach(Mesh::clipToFloor);
   changed.clipToFloor();highlights.clipToFloor();
  }
  nativeLayers.forEach((id,mesh)->mesh.submit(stack,collector.order(2),id,false,bodyLight));changed.submit(stack,collector.order(3),Timeline.tex(texture));
  if(detached!=null)detached.submit(stack,collector.order(4),Timeline.tex(texture));
  highlights.submit(stack,collector.order(4),Timeline.WHITE,true);
 }
}