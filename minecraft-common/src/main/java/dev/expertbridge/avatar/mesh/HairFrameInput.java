package dev.expertbridge.avatar.mesh;
/** Immutable values extracted from the original HeadFrame, preserving units. */
public final class HairFrameInput {
 public final int tickCount,id;
 public final double horizontalSpeed;
 public final float hair,hairPitch,hairRoll;
 public HairFrameInput(int tickCount,int id,double horizontalSpeed,float hair,float hairPitch,float hairRoll){
  this.tickCount=tickCount;this.id=id;this.horizontalSpeed=horizontalSpeed;this.hair=hair;this.hairPitch=hairPitch;this.hairRoll=hairRoll;
 }
}
