package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.*;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.*;
import net.minecraft.world.entity.LivingEntity;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.layers.EquipmentLayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import java.util.*;
import org.joml.Matrix4f;
/** Native base/features remain native. Only frozen original additive breast/cover/hair are queued. */
public final class ClientNativeAppearance {
 private record Input(UUID actor,Avatars.Profile profile,int tick,float partial,int seed,double x,double y,double z,float yaw,double speed){}
 private static final class Local {final ImportedHumanoidProfile model;final ClientAvatarDynamics.State dynamics;final BodyPhysics physics;final AvatarHairMotion hair;Local(boolean slim,UUID actor){model=ImportedHumanoidProfile.create(slim);dynamics=ClientAvatarDynamics.get(actor);physics=dynamics.body;hair=dynamics.hair;}}
 private record Key(UUID actor,Avatars.HumanoidRecipe recipe,boolean slim){}
 private static final Map<LivingEntityRenderState,ImportedHumanoidProfile.NativeAppearance> frozen=new WeakHashMap<>();
 private static final Map<LivingEntityRenderState,Input> inputs=new WeakHashMap<>();
 private static final Map<LivingEntityRenderState,Avatars.Profile> previews=new WeakHashMap<>();
 private static final Map<Key,Local> locals=new LinkedHashMap<>();
 private static final ThreadLocal<Boolean> PREPARING=ThreadLocal.withInitial(()->false);
 public static boolean preparing(){return PREPARING.get();}
 public static boolean isPreview(LivingEntityRenderState state){return previews.containsKey(state);}
 @SuppressWarnings({"rawtypes","unchecked"}) public static AvatarRenderState capture(net.minecraft.client.player.AbstractClientPlayer actor,float partial){PREPARING.set(true);try{return (AvatarRenderState)((net.minecraft.client.renderer.entity.EntityRenderer)net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(actor)).createRenderState(actor,partial);}finally{PREPARING.remove();}}
 private ClientNativeAppearance(){}
 public static void reset(){inputs.clear();previews.clear();locals.clear();frozen.clear();}
 public static Avatars.Profile previewProfile(LivingEntityRenderState state){return previews.get(state);}
 public static void extract(LivingEntity actor,AvatarRenderState state,float partial,Avatars.Profile profile){
  state.skin=ClientAvatarArmStyle.skin(profile,state.skin);
  frozen.remove(state);inputs.put(state,new Input(actor.getUUID(),profile,actor.tickCount,partial,actor.getId(),actor.getX(),actor.getY(),actor.getZ(),actor.getYHeadRot(),actor.getDeltaMovement().horizontalDistance()));}
 public static void preview(AvatarRenderState state,UUID key,Avatars.Profile profile,double ticks,float yaw,int seed,double x,double y,double z,double speed){previews.put(state,profile);inputs.put(state,new Input(key,profile,(int)Math.floor(ticks)-1,1,seed,x,y,z,yaw,speed));}
 public static void submit(PlayerModel nativeModel,AvatarRenderState state,PoseStack stack,SubmitNodeCollector collector,EquipmentLayerRenderer equipment,int light){
  Input input=inputs.get(state);if(input==null||state.isInvisible||state.isSpectator)return;
  var recipe=input.profile.humanoid();boolean slim=ClientAvatarArmStyle.slim(input.profile,state.skin);
  Key key=new Key(input.actor,recipe,slim);Local local=locals.get(key);if(local==null){if(locals.size()>=128)locals.remove(locals.keySet().iterator().next());local=new Local(slim,input.actor);locals.put(key,local);}
  var settings=AvatarRecipeInputs.settings(recipe,slim);if(local.dynamics.tick!=input.tick){local.dynamics.tick=input.tick;local.physics.tick(new ActorMotionInput(input.x,input.y,input.z,state.bodyRot,input.tick),settings.breast,Map.of());}
  MeshFrame torso=part(nativeModel,nativeModel.body),head=part(nativeModel,nativeModel.head);
  boolean hair=recipe.enabled(Avatars.Parameter.HAIR_ENABLED)&&state.showHat;
  HairFrameInput h=null;if(hair){float motion=(float)recipe.value(Avatars.Parameter.HAIR_MOTION),damping=(float)recipe.value(Avatars.Parameter.HAIR_DAMPING);local.hair.tick(input.tick,input.yaw,motion,damping);var gravity=local.hair.tilt.sample(input.tick+(double)input.partial,dev.expertbridge.avatar.physics.HairTiltMotion.localDown(new Matrix4f(),new Matrix4f(head.getPositionMatrix())),motion,damping);h=new HairFrameInput(input.tick,input.seed,input.speed,local.hair.sample(input.partial),gravity.x,gravity.y);}
  var result=frozen.get(state);if(result==null){result=local.model.evaluateNativeAppearance(settings,local.physics,input.partial,state.showJacket,torso,head,h,hair?AvatarRecipeInputs.hair(recipe):null,light,OverlayTexture.NO_OVERLAY);frozen.put(state,result);}
  // Original feature order: native layers, translucent breast, cover armor, cutout hair.
  ClientAvatarSubmission.submit(snapshot(result.breasts(),state,light,AvatarFrameSnapshot.Material.SKIN_TRANSLUCENT),stack,collector);
  ClientAvatarEquipment.submit(equipment,stack,collector,result.armor(),new ClientAvatarEquipment.Equipment(state,dev.expertbridge.api.AvatarEquipmentLighting.enabled(input.profile)), ClientAvatarEquipment.Mode.COVER,state.skin.body().texturePath(),light,state.outlineColor);
  ClientAvatarSubmission.submit(snapshot(result.hair(),state,light,AvatarFrameSnapshot.Material.SKIN_CUTOUT_CULLED),stack,collector);
 }
 private static MeshFrame part(PlayerModel model,net.minecraft.client.model.geom.ModelPart part){PoseStack stack=new PoseStack();model.root().translateAndRotate(stack);part.translateAndRotate(stack);return new MeshFrame(stack.last().pose(),stack.last().normal());}
 private static AvatarFrameSnapshot snapshot(MeshBuffer mesh,AvatarRenderState state,int light,AvatarFrameSnapshot.Material material){var vertices=new ArrayList<AvatarFrameSnapshot.Vertex>();for(var v:mesh.vertices())vertices.add(new AvatarFrameSnapshot.Vertex(v.x(),v.y(),v.z(),v.u(),v.v(),v.nx(),v.ny(),v.nz(),v.argb()));return new AvatarFrameSnapshot(state.skin.body().texturePath(),List.of(new AvatarFrameSnapshot.Pass(vertices,material)),light,OverlayTexture.NO_OVERLAY);}
}
