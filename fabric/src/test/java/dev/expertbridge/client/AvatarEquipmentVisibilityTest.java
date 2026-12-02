package dev.expertbridge.client;

import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.BodyPhysics;
import net.minecraft.world.entity.EquipmentSlot;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Source AvatarArmorModel.renderHalf visibility, evaluated without entities or native rendering. */
class AvatarEquipmentVisibilityTest {
 private static ImportedHumanoidProfile.BodyFrame evaluate(ImportedHumanoidProfile model,boolean slim,boolean enabled,Set<String> hidden){
  var recipe=new Avatars.HumanoidRecipe(Map.of(Avatars.Parameter.BREAST_ENABLED,enabled?1D:0D),Avatars.RootAnchor.CENTER,0,"",1);
  return model.evaluate(AvatarRecipeInputs.settings(recipe,slim),Map.of(),new BodyPhysics(),.5f,true,true,hidden,null,null,null,15728880,0);
 }
 // Same frozen-frame forwarding used by the world and active-scene preview consumers.
 private static ClientAvatarEquipment.ArmorPose armor(ImportedHumanoidProfile.BodyFrame body){
  return new ClientAvatarEquipment.ArmorPose(body.pose(),body.hidden(),body.rightBreast(),body.leftBreast(),!body.hidden().contains("root"));
 }
 private static int count(ClientAvatarEquipment.ArmorPose pose,ClientAvatarEquipment.Mode mode){
  return ClientAvatarEquipment.geometry(pose,EquipmentSlot.CHEST,mode).size();
 }
 @Test void finalHalfVisibilityControlsWorldAndFirstPersonCoversForBothArmStyles(){
  var masks=List.of(Set.<String>of(),Set.of("right_breast"),Set.of("left_breast"),Set.of("right_breast","left_breast"),Set.of("body"),Set.of("chest"),Set.of("root"));
  for(boolean slim:new boolean[]{false,true})for(boolean enabled:new boolean[]{false,true})for(var hidden:masks){
   var body=evaluate(ImportedHumanoidProfile.create(slim),slim,enabled,hidden);
   var world=armor(body);
   var firstPerson=new ClientAvatarFirstPerson.Mask(ClientAvatarFirstPerson.View.BODY,body.hidden()).apply(world);
   boolean ancestors=Collections.disjoint(hidden,Set.of("root","body","chest"));
   int expected=enabled&&ancestors?24*((hidden.contains("right_breast")?0:1)+(hidden.contains("left_breast")?0:1)):0;
   String fixture="slim="+slim+" enabled="+enabled+" hidden="+hidden;
   assertEquals(expected,count(world,ClientAvatarEquipment.Mode.COVER),fixture+" world");
   assertEquals(expected,count(firstPerson,ClientAvatarEquipment.Mode.COVER),fixture+" first person");
   if(hidden.isEmpty()){
    assertEquals(192+expected,count(world,ClientAvatarEquipment.Mode.FULL),fixture+" full chest");
    assertEquals(192+expected,count(firstPerson,ClientAvatarEquipment.Mode.FULL),fixture+" FP full chest");
    assertEquals(72,count(world,ClientAvatarEquipment.Mode.LEFT_ARM));
    assertEquals(72,count(world,ClientAvatarEquipment.Mode.RIGHT_ARM));
    assertEquals(enabled,body.rightVolume().vertices().size()>0);
    assertEquals(enabled,body.leftVolume().vertices().size()>0);
   }
   // Visibility metadata must not destroy frames used by finite-output validation/contact anchors.
   assertNotNull(body.rightBreast());assertNotNull(body.leftBreast());
   assertTrue(body.hidden().containsAll(hidden));
  }
 }
 @Test void disabledAndEnabledVisibilityRemainFrozenWhenTheEvaluatorIsReused(){
  for(boolean slim:new boolean[]{false,true}){
   var model=ImportedHumanoidProfile.create(slim);
   var off=evaluate(model,slim,false,Set.of());
   var on=evaluate(model,slim,true,Set.of());
   assertEquals(Set.of("right_breast","left_breast"),off.hidden());
   assertTrue(on.hidden().isEmpty());
   assertThrows(UnsupportedOperationException.class,()->off.hidden().clear());
   assertEquals(0,count(armor(off),ClientAvatarEquipment.Mode.COVER));
   assertEquals(48,count(armor(on),ClientAvatarEquipment.Mode.COVER));
   evaluate(model,slim,false,Set.of());
   assertEquals(48,count(armor(on),ClientAvatarEquipment.Mode.COVER));
  }
 }
}
