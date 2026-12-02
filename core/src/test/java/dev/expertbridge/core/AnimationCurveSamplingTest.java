package dev.expertbridge.core;
import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class AnimationCurveSamplingTest {
 private Clip clip(){
  var curve=new ScalarTrack("immutable",ScalarUnit.DEGREES,CurveInterpolation.MONOTONE_CUBIC,List.of(new ScalarKey(0,0),new ScalarKey(100,17.3),new ScalarKey(200,20)));
  var program=new ScalarProgram(List.of(ScalarNode.time(),new ScalarNode(ScalarOp.SAMPLE_TRACK,0,-1,-1,0),ScalarNode.unary(ScalarOp.FLOAT32,1)),List.of(new ScalarOutput("bone.head.rx",ScalarUnit.DEGREES,2)),List.of(curve));
  return new Clip(new ActionId("test:sample_curve"),AvatarRigSchema.rig(),200,List.of(),List.of(),List.of(),0,200,program);
 }
 @Test void exactKnotsFractionalFloatClampAndWire(){var clip=clip();for(double t:new double[]{-1,0,.1,99.999,100,100.001,150,200,1000})assertEquals((double)(float)AnimationMath.sampleScalar(clip.scalarProgram().curves().getFirst(),Math.max(0,Math.min(200,t))),AnimationMath.sampleScalars(clip,t).get("bone.head.rx"));byte[] bytes=AnimationWire.encodeClip(clip);assertEquals(5,bytes[0]);assertEquals(clip,AnimationWire.decodeClip(bytes));for(int i=0;i<bytes.length;i++){byte[] bad=Arrays.copyOf(bytes,i);assertThrows(IllegalArgumentException.class,()->AnimationWire.decodeClip(bad));}}
 @Test void immutableReferencesAndOperationCost(){var p=clip().scalarProgram();assertTrue(p.operations()>p.nodes().size()+p.outputs().size());assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.time(),new ScalarNode(ScalarOp.SAMPLE_TRACK,0,-1,-1,1)),p.outputs(),p.curves()));assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.time(),new ScalarNode(ScalarOp.SAMPLE_TRACK,0,-1,-1,.5)),p.outputs(),p.curves()));assertThrows(IllegalArgumentException.class,()->AnimationExpressions.evaluate(p,100,new AnimationExpressions.Budget(p.operations()-1)));assertThrows(UnsupportedOperationException.class,()->p.curves().clear());}
 @Test void lowerSchemaRejectsCurvesButKeepsOldExpressions(){UUID viewer=UUID.randomUUID();var delivery=new AnimationDelivery(()->0L,(p,b)->{},e->{throw e;});delivery.negotiate(viewer,1,5);assertFalse(delivery.supports(viewer,clip()));assertFalse(delivery.capabilities(viewer).contains(Capability.SCALAR_CURVE_SAMPLING));assertTrue(delivery.capabilities(viewer).contains(Capability.SCALAR_EXPRESSIONS));delivery.negotiate(viewer,1,6);assertTrue(delivery.supports(viewer,clip()));assertTrue(delivery.capabilities(viewer).contains(Capability.SCALAR_CURVE_SAMPLING));}
}
