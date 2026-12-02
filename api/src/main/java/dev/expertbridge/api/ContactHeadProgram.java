package dev.expertbridge.api;
import java.util.*;
/** Owner-authored head response, in degrees. Inputs: contact, pressure, horizontal, vertical, age ticks, strength, stable phase. */
public record ContactHeadProgram(List<WorldVisuals.Expr> axes){
 public static final ContactHeadProgram NONE=new ContactHeadProgram(List.of(WorldVisuals.Expr.constant(0),WorldVisuals.Expr.constant(0),WorldVisuals.Expr.constant(0)));
 public ContactHeadProgram{axes=List.copyOf(axes);if(axes.size()!=3)throw new IllegalArgumentException("Contact head axes");int count=0;for(var e:axes)for(var t:e.terms())if(++count>256||t.op()==WorldVisuals.Op.PARAMETER&&t.parameter()>=7||t.op()==WorldVisuals.Op.TIME||t.op()==WorldVisuals.Op.INDEX||t.op()==WorldVisuals.Op.RANDOM)throw new IllegalArgumentException("Contact head expression");}
}
