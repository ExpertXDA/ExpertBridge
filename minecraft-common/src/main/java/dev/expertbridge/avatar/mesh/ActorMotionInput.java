package dev.expertbridge.avatar.mesh;
/** Immutable tick input; positions in blocks, body yaw in degrees, age in ticks. */
public final class ActorMotionInput {
 public final double x,y,z;public final float bodyYaw;public final int age;
 public ActorMotionInput(double x,double y,double z,float bodyYaw,int age){this.x=x;this.y=y;this.z=z;this.bodyYaw=bodyYaw;this.age=age;}
}
