package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.*;
import net.minecraft.world.entity.EquipmentSlot;
import org.joml.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class NativeAppearanceGeometryTest {
 @Test void additivePassesFollowNativeTorsoAndHeadWithoutFullBody(){
  var recipe=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.HAIR_ENABLED,1D),Avatars.RootAnchor.CENTER,0,"",1);
  var settings=AvatarRecipeInputs.settings(recipe,false);settings.breast.enabled=true;
  var model=ImportedHumanoidProfile.create(false);var physics=new BodyPhysics();var hair=new HairFrameInput(25,41,.2f,.1f,.2f,-.1f);var hairSettings=AvatarRecipeInputs.hair(recipe);
  var a=model.evaluateNativeAppearance(settings,physics,.5f,true,MeshFrame.identity(),MeshFrame.identity(),hair,hairSettings,15728880,0);
  var matrix=new Matrix4f().translate(1,2,3).rotateXYZ(.2f,.5f,-.3f);var frame=new MeshFrame(matrix,new Matrix3f(matrix).invert().transpose());
  var b=model.evaluateNativeAppearance(settings,physics,.5f,true,frame,frame,hair,hairSettings,15728880,0);
  assertFalse(a.breasts().vertices().isEmpty());assertFalse(a.hair().vertices().isEmpty());assertEquals(a.breasts().vertices().size(),b.breasts().vertices().size());
  for(int i=0;i<a.breasts().vertices().size();i++){var x=a.breasts().vertices().get(i);var y=b.breasts().vertices().get(i);var expected=matrix.transformPosition(new Vector3f(x.x(),x.y(),x.z()));assertEquals(expected.x,y.x(),.00001f);assertEquals(expected.y,y.y(),.00001f);assertEquals(expected.z,y.z(),.00001f);assertEquals(x.u(),y.u());assertEquals(x.v(),y.v());}
  MeshBuffer.Builder expectedHair=new MeshBuffer.Builder();HairMesh.renderHairRig(new TransformStack(frame),expectedHair,15728880,hair,hairSettings,.5f);assertEquals(expectedHair.snapshot().vertices(),b.hair().vertices());
  assertEquals(48,ClientAvatarEquipment.geometry(b.armor(),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.COVER).size());assertTrue(ClientAvatarEquipment.geometry(b.armor(),EquipmentSlot.HEAD,ClientAvatarEquipment.Mode.COVER).isEmpty());
  settings.breast.enabled=false;var disabled=model.evaluateNativeAppearance(settings,physics,.5f,true,frame,frame,null,null,15728880,0);assertTrue(disabled.breasts().vertices().isEmpty());assertTrue(disabled.hair().vertices().isEmpty());assertTrue(ClientAvatarEquipment.geometry(disabled.armor(),EquipmentSlot.CHEST,ClientAvatarEquipment.Mode.COVER).isEmpty());
 }
}
