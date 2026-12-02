package dev.expertbridge.core;
import dev.expertbridge.api.*;
import static dev.expertbridge.api.Animations.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class ScalarWorldBoundsTest {
 @Test void worldBorderValuesAcceptedAcrossContracts(){
  for(double coordinate:new double[]{-30_000_000,-2_000_000,2_000_000,30_000_000}){
   var value=new ScalarValue(ScalarUnit.BLOCKS,coordinate,CurveInterpolation.LINEAR);
   AvatarRigSchema.validate(new ScalarPose(Map.of("transition.worldX",value)));
   assertDoesNotThrow(()->new ScalarTrack("transition.worldX",ScalarUnit.BLOCKS,CurveInterpolation.LINEAR,List.of(new ScalarKey(0,coordinate))));
   var program=new ScalarProgram(List.of(ScalarNode.constant(coordinate)),List.of(new ScalarOutput("transition.worldX",ScalarUnit.BLOCKS,0)));
   assertEquals(coordinate,AnimationExpressions.evaluate(program,0,new AnimationExpressions.Budget(MAX_ACTIVE_SCALAR_OPS)).get("transition.worldX"));
  }
 }
 @Test void worldBorderOverflowAndOtherUnitsStillFailClosed(){
  assertThrows(IllegalArgumentException.class,()->new ScalarValue(ScalarUnit.BLOCKS,30_000_001,CurveInterpolation.LINEAR));
  assertThrows(IllegalArgumentException.class,()->new ScalarValue(ScalarUnit.DEGREES,1_000_001,CurveInterpolation.LINEAR));
  assertThrows(IllegalArgumentException.class,()->new ScalarTrack("bone.root.height",ScalarUnit.PIXELS,CurveInterpolation.LINEAR,List.of(new ScalarKey(0,2_000_000))));
  assertThrows(IllegalArgumentException.class,()->AvatarRigSchema.validateValue("bone.root.rx",2_000_000));
  var program=new ScalarProgram(List.of(ScalarNode.constant(30_000_001)),List.of(new ScalarOutput("transition.worldZ",ScalarUnit.BLOCKS,0)));
  assertThrows(IllegalArgumentException.class,()->AnimationExpressions.evaluate(program,0,new AnimationExpressions.Budget(MAX_ACTIVE_SCALAR_OPS)));
 }
}
