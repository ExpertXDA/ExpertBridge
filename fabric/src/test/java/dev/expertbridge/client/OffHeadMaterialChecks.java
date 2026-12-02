package dev.expertbridge.client;
import java.util.*;import dev.expertbridge.api.Avatars;import dev.expertbridge.avatar.mesh.*;
public final class OffHeadMaterialChecks {
 static int n;static void check(boolean b,String why){n++;if(!b)throw new AssertionError(why);}
 static void finite(MeshBuffer mesh){for(var v:mesh.vertices()){check(Float.isFinite(v.x()+v.y()+v.z()+v.u()+v.v()),"finite");check(v.alpha()==255,"opaque vertex color");}}
 public static void main(String[] args){
 for(boolean slim:List.of(false,true)){
  var recipe=new Avatars.HumanoidRecipe(Map.of(),Avatars.RootAnchor.FEET,0,"",1);var model=ImportedHumanoidProfile.create(slim);var settings=AvatarRecipeInputs.settings(recipe,slim);var dynamics=new AvatarPreviewDynamics();
  List<MeshBuffer.Vertex> previous=null;
  for(int repeat=0;repeat<3;repeat++){
   var off=model.evaluatePreviewHead(settings,null,null,15728880,0,.5f);
   check(off.head().vertices().size()==24,"OFF base must exclude transparent outer from SOLID pass");
   check(off.hair().vertices().size()==24,"OFF hat must use existing cutout pass");finite(off.head());finite(off.hair());
   check(off.head().vertices().stream().allMatch(v->v.u()<=.5f),"base UV region");check(off.hair().vertices().stream().allMatch(v->v.u()>=.5f),"outer UV region");
   var on=model.evaluatePreviewHead(settings,dynamics.sample(repeat+1,22,-10,8,.8f),AvatarRecipeInputs.hair(recipe),15728880,0,.5f);
   check(on.head().vertices().equals(off.head().vertices()),"ON base unaffected by toggle");check(on.hair().vertices().size()>24,"ON procedural rig retained");finite(on.hair());
   if(previous!=null)check(previous.equals(off.hair().vertices()),"OFF restoration after ON stable");previous=off.hair().vertices();
  }
 }
 System.out.println("OffHeadMaterialChecks PASS "+n+" actual production geometry assertions; no GPU/native launch");
 }
}
