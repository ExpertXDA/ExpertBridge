package dev.expertbridge.api;

import java.util.*;

/** Bounded, deterministic scalar pose expressions; no gameplay or arbitrary code. */
public record PeerPoseProgram(List<Signal> inputs, List<Output> outputs,WorldVisuals.Expr weight,List<WorldVisuals.Expr> variables) {
 public static final int MAX_INPUTS=8, MAX_VARIABLES=8, MAX_OUTPUTS=48, MAX_TERMS=128;
 private static final WorldVisuals.Expr UNIT_WEIGHT=WorldVisuals.Expr.constant(1);
 public enum Signal { ELAPSED_TICKS, PATH_LENGTH_BLOCKS, SPEED_NORMALIZED, HEADING_DEGREES }
 public enum Side { LEFT, RIGHT }
 /** Blend an authored channel toward its evaluated value; weight is finite and in [0,1]. */
 public record Output(String target,WorldVisuals.Expr expression,WorldVisuals.Expr weight){
  public Output(String target,WorldVisuals.Expr expression){this(target,expression,WorldVisuals.Expr.constant(1));}
  public Output{Objects.requireNonNull(target);Objects.requireNonNull(expression);Objects.requireNonNull(weight);}
 }
 public record ArmReference(Side side,float upperX,float upperY,float upperZ,float lowerX,float lowerY,float lowerZ){public ArmReference{Objects.requireNonNull(side);for(float value:new float[]{upperX,upperY,upperZ,lowerX,lowerY,lowerZ})if(!Float.isFinite(value)||Math.abs(value)>180)throw new IllegalArgumentException("Arm reference bounds");}}
 /** Actor-local IK target. A preserved axis takes its coordinate from the reference palm. */
 public record ArmGoal(ArmReference reference,float x,float y,float z,int preserveAxes,int fadeTicks){
  public static final int KEEP_X=1,KEEP_Y=2,KEEP_Z=4;
  public ArmGoal{Objects.requireNonNull(reference);for(float value:new float[]{x,y,z})if(!Float.isFinite(value)||Math.abs(value)>8)throw new IllegalArgumentException("Arm goal bounds");if((preserveAxes&~7)!=0||fadeTicks<1||fadeTicks>200)throw new IllegalArgumentException("Arm goal settings");}
 }
 public record ArmLink(ArmReference first,ArmReference second,int fadeTicks){public ArmLink{Objects.requireNonNull(first);Objects.requireNonNull(second);if(fadeTicks<1||fadeTicks>200)throw new IllegalArgumentException("Arm link fade");}}
 /** Extended program, negotiated independently from the original pair format. */
 public record Advanced(PeerPoseProgram first,PeerPoseProgram second,ArmLink link,List<ArmGoal> firstGoals,List<ArmGoal> secondGoals){
  public Advanced{Objects.requireNonNull(first);Objects.requireNonNull(second);firstGoals=List.copyOf(firstGoals);secondGoals=List.copyOf(secondGoals);validateGoals(firstGoals,link==null?null:link.first());validateGoals(secondGoals,link==null?null:link.second());if(link==null&&first.outputs().isEmpty()&&second.outputs().isEmpty()&&firstGoals.isEmpty()&&secondGoals.isEmpty())throw new IllegalArgumentException("Empty advanced program");}
  private static void validateGoals(List<ArmGoal> goals,ArmReference linked){if(goals.size()>2)throw new IllegalArgumentException("Arm goal count");var sides=EnumSet.noneOf(Side.class);if(linked!=null)sides.add(linked.side());for(var goal:goals)if(!sides.add(goal.reference().side()))throw new IllegalArgumentException("Arm goal side conflict");}
 }
 /** A presentation-only root program for the second actor, relative to the first. */
 public record Rooted(Advanced pose,PeerRootProgram secondRoot){public Rooted{Objects.requireNonNull(pose);Objects.requireNonNull(secondRoot);}}
 public record Pair(PeerPoseProgram first,PeerPoseProgram second,ArmLink link){public Pair(PeerPoseProgram first,PeerPoseProgram second){this(first,second,null);}public Pair{Objects.requireNonNull(first);Objects.requireNonNull(second);if(link==null&&first.outputs().isEmpty()&&second.outputs().isEmpty())throw new IllegalArgumentException("Empty pair program");}}
 public PeerPoseProgram(List<Signal> inputs,List<Output> outputs){this(inputs,outputs,WorldVisuals.Expr.constant(1),List.of());}
 public PeerPoseProgram(List<Signal> inputs,List<Output> outputs,WorldVisuals.Expr weight){this(inputs,outputs,weight,List.of());}
 public PeerPoseProgram {
  inputs=List.copyOf(inputs);outputs=List.copyOf(outputs);variables=List.copyOf(variables);Objects.requireNonNull(weight);
  if(inputs.size()>MAX_INPUTS||variables.size()>MAX_VARIABLES||outputs.size()>MAX_OUTPUTS||new HashSet<>(inputs).size()!=inputs.size())throw new IllegalArgumentException("Pose program bounds");
  int count=0;var targets=new HashSet<String>();
  for(int i=0;i<variables.size();i++)count=validate(variables.get(i),inputs.size()+i,count);
  if(!weight.equals(UNIT_WEIGHT))count=validate(weight,inputs.size()+variables.size(),count);
  for(var entry:outputs){
   String key=entry.target();var unit=AvatarRigSchema.unit(key);if(!targets.add(key))throw new IllegalArgumentException("Duplicate pose output");
   if(!key.startsWith("bone.")||unit!=Animations.ScalarUnit.DEGREES&&unit!=Animations.ScalarUnit.PIXELS)throw new IllegalArgumentException("Pose output must be a segmented bone channel");
   count=validate(entry.expression(),inputs.size()+variables.size(),count);
   if(!entry.weight().equals(UNIT_WEIGHT))count=validate(entry.weight(),inputs.size()+variables.size(),count);
  }
 }
 private static int validate(WorldVisuals.Expr expression,int available,int count){for(var term:expression.terms()){
  if(++count>MAX_TERMS)throw new IllegalArgumentException("Pose program operation budget");
  if(term.op()==WorldVisuals.Op.PARAMETER&&term.parameter()>=available)throw new IllegalArgumentException("Pose program input index");
  if(term.op()==WorldVisuals.Op.TIME||term.op()==WorldVisuals.Op.INDEX||term.op()==WorldVisuals.Op.RANDOM)throw new IllegalArgumentException("Pose program requires explicit deterministic inputs");
 }return count;}
}
