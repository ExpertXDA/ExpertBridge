package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;

/** Pure relative presentation evaluation; this operation never moves an authoritative actor. */
public final class PeerRootExpressions {
 public static final double MAX_OFFSET=128;
 private PeerRootExpressions(){}
 public record Sample(double elapsed,AvatarConstraints.Point from,float fromYaw,AvatarConstraints.Point first,float firstYaw){
  public Sample{Objects.requireNonNull(from);Objects.requireNonNull(first);if(!Double.isFinite(elapsed)||elapsed<0||elapsed>1e12||!Float.isFinite(fromYaw)||!Float.isFinite(firstYaw)||Math.abs(fromYaw)>1e9||Math.abs(firstYaw)>1e9)throw new IllegalArgumentException("Root sample");}
 }
 public record Result(double x,double y,double z,float yaw){}
 private static double wrap(float yaw){double v=yaw%360.0;if(v>=180)v-=360;if(v< -180)v+=360;return v;}
 public static Result evaluate(PeerRootProgram program,Sample sample){
  Objects.requireNonNull(program);Objects.requireNonNull(sample);
  var inputs=new ArrayList<Double>();for(var signal:program.inputs())inputs.add(switch(signal){
   case ELAPSED_TICKS->sample.elapsed();case FROM_REL_X->sample.from().x()-sample.first().x();case FROM_REL_Y->sample.from().y()-sample.first().y();case FROM_REL_Z->sample.from().z()-sample.first().z();case FROM_YAW_DEGREES->wrap(sample.fromYaw());case FIRST_YAW_DEGREES->wrap(sample.firstYaw());
  });
  for(var expression:program.variables())inputs.add(WorldMath.evaluateRoot(expression,inputs));
  double x=WorldMath.evaluateRoot(program.x(),inputs),y=WorldMath.evaluateRoot(program.y(),inputs),z=WorldMath.evaluateRoot(program.z(),inputs),yaw=WorldMath.evaluateRoot(program.yaw(),inputs);
  for(double offset:new double[]{x,y,z})if(!Double.isFinite(offset)||Math.abs(offset)>MAX_OFFSET)throw new IllegalArgumentException("Root output offset");
  if(!Double.isFinite(yaw)||Math.abs(yaw)>720)throw new IllegalArgumentException("Root output yaw");
  return new Result(x,y,z,(float)yaw);
 }
}
