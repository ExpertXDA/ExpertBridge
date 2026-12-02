package dev.expertbridge.client;
import java.util.*;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.*;
public final class PreviewMaterialLifecycleChecks {
 static int checks;static void check(boolean b,String s){checks++;if(!b)throw new AssertionError(s);}
 public static void main(String[] ignored)throws Exception {
  for(boolean slim:List.of(false,true)) {
   var recipe=new Avatars.HumanoidRecipe(Map.of(),Avatars.RootAnchor.FEET,0,"",1);var settings=AvatarRecipeInputs.settings(recipe,slim);var model=ImportedHumanoidProfile.create(slim);var dynamics=new AvatarPreviewDynamics();var hair=AvatarRecipeInputs.hair(recipe);var frame=dynamics.sample(1,22,-10,8,.8f);
   var saved=model.evaluatePreviewHead(settings,null,null,15728880,0,.5f);var head=List.copyOf(saved.head().vertices());var outer=List.copyOf(saved.hair().vertices());
   for(int i=0;i<4;i++) {
    var on=model.evaluatePreviewHead(settings,frame,hair,15728880,0,.5f);check(on.head().vertices().equals(head),"ON base stable");
    for(int missing=0;missing<3;missing++) {var off=model.evaluatePreviewHead(settings,missing==0?frame:null,missing==1?hair:null,15728880,0,.5f);check(off.head().vertices().equals(head),"partial-null OFF base");check(off.hair().vertices().equals(outer),"partial-null OFF outer");}
    check(saved.head().vertices().equals(head)&&saved.hair().vertices().equals(outer),"prior immutable snapshot retained");
    for(boolean hat:List.of(false,true)) {
     var after=model.evaluate(settings,Map.of(),new BodyPhysics(),.5f,hat,false,Set.of(),null,null,null,15728880,0);
     var fresh=ImportedHumanoidProfile.create(slim).evaluate(settings,Map.of(),new BodyPhysics(),.5f,hat,false,Set.of(),null,null,null,15728880,0);
     check(after.body().vertices().equals(fresh.body().vertices()),"full body hat reset after preview");check(after.firstPersonBody().vertices().equals(fresh.firstPersonBody().vertices()),"first-person body reset");
    }
   }
  }
  System.out.println("PreviewMaterialLifecycleChecks PASS "+checks+" actual reused/fresh models, partial-null OFF, immutable snapshots, body/firstperson hat reset; no GPU");
 }
}
