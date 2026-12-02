package dev.expertbridge.client;
import java.util.*;
import java.lang.reflect.*;
import com.mojang.blaze3d.vertex.*;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.EquipmentSlot;
import dev.expertbridge.avatar.mesh.*;
class AvatarEquipmentAtlasTest {
 static void require(boolean b,String why){if(!b)throw new AssertionError(why);}

 /** CPU-only atlas rectangle fixture. Unsafe avoids image/GPU allocation; never production or game state.
  * Actual TextureAtlasSprite UV math and SpriteCoordinateExpander methods are tested, not GPU pixels. */
 static TextureAtlasSprite sprite(float u0,float u1,float v0,float v1)throws Exception {
  var uf=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");uf.setAccessible(true);
  var unsafe=(sun.misc.Unsafe)uf.get(null);
  var sprite=(TextureAtlasSprite)unsafe.allocateInstance(TextureAtlasSprite.class);
  String[] names={"u0","u1","v0","v1"};float[] values={u0,u1,v0,v1};
  for(int i=0;i<names.length;i++){var field=TextureAtlasSprite.class.getDeclaredField(names[i]);field.setAccessible(true);field.setFloat(sprite,values[i]);}
  return sprite;
 }
 static final class Recording implements VertexConsumer {
  final List<float[]> values=new ArrayList<>();final List<int[]> materials=new ArrayList<>();float[] current;int[] material;
  public VertexConsumer addVertex(float x,float y,float z){current=new float[]{x,y,z,Float.NaN,Float.NaN,Float.NaN,Float.NaN,Float.NaN};material=new int[]{0,0,0,0};values.add(current);materials.add(material);return this;}
  public VertexConsumer setColor(int c){material[0]=c;material[3]|=1;return this;}
  public VertexConsumer setColor(int r,int g,int b,int a){return setColor(a<<24|r<<16|g<<8|b);}
  public VertexConsumer setUv(float u,float v){current[3]=u;current[4]=v;return this;}
  public VertexConsumer setUv1(int u,int v){material[1]=u|(v<<16);material[3]|=2;return this;}
  public VertexConsumer setUv2(int u,int v){material[2]=u|(v<<16);material[3]|=4;return this;}
  public VertexConsumer setNormal(float x,float y,float z){current[5]=x;current[6]=y;current[7]=z;return this;}
  public VertexConsumer setLineWidth(float width){return this;}
 }
 static void compare(Recording actual,Recording direct,TextureAtlasSprite sprite,int color,int overlay,int light){
  require(actual.values.size()==direct.values.size(),"vertex count");
  for(int i=0;i<direct.values.size();i++){
   float[] expected=direct.values.get(i).clone();if(sprite!=null){expected[3]=sprite.getU(expected[3]);expected[4]=sprite.getV(expected[4]);}
   for(int k=0;k<expected.length;k++)require(Float.isFinite(actual.values.get(i)[k])&&Math.abs(actual.values.get(i)[k]-expected[k])<1e-6f,"attribute "+i+":"+k);
   require(Arrays.equals(actual.materials.get(i),new int[]{color,overlay,light,7}),"material fields for vertex "+i);
  }
 }
 @org.junit.jupiter.api.Test void actualSpriteAndNestedMultiPreservePerVertexAttributes() throws Exception {
  var constructor=Class.forName("dev.expertbridge.client.ClientAvatarEquipment$SnapshotCube").getDeclaredConstructor(List.class);constructor.setAccessible(true);
  var rig=new RigPoseAssembler(false).assemble(Map.of(),dev.expertbridge.avatar.model.RootPivot.CENTER,0,0,0,new dev.expertbridge.avatar.model.ModelShapeData());
  var armor=new ClientAvatarEquipment.ArmorPose(rig,Set.of(),MeshFrame.identity(),MeshFrame.identity(),true);
  var pose=new PoseStack();pose.translate(-.7,.11,.3);pose.scale(.67f,1.23f,.84f);
  int cases=0;
  for(var slot:List.of(EquipmentSlot.HEAD,EquipmentSlot.CHEST,EquipmentSlot.LEGS,EquipmentSlot.FEET))for(var mode:ClientAvatarEquipment.Mode.values()){
   var vertices=ClientAvatarEquipment.geometry(armor,slot,mode);if(vertices.isEmpty())continue;
   var cube=(ModelPart.Cube)constructor.newInstance(vertices);
   for(int color:new int[]{-1,0x7f123456,0xffabcdef}) for(int rect=0;rect<4;rect++){
    int overlay=0x123456,light=0x234567;var sprite=sprite(.0625f+rect*.125f,.09375f+rect*.125f,.5f,.5625f);
    var direct=new Recording();cube.compile(pose.last(),direct,light,overlay,color);compare(direct,direct,null,color,overlay,light);
    var a=new Recording();var b=new Recording();cube.compile(pose.last(),sprite.wrap(VertexMultiConsumer.create(a,b)),light,overlay,color);
    compare(a,direct,sprite,color,overlay,light);compare(b,direct,sprite,color,overlay,light);
    var c=new Recording();var d=new Recording();cube.compile(pose.last(),VertexMultiConsumer.create(sprite.wrap(c),d),light,overlay,color);
    compare(c,direct,sprite,color,overlay,light);compare(d,direct,null,color,overlay,light);cases++;
   }
  }
  require(cases>0,"actual cases");
 }
}
