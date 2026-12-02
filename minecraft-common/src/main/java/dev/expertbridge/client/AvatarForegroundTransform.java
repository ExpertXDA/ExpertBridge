package dev.expertbridge.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Frozen source placement, independent of vanilla living-renderer rotations and bed translation.
 * Source world rendering includes the old dispatcher's fixed crouch offset. Its camera/contact/
 * hand helpers do not: those deliberate source differences must not become new native transforms. */
public record AvatarForegroundTransform(ClientAvatarRoot.Root root, boolean crouching, boolean ordinary) {
 public enum Space { WORLD, BONE_CAMERA, CONTACT, FIRST_PERSON }
 public AvatarForegroundTransform {
  java.util.Objects.requireNonNull(root);ClientAvatarRoot.validate(root);
  if(root.scale()<=0)throw new IllegalArgumentException("Foreground scale");
 }
 public double offsetY(Space space) {
  return switch(space){
   case WORLD -> (crouching?-.125:0)+(crouching&&ordinary?-.1171875:0);
   case BONE_CAMERA -> crouching&&ordinary?-.1171875:0;
   case CONTACT,FIRST_PERSON -> 0;
  };
 }
 public Matrix4f matrix(Space space) {
  return new Matrix4f().translation(0,(float)offsetY(space),0)
    .rotate(new Quaternionf().rotationY((180-root.yaw())*(float)(Math.PI/180))).scale(-root.scale(),-root.scale(),root.scale()).translate(0,-1.501f,0);
 }
 public void apply(PoseStack poses,Space space) {
  poses.translate(0,offsetY(space),0);
  poses.mulPose(new Quaternionf().rotationY((180-root.yaw())*(float)(Math.PI/180)));
  poses.scale(-root.scale(),-root.scale(),root.scale());poses.translate(0,-1.501,0);
 }
 /** Called at renderer HEAD, where only dispatcher placement is present. Labels/shadows retain
  * their native pose outside this balanced scope. Never invert an already applied native model. */
 public void fromDispatcher(PoseStack poses,Vec3 nativeOffset,Runnable submit) {
  poses.pushPose();
  try {poses.translate(-nativeOffset.x,-nativeOffset.y,-nativeOffset.z);apply(poses,Space.WORLD);submit.run();}
  finally {poses.popPose();}
 }
}
