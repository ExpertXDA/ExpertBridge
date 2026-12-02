package dev.expertbridge.avatar.contact;
import java.util.Map;
import dev.expertbridge.avatar.model.BoneTransform;
import dev.expertbridge.avatar.physics.SurfaceDent;
/** Detached next-frame result. Never gives consumers mutable solver state.
 * Joint guard rings must be regenerated from the NEXT canonical pose during assembly. */
public final class ContactOutput {
 private final Map<String,BoneTransform> pose; private final SurfaceDent dent;
 private final SceneContactReaction.PartReaction right,left;
 private final SceneContactReaction.HeadReaction head;
 private final long sourceGeneration;
 public ContactOutput(long sourceGeneration,Map<String,BoneTransform> pose,SceneTouchRuntime runtime,float headStrength,int seed){
  this(sourceGeneration,pose,runtime,headStrength,seed,dev.expertbridge.api.ContactHeadProgram.NONE);
 }
 public ContactOutput(long sourceGeneration,Map<String,BoneTransform> pose,SceneTouchRuntime runtime,float headStrength,int seed,dev.expertbridge.api.ContactHeadProgram headProgram){
  if(sourceGeneration<0)throw new IllegalArgumentException("Frame generation");this.sourceGeneration=sourceGeneration;
  this.pose=ContactActor.copy(pose);this.dent=copy(runtime.stroke);
  right=runtime.reaction.part(0);left=runtime.reaction.part(1);head=runtime.reaction.head(headStrength,seed,headProgram);
 }
 public long sourceGeneration(){return sourceGeneration;}
 public Map<String,BoneTransform> pose(){return ContactActor.copy(pose);}
 public SurfaceDent dent(){return copy(dent);}
 public SceneContactReaction.PartReaction part(boolean left){return left?this.left:right;}
 public SceneContactReaction.HeadReaction head(){return head;}
 private static SurfaceDent copy(SurfaceDent from){
  SurfaceDent d=new SurfaceDent();d.center.set(from.center);d.normal.set(from.normal);d.radius=from.radius;d.depth=from.depth;
  var s=from.squeeze;var t=d.squeeze;t.active=s.active;t.separateWeight=s.separateWeight;t.center.set(s.center);t.side.set(s.side);t.up.set(s.up);t.front.set(s.front);t.halfWidth=s.halfWidth;t.height=s.height;t.thickness=s.thickness;t.press=s.press;t.brushRadius=s.brushRadius;
  for(int i=0;i<2;i++){t.contact[i].set(s.contact[i]);t.contactNormal[i].set(s.contactNormal[i]);}return d;
 }
}
