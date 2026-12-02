package dev.expertbridge.client;
import java.util.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.model.geom.*;
import net.minecraft.client.model.geom.builders.*;
import net.minecraft.core.Direction;
import dev.expertbridge.avatar.mesh.*;
import dev.expertbridge.avatar.model.*;
import dev.expertbridge.avatar.physics.SurfaceDent;
import static dev.expertbridge.avatar.mesh.TorsoMesh.*;
/** Bridge-native compatibility recipe evaluator. Private model data only; never writes PlayerModel.
 * Methods are extracted from original active SharedBodyModel/AvatarRig, see native-body provenance. */
public final class ImportedHumanoidProfile {
 private static final BoneTransform IDENTITY=new BoneTransform();
 private final ModelPart root;
 private final Map<String,ModelPart> bones=new HashMap<>();
 private final Map<String,float[]> defaults=new HashMap<>();
 private final List<ModelPart> flatOuterParts=new ArrayList<>();
 private ModelPart bodyBase,bodyOuter,chestBase,chestOuter,headOuter,waistJoint,rightElbowJoint,leftElbowJoint,rightKneeJoint,leftKneeJoint,rightBreast,leftBreast,rightBreastJacket,leftBreastJacket;
 private boolean continuousLimbs=true,currentSkinLayers3d=false,adaptiveChestOuter,waistJointAllowed;
 private float continuousArmWidth,continuousArmTextureWidth,renderPartialTick;
 private int currentSkinScale=1;private String currentSkinKey="";
 private ModelShapeData currentModelShape;private BreastData currentBreastData;private SurfaceDent strokeDent;
 public static final class Settings {
  public final boolean slim;public final BreastData breast;public final ModelShapeData modelShape;public final String rootPivot;public final float pivotX,pivotY,pivotZ;
  public Settings(boolean slim,BreastData breast,ModelShapeData shape,RootPivot pivot,float px,float py,float pz){this.slim=slim;this.breast=Objects.requireNonNull(breast);modelShape=Objects.requireNonNull(shape);rootPivot=Objects.requireNonNull(pivot).id;pivotX=px;pivotY=py;pivotZ=pz;}
 }
 public record BodyFrame(MeshBuffer body,MeshBuffer hair,MeshBuffer firstPersonBody,MeshBuffer leftArm,MeshBuffer rightArm,MeshBuffer rightVolume,MeshBuffer leftVolume,RigPoseSnapshot pose,MeshFrame rightBreast,MeshFrame leftBreast,Set<String> hidden) {public BodyFrame{hidden=Set.copyOf(hidden);}}
 public static ImportedHumanoidProfile create(boolean slim){return new ImportedHumanoidProfile(createLayer(slim).bakeRoot());}
 public BodyFrame evaluate(Settings settings,Map<String,BoneTransform> pose,BodyPhysics physics,float partial,boolean hat,boolean jacket,Set<String> hidden,SurfaceDent dent,HairFrameInput hairFrame,HairSettingsInput hairSettings,int light,int overlay){return evaluate(settings,pose,physics,partial,hat,jacket,hidden,dent,hairFrame,hairSettings,null,0,0,light,overlay);}
 public BodyFrame evaluate(Settings settings,Map<String,BoneTransform> pose,BodyPhysics physics,float partial,boolean hat,boolean jacket,Set<String> hidden,SurfaceDent dent,HairFrameInput hairFrame,HairSettingsInput hairSettings,ConfiguredPoseEffect reaction,float headStrength,int seed,int light,int overlay){return evaluateFinal(settings,pose,physics,partial,hat,jacket,hidden,dent,ignored->hairFrame,hairSettings,reaction,headStrength,seed,Map.of(),light,overlay);}
 public BodyFrame evaluateFinal(Settings settings,Map<String,BoneTransform> pose,BodyPhysics physics,float partial,boolean hat,boolean jacket,Set<String> hidden,SurfaceDent dent,java.util.function.Function<MeshFrame,HairFrameInput> hairEvaluation,HairSettingsInput hairSettings,ConfiguredPoseEffect reaction,float headStrength,int seed,Map<String,Double> face,int light,int overlay){return evaluateContact(settings,pose,physics,partial,hat,jacket,hidden,dent,hairEvaluation,hairSettings,reaction,headStrength,seed,face,light,overlay,null);}
 public BodyFrame evaluateContact(Settings settings,Map<String,BoneTransform> pose,BodyPhysics physics,float partial,boolean hat,boolean jacket,Set<String> hidden,SurfaceDent dent,java.util.function.Function<MeshFrame,HairFrameInput> hairEvaluation,HairSettingsInput hairSettings,ConfiguredPoseEffect reaction,float headStrength,int seed,Map<String,Double> face,int light,int overlay,dev.expertbridge.avatar.contact.ContactOutput contact){return evaluateEffects(settings,pose,physics,partial,hat,jacket,hidden,dent,hairEvaluation,hairSettings,reaction,headStrength,seed,face,light,overlay,contact,null);}
 @FunctionalInterface public interface ConfiguredPoseEffect {void apply(Map<String,BonePose> pose);}
 public BodyFrame evaluateEffects(Settings settings,Map<String,BoneTransform> pose,BodyPhysics physics,float partial,boolean hat,boolean jacket,Set<String> hidden,SurfaceDent dent,java.util.function.Function<MeshFrame,HairFrameInput> hairEvaluation,HairSettingsInput hairSettings,ConfiguredPoseEffect reaction,float headStrength,int seed,Map<String,Double> face,int light,int overlay,dev.expertbridge.avatar.contact.ContactOutput contact,ConfiguredPoseEffect effect){
  configure(settings,pose,partial,physics,hat,jacket);
  if(face.getOrDefault("aimHead",0D)>.5){ModelPart head=bones.get("head");float entry=face.getOrDefault("headEntry",1D).floatValue();head.yRot=(float)Math.toRadians(face.getOrDefault("headYaw",0D))*entry;head.xRot=(float)Math.toRadians(face.getOrDefault("headPitch",0D))*entry;}
  if(effect!=null)applyConfiguredEffect(effect);
  if(contact!=null){
   var r=contact.part(false);var l=contact.part(true);
   rightBreast.xScale*=r.scaleX();rightBreast.yScale*=r.scaleY();rightBreast.zScale*=r.scaleZ();rightBreast.xRot+=r.pitchRadians();rightBreast.zRot+=r.rollRadians();
   leftBreast.xScale*=l.scaleX();leftBreast.yScale*=l.scaleY();leftBreast.zScale*=l.scaleZ();leftBreast.xRot+=l.pitchRadians();leftBreast.zRot+=l.rollRadians();
   var h=contact.head();var head=bones.get("head");head.yRot+=h.yawRadians();head.xRot+=h.pitchRadians();head.zRot+=h.rollRadians();
  }
  if(reaction!=null)applyConfiguredEffect(reaction);
  if(dent!=null&&dent.depth>1e-7)protectStrokeJoints(dent);
  for(var entry:bones.entrySet())entry.getValue().visible=!hidden.contains(entry.getKey());
  PoseStack headStack=new PoseStack();translateToBone(NpcBone.HEAD,headStack);HairFrameInput hairFrame=hairEvaluation.apply(frame(headStack));
  if(hairFrame!=null&&hairSettings!=null)headOuter.visible=false;
  MeshBuffer.Builder body=new MeshBuffer.Builder();VertexSink sink=body;
  if(dent!=null&&dent.depth>1e-7)sink=new SurfaceDentMesh().begin(body,new Matrix4f(),dent);
  PoseStack stack=new PoseStack();drawBody(stack,sink,light,overlay);
  Map<String,BonePose> finalBones=new HashMap<>();bones.forEach((id,part)->finalBones.put(id,bone(part)));RigPoseSnapshot snapshot=RigPoseSnapshot.copyOf(finalBones);
  MeshBuffer.Builder hair=new MeshBuffer.Builder();if(hairFrame!=null&&hairSettings!=null&&bones.get("head").visible)HairMesh.renderHairRig(new TransformStack(snapshot.frame(NpcBone.HEAD)),hair,light,hairFrame,hairSettings,partial);
  // Additional views are emitted from the identical already-configured pose; no sampler/physics step.
  MeshBuffer.Builder firstPerson=new MeshBuffer.Builder(),leftArm=new MeshBuffer.Builder(),rightArm=new MeshBuffer.Builder();
  ModelPart head=bones.get("head");boolean headVisible=head.visible;head.visible=false;
  try{drawBody(new PoseStack(),deformed(firstPerson,dent),light,overlay);}finally{head.visible=headVisible;}
  renderContinuousLimb(new PoseStack(),deformed(leftArm,dent),NpcBone.LEFT_ARM,NpcBone.LEFT_FOREARM,true,false,32,48,48,48,light,overlay,-1);
  renderContinuousLimb(new PoseStack(),deformed(rightArm,dent),NpcBone.RIGHT_ARM,NpcBone.RIGHT_FOREARM,true,true,40,16,40,32,light,overlay,-1);
  MeshBuffer.Builder rightVolume=new MeshBuffer.Builder(),leftVolume=new MeshBuffer.Builder();
  if(rightBreast.visible&&leftBreast.visible&&!rightBreast.skipDraw&&!leftBreast.skipDraw){
   renderBreastHalf(new PoseStack(),rightVolume,light,overlay,-1,bones.get("body"),bones.get("chest"),rightBreast,true,rightBreastJacket.visible&&!rightBreastJacket.skipDraw);
   renderBreastHalf(new PoseStack(),leftVolume,light,overlay,-1,bones.get("body"),bones.get("chest"),leftBreast,false,leftBreastJacket.visible&&!leftBreastJacket.skipDraw);
  }
  // Source armor tests each breast part's final visible/hidden flags, not only preview masks.
  // Keep the transform frames for contacts/validation, but freeze visibility for every armor view.
  var frozenHidden=new HashSet<>(hidden);
  if(!rightBreast.visible||rightBreast.skipDraw)frozenHidden.add("right_breast");
  if(!leftBreast.visible||leftBreast.skipDraw)frozenHidden.add("left_breast");
  return new BodyFrame(body.snapshot(),hair.snapshot(),firstPerson.snapshot(),leftArm.snapshot(),rightArm.snapshot(),rightVolume.snapshot(),leftVolume.snapshot(),snapshot,breastFrame(snapshot,rightBreast),breastFrame(snapshot,leftBreast),frozenHidden);
 }
 public record NativeAppearance(MeshBuffer breasts,MeshBuffer hair,ClientAvatarEquipment.ArmorPose armor){}
 /** Original BreastLayer: empty rig pose + zero root/body/chest rotation, under native torso. */
 public NativeAppearance evaluateNativeAppearance(Settings settings,BodyPhysics physics,float partial,boolean jacket,MeshFrame torso,MeshFrame nativeHead,HairFrameInput hairFrame,HairSettingsInput hairSettings,int light,int overlay){
  settings=new Settings(settings.slim,settings.breast,new ModelShapeData(),RootPivot.CENTER,0,0,0);
  configure(settings,Map.of(),partial,physics,true,jacket);
  root.x=root.y=root.z=root.xRot=root.yRot=root.zRot=0;
  var body=bones.get("body");var chest=bones.get("chest");body.xRot=body.yRot=body.zRot=chest.xRot=chest.yRot=chest.zRot=0;
  PoseStack stack=new PoseStack();stack.mulPose(new Matrix4f(torso.getPositionMatrix()));
  MeshBuffer.Builder breastMesh=new MeshBuffer.Builder();renderBreastGeometry(stack,breastMesh,light,overlay,-1);
  Map<String,BonePose> parts=new HashMap<>();bones.forEach((id,part)->parts.put(id,bone(part)));var rig=RigPoseSnapshot.copyOf(parts);
  MeshFrame right=compose(torso,breastFrame(rig,rightBreast)),left=compose(torso,breastFrame(rig,leftBreast));
  var hidden=settings.breast.enabled?Set.<String>of():Set.of("right_breast","left_breast");
  var armor=new ClientAvatarEquipment.ArmorPose(rig,hidden,right,left,true);
  MeshBuffer.Builder hair=new MeshBuffer.Builder();if(hairFrame!=null&&hairSettings!=null)HairMesh.renderHairRig(new TransformStack(nativeHead),hair,light,hairFrame,hairSettings,partial);
  return new NativeAppearance(breastMesh.snapshot(),hair.snapshot(),armor);
 }
 private static MeshFrame compose(MeshFrame a,MeshFrame b){var m=new Matrix4f(a.getPositionMatrix()).mul(b.getPositionMatrix());return new MeshFrame(m,new org.joml.Matrix3f(m).invert().transpose());}
 public record PreviewHead(MeshBuffer head,MeshBuffer hair){}
 /** Local head geometry only. Display yaw/pitch and gravity are supplied by the preview owner. */
 public PreviewHead evaluatePreviewHead(Settings settings,HairFrameInput hairFrame,HairSettingsInput hairSettings,int light,int overlay){return evaluatePreviewHead(settings,hairFrame,hairSettings,light,overlay,0);}
 public PreviewHead evaluatePreviewHead(Settings settings,HairFrameInput hairFrame,HairSettingsInput hairSettings,int light,int overlay,float partial){
  configure(settings,Map.of(),0,new BodyPhysics(),true,false);
  ModelPart head=bones.get("head");head.x=0;head.y=0;head.z=0;head.xRot=0;head.yRot=0;head.zRot=0;head.xScale=1;head.yScale=1;head.zScale=1;
  head.visible=true;headOuter.visible=false;
  MeshBuffer.Builder skin=new MeshBuffer.Builder(),hair=new MeshBuffer.Builder();
  NativeProfileConsumer.part(head,new PoseStack(),skin,light,overlay,-1);
  if(hairFrame!=null&&hairSettings!=null){PoseStack poses=new PoseStack();head.translateAndRotate(poses);HairMesh.renderHairRig(new TransformStack(frame(poses)),hair,light,hairFrame,hairSettings,partial);}
  else {
   // The outer skin layer is cutout, never solid: transparent hat texels must not erase
   // the base head in the GUI target. Reuse the existing cutout pass when hair is off.
   headOuter.visible=true;PoseStack poses=new PoseStack();head.translateAndRotate(poses);
   NativeProfileConsumer.part(headOuter,poses,hair,light,overlay,-1);
  }
  return new PreviewHead(skin.snapshot(),hair.snapshot());
 }
 private void applyConfiguredEffect(ConfiguredPoseEffect effect){
  Map<String,ModelPart> parts=new HashMap<>(bones);parts.put("right_breast",rightBreast);parts.put("left_breast",leftBreast);
  Map<String,BonePose> copy=new HashMap<>();parts.forEach((key,part)->copy.put(key,bone(part)));effect.apply(Collections.unmodifiableMap(copy));
  copy.forEach((key,value)->{for(float f:new float[]{value.pivotX,value.pivotY,value.pivotZ,value.pitch,value.yaw,value.roll,value.xScale,value.yScale,value.zScale})if(!Float.isFinite(f))throw new IllegalArgumentException("Configured pose effect nonfinite");});
  copy.forEach((key,value)->{ModelPart part=parts.get(key);part.x=value.pivotX;part.y=value.pivotY;part.z=value.pivotZ;part.xRot=value.pitch;part.yRot=value.yaw;part.zRot=value.roll;part.xScale=value.xScale;part.yScale=value.yScale;part.zScale=value.zScale;});
 }
 private static MeshFrame breastFrame(RigPoseSnapshot pose,ModelPart breast){Matrix4f m=new Matrix4f(pose.frame(NpcBone.CHEST).getPositionMatrix()).translate(breast.x/16,breast.y/16,breast.z/16).rotateZYX(breast.zRot,breast.yRot,breast.xRot).scale(breast.xScale,breast.yScale,breast.zScale);return new MeshFrame(m,new org.joml.Matrix3f(m).invert().transpose());}
 private static MeshFrame frame(PoseStack stack){return new MeshFrame(stack.last().pose(),stack.last().normal());}
 private static BonePose bone(ModelPart part){BonePose b=new BonePose();b.pivotX=part.x;b.pivotY=part.y;b.pivotZ=part.z;b.pitch=part.xRot;b.yaw=part.yRot;b.roll=part.zRot;b.xScale=part.xScale;b.yScale=part.yScale;b.zScale=part.zScale;return b;}
 private ModelPart bonePart(NpcBone id){return bones.get(id.id);}
 private VertexSink dentBuffer(PoseStack stack,VertexSink out,String bone){return out;}
 private static VertexSink deformed(VertexSink sink,SurfaceDent dent){return dent!=null&&dent.depth>1e-7?new SurfaceDentMesh().begin(sink,new Matrix4f(),dent):sink;}
 private void drawBody(PoseStack stack,VertexSink sink,int light,int overlay){renderContinuousRig(stack,sink,light,overlay,-1);renderShapedTorsoBase(stack,sink,light,overlay,-1);renderPelvisBottom(stack,sink,light,overlay,-1);renderAdaptiveChestOuter(stack,sink,light,overlay,-1);renderWaistConnector(stack,sink,light,overlay,-1);renderBreastGeometry(stack,sink,light,overlay,-1);}
   public ImportedHumanoidProfile(ModelPart root) {
      this.root = root;
      this.bones.put(NpcBone.ROOT.id, root);
      ModelPart body = root.getChild(NpcBone.BODY.id);
      this.bodyBase = body.getChild("base");
      this.bodyOuter = body.getChild("outer");
      ModelPart chest = body.getChild(NpcBone.CHEST.id);
      this.waistJoint = body.getChild("waist_joint");
      this.chestBase = chest.getChild("base");
      this.chestOuter = chest.getChild("outer");
      this.bones.put(NpcBone.BODY.id, body);
      this.bones.put(NpcBone.CHEST.id, chest);
      this.bones.put(NpcBone.HEAD.id, chest.getChild(NpcBone.HEAD.id));
      this.headOuter = this.bones.get(NpcBone.HEAD.id).getChild("outer");
      ModelPart rArm = chest.getChild(NpcBone.RIGHT_ARM.id);
      ModelPart lArm = chest.getChild(NpcBone.LEFT_ARM.id);
      this.rightElbowJoint = rArm.getChild("elbow_joint");
      this.leftElbowJoint = lArm.getChild("elbow_joint");
      this.bones.put(NpcBone.RIGHT_ARM.id, rArm);
      this.bones.put(NpcBone.LEFT_ARM.id, lArm);
      this.bones.put(NpcBone.RIGHT_FOREARM.id, rArm.getChild(NpcBone.RIGHT_FOREARM.id));
      this.bones.put(NpcBone.LEFT_FOREARM.id, lArm.getChild(NpcBone.LEFT_FOREARM.id));
      ModelPart rLeg = root.getChild(NpcBone.RIGHT_LEG.id);
      ModelPart lLeg = root.getChild(NpcBone.LEFT_LEG.id);
      this.rightKneeJoint = rLeg.getChild("knee_joint");
      this.leftKneeJoint = lLeg.getChild("knee_joint");
      this.bones.put(NpcBone.RIGHT_LEG.id, rLeg);
      this.bones.put(NpcBone.LEFT_LEG.id, lLeg);
      this.bones.put(NpcBone.RIGHT_SHIN.id, rLeg.getChild(NpcBone.RIGHT_SHIN.id));
      this.bones.put(NpcBone.LEFT_SHIN.id, lLeg.getChild(NpcBone.LEFT_SHIN.id));
      this.flatOuterParts.add(body.getChild("outer"));
      this.flatOuterParts.add(chest.getChild("outer"));
      this.flatOuterParts.add(this.headOuter);
      this.rightBreast = chest.getChild("right_breast");
      this.leftBreast = chest.getChild("left_breast");
      this.rightBreastJacket = this.rightBreast.getChild("right_breast_jacket");
      this.leftBreastJacket = this.leftBreast.getChild("left_breast_jacket");
      this.bones.forEach((id, part) -> this.defaults.put(id, new float[]{part.x, part.y, part.z}));
   }

