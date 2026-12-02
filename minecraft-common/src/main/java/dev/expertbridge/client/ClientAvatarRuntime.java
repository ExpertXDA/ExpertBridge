package dev.expertbridge.client;
import dev.expertbridge.api.Avatars;
import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.physics.HairTiltMotion;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.world.entity.LivingEntity;
import org.joml.Matrix4f;
import java.util.*;
/** One Bridge evaluation per actor/frame/binding revision, shared by nested camera/render extraction.
 * Original physics is advanced once per actor age, never by a render/outline/armor callback. */
public final class ClientAvatarRuntime {
 private record Cached(Avatars.Binding binding,Avatars.Profile profile,ClientDeformableAvatarFrame value,ClientAvatarRoot.Root root,Map<String,Double> channels){Cached{channels=Map.copyOf(channels);}}
 private static final class ActorState {
  final UUID token;final String hash;ActorState(Avatars.Binding binding,UUID actor){token=binding.token();hash=binding.profileHash();dynamics=ClientAvatarDynamics.get(actor);body=dynamics.body;hair=dynamics.hair;}
  final ImportedHumanoidProfile wide=ImportedHumanoidProfile.create(false),slim=ImportedHumanoidProfile.create(true);
  final ClientAvatarDynamics.State dynamics;final BodyPhysics body;final AvatarHairMotion hair;
 }
 private record PreviewInput(Map<String,dev.expertbridge.avatar.model.BoneTransform> pose,BodyPhysics physics,float partial,Map<String,Double> face,dev.expertbridge.avatar.contact.ContactOutput contact,ImportedHumanoidProfile.ConfiguredPoseEffect effect,HairFrameInput hair,boolean hairActive){}
 private static final Map<UUID,PreviewInput> previewInputs=new HashMap<>();
 private record RotationDelta(float pitch,float yaw,float roll){}
 private static ImportedHumanoidProfile.ConfiguredPoseEffect captureEffect(ImportedHumanoidProfile.ConfiguredPoseEffect effect,ImportedHumanoidProfile.ConfiguredPoseEffect[] frozen){if(effect==null)return null;return bones->{Map<String,RotationDelta> before=new HashMap<>();bones.forEach((k,v)->before.put(k,new RotationDelta(v.pitch,v.yaw,v.roll)));effect.apply(bones);Map<String,RotationDelta> delta=new HashMap<>();bones.forEach((k,v)->{var b=before.get(k);delta.put(k,new RotationDelta(v.pitch-b.pitch,v.yaw-b.yaw,v.roll-b.roll));});var copied=Map.copyOf(delta);frozen[0]=parts->copied.forEach((k,d)->{var b=parts.get(k);b.pitch+=d.pitch;b.yaw+=d.yaw;b.roll+=d.roll;});};}
 private static BodyPhysics copyPhysics(BodyPhysics p){var c=new BodyPhysics();c.breastBounce=p.breastBounce;c.breastBounceO=p.breastBounceO;c.breastBounceR=p.breastBounceR;c.breastBounceRO=p.breastBounceRO;c.breastSway=p.breastSway;c.breastSwayO=p.breastSwayO;c.breastSwayR=p.breastSwayR;c.breastSwayRO=p.breastSwayRO;return c;}
 public static ImportedHumanoidProfile.BodyFrame previewScene(UUID actor,Avatars.HumanoidRecipe draft,boolean slim,ImportedHumanoidProfile model,net.minecraft.client.renderer.entity.state.AvatarRenderState state){
  PreviewInput input=previewInputs.get(actor);Cached cached=frames.get(actor);if(input==null||cached==null)return null;var active=cached.profile.humanoid();var values=new EnumMap<Avatars.Parameter,Double>(Avatars.Parameter.class);values.putAll(active.parameters());for(var parameter:Avatars.Parameter.values())if(parameter.key.startsWith("breast.")||parameter.key.startsWith("hair.")||parameter==Avatars.Parameter.ARM_STYLE)values.put(parameter,draft.value(parameter));
  var recipe=new Avatars.HumanoidRecipe(values,active.rootAnchor(),draft.volumeMask(),draft.volumePixels(),draft.volumeScale());var settings=AvatarRecipeInputs.settings(recipe,slim);var contact=input.contact;
  return model.evaluateEffects(settings,input.pose,input.physics,input.partial,state.showHat,state.showJacket,Set.of(),contact==null?null:contact.dent(),head->{if(!recipe.enabled(Avatars.Parameter.HAIR_ENABLED))return null;if(input.hairActive)return input.hair;var down=HairTiltMotion.localDown(new Matrix4f(),new Matrix4f(head.getPositionMatrix()));var tilt=new HairTiltMotion().sample(input.hair.tickCount+input.partial,down,(float)recipe.value(Avatars.Parameter.HAIR_MOTION),(float)recipe.value(Avatars.Parameter.HAIR_DAMPING));return new HairFrameInput(input.hair.tickCount,input.hair.id,input.hair.horizontalSpeed,0,tilt.x,tilt.y);},recipe.enabled(Avatars.Parameter.HAIR_ENABLED)?AvatarRecipeInputs.hair(recipe):null,null,0,0,input.face,state.lightCoords,net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY,contact,input.effect);
 }
 private static final Set<BodyPhysics> typedPhysics=Collections.newSetFromMap(new WeakHashMap<>());
 private static long frame;
 private static final Map<UUID,ActorState> actors=new HashMap<>();
 private static final Map<UUID,Cached> frames=new HashMap<>();
 private static final Map<AvatarRenderState,ClientDeformableAvatarFrame> states=new WeakHashMap<>();
 private ClientAvatarRuntime(){}
 public static void retainBindings(Set<UUID> tokens){actors.values().removeIf(value->!tokens.contains(value.token));frames.values().removeIf(value->!tokens.contains(value.binding.token()));states.values().removeIf(value->frames.values().stream().noneMatch(cached->cached.value==value));}
 public static long frameGeneration(){return frame;}
 public static void beginFrame(){ClientAnimations.beginEvaluationCycle();frame++;ClientAvatarFreeTouchRender.beginFrame(ClientAvatarFreeTouchInput::applied);frames.clear();states.clear();previewInputs.clear();}
 public static void reset(){typedPhysics.clear();ClientAvatarDynamics.reset();actors.clear();frames.clear();states.clear();previewInputs.clear();frame++;}
 public static ClientDeformableAvatarFrame frame(AvatarRenderState state){return states.get(state);}
 public static ClientDeformableAvatarFrame frame(UUID actor){Cached c=frames.get(actor);return c==null?null:c.value;}
 public static Map<String,Double> channels(UUID actor){Cached c=frames.get(actor);return c==null?Map.of():c.channels;}
 public static Map<String,Double> channels(AvatarRenderState state){var f=states.get(state);if(f==null)return Map.of();for(Cached c:frames.values())if(c.value==f)return c.channels;return Map.of();}
 public static ClientAvatarRoot.Root root(UUID actor){Cached c=frames.get(actor);return c==null?null:c.root;}
 public static void extract(LivingEntity actor,AvatarRenderState state,float partial){
  if(ClientNativeAppearance.preparing()){states.remove(state);return;}
  var binding=ClientAvatars.binding(state);var profile=ClientAvatars.profile(state);
  if(profile!=null&&profile.mode()==Avatars.Mode.NATIVE_APPEARANCE){states.remove(state);ClientNativeAppearance.extract(actor,state,partial,profile);return;}
  var foreground=ClientAvatars.foreground(actor);
  if(foreground==null||state.skin==null||state.isSpectator){states.remove(state);return;}
  binding=foreground.binding();profile=foreground.profile();
  // Detached touch retains spring history, not permanent foreground ownership. Sample once
  // in the shared actor/frame cache before changing any native render-state fields.
  if(ClientAvatarFreeTouchRender.visualTail(binding.token())&&ClientAvatarFreeTouchRender.sample(binding,frame,actor.level().getGameTime()+(double)partial)==null){
   states.remove(state);frames.remove(actor.getUUID());previewInputs.remove(actor.getUUID());
   var nativeProfile=ClientAvatars.profile(state);
   if(nativeProfile!=null&&nativeProfile.mode()==Avatars.Mode.NATIVE_APPEARANCE)ClientNativeAppearance.extract(actor,state,partial,nativeProfile);
   return;
  }
  Cached cached=frames.get(actor.getUUID());if(cached!=null&&cached.binding.equals(binding)&&cached.profile.equals(profile)){states.put(state,cached.value);placement(state,cached.root);return;}
  if(actors.size()>=128&&!actors.containsKey(actor.getUUID()))return;
  ClientAvatars.InitialFrame initialFrame=null;boolean initialCommitted=false;
  double nativeX=state.x,nativeY=state.y,nativeZ=state.z;float nativeYaw=state.bodyRot,nativeScale=state.scale;
  try{
   if(binding.placement()==null||!actor.level().dimension().identifier().toString().equals(binding.placement().dimension()))return;
   var recipe=profile.humanoid();boolean slim=ClientAvatarArmStyle.slim(profile,state.skin);
   var settings=AvatarRecipeInputs.settings(recipe,slim);initialFrame=ClientAvatars.initialFrame(binding,ClientAnimations.samples(state));if(initialFrame==null)return;var initialSamples=initialFrame.samples();var sampled=ClientAnimations.avatarPose(initialSamples);
   var worldRoot=ClientAvatarRoot.resolve(sampled.channels(),sampled.bones(),binding.placement(),actor.xOld+(actor.getX()-actor.xOld)*partial,actor.yOld+(actor.getY()-actor.yOld)*partial,actor.zOld+(actor.getZ()-actor.zOld)*partial);placement(state,worldRoot);
   var contactPose=ClientAvatarContactControl.pose(binding.actor(),frame);var deformation=ClientAvatarContactControl.deformation(binding.actor(),frame);
   var authoredPose=sampled.channels().containsKey("transition.worldX")?sampled.bones():AuthoredPoseCoordinates.resolve(sampled.bones(),sampled.channels().getOrDefault("root-motion.groundOffset",0D).floatValue(),sampled.channels().getOrDefault("transition.entryWeight",1D).floatValue(),recipe.enabled(Avatars.Parameter.MODEL_ROOT_COORDINATES),recipe.enabled(Avatars.Parameter.COMPOSE_CHEST_ROTATION));
   var peer=ClientAvatarPeerControl.apply(actor,state,partial,sampled.channels(),authoredPose,worldRoot);
   if(peer!=null){authoredPose=peer.pose();worldRoot=peer.root();placement(state,worldRoot);}
   var freeTouch=ClientAvatarFreeTouchRender.sample(binding,frame,actor.level().getGameTime()+(double)partial);
   boolean ordinary=ClientAvatarFreeTouchRender.interested(binding);
   if(ordinary){authoredPose=ClientAvatarOrdinaryPose.capture(actor,state);float ordinaryYaw=net.minecraft.util.Mth.rotLerp(partial,actor.yBodyRotO,actor.yBodyRot);if(freeTouch!=null){authoredPose=freeTouch.applyBody(authoredPose);ordinaryYaw=freeTouch.bodyYaw(ordinaryYaw);}worldRoot=new ClientAvatarRoot.Root(worldRoot.worldX(),worldRoot.worldY(),worldRoot.worldZ(),ordinaryYaw,worldRoot.scale());placement(state,worldRoot);}
   var evaluatedPose=contactPose==null?authoredPose:contactPose.pose();
   var facialChannels=new HashMap<String,Double>();sampled.channels().forEach((key,value)->{if(key.startsWith("face."))facialChannels.put(key,value);});
   var headAim=ImportedActorChannels.decode(facialChannels,Map.of(),new ImportedActorChannels.FaceDefaults(false,0,0,0,0,0),true,sampled.channels().containsKey("transition.worldX"),recipe.enabled(Avatars.Parameter.MODEL_ROOT_COORDINATES)?sampled.channels().getOrDefault("transition.entryWeight",1D).floatValue():1).face().headAim();
   var headChannels=Map.of("aimHead",headAim.enabled()?1D:0D,"headYaw",(double)headAim.yawDegrees(),"headPitch",(double)headAim.pitchDegrees());
   ActorState physics=actors.get(actor.getUUID());if(physics==null||!physics.token.equals(binding.token())||!physics.hash.equals(binding.profileHash())){physics=new ActorState(binding,actor.getUUID());actors.put(actor.getUUID(),physics);}
   boolean binary32Seen=typedPhysics(physics.body,initialSamples.stream().anyMatch(sample->!sample.binary32().isEmpty()));
   final ActorState evaluatedPhysics=physics;
   if(physics.dynamics.tick!=actor.tickCount){physics.dynamics.tick=actor.tickCount;physics.body.tick(new ActorMotionInput(worldRoot.worldX(),worldRoot.worldY(),worldRoot.worldZ(),worldRoot.yaw(),actor.tickCount),settings.breast,authoredPose);}
   if(binary32Seen)validatePhysics(physics.body);
   boolean hair=recipe.enabled(Avatars.Parameter.HAIR_ENABLED)&&state.showHat&&!state.isInvisible&&!state.isSpectator;
   float motion=(float)recipe.value(Avatars.Parameter.HAIR_MOTION),damping=(float)recipe.value(Avatars.Parameter.HAIR_DAMPING);
   if(hair)physics.hair.tick(actor.tickCount,actor.getYHeadRot(),motion,damping);
   int overlay=ClientDeformableAvatarFrame.sourceOverlay();
   final HairFrameInput[] frozenHair={null};final ImportedHumanoidProfile.ConfiguredPoseEffect[] frozenEffect={null};
   var body=(slim?physics.slim:physics.wide).evaluateEffects(settings,evaluatedPose,physics.body,partial,state.showHat,state.showJacket,Set.of(),deformation==null?null:deformation.dent(),head->{
    if(!hair)return null;
    var tilt=evaluatedPhysics.hair.tilt.sample(actor.tickCount+(double)partial,HairTiltMotion.localDown(new Matrix4f(),new Matrix4f(head.getPositionMatrix())),motion,damping);
    return frozenHair[0]=new HairFrameInput(actor.tickCount,actor.getId(),actor.getDeltaMovement().horizontalDistance(),evaluatedPhysics.hair.sample(partial),tilt.x,tilt.y);
   },hair?AvatarRecipeInputs.hair(recipe):null,null,0,actor.getId(),headChannels,state.lightCoords,overlay,deformation,captureEffect(freeTouch==null?null:freeTouch.configuredEffect(),frozenEffect));
   if(binary32Seen)validateRender(body);
   var frozenPose=new HashMap<String,dev.expertbridge.avatar.model.BoneTransform>();evaluatedPose.forEach((k,v)->frozenPose.put(k,v.copy()));previewInputs.put(actor.getUUID(),new PreviewInput(Map.copyOf(frozenPose),copyPhysics(physics.body),partial,Map.copyOf(headChannels),deformation,frozenEffect[0],frozenHair[0]==null?new HairFrameInput(actor.tickCount,actor.getId(),actor.getDeltaMovement().horizontalDistance(),0,0,0):frozenHair[0],frozenHair[0]!=null));
   // Exact non-contact recipe expansion is bounded; contact budget negotiation is a separate feature.
   var result=new ClientDeformableAvatarFrame(body,state,state.lightCoords,frame,262144,new AvatarForegroundTransform(worldRoot,state.isCrouching,ordinary),dev.expertbridge.api.AvatarEquipmentLighting.enabled(profile));
   if(!ClientAvatars.initialFrameEvaluated(initialFrame))return;initialCommitted=true;frames.put(actor.getUUID(),new Cached(binding,profile,result,worldRoot,sampled.channels()));states.put(state,result);
   if(ClientAvatarContactControl.interested(binding.actor())){
    float scale=worldRoot.scale();var world=result.transform().matrix(AvatarForegroundTransform.Space.CONTACT);
    ClientAvatarContactControl.frame(binding.actor(),new ClientAvatarContactControl.FrameInput(result,authoredPose,new org.joml.Vector3d(worldRoot.worldX(),worldRoot.worldY(),worldRoot.worldZ()),worldRoot.yaw(),slim,world,scale,slim?3:4,(float)recipe.value(Avatars.Parameter.ARM_DEPTH),settings.breast,!state.isInvisible&&!state.isSpectator,actor.tickCount+(double)partial));
   }
  }catch(IllegalArgumentException invalid){states.remove(state);com.mojang.logging.LogUtils.getLogger().warn("Avatar evaluation rejected: {}",invalid.getMessage());}
  finally{if(initialFrame!=null&&initialFrame.gate()!=null&&!initialCommitted){state.x=nativeX;state.y=nativeY;state.z=nativeZ;state.bodyRot=nativeYaw;state.scale=nativeScale;states.remove(state);frames.remove(actor.getUUID());previewInputs.remove(actor.getUUID());}}
 }
 /** History follows the shared physics object across binding/profile changes, without retaining evicted actors. */
 private static boolean typedPhysics(BodyPhysics body,boolean typed){if(typed)typedPhysics.add(body);return typedPhysics.contains(body);}
 private static void validatePhysics(BodyPhysics p){for(float v:new float[]{p.breastBounce,p.breastBounceO,p.breastBounceR,p.breastBounceRO,p.breastSway,p.breastSwayO,p.breastSwayR,p.breastSwayRO})if(!Float.isFinite(v))throw new IllegalArgumentException("Source-nonfinite avatar physics output");}
 private static void validateRender(ImportedHumanoidProfile.BodyFrame body){
  for(var bone:body.pose().bones().values())for(float value:new float[]{bone.x(),bone.y(),bone.z(),bone.pitch(),bone.yaw(),bone.roll(),bone.sx(),bone.sy(),bone.sz()})if(!Float.isFinite(value))throw new IllegalArgumentException("Source-nonfinite avatar final rig");
  for(var bone:dev.expertbridge.avatar.model.NpcBone.values())validateFrame(body.pose().frame(bone));
  validateFrame(body.rightBreast());validateFrame(body.leftBreast());
 }
 private static void validateFrame(MeshFrame frame){if(!frame.getPositionMatrix().isFinite()||!frame.getNormalMatrix().isFinite())throw new IllegalArgumentException("Source-nonfinite avatar render transform");}
 private static void placement(AvatarRenderState state,ClientAvatarRoot.Root root){ClientAvatarRoot.validate(root);state.x=root.worldX();state.y=root.worldY();state.z=root.worldZ();state.bodyRot=root.yaw();state.scale=root.scale()/.9375f;}

}
