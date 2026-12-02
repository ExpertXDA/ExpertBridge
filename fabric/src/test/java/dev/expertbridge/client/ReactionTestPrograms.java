package dev.expertbridge.client;
import dev.expertbridge.api.*;import java.util.*;
final class ReactionTestPrograms {
 static final AvatarReactionProgram PULSE=new AvatarReactionProgram(List.of(WorldVisuals.Expr.constant(0),WorldVisuals.Expr.constant(0),WorldVisuals.Expr.constant(0),new WorldVisuals.Expr(List.of(WorldVisuals.Term.parameter(1),WorldVisuals.Term.constant(1),WorldVisuals.Term.parameter(0),WorldVisuals.Term.constant(Math.PI/18),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY),WorldVisuals.Term.operation(WorldVisuals.Op.SIN),WorldVisuals.Term.parameter(0),WorldVisuals.Term.constant(-1D/18),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY),WorldVisuals.Term.operation(WorldVisuals.Op.EXP),WorldVisuals.Term.operation(WorldVisuals.Op.MULTIPLY),WorldVisuals.Term.operation(WorldVisuals.Op.SELECT)))),List.of());
}