   public static LayerDefinition createLayer(boolean slim) {
      return createLayer(slim ? 3.0F : 4.0F);
   }

   public static LayerDefinition createLayer(float requestedArmWidth) {
      MeshDefinition mesh = new MeshDefinition();
      PartDefinition root = mesh.getRoot();
      CubeDeformation none = CubeDeformation.NONE;
      CubeDeformation outer = new CubeDeformation(0.25F);
      CubeDeformation overlap = new CubeDeformation(-0.02F, 0.0F, -0.02F);
      CubeDeformation overlapOuter = new CubeDeformation(0.23F, 0.25F, 0.23F);
      CubeDeformation torsoOuter = new CubeDeformation(0.25F, 0.0F, 0.25F);
      CubeDeformation joint = new CubeDeformation(-0.04F, 0.0F, -0.04F);
      CubeDeformation jointOuter = new CubeDeformation(0.2F, 0.2F, 0.2F);
      EnumSet<Direction> bodyFaces = EnumSet.allOf(Direction.class);
      bodyFaces.remove(Direction.DOWN);
      bodyFaces.remove(Direction.UP);
      EnumSet<Direction> chestFaces = EnumSet.allOf(Direction.class);
      chestFaces.remove(Direction.UP);
      EnumSet<Direction> jointFaces = EnumSet.allOf(Direction.class);
      jointFaces.remove(Direction.UP);
      jointFaces.remove(Direction.DOWN);
      PartDefinition body = root.addOrReplaceChild("body", CubeListBuilder.create(), PartPose.offset(0.0F, 12.0F, 0.0F));
      body.addOrReplaceChild("base", CubeListBuilder.create().texOffs(16, 22).addBox(-4.0F, -6.0F, -2.0F, 8.0F, 6.0F, 4.0F, bodyFaces), PartPose.ZERO);
      body.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(16, 38).addBox(-4.0F, -6.0F, -2.0F, 8.0F, 6.0F, 4.0F, torsoOuter), PartPose.ZERO);
      PartDefinition waistJoint = body.addOrReplaceChild(
         "waist_joint", CubeListBuilder.create().texOffs(16, 21).addBox(-4.0F, -1.0F, -2.0F, 8.0F, 2.0F, 4.0F, joint), PartPose.offset(0.0F, -6.0F, 0.0F)
      );
      waistJoint.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(16, 37).addBox(-4.0F, -1.0F, -2.0F, 8.0F, 2.0F, 4.0F, jointOuter), PartPose.ZERO);
      PartDefinition chest = body.addOrReplaceChild("chest", CubeListBuilder.create(), PartPose.offset(0.0F, -6.0F, 0.0F));
      chest.addOrReplaceChild("base", CubeListBuilder.create().texOffs(16, 16).addBox(-4.0F, -6.0F, -2.0F, 8.0F, 6.0F, 4.0F, chestFaces), PartPose.ZERO);
      chest.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(16, 32).addBox(-4.0F, -6.0F, -2.0F, 8.0F, 6.0F, 4.0F, torsoOuter), PartPose.ZERO);
      PartDefinition head = chest.addOrReplaceChild(
         "head", CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F, none), PartPose.offset(0.0F, -6.0F, 0.0F)
      );
      head.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(32, 0).addBox(-4.0F, -8.0F, -4.0F, 8.0F, 8.0F, 8.0F, new CubeDeformation(0.5F)), PartPose.ZERO);
      float armW = ProfileMath.clamp(requestedArmWidth, 2.0F, 4.0F);
      float rArmX = 1.0F - armW;
      float armY = 4.0F - armW * 0.5F;
      PartDefinition rArm = chest.addOrReplaceChild(
         "right_arm", CubeListBuilder.create().texOffs(40, 16).addBox(rArmX, -2.0F, -2.0F, armW, 7.0F, 4.0F, none), PartPose.offset(-5.0F, armY - 6.0F, 0.0F)
      );
      rArm.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(40, 32).addBox(rArmX, -2.0F, -2.0F, armW, 7.0F, 4.0F, outer), PartPose.ZERO);
      rArm.addOrReplaceChild("shoulder_fill", CubeListBuilder.create(), PartPose.ZERO);
      rArm.addOrReplaceChild("shoulder_fill_outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition rElbow = rArm.addOrReplaceChild(
         "elbow_joint",
         CubeListBuilder.create().texOffs(40, 21).addBox(rArmX + 0.2F, -0.55F, -1.55F, armW - 0.4F, 1.1F, 3.1F, jointFaces),
         PartPose.offset(0.0F, 4.0F, 0.0F)
      );
      rElbow.addOrReplaceChild("outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition rForearm = rArm.addOrReplaceChild(
         "right_forearm", CubeListBuilder.create().texOffs(40, 21).addBox(rArmX, -1.0F, -2.0F, armW, 7.0F, 4.0F, overlap), PartPose.offset(0.0F, 4.0F, 0.0F)
      );
      rForearm.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(40, 37).addBox(rArmX, -1.0F, -2.0F, armW, 7.0F, 4.0F, overlapOuter), PartPose.ZERO);
      PartDefinition lArm = chest.addOrReplaceChild(
         "left_arm", CubeListBuilder.create().texOffs(32, 48).addBox(-1.0F, -2.0F, -2.0F, armW, 7.0F, 4.0F, none), PartPose.offset(5.0F, armY - 6.0F, 0.0F)
      );
      lArm.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(48, 48).addBox(-1.0F, -2.0F, -2.0F, armW, 7.0F, 4.0F, outer), PartPose.ZERO);
      lArm.addOrReplaceChild("shoulder_fill", CubeListBuilder.create(), PartPose.ZERO);
      lArm.addOrReplaceChild("shoulder_fill_outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition lElbow = lArm.addOrReplaceChild(
         "elbow_joint",
         CubeListBuilder.create().texOffs(32, 53).addBox(-0.8F, -0.55F, -1.55F, armW - 0.4F, 1.1F, 3.1F, jointFaces),
         PartPose.offset(0.0F, 4.0F, 0.0F)
      );
      lElbow.addOrReplaceChild("outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition lForearm = lArm.addOrReplaceChild(
         "left_forearm", CubeListBuilder.create().texOffs(32, 53).addBox(-1.0F, -1.0F, -2.0F, armW, 7.0F, 4.0F, overlap), PartPose.offset(0.0F, 4.0F, 0.0F)
      );
      lForearm.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(48, 53).addBox(-1.0F, -1.0F, -2.0F, armW, 7.0F, 4.0F, overlapOuter), PartPose.ZERO);
      PartDefinition rLeg = root.addOrReplaceChild(
         "right_leg", CubeListBuilder.create().texOffs(0, 16).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 7.0F, 4.0F, none), PartPose.offset(-1.9F, 12.0F, 0.0F)
      );
      rLeg.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(0, 32).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 7.0F, 4.0F, outer), PartPose.ZERO);
      rLeg.addOrReplaceChild("hip_fill", CubeListBuilder.create(), PartPose.ZERO);
      rLeg.addOrReplaceChild("hip_fill_outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition rKnee = rLeg.addOrReplaceChild(
         "knee_joint", CubeListBuilder.create().texOffs(0, 21).addBox(-1.55F, -0.55F, -1.55F, 3.1F, 1.1F, 3.1F, jointFaces), PartPose.offset(0.0F, 6.0F, 0.0F)
      );
      rKnee.addOrReplaceChild("outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition rShin = rLeg.addOrReplaceChild(
         "right_shin", CubeListBuilder.create().texOffs(0, 21).addBox(-2.0F, -1.0F, -2.0F, 4.0F, 7.0F, 4.0F, overlap), PartPose.offset(0.0F, 6.0F, 0.0F)
      );
      rShin.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(0, 37).addBox(-2.0F, -1.0F, -2.0F, 4.0F, 7.0F, 4.0F, overlapOuter), PartPose.ZERO);
      PartDefinition lLeg = root.addOrReplaceChild(
         "left_leg", CubeListBuilder.create().texOffs(16, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 7.0F, 4.0F, none), PartPose.offset(1.9F, 12.0F, 0.0F)
      );
      lLeg.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(0, 48).addBox(-2.0F, 0.0F, -2.0F, 4.0F, 7.0F, 4.0F, outer), PartPose.ZERO);
      lLeg.addOrReplaceChild("hip_fill", CubeListBuilder.create(), PartPose.ZERO);
      lLeg.addOrReplaceChild("hip_fill_outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition lKnee = lLeg.addOrReplaceChild(
         "knee_joint",
         CubeListBuilder.create().texOffs(16, 53).addBox(-1.55F, -0.55F, -1.55F, 3.1F, 1.1F, 3.1F, jointFaces),
         PartPose.offset(0.0F, 6.0F, 0.0F)
      );
      lKnee.addOrReplaceChild("outer", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition lShin = lLeg.addOrReplaceChild(
         "left_shin", CubeListBuilder.create().texOffs(16, 53).addBox(-2.0F, -1.0F, -2.0F, 4.0F, 7.0F, 4.0F, overlap), PartPose.offset(0.0F, 6.0F, 0.0F)
      );
      lShin.addOrReplaceChild("outer", CubeListBuilder.create().texOffs(0, 53).addBox(-2.0F, -1.0F, -2.0F, 4.0F, 7.0F, 4.0F, overlapOuter), PartPose.ZERO);
      PartDefinition rBreast = chest.addOrReplaceChild("right_breast", CubeListBuilder.create(), PartPose.offset(0.0F, -4.5F, -2.0F));
      rBreast.addOrReplaceChild("right_breast_jacket", CubeListBuilder.create(), PartPose.ZERO);
      PartDefinition lBreast = chest.addOrReplaceChild("left_breast", CubeListBuilder.create(), PartPose.offset(0.0F, -4.5F, -2.0F));
      lBreast.addOrReplaceChild("left_breast_jacket", CubeListBuilder.create(), PartPose.ZERO);
      return LayerDefinition.create(mesh, 64, 64);
   }

   protected void setBuiltInGeometryHidden(boolean hidden) {
      this.bones.values().forEach(partx -> partx.skipDraw = hidden);
      ModelPart[] parts = new ModelPart[]{
         this.bodyBase,
         this.bodyOuter,
         this.chestBase,
         this.chestOuter,
         this.headOuter,
         this.waistJoint,
         this.waistJoint.getChild("outer"),
         this.rightElbowJoint,
         this.rightElbowJoint.getChild("outer"),
         this.leftElbowJoint,
         this.leftElbowJoint.getChild("outer"),
         this.rightKneeJoint,
         this.rightKneeJoint.getChild("outer"),
         this.leftKneeJoint,
         this.leftKneeJoint.getChild("outer"),
         this.rightBreast,
         this.leftBreast,
         this.rightBreastJacket,
         this.leftBreastJacket,
         this.bones.get(NpcBone.RIGHT_ARM.id).getChild("outer"),
         this.bones.get(NpcBone.LEFT_ARM.id).getChild("outer"),
         this.bones.get(NpcBone.RIGHT_ARM.id).getChild("shoulder_fill"),
         this.bones.get(NpcBone.RIGHT_ARM.id).getChild("shoulder_fill_outer"),
         this.bones.get(NpcBone.LEFT_ARM.id).getChild("shoulder_fill"),
         this.bones.get(NpcBone.LEFT_ARM.id).getChild("shoulder_fill_outer"),
         this.bones.get(NpcBone.RIGHT_FOREARM.id).getChild("outer"),
         this.bones.get(NpcBone.LEFT_FOREARM.id).getChild("outer"),
         this.bones.get(NpcBone.RIGHT_LEG.id).getChild("outer"),
         this.bones.get(NpcBone.LEFT_LEG.id).getChild("outer"),
         this.bones.get(NpcBone.RIGHT_LEG.id).getChild("hip_fill"),
         this.bones.get(NpcBone.RIGHT_LEG.id).getChild("hip_fill_outer"),
         this.bones.get(NpcBone.LEFT_LEG.id).getChild("hip_fill"),
         this.bones.get(NpcBone.LEFT_LEG.id).getChild("hip_fill_outer"),
         this.bones.get(NpcBone.RIGHT_SHIN.id).getChild("outer"),
         this.bones.get(NpcBone.LEFT_SHIN.id).getChild("outer")
      };

      for (ModelPart part : parts) {
         if (part != null) {
            part.skipDraw = hidden;
         }
      }
   }

   protected void applyModelShape(Settings data) {
      if (data.modelShape != null) {
         data.modelShape.normalize();
         float armDepthScale = data.modelShape.armDepth / 4.0F;
         ModelPart rightArm = this.bones.get(NpcBone.RIGHT_ARM.id);
         ModelPart leftArm = this.bones.get(NpcBone.LEFT_ARM.id);
         if (rightArm != null) {
            rightArm.y = rightArm.y - data.modelShape.armPivotHeight;
            float t = ProfileMath.clamp((rightArm.y + 6.0F) / 6.0F, 0.0F, 1.0F);
            float widthAtAxis = lerp(t, data.modelShape.torsoWidth, data.modelShape.waistWidth);
            rightArm.x -= (widthAtAxis - 8.0F) * 0.5F;
            if (!this.continuousLimbs) {
               rightArm.zScale *= armDepthScale;
            }
         }

         if (leftArm != null) {
            leftArm.y = leftArm.y - data.modelShape.armPivotHeight;
            float t = ProfileMath.clamp((leftArm.y + 6.0F) / 6.0F, 0.0F, 1.0F);
            float widthAtAxis = lerp(t, data.modelShape.torsoWidth, data.modelShape.waistWidth);
            leftArm.x += (widthAtAxis - 8.0F) * 0.5F;
            if (!this.continuousLimbs) {
               leftArm.zScale *= armDepthScale;
            }
         }

         ModelPart head = this.bones.get(NpcBone.HEAD.id);
         if (head != null) {
            head.xScale = head.xScale * data.modelShape.headWidth;
            head.yScale = head.yScale * data.modelShape.headHeight;
            head.zScale = head.zScale * data.modelShape.headDepth;
         }
      }
   }

   protected void applyJointBridges() {
      ModelPart chest = this.bones.get(NpcBone.CHEST.id);
      halfRotation(this.waistJoint, chest);
      this.waistJoint.visible = false;
      ModelPart rightForearm = this.bones.get(NpcBone.RIGHT_FOREARM.id);
      ModelPart leftForearm = this.bones.get(NpcBone.LEFT_FOREARM.id);
      ModelPart rightShin = this.bones.get(NpcBone.RIGHT_SHIN.id);
      ModelPart leftShin = this.bones.get(NpcBone.LEFT_SHIN.id);
      halfRotation(this.rightElbowJoint, rightForearm);
      halfRotation(this.leftElbowJoint, leftForearm);
      halfRotation(this.rightKneeJoint, rightShin);
      halfRotation(this.leftKneeJoint, leftShin);
      this.rightElbowJoint.visible = jointIsBent(rightForearm);
      this.leftElbowJoint.visible = jointIsBent(leftForearm);
      this.rightKneeJoint.visible = jointIsBent(rightShin);
      this.leftKneeJoint.visible = jointIsBent(leftShin);
   }

   protected static boolean jointIsBent(ModelPart movingPart) {
      if (movingPart != null && movingPart.visible) {
         float threshold = (float)Math.toRadians(7.0);
         return Math.abs(movingPart.xRot) > threshold || Math.abs(movingPart.yRot) > threshold || Math.abs(movingPart.zRot) > threshold;
      } else {
         return false;
      }
   }

   protected static void halfRotation(ModelPart joint, ModelPart movingPart) {
      joint.xRot = movingPart.xRot * 0.5F;
      joint.yRot = movingPart.yRot * 0.5F;
      joint.zRot = movingPart.zRot * 0.5F;
   }

   protected static float lerp(float t, float a, float b) {
      return a + (b - a) * t;
   }

   protected void applyPose(Map<String, BoneTransform> pose, boolean child) {
      this.applyPose(pose, child, RootPivot.CENTER, 0.0F, 0.0F, 0.0F);
   }

   protected void applyPose(Map<String, BoneTransform> pose, boolean child, RootPivot pivot, float px, float py, float pz) {
      float[] anchor = pivot.dynamic ? this.handAnchor(pose, pivot == RootPivot.RIGHT_HAND) : new float[]{pivot.x, pivot.y, pivot.z};
      float ax = anchor[0] + px;
      float ay = anchor[1] + py;
      float az = anchor[2] + pz;

      for (NpcBone bone : NpcBone.values()) {
         ModelPart part = this.bones.get(bone.id);
         if (part != null) {
            float[] d = this.defaults.get(bone.id);
            BoneTransform raw = pose == null ? IDENTITY : pose.getOrDefault(bone.id, IDENTITY);
            BoneTransform t = bone.clamped(raw);
            part.x = bone.hasOffsets() ? d[0] + t.shiftX : d[0];
            part.y = bone.hasOffsets() ? d[1] - t.height : d[1];
            part.z = bone.hasOffsets() ? d[2] + t.shiftZ : d[2];
            if (bone.root) {
               part.x += ax;
               part.y += ay;
               part.z += az;
            } else if (bone == NpcBone.BODY || bone == NpcBone.RIGHT_LEG || bone == NpcBone.LEFT_LEG) {
               part.x -= ax;
               part.y -= ay;
               part.z -= az;
            }

            part.xRot = (float)Math.toRadians(t.rx);
            part.yRot = (float)Math.toRadians(t.ry);
            part.zRot = (float)Math.toRadians(t.rz);
            part.xScale = 1.0F;
            part.yScale = 1.0F;
            part.zScale = 1.0F;
         }
      }

      if (child) {
         ModelPart head = this.bones.get(NpcBone.HEAD.id);
         if (head != null) {
            head.xScale = 1.45F;
            head.yScale = 1.45F;
            head.zScale = 1.45F;
         }
      }
   }

   protected float[] handAnchor(Map<String, BoneTransform> pose, boolean right) {
      NpcBone armBone = right ? NpcBone.RIGHT_ARM : NpcBone.LEFT_ARM;
      NpcBone foreBone = right ? NpcBone.RIGHT_FOREARM : NpcBone.LEFT_FOREARM;
      Matrix4f m = new Matrix4f();
      Vector3f pos = new Vector3f();
      NpcBone[] chain = new NpcBone[]{NpcBone.BODY, NpcBone.CHEST, armBone, foreBone};

      for (NpcBone bone : chain) {
         float[] d = this.defaults.get(bone.id);
         if (d != null) {
            Vector3f step = new Vector3f(d[0], d[1], d[2]);
            m.transformDirection(step);
            pos.add(step);
            BoneTransform raw = pose == null ? IDENTITY : pose.getOrDefault(bone.id, IDENTITY);
            BoneTransform t = bone.clamped(raw);
            m.rotateZ((float)Math.toRadians(t.rz));
            m.rotateY((float)Math.toRadians(t.ry));
            m.rotateX((float)Math.toRadians(t.rx));
         }
      }

      Vector3f hand = new Vector3f(0.0F, 7.0F, 0.0F);
      m.transformDirection(hand);
      pos.add(hand);
      return new float[]{pos.x, pos.y, pos.z};
   }

   protected void renderContinuousRig(PoseStack stack, VertexSink out, int light, int overlay, int color) {
      NpcBone[] limbBones = new NpcBone[]{
         NpcBone.RIGHT_ARM,
         NpcBone.RIGHT_FOREARM,
         NpcBone.LEFT_ARM,
         NpcBone.LEFT_FOREARM,
         NpcBone.RIGHT_LEG,
         NpcBone.RIGHT_SHIN,
         NpcBone.LEFT_LEG,
         NpcBone.LEFT_SHIN
      };
      List<ModelPart> hidden = new ArrayList<>();

      for (NpcBone id : limbBones) {
         ModelPart part = this.bonePart(id);
         hidden.add(part);
         hidden.add(part.getChild("outer"));
      }

      hidden.add(this.rightElbowJoint);
      hidden.add(this.leftElbowJoint);
      hidden.add(this.rightKneeJoint);
      hidden.add(this.leftKneeJoint);
      boolean[] previous = new boolean[hidden.size()];

      for (int i = 0; i < hidden.size(); i++) {
         previous[i] = hidden.get(i).skipDraw;
         hidden.get(i).skipDraw = true;
      }

      boolean var16 = false /* VF: Semaphore variable */;

      try {
         var16 = true;
         NativeProfileConsumer.part(this.root, stack, out, light, overlay, color);
         var16 = false;
      } finally {
         if (var16) {
            for (int i = 0; i < hidden.size(); i++) {
               hidden.get(i).skipDraw = previous[i];
            }
         }
      }

      for (int i = 0; i < hidden.size(); i++) {
         hidden.get(i).skipDraw = previous[i];
      }

      this.renderContinuousLimb(stack, out, NpcBone.RIGHT_ARM, NpcBone.RIGHT_FOREARM, true, true, 40, 16, 40, 32, light, overlay, color);
      this.renderContinuousLimb(stack, out, NpcBone.LEFT_ARM, NpcBone.LEFT_FOREARM, true, false, 32, 48, 48, 48, light, overlay, color);
      this.renderContinuousLimb(stack, out, NpcBone.RIGHT_LEG, NpcBone.RIGHT_SHIN, false, true, 0, 16, 0, 32, light, overlay, color);
      this.renderContinuousLimb(stack, out, NpcBone.LEFT_LEG, NpcBone.LEFT_SHIN, false, false, 16, 48, 0, 48, light, overlay, color);
   }

   protected void renderContinuousLimb(
      PoseStack stack,
      VertexSink out,
      NpcBone upperId,
      NpcBone lowerId,
      boolean arm,
      boolean right,
      int u,
      int v,
      int outerU,
      int outerV,
      int light,
      int overlay,
      int color
   ) {
      ModelPart upper = this.bonePart(upperId);
      ModelPart lower = this.bonePart(lowerId);
      if (this.root.visible && upper.visible && lower.visible && (!upper.skipDraw || !lower.skipDraw)) {
         if (!arm || this.bonePart(NpcBone.BODY).visible && this.bonePart(NpcBone.CHEST).visible) {
            stack.pushPose();

            try {
               this.root.translateAndRotate(stack);
               if (arm) {
                  this.bonePart(NpcBone.BODY).translateAndRotate(stack);
                  this.bonePart(NpcBone.CHEST).translateAndRotate(stack);
               }

               upper.translateAndRotate(stack);
               float w = arm ? this.continuousArmWidth : 4.0F;
               float x = arm ? (right ? 1.0F - w : -1.0F) : -2.0F;
               float tw = arm ? this.continuousArmTextureWidth : 4.0F;
               float depth = arm && this.currentModelShape != null ? this.currentModelShape.armDepth : 4.0F;
               ContinuousLimbMesh.render(frame(stack), out, bone(lower), x, w, depth, arm ? -2.0F : 0.0F, tw, u, v, 0.0F, light, overlay, color);
               if (upper.getChild("outer").visible && !upper.getChild("outer").skipDraw) {
                  ContinuousLimbMesh.render(frame(stack), out, bone(lower), x, w, depth, arm ? -2.0F : 0.0F, tw, outerU, outerV, 0.25F, light, overlay, color);
               }
            } finally {
               stack.popPose();
            }
         }
      }
   }

   protected void renderWaistConnector(PoseStack stack, VertexSink out, int light, int overlay, int color) {
      ModelPart body = this.bones.get(NpcBone.BODY.id);
      ModelPart chest = this.bones.get(NpcBone.CHEST.id);
      if (this.root.visible && body != null && chest != null && !body.skipDraw && !chest.skipDraw && body.visible && chest.visible) {
         float waistHalf = this.currentModelShape != null && this.currentModelShape.hasCustomTorso() ? this.currentModelShape.waistWidth * 0.5F : 4.0F;
         stack.pushPose();
         this.root.translateAndRotate(stack);
         body.translateAndRotate(stack);
         float inset = 0.002F;
         JointSeamMesh.render(frame(stack), out, bone(chest), -6.0F, -waistHalf + 0.002F, waistHalf - 0.002F, -1.998F, 1.998F, 16.0F, 25.5F, 8.0F, light, overlay, color);
         boolean shapedOuter = this.currentModelShape != null && this.currentModelShape.hasCustomTorso() && this.currentModelShape.shapeSecondLayer;
         float outerHalf = (shapedOuter ? waistHalf : 4.0F) + 0.25F;
         JointSeamMesh.render(frame(stack), out, bone(chest), -6.0F, -outerHalf + 0.002F, outerHalf - 0.002F, -2.248F, 2.248F, 16.0F, 41.5F, 8.0F, light, overlay, color);
         stack.popPose();
      }
   }

   protected void renderPelvisBottom(PoseStack stack, VertexSink out, int light, int overlay, int color) {
      ModelPart body = this.bonePart(NpcBone.BODY);
      if (this.root.visible && body != null && body.visible && !body.skipDraw) {
         boolean shaped = this.currentModelShape != null && this.currentModelShape.hasCustomTorso();
         if (shaped || this.bodyBase.visible) {
            float half = shaped ? this.currentModelShape.hipWidth * 0.5F : 4.0F;
            stack.pushPose();
            this.root.translateAndRotate(stack);
            body.translateAndRotate(stack);
            breastBottom(out, frame(stack), -half, half, 0.0F, -2.0F, 2.0F, 28.0F, 20.0F, 36.0F, 16.0F, color, overlay, light);
            stack.popPose();
         }
      }
   }

   protected void renderShapedTorsoBase(PoseStack stack, VertexSink out, int light, int overlay, int color) {
      if (this.currentModelShape != null && this.currentModelShape.hasCustomTorso()) {
         ModelPart body = this.bones.get(NpcBone.BODY.id);
         ModelPart chest = this.bones.get(NpcBone.CHEST.id);
         if (body != null) {
            if (body.visible && !body.skipDraw) {
               stack.pushPose();
               this.root.translateAndRotate(stack);
               body.translateAndRotate(stack);
               renderTorsoFrustum(
                  this.dentBuffer(stack, out, "body"),
                  frame(stack),
                  light,
                  overlay,
                  color,
                  this.currentModelShape.waistWidth * 0.5F,
                  this.currentModelShape.hipWidth * 0.5F,
                  -6.0F,
                  0.0F,
                  -2.0F,
                  2.0F,
                  20.0F,
                  28.0F,
                  26.0F,
                  32.0F,
                  32.0F,
                  40.0F,
                  16.0F,
                  20.0F,
                  28.0F,
                  32.0F,
                  false,
                  false
               );
               stack.popPose();
            }

            if (chest != null && chest.visible && !chest.skipDraw) {
               stack.pushPose();
               this.root.translateAndRotate(stack);
               body.translateAndRotate(stack);
               chest.translateAndRotate(stack);
               renderTorsoFrustum(
                  this.dentBuffer(stack, out, "chest"),
                  frame(stack),
                  light,
                  overlay,
                  color,
                  this.currentModelShape.torsoWidth * 0.5F,
                  this.currentModelShape.waistWidth * 0.5F,
                  -6.0F,
                  0.0F,
                  -2.0F,
                  2.0F,
                  20.0F,
                  28.0F,
                  20.0F,
                  26.0F,
                  32.0F,
                  40.0F,
                  16.0F,
                  20.0F,
                  28.0F,
                  32.0F,
                  true,
                  false
               );
               stack.popPose();
            }
         }
      }
   }

   protected void renderAdaptiveChestOuter(PoseStack poseStack, VertexSink buffer, int light, int overlay, int color) {
      if (this.currentModelShape != null && this.currentModelShape.hasCustomTorso() && this.currentModelShape.shapeSecondLayer) {
         this.renderShapedTorsoOuter(poseStack, buffer, light, overlay, color);
      } else if (!this.currentSkinLayers3d) {
         ModelPart body = this.bones.get(NpcBone.BODY.id);
         ModelPart chest = this.bones.get(NpcBone.CHEST.id);
         if (body != null && chest != null) {
            if (body.visible && !body.skipDraw) {
               poseStack.pushPose();
               this.root.translateAndRotate(poseStack);
               body.translateAndRotate(poseStack);
               MeshFrame lowerPose = frame(poseStack);
               buffer = this.dentBuffer(poseStack, buffer, "body");
               float x0 = -4.25F;
               float x1 = 4.25F;
               float y0 = -6.0F;
               float y1 = 0.0F;
               float z0 = -2.25F;
               float z1 = 2.25F;
               breastFront(buffer, lowerPose, x0, x1, y0, y1, z0, 20.0F, 42.0F, 28.0F, 48.0F, color, overlay, light);
               breastBack(buffer, lowerPose, x0, x1, y0, y1, z1, 32.0F, 42.0F, 40.0F, 48.0F, color, overlay, light);
               breastWest(buffer, lowerPose, x0, y0, y1, z0, z1, 16.0F, 42.0F, 20.0F, 48.0F, color, overlay, light);
               breastEast(buffer, lowerPose, x1, y0, y1, z0, z1, 28.0F, 42.0F, 32.0F, 48.0F, color, overlay, light);
               poseStack.popPose();
            }

            if (chest.visible && !chest.skipDraw) {
               poseStack.pushPose();
               this.root.translateAndRotate(poseStack);
               body.translateAndRotate(poseStack);
               chest.translateAndRotate(poseStack);
               MeshFrame pose = frame(poseStack);
               buffer = this.dentBuffer(poseStack, buffer, "chest");
               float x0 = -4.25F;
               float x1 = 4.25F;
               float y0 = -6.0F;
               float y1 = 0.0F;
               float z0 = -2.25F;
               float z1 = 2.25F;
               breastBack(buffer, pose, x0, x1, y0, y1, z1, 32.0F, 36.0F, 40.0F, 42.0F, color, overlay, light);
               breastWest(buffer, pose, x0, y0, y1, z0, z1, 16.0F, 36.0F, 20.0F, 42.0F, color, overlay, light);
               breastEast(buffer, pose, x1, y0, y1, z0, z1, 28.0F, 36.0F, 32.0F, 42.0F, color, overlay, light);
               breastTop(buffer, pose, x0, x1, y0, z0, z1, 20.0F, 32.0F, 28.0F, 36.0F, color, overlay, light);
               int scale = BreastData.safePixelScale(this.currentSkinScale);
               int width = 8 * scale;
               int rows = 6 * scale;
               float step = 1.0F / scale;

               for (int row = 0; row < rows; row++) {
                  for (int px = 0; px < width; px++) {
                     boolean followsBreast = this.adaptiveChestOuter
                        && this.currentBreastData != null
                        && row >= scale
                        && (!this.currentBreastData.pixelVolume || this.currentBreastData.volumePixelAt(px, row - scale, scale));
                     if (!followsBreast) {
                        float cellX0 = -4.0F + px * step;
                        float cellX1 = cellX0 + step;
                        if (px == 0) {
                           cellX0 -= 0.25F;
                        }

                        if (px == width - 1) {
                           cellX1 += 0.25F;
                        }

                        float cellY0 = y0 + row * step;
                        float cellY1 = cellY0 + step;
                        breastFront(
                           buffer,
                           pose,
                           cellX0,
                           cellX1,
                           cellY0,
                           cellY1,
                           z0,
                           20.0F + px * step,
                           36.0F + row * step,
                           20.0F + (px + 1.0F) * step,
                           36.0F + (row + 1.0F) * step,
                           color,
                           overlay,
                           light
                        );
                        if (row == rows - 1) {
                           breastBottom(
                              buffer,
                              pose,
                              cellX0,
                              cellX1,
                              cellY1,
                              z0,
                              -2.0F,
                              20.0F + px * step,
                              36.0F + row * step,
                              20.0F + (px + 1.0F) * step,
                              36.0F + (row + 1.0F) * step,
                              color,
                              overlay,
                              light
                           );
                        }
                     }
                  }
               }

               poseStack.popPose();
            }
         }
      }
   }

   protected void renderShapedTorsoOuter(PoseStack stack, VertexSink out, int light, int overlay, int color) {
      ModelPart body = this.bones.get(NpcBone.BODY.id);
      ModelPart chest = this.bones.get(NpcBone.CHEST.id);
      if (body != null && this.currentModelShape != null) {
         if (body.visible && !body.skipDraw) {
            stack.pushPose();
            this.root.translateAndRotate(stack);
            body.translateAndRotate(stack);
            renderTorsoFrustum(
               this.dentBuffer(stack, out, "body"),
               frame(stack),
               light,
               overlay,
               color,
               this.currentModelShape.waistWidth * 0.5F + 0.25F,
               this.currentModelShape.hipWidth * 0.5F + 0.25F,
               -6.0F,
               0.0F,
               -2.25F,
               2.25F,
               20.0F,
               28.0F,
               42.0F,
               48.0F,
               32.0F,
               40.0F,
               16.0F,
               20.0F,
               28.0F,
               32.0F,
               false,
               false
            );
            stack.popPose();
         }

         if (chest != null && chest.visible && !chest.skipDraw) {
            stack.pushPose();
            this.root.translateAndRotate(stack);
            body.translateAndRotate(stack);
            chest.translateAndRotate(stack);
            MeshFrame pose = frame(stack);
            float top = this.currentModelShape.torsoWidth * 0.5F + 0.25F;
            float waist = this.currentModelShape.waistWidth * 0.5F + 0.25F;
            out = this.dentBuffer(stack, out, "chest");
            this.renderShapedChestOuterFront(out, pose, light, overlay, color, top, waist);
            renderTorsoFrustum(
               out,
               pose,
               light,
               overlay,
               color,
               top,
               waist,
               -6.0F,
               0.0F,
               -2.25F,
               2.25F,
               20.0F,
               28.0F,
               36.0F,
               42.0F,
               32.0F,
               40.0F,
               16.0F,
               20.0F,
               28.0F,
               32.0F,
               true,
               true
            );
            stack.popPose();
         }
      }
   }

   protected void renderShapedChestOuterFront(
      VertexSink out, MeshFrame pose, int light, int overlay, int color, float topHalf, float bottomHalf
   ) {
      int scale = BreastData.safePixelScale(this.currentSkinScale);
      int width = 8 * scale;
      int rows = 6 * scale;
      float step = 1.0F / scale;

      for (int row = 0; row < rows; row++) {
         float rowT0 = (float)row / rows;
         float rowT1 = (row + 1.0F) / rows;
         float h0 = lerp(rowT0, topHalf, bottomHalf);
         float h1 = lerp(rowT1, topHalf, bottomHalf);
         float y0 = -6.0F + row * step;
         float y1 = y0 + step;

         for (int px = 0; px < width; px++) {
            boolean followsBreast = this.adaptiveChestOuter
               && this.currentBreastData != null
               && row >= scale
               && (!this.currentBreastData.pixelVolume || this.currentBreastData.volumePixelAt(px, row - scale, scale));
            if (!followsBreast) {
               float f0 = (float)px / width;
               float f1 = (px + 1.0F) / width;
               float reference = Math.max(4.25F, Math.max(topHalf, bottomHalf));
               float xt0 = ProfileMath.clamp(lerp(f0, -reference, reference), -h0, h0);
               float xt1 = ProfileMath.clamp(lerp(f1, -reference, reference), -h0, h0);
               float xb0 = ProfileMath.clamp(lerp(f0, -reference, reference), -h1, h1);
               float xb1 = ProfileMath.clamp(lerp(f1, -reference, reference), -h1, h1);
               if (xt0 != xt1 || xb0 != xb1) {
                  torsoFront(
                     out,
                     pose,
                     xt0,
                     xt1,
                     xb0,
                     xb1,
                     y0,
                     y1,
                     -2.25F,
                     20.0F + px * step,
                     20.0F + (px + 1.0F) * step,
                     36.0F + row * step,
                     36.0F + (row + 1.0F) * step,
                     reference,
                     color,
                     overlay,
                     light
                  );
               }
            }
         }
      }
   }

   protected void renderBreastGeometry(PoseStack poseStack, VertexSink buffer, int light, int overlay, int color) {
      if (this.rightBreast.visible || this.leftBreast.visible) {
         ModelPart body = this.bones.get(NpcBone.BODY.id);
         ModelPart chest = this.bones.get(NpcBone.CHEST.id);
         if (body != null && chest != null) {
            if (this.rightBreast.visible && !this.rightBreast.skipDraw) {
               this.renderBreastHalf(
                  poseStack,
                  buffer,
                  light,
                  overlay,
                  color,
                  body,
                  chest,
                  this.rightBreast,
                  true,
                  this.rightBreastJacket.visible && !this.rightBreastJacket.skipDraw
               );
            }

            if (this.leftBreast.visible && !this.leftBreast.skipDraw) {
               this.renderBreastHalf(
                  poseStack, buffer, light, overlay, color, body, chest, this.leftBreast, false, this.leftBreastJacket.visible && !this.leftBreastJacket.skipDraw
               );
            }
         }
      }
   }

   protected void renderBreastHalf(
      PoseStack poseStack,
      VertexSink buffer,
      int light,
      int overlay,
      int color,
      ModelPart body,
      ModelPart chest,
      ModelPart breast,
      boolean right,
      boolean jacket
   ) {
      poseStack.pushPose();
      this.root.translateAndRotate(poseStack);
      body.translateAndRotate(poseStack);
      chest.translateAndRotate(poseStack);
      breast.translateAndRotate(poseStack);
      float x0 = right ? -4.0F : 0.0F;
      float x1 = right ? 0.0F : 4.0F;
      MeshFrame pose = frame(poseStack);
      int texU = right ? 16 : 20;
      boolean pixelVolume = this.currentBreastData != null && this.currentBreastData.pixelVolume;
      if (pixelVolume) {
         renderBreastPixels(buffer, pose, light, overlay, color, right, this.currentBreastData, -4.0F, 0.0F, 20.0F, 21.0F, this.currentSkinScale);
      } else {
         renderBreastBase(buffer, pose, light, overlay, color, x0, x1, texU);
      }

      if (jacket && !this.currentSkinLayers3d) {
         if (pixelVolume) {
            renderBreastPixelLayerFlat(buffer, pose, light, overlay, color, right, this.currentBreastData, this.currentSkinScale);
         } else {
            renderBreastJacketFlat(buffer, pose, light, overlay, color, right);
         }
      }

      poseStack.popPose();
   }

   public void translateToBone(NpcBone target, PoseStack pose) {
      NpcBone[] chain = chainTo(target);

      for (NpcBone b : chain) {
         ModelPart part = this.bones.get(b.id);
         if (part != null) {
            part.translateAndRotate(pose);
         }
      }
   }

   protected static NpcBone[] chainTo(NpcBone target) {
      return switch (target) {
         case ROOT -> new NpcBone[]{NpcBone.ROOT};
         case BODY -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY};
         case CHEST -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY, NpcBone.CHEST};
         case HEAD -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY, NpcBone.CHEST, NpcBone.HEAD};
         case RIGHT_ARM -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY, NpcBone.CHEST, NpcBone.RIGHT_ARM};
         case LEFT_ARM -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY, NpcBone.CHEST, NpcBone.LEFT_ARM};
         case RIGHT_FOREARM -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY, NpcBone.CHEST, NpcBone.RIGHT_ARM, NpcBone.RIGHT_FOREARM};
         case LEFT_FOREARM -> new NpcBone[]{NpcBone.ROOT, NpcBone.BODY, NpcBone.CHEST, NpcBone.LEFT_ARM, NpcBone.LEFT_FOREARM};
         case RIGHT_LEG -> new NpcBone[]{NpcBone.ROOT, NpcBone.RIGHT_LEG};
         case LEFT_LEG -> new NpcBone[]{NpcBone.ROOT, NpcBone.LEFT_LEG};
         case RIGHT_SHIN -> new NpcBone[]{NpcBone.ROOT, NpcBone.RIGHT_LEG, NpcBone.RIGHT_SHIN};
         case LEFT_SHIN -> new NpcBone[]{NpcBone.ROOT, NpcBone.LEFT_LEG, NpcBone.LEFT_SHIN};
      };
   }

   public void protectStrokeJoints(SurfaceDent dent) {
      dent.clearGuards();
      NpcBone[] upper = new NpcBone[]{NpcBone.RIGHT_ARM, NpcBone.LEFT_ARM, NpcBone.RIGHT_LEG, NpcBone.LEFT_LEG};
      NpcBone[] lower = new NpcBone[]{NpcBone.RIGHT_FOREARM, NpcBone.LEFT_FOREARM, NpcBone.RIGHT_SHIN, NpcBone.LEFT_SHIN};
      PoseStack stack = new PoseStack();
      Vector3f[] ring = new Vector3f[8];

      for (int i = 0; i < 8; i++) {
         ring[i] = new Vector3f();
      }

      for (int joint = 0; joint < 4; joint++) {
         boolean arm = joint < 2;
         float width = arm ? this.continuousArmWidth : 4.0F;
         float depth = arm && this.currentModelShape != null ? this.currentModelShape.armDepth : 4.0F;
         float left = (arm ? (joint == 0 ? 1.0F - width : -1.0F) : -2.0F) - 0.25F;
         float right = left + width + 0.5F;
         float front = -depth * 0.5F - 0.25F;
         float back = -front;

         for (int half = 0; half < 2; half++) {
            stack.pushPose();
            this.translateToBone(half == 0 ? upper[joint] : lower[joint], stack);
            float y = half == 0 ? (arm ? 4 : 6) / 16.0F : 0.0F;

            for (int i = 0; i < 4; i++) {
               Vector3f p = ring[half * 4 + i].set((i < 2 ? left : right) / 16.0F, y, (i % 2 == 0 ? front : back) / 16.0F);
               frame(stack).transformPosition(p);
            }

            stack.popPose();
         }

         dent.guardRings(ring);
      }
   }

   void configure(Settings data, Map<String, BoneTransform> pose, float partial, BodyPhysics physics, boolean hat, boolean jacket) {
      this.strokeDent = null;
      
      this.renderPartialTick = partial;
      this.currentSkinKey = "";
      this.currentSkinScale = 1;
      this.currentSkinLayers3d = false;
      this.currentModelShape = data.modelShape;
      this.currentBreastData = data.breast;
      this.continuousLimbs = true;
      this.continuousArmWidth = data.slim ? 3.0F : 4.0F;
      this.continuousArmTextureWidth = this.continuousArmWidth;
      this.setBuiltInGeometryHidden(false);
      this.waistJointAllowed = !this.currentModelShape.hasCustomTorso();
      this.bodyBase.visible = this.chestBase.visible = !this.currentModelShape.hasCustomTorso();
      this.flatOuterParts.forEach(p -> p.visible = true);
      this.headOuter.visible = hat;
      this.bodyOuter.visible = this.chestOuter.visible = false;
      this.adaptiveChestOuter = data.breast.enabled && data.breast.jacket && jacket;
      this.applyPose(pose, false, RootPivot.byId(data.rootPivot), data.pivotX, data.pivotY, data.pivotZ);
      this.applyModelShape(data);
      this.breasts(data.breast, physics, partial, jacket);
      this.applyJointBridges();
   }

   private void breasts(BreastData b, BodyPhysics physics, float partial, boolean jacket) {
      this.rightBreast.visible = this.leftBreast.visible = b.enabled;
      this.rightBreastJacket.visible = this.leftBreastJacket.visible = b.jacket && jacket;
      float bounceL = b.physics ? ProfileMath.lerp(partial, physics.breastBounceO, physics.breastBounce) : 0.0F;
      float bounceR = b.physics ? ProfileMath.lerp(partial, physics.breastBounceRO, physics.breastBounceR) : 0.0F;
      float swayL = b.physics ? ProfileMath.lerp(partial, physics.breastSwayO, physics.breastSway) : 0.0F;
      float swayR = b.physics ? ProfileMath.lerp(partial, physics.breastSwayRO, physics.breastSwayR) : 0.0F;
      float width = ProfileMath.lerp(0.25F, this.currentModelShape.torsoWidth, this.currentModelShape.waistWidth) / 8.0F;
      this.rightBreast.x = -b.separation * width;
      this.leftBreast.x = b.separation * width;
      this.rightBreast.y = this.leftBreast.y = -4.5F - b.height;
      this.rightBreast.z = this.leftBreast.z = -2.0F - b.depth;
      this.rightBreast.xRot = (-b.rotation + b.rightPitch + bounceR) * (float) (Math.PI / 180.0);
      this.leftBreast.xRot = (-b.rotation + b.leftPitch + bounceL) * (float) (Math.PI / 180.0);
      this.rightBreast.yRot = b.rightYaw * (float) (Math.PI / 180.0);
      this.leftBreast.yRot = b.leftYaw * (float) (Math.PI / 180.0);
      this.rightBreast.zRot = (b.rightRoll + swayR) * (float) (Math.PI / 180.0);
      this.leftBreast.zRot = (b.leftRoll + swayL) * (float) (Math.PI / 180.0);
      this.rightBreast.xScale = this.leftBreast.xScale = width;
      this.rightBreast.yScale = this.leftBreast.yScale = 1.0F;
      this.rightBreast.zScale = this.leftBreast.zScale = b.depthScale() / 4.0F;
   }
}
