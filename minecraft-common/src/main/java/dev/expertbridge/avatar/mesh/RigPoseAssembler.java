package dev.expertbridge.avatar.mesh;
import java.util.*;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import dev.expertbridge.avatar.model.*;
/** Original applyPose and shape math over exact original rest pivots; no rendering ownership. */
public final class RigPoseAssembler {
 private static final BoneTransform IDENTITY=new BoneTransform();
 private final Map<String,BonePose> bones=new HashMap<>();
 private final Map<String,float[]> defaults=new HashMap<>();
 private final boolean continuousLimbs=true;
 public RigPoseAssembler(boolean slim) {
  float armW=slim?3:4,armY=4-armW*.5F;
  rest(NpcBone.ROOT,0,0,0);rest(NpcBone.BODY,0,12,0);rest(NpcBone.CHEST,0,-6,0);rest(NpcBone.HEAD,0,-6,0);
  rest(NpcBone.RIGHT_ARM,-5,armY-6,0);rest(NpcBone.LEFT_ARM,5,armY-6,0);
  rest(NpcBone.RIGHT_FOREARM,0,4,0);rest(NpcBone.LEFT_FOREARM,0,4,0);
  rest(NpcBone.RIGHT_LEG,-1.9F,12,0);rest(NpcBone.LEFT_LEG,1.9F,12,0);
  rest(NpcBone.RIGHT_SHIN,0,6,0);rest(NpcBone.LEFT_SHIN,0,6,0);
 }
 private void rest(NpcBone id,float x,float y,float z){BonePose p=new BonePose();p.pivotX=x;p.pivotY=y;p.pivotZ=z;bones.put(id.id,p);defaults.put(id.id,new float[]{x,y,z});}
 public RigPoseSnapshot assemble(Map<String,BoneTransform> pose,RootPivot pivot,float px,float py,float pz,ModelShapeData shape){
  applyPose(pose,false,pivot,px,py,pz);applyModelShape(shape);return new RigPoseSnapshot(bones);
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
         BonePose part = this.bones.get(bone.id);
         if (part != null) {
            float[] d = this.defaults.get(bone.id);
            BoneTransform raw = pose == null ? IDENTITY : pose.getOrDefault(bone.id, IDENTITY);
            BoneTransform t = bone.clamped(raw);
            part.pivotX = bone.hasOffsets() ? d[0] + t.shiftX : d[0];
            part.pivotY = bone.hasOffsets() ? d[1] - t.height : d[1];
            part.pivotZ = bone.hasOffsets() ? d[2] + t.shiftZ : d[2];
            if (bone.root) {
               part.pivotX += ax;
               part.pivotY += ay;
               part.pivotZ += az;
            } else if (bone == NpcBone.BODY || bone == NpcBone.RIGHT_LEG || bone == NpcBone.LEFT_LEG) {
               part.pivotX -= ax;
               part.pivotY -= ay;
               part.pivotZ -= az;
            }

            part.pitch = (float)Math.toRadians(t.rx);
            part.yaw = (float)Math.toRadians(t.ry);
            part.roll = (float)Math.toRadians(t.rz);
            part.xScale = 1.0F;
            part.yScale = 1.0F;
            part.zScale = 1.0F;
         }
      }

      if (child) {
         BonePose head = this.bones.get(NpcBone.HEAD.id);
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

   protected void applyModelShape(ModelShapeData shape) {
      if (shape != null) {
         shape.normalize();
         float armDepthScale = shape.armDepth / 4.0F;
         BonePose rightArm = this.bones.get(NpcBone.RIGHT_ARM.id);
         BonePose leftArm = this.bones.get(NpcBone.LEFT_ARM.id);
         if (rightArm != null) {
            rightArm.pivotY = rightArm.pivotY - shape.armPivotHeight;
            float t = ScalarMath.clamp((rightArm.pivotY + 6.0F) / 6.0F, 0.0F, 1.0F);
            float widthAtAxis = lerp(t, shape.torsoWidth, shape.waistWidth);
            rightArm.pivotX -= (widthAtAxis - 8.0F) * 0.5F;
            if (!this.continuousLimbs) {
               rightArm.zScale *= armDepthScale;
            }
         }

         if (leftArm != null) {
            leftArm.pivotY = leftArm.pivotY - shape.armPivotHeight;
            float t = ScalarMath.clamp((leftArm.pivotY + 6.0F) / 6.0F, 0.0F, 1.0F);
            float widthAtAxis = lerp(t, shape.torsoWidth, shape.waistWidth);
            leftArm.pivotX += (widthAtAxis - 8.0F) * 0.5F;
            if (!this.continuousLimbs) {
               leftArm.zScale *= armDepthScale;
            }
         }

         BonePose head = this.bones.get(NpcBone.HEAD.id);
         if (head != null) {
            head.xScale = head.xScale * shape.headWidth;
            head.yScale = head.yScale * shape.headHeight;
            head.zScale = head.zScale * shape.headDepth;
         }
      }
   }

   protected static float lerp(float t, float a, float b) {
      return a + (b - a) * t;
   }

   public static NpcBone[] chainTo(NpcBone target) {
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
}
