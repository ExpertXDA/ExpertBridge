package dev.expertbridge.api;

import java.util.*;

/** Bounded presentation-only root transform relative to the first actor's sampled position. */
public record PeerRootProgram(List<Signal> inputs,List<WorldVisuals.Expr> variables,WorldVisuals.Expr x,WorldVisuals.Expr y,WorldVisuals.Expr z,WorldVisuals.Expr yaw){
 public static final int MAX_INPUTS=8,MAX_VARIABLES=16,MAX_TERMS=256;
 public enum Signal { ELAPSED_TICKS, FROM_REL_X, FROM_REL_Y, FROM_REL_Z, FROM_YAW_DEGREES, FIRST_YAW_DEGREES }
 public PeerRootProgram {
  inputs=List.copyOf(inputs);variables=List.copyOf(variables);Objects.requireNonNull(x);Objects.requireNonNull(y);Objects.requireNonNull(z);Objects.requireNonNull(yaw);
  if(inputs.size()>MAX_INPUTS||variables.size()>MAX_VARIABLES||new HashSet<>(inputs).size()!=inputs.size())throw new IllegalArgumentException("Root program bounds");
  int count=0;for(int i=0;i<variables.size();i++)count=validate(variables.get(i),inputs.size()+i,count);
  for(var expression:List.of(x,y,z,yaw))count=validate(expression,inputs.size()+variables.size(),count);
 }
 private static int validate(WorldVisuals.Expr expression,int available,int count){for(var term:expression.terms()){
  if(++count>MAX_TERMS)throw new IllegalArgumentException("Root program operation budget");
  if(term.op()==WorldVisuals.Op.PARAMETER&&term.parameter()>=available)throw new IllegalArgumentException("Root program input index");
  if(term.op()==WorldVisuals.Op.TIME||term.op()==WorldVisuals.Op.INDEX||term.op()==WorldVisuals.Op.RANDOM)throw new IllegalArgumentException("Root program requires explicit deterministic inputs");
 }return count;}
}
