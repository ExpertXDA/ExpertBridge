package dev.expertbridge.client;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.LivingEntity;
import dev.expertbridge.avatar.model.BoneTransform;
import java.util.*;
/** Captures the current native locomotion base once; all native model fields are restored.
 * This is an input to Bridge's final rig, never a competing render submission. */
public final class ClientAvatarOrdinaryPose {
 private record Saved(ModelPart part,net.minecraft.client.model.geom.PartPose pose,boolean visible,boolean skip,float bend){}
 private static final ThreadLocal<Integer> CAPTURING=ThreadLocal.withInitial(()->0);
 public static boolean capturing(){return CAPTURING.get()>0;}
 private ClientAvatarOrdinaryPose(){}
 @SuppressWarnings({"rawtypes","unchecked"})
 public static Map<String,BoneTransform> capture(LivingEntity actor,AvatarRenderState state){
  var renderer=Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(actor);if(!(renderer instanceof LivingEntityRenderer living)||!(living.getModel() instanceof PlayerModel model))throw new IllegalArgumentException("Free touch requires native player locomotion base");
  var saved=new ArrayList<Saved>();model.root().getAllParts().forEach(part->saved.add(new Saved(part,new net.minecraft.client.model.geom.PartPose(part.x,part.y,part.z,part.xRot,part.yRot,part.zRot,part.xScale,part.yScale,part.zScale),part.visible,part.skipDraw,(Object)part instanceof AnimationModelPose.BendPart b?b.expertbridge$bend():0)));
  float originalYaw=state.yRot;int depth=CAPTURING.get();CAPTURING.set(depth+1);
  try{state.yRot=Math.max(-65,Math.min(65,state.yRot));model.setupAnim(state);Map<String,BoneTransform> pose=new HashMap<>();put(pose,"head",model.head);put(pose,"body",model.body);put(pose,"right_arm",model.rightArm);put(pose,"left_arm",model.leftArm);put(pose,"right_leg",model.rightLeg);put(pose,"left_leg",model.leftLeg);return Collections.unmodifiableMap(pose);}
  finally{if(depth==0)CAPTURING.remove();else CAPTURING.set(depth);state.yRot=originalYaw;for(var s:saved){s.part.loadPose(s.pose);s.part.visible=s.visible;s.part.skipDraw=s.skip;if((Object)s.part instanceof AnimationModelPose.BendPart b)b.expertbridge$setBend(s.bend);}}
 }
 private static void put(Map<String,BoneTransform> pose,String name,ModelPart part){BoneTransform b=new BoneTransform();float degrees=180f/(float)Math.PI;b.rx=part.xRot*degrees;b.ry=part.yRot*degrees;b.rz=part.zRot*degrees;pose.put(name,b);}
}
