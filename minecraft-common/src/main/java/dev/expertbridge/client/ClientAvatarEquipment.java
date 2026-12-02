package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.model.NpcBone;
import net.minecraft.client.model.Model;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.resources.model.EquipmentClientInfo;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.joml.*;
import java.util.*;

/** Native equipment materials over Bridge's immutable, final-pose geometry.
 * Geometry follows Lovs AvatarArmorModels/AvatarArmorModel (1.5.0 recovered source).
 * No ModelPart or entity reference survives in a queued model. */
public final class ClientAvatarEquipment {
 private ClientAvatarEquipment() {}
 public enum Mode { FULL, COVER, LEFT_ARM, RIGHT_ARM }
 public record ArmorPose(RigPoseSnapshot rig, Set<String> hidden, MeshFrame rightBreast,
                         MeshFrame leftBreast, boolean rootVisible) {
  public ArmorPose { Objects.requireNonNull(rig); hidden=Set.copyOf(hidden); }
  public boolean visible(NpcBone bone) {
   if(!rootVisible)return false;
   for(NpcBone b:RigPoseAssembler.chainTo(bone))if(hidden.contains(b.id))return false;
   return true;
  }
 }
 /** Copy while extracting the frame, before mutable equipment is changed by another entity. */
 public static final class Equipment {
  private final Map<EquipmentSlot,ItemStack> stacks;private final boolean storedNormalLighting;
  public Equipment(AvatarRenderState state) {this(state,false);}
  public Equipment(AvatarRenderState state,boolean storedNormalLighting) {
   this.storedNormalLighting=storedNormalLighting;
   var copy=new EnumMap<EquipmentSlot,ItemStack>(EquipmentSlot.class);
   copy.put(EquipmentSlot.HEAD,state.headEquipment.copy());copy.put(EquipmentSlot.CHEST,state.chestEquipment.copy());
   copy.put(EquipmentSlot.LEGS,state.legsEquipment.copy());copy.put(EquipmentSlot.FEET,state.feetEquipment.copy());
   stacks=Collections.unmodifiableMap(copy);
  }
 }
 public static void submit(EquipmentLayerRenderer renderer, PoseStack stack, SubmitNodeCollector collector,
                           ArmorPose pose, Equipment equipment, Mode mode, Identifier skin, int light, int outline) {
  if(!pose.rootVisible)return;
  for(EquipmentSlot slot:List.of(EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET,EquipmentSlot.HEAD)) {
   ItemStack item=equipment.stacks.get(slot);
   var eq=item.get(DataComponents.EQUIPPABLE);
   if(item.isEmpty()||eq==null||eq.slot()!=slot||eq.assetId().isEmpty())continue;
   List<Vertex> geometry=geometry(pose,slot,mode);
   if(geometry.isEmpty())continue;
   Model<Object> model=new SnapshotModel(geometry,equipment.storedNormalLighting);
   renderer.renderLayers(slot==EquipmentSlot.LEGS?EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS:EquipmentClientInfo.LayerType.HUMANOID,
       eq.assetId().get(),model,null,item,stack,collector,light,skin,outline,1);
  }
 }
 public record Vertex(float x,float y,float z,float u,float v,float nx,float ny,float nz) {}
 public static List<Vertex> geometry(ArmorPose pose,EquipmentSlot slot,Mode mode) {
  var out=new ArrayList<Vertex>();float d=slot==EquipmentSlot.LEGS?.5f:1;
  if(!pose.rootVisible)return List.of();
  if(mode==Mode.COVER){if(slot==EquipmentSlot.CHEST)cover(pose,out);return List.copyOf(out);}
  if(mode==Mode.LEFT_ARM||mode==Mode.RIGHT_ARM){if(slot==EquipmentSlot.CHEST)limb(pose,out,mode==Mode.LEFT_ARM,true,d);return List.copyOf(out);}
  if(slot==EquipmentSlot.HEAD&&pose.visible(NpcBone.HEAD)){
   box(out,pose.rig.frame(NpcBone.HEAD),0,0,-4,-8,-4,8,8,8,d,d,d,false);
   // Original ArmorFeatureRenderer enables both head and hat for the HEAD slot.
   box(out,pose.rig.frame(NpcBone.HEAD),32,0,-4,-8,-4,8,8,8,d+.5f,d+.5f,d+.5f,false);
  }
  if((slot==EquipmentSlot.CHEST||slot==EquipmentSlot.LEGS)&&pose.visible(NpcBone.BODY))box(out,pose.rig.frame(NpcBone.BODY),16,22,-4,-6,-2,8,6,4,d,0,d,false);
  if((slot==EquipmentSlot.CHEST||slot==EquipmentSlot.LEGS)&&pose.visible(NpcBone.CHEST))box(out,pose.rig.frame(NpcBone.CHEST),16,16,-4,-6,-2,8,6,4,d,0,d,false);
  if(slot==EquipmentSlot.CHEST){limb(pose,out,false,true,d);limb(pose,out,true,true,d);cover(pose,out);}
  if(slot==EquipmentSlot.LEGS||slot==EquipmentSlot.FEET){limb(pose,out,false,false,d);limb(pose,out,true,false,d);}
  return List.copyOf(out);
 }
 private static void limb(ArmorPose p,List<Vertex> out,boolean left,boolean arm,float d) {
  NpcBone upper=arm?(left?NpcBone.LEFT_ARM:NpcBone.RIGHT_ARM):(left?NpcBone.LEFT_LEG:NpcBone.RIGHT_LEG);
  NpcBone lower=arm?(left?NpcBone.LEFT_FOREARM:NpcBone.RIGHT_FOREARM):(left?NpcBone.LEFT_SHIN:NpcBone.RIGHT_SHIN);
  if(!p.visible(upper))return;
  float x=arm?(left?-1:-3):-2;int u=arm?40:0;
  box(out,p.rig.frame(upper),u,16,x,arm?-2:0,-2,4,7,4,d,d,d,left);
  if(!p.visible(lower))return;
  box(out,p.rig.frame(lower),u,21,x,-1,-2,4,7,4,d-.02f,d,d-.02f,left);
  var b=p.rig.bones().get(lower);
  Matrix4f joint=new Matrix4f(p.rig.frame(upper).getPositionMatrix()).translate(b.x()/16,b.y()/16,b.z()/16).rotateZYX(b.roll()*.5f,b.yaw()*.5f,b.pitch()*.5f);
  box(out,new MeshFrame(joint,new Matrix3f(joint).invert().transpose()),u,21,x,-1,-2,4,2,4,d-.04f,d,d-.04f,left);
 }
 private static void box(List<Vertex> out,MeshFrame frame,int u,int v,float x,float y,float z,float w,float h,float depth,float dx,float dy,float dz,boolean mirror) {
  var cube=new ModelPart.Cube(u,v,x,y,z,w,h,depth,dx,dy,dz,mirror,64,32,EnumSet.allOf(Direction.class));
  for(var polygon:cube.polygons){Vector3f n=frame.transformNormal(polygon.normal().x(),polygon.normal().y(),polygon.normal().z(),new Vector3f()).normalize();
   for(var vertex:polygon.vertices()){Vector3f at=frame.transformPosition(new Vector3f(vertex.worldX(),vertex.worldY(),vertex.worldZ()));out.add(new Vertex(at.x,at.y,at.z,vertex.u(),vertex.v(),n.x,n.y,n.z));}}
 }
 private static void cover(ArmorPose p,List<Vertex> out){
  if(!p.visible(NpcBone.BODY)||!p.visible(NpcBone.CHEST))return;
  if(p.rightBreast!=null&&!p.hidden.contains("right_breast"))half(out,p.rightBreast,true);
  if(p.leftBreast!=null&&!p.hidden.contains("left_breast"))half(out,p.leftBreast,false);
 }
 private static void half(List<Vertex> vertices,MeshFrame frame,boolean right){
  float pad=right?.4f:.42f,x0=(right?-4:0)-pad,x1=(right?0:4)+pad,y0=-pad,y1=5+pad,z=-4-pad,u=right?20:24;
  Sink sink=new Sink(vertices);
  TorsoMesh.breastFront(sink,frame,x0,x1,y0,y1,z,u,42,u+4,52,-1,0,0);
  TorsoMesh.breastBack(sink,frame,x0,x1,y0,y1,pad,u,42,u+4,52,-1,0,0);
  TorsoMesh.breastTop(sink,frame,x0,x1,y0,z,pad,u,42,u+4,44,-1,0,0);
  TorsoMesh.breastBottom(sink,frame,x0,x1,y1,z,pad,u,50,u+4,52,-1,0,0);
  TorsoMesh.breastWest(sink,frame,x0,y0,y1,z,pad,u,42,u+1,52,-1,0,0);
  TorsoMesh.breastEast(sink,frame,x1,y0,y1,z,pad,u+3,42,u+4,52,-1,0,0);
 }
 private static final class Sink implements VertexSink {
  final List<Vertex> out;float x,y,z,u,v,nx,ny,nz;Sink(List<Vertex> out){this.out=out;}
  public VertexSink vertex(double x,double y,double z){this.x=(float)x;this.y=(float)y;this.z=(float)z;return this;}
  public VertexSink color(int r,int g,int b,int a){return this;}public VertexSink texture(float u,float v){this.u=u;this.v=v;return this;}
  public VertexSink overlay(int u,int v){return this;}public VertexSink light(int u,int v){return this;}
  public VertexSink normal(float x,float y,float z){nx=x;ny=y;nz=z;return this;}
  public void next(){out.add(new Vertex(x,y,z,u,v,nx,ny,nz));}
 }
 static Model<Object> snapshotModel(List<Vertex> vertices){return new SnapshotModel(vertices);}
 private static final class SnapshotModel extends Model<Object> implements EquipmentLightingModel {
  private final boolean storedNormalLighting;
  public boolean bridge$storedNormalLighting(){return storedNormalLighting;}
  SnapshotModel(List<Vertex> vertices){this(vertices,false);}
  SnapshotModel(List<Vertex> vertices,boolean storedNormalLighting){super(new ModelPart(List.of(new SnapshotCube(vertices)),Map.of()),RenderTypes::armorCutoutNoCull);this.storedNormalLighting=storedNormalLighting;}
 }
 /** Uses the native Model submission path, preserving its trim sprite wrapping and ordered glint. */
 private static final class SnapshotCube extends ModelPart.Cube {
  private final List<Vertex> vertices;
  SnapshotCube(List<Vertex> vertices){super(0,0,0,0,0,0,0,0,0,0,0,false,64,32,Set.of());this.vertices=List.copyOf(vertices);}
  @Override public void compile(PoseStack.Pose pose,VertexConsumer out,int light,int overlay,int color){
   // Wrapper methods may return their delegate. Keep the original consumer for every attribute.
   for(var v:vertices){out.addVertex(pose,v.x,v.y,v.z);out.setColor(color);out.setUv(v.u,v.v);out.setOverlay(overlay);out.setLight(light);out.setNormal(pose,v.nx,v.ny,v.nz);}
  }
 }
}
