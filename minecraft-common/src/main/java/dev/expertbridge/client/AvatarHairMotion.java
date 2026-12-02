package dev.expertbridge.client;
import dev.expertbridge.avatar.physics.HairTiltMotion;
/** Exact active hair subset of SharedHeadMotion.sample/hair, with immutable actor tick inputs. */
final class AvatarHairMotion {
 final HairTiltMotion tilt=new HairTiltMotion();
 private int tick=Integer.MIN_VALUE;private float lastYaw,hair,oldHair,velocity;
 void tick(int age,float headYaw,float motion,float damping){
  if(tick==age)return;
  boolean reset=tick==Integer.MIN_VALUE||age-tick>5||age<tick;
  if(reset){lastYaw=headYaw;hair=velocity=0;}
  tick=age;oldHair=hair;
  float turn=wrap(headYaw-lastYaw);lastYaw=headYaw;
  velocity=(velocity-hair*.18F-turn*motion*.035F)*damping;
  hair=Math.max(-motion,Math.min(motion,hair+velocity));
 }
 float sample(float partial){return oldHair+(hair-oldHair)*partial;}
 private static float wrap(float value){float r=value%360;if(r>=180)r-=360;if(r< -180)r+=360;return r;}
}
