package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;

/** Evaluates one program against one coherent server-authoritative presentation sample. */
public final class PeerPoseExpressions {
 private PeerPoseExpressions(){}
 private static final WorldVisuals.Expr UNIT_WEIGHT=WorldVisuals.Expr.constant(1);
 public record BlendedValue(double value,double weight){}
 public static Map<String,Double> evaluate(PeerPoseProgram program,AvatarConstraints.State state){
  Map<String,Double> result=new HashMap<>();evaluateBlended(program,state).forEach((target,value)->result.put(target,value.value()));return Map.copyOf(result);
 }
 public static Map<String,BlendedValue> evaluateBlended(PeerPoseProgram program,AvatarConstraints.State state){
  Objects.requireNonNull(program);Objects.requireNonNull(state);
  List<Double> inputs=new ArrayList<>(program.inputs().stream().map(signal->switch(signal){
   case ELAPSED_TICKS->state.elapsed();case PATH_LENGTH_BLOCKS->state.distance();case SPEED_NORMALIZED->(double)state.speed();case HEADING_DEGREES->(double)state.heading();
  }).toList());
  for(var variable:program.variables())inputs.add(WorldMath.evaluate(variable,inputs,0,0,0));
  double globalWeight=program.weight().equals(UNIT_WEIGHT)?1:WorldMath.evaluate(program.weight(),inputs,0,0,0);if(!Double.isFinite(globalWeight)||globalWeight<0||globalWeight>1)throw new IllegalArgumentException("Pose program blend weight");
  Map<String,BlendedValue> out=new HashMap<>();
  program.outputs().forEach(output->{double value=WorldMath.evaluate(output.expression(),inputs,0,0,0);AvatarRigSchema.validateValue(output.target(),value);double weight=output.weight().equals(UNIT_WEIGHT)?1:WorldMath.evaluate(output.weight(),inputs,0,0,0);if(!Double.isFinite(weight)||weight<0||weight>1)throw new IllegalArgumentException("Pose blend weight");out.put(output.target(),new BlendedValue(value,weight*globalWeight));});
  return Map.copyOf(out);
 }
}
