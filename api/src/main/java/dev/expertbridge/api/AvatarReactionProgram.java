package dev.expertbridge.api;
import java.util.*;
/** Bounded data-only reaction. The owner authors targets and channels; the renderer owns clocks and springs. */
public record AvatarReactionProgram(List<WorldVisuals.Expr> springTargets,List<Channel> channels) {
 public enum Stage { BODY, CONFIGURED }
 public enum Blend { ADD, TOWARD, CAPTURED }
 /** Parameters: age, held, drag xyz, side, head strength, emotion strength, spring xyz, envelope. */
 public static final int PARAMETERS=12, MAX_OPERATIONS=2048;
 public record Channel(Stage stage,String bone,String axis,Blend blend,WorldVisuals.Expr value,WorldVisuals.Expr weight){
  public Channel{Objects.requireNonNull(stage);Objects.requireNonNull(blend);Objects.requireNonNull(value);Objects.requireNonNull(weight);if(bone==null||!bone.matches("[a-z][a-z0-9_]{0,47}")||!Set.of("rx","ry","rz").contains(axis))throw new IllegalArgumentException("Reaction channel");}
 }
 public static final AvatarReactionProgram EMPTY=new AvatarReactionProgram(List.of(WorldVisuals.Expr.constant(0),WorldVisuals.Expr.constant(0),WorldVisuals.Expr.constant(0),new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(1)))),List.of());
 public AvatarReactionProgram{springTargets=List.copyOf(springTargets);channels=List.copyOf(channels);if(springTargets.size()!=4||channels.size()>48)throw new IllegalArgumentException("Reaction program bounds");int operations=0;for(var e:springTargets)operations=check(e,operations,8);for(var c:channels){operations=check(c.value(),operations,PARAMETERS);operations=check(c.weight(),operations,PARAMETERS);}}
 private static int check(WorldVisuals.Expr e,int operations,int parameters){for(var t:e.terms()){if(++operations>MAX_OPERATIONS||t.op()==WorldVisuals.Op.PARAMETER&&t.parameter()>=parameters||t.op()==WorldVisuals.Op.TIME||t.op()==WorldVisuals.Op.INDEX||t.op()==WorldVisuals.Op.RANDOM)throw new IllegalArgumentException("Reaction expression budget or input");}return operations;}
}
