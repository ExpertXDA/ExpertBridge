package dev.expertbridge.core;

import dev.expertbridge.api.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class PeerRootExpressionsTest {
 private static WorldVisuals.Expr constant(double n){return WorldVisuals.Expr.constant(n);}
 @Test void usesSmallRelativeOffsetsAtWorldLimitsAndNormalizesAngles(){
  var program=new PeerRootProgram(List.of(PeerRootProgram.Signal.FROM_REL_X,PeerRootProgram.Signal.FROM_REL_Y,PeerRootProgram.Signal.FROM_REL_Z,PeerRootProgram.Signal.FIRST_YAW_DEGREES),List.of(),WorldVisuals.Expr.parameter(0),WorldVisuals.Expr.parameter(1),WorldVisuals.Expr.parameter(2),WorldVisuals.Expr.parameter(3));
  var from=new AvatarConstraints.Point(29999999.9,-64,0);var first=new AvatarConstraints.Point(29999999.1,-63,1);
  var result=PeerRootExpressions.evaluate(program,new PeerRootExpressions.Sample(1,from,0,first,540));
  assertEquals(.8,result.x(),1e-8);assertEquals(-1,result.y());assertEquals(-1,result.z());assertEquals(-180,result.yaw());
  assertEquals(program,WorldCodec.decode(WorldCodec.encode(program)));
 }
 @Test void rejectsNondeterminismUnboundInputsAndUnsafeOffsets(){
  var random=new WorldVisuals.Expr(List.of(WorldVisuals.Term.operation(WorldVisuals.Op.RANDOM)));var zero=constant(0);
  assertThrows(IllegalArgumentException.class,()->new PeerRootProgram(List.of(),List.of(),random,zero,zero,zero));
  assertThrows(IllegalArgumentException.class,()->new PeerRootProgram(List.of(),List.of(),WorldVisuals.Expr.parameter(0),zero,zero,zero));
  var program=new PeerRootProgram(List.of(),List.of(),constant(129),zero,zero,zero);var a=new AvatarConstraints.Point(0,0,0);
  assertThrows(IllegalArgumentException.class,()->PeerRootExpressions.evaluate(program,new PeerRootExpressions.Sample(1,a,0,a,0)));
  assertDoesNotThrow(()->new PeerRootExpressions.Sample(1,a,0,new AvatarConstraints.Point(129,0,0),0));
 }
}
