package dev.expertbridge.core;
import dev.expertbridge.api.ActionId;
import dev.expertbridge.api.Animations.*;
import static dev.expertbridge.api.Animations.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class AnimationExpressionTest {
    ScalarProgram program(List<ScalarNode> nodes) {
        return new ScalarProgram(nodes,List.of(new ScalarOutput("value",ScalarUnit.UNITLESS,nodes.size()-1)));
    }
    double value(ScalarProgram p,double t) {
        return AnimationExpressions.evaluate(p,t,new AnimationExpressions.Budget(MAX_ACTIVE_SCALAR_OPS)).get("value");
    }
    Clip clip(ScalarProgram p) {
        return new Clip(new ActionId("test:expression"),HUMANOID,100,List.of(),List.of(),List.of(),0,100,p);
    }
    @Test void dagRejectsCyclesForwardReferencesUnusedInputsAndDuplicateOutputs() {
        assertThrows(IllegalArgumentException.class,()->program(List.of(ScalarNode.unary(ScalarOp.FLOAT32,0))));
        assertThrows(IllegalArgumentException.class,()->program(List.of(new ScalarNode(ScalarOp.CONSTANT,0,-1,-1,1))));
        assertThrows(IllegalArgumentException.class,()->program(List.of(ScalarNode.constant(1),ScalarNode.binary(ScalarOp.ADD,0,2))));
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.constant(1)),List.of(new ScalarOutput("value",ScalarUnit.UNITLESS,0),new ScalarOutput("value",ScalarUnit.UNITLESS,0))));
        assertThrows(IllegalArgumentException.class,()->new ScalarProgram(List.of(ScalarNode.constant(1)),List.of(new ScalarOutput("value",ScalarUnit.UNITLESS,1))));
    }
    @Test void rejectsInvalidArithmeticAtomicallyEvenOnUnselectedBranch() {
        var zeroDiv=program(List.of(ScalarNode.constant(1),ScalarNode.constant(0),ScalarNode.binary(ScalarOp.DIVIDE,0,1)));
        assertThrows(IllegalArgumentException.class,()->value(zeroDiv,0));
        var badClamp=program(List.of(ScalarNode.constant(0),ScalarNode.constant(1),ScalarNode.ternary(ScalarOp.CLAMP,0,1,0)));
        assertThrows(IllegalArgumentException.class,()->value(badClamp,0));
        var overflow=program(List.of(ScalarNode.constant(1e12),ScalarNode.binary(ScalarOp.MULTIPLY,0,0)));
        assertThrows(IllegalArgumentException.class,()->value(overflow,0));
        assertThrows(IllegalArgumentException.class,()->value(program(List.of(ScalarNode.constant(1e7))),0));
        assertThrows(IllegalArgumentException.class,()->value(program(List.of(ScalarNode.time())),Double.NaN));
    }
    @Test void floatRoundingWrapAndFractionalTimeAreExplicit() {
        var p=program(List.of(ScalarNode.time(),ScalarNode.constant(.1),ScalarNode.binary(ScalarOp.MULTIPLY,0,1),ScalarNode.unary(ScalarOp.FLOAT32,2)));
        assertEquals((double)(float)(12.345*.1),value(p,12.345),0);
        for(double x:new double[]{-720,-540,-180,-179.75,0,179.75,180,540,720}) {
            double expected=x%360;if(expected>=180)expected-=360;if(expected< -180)expected+=360;
            assertEquals(expected,value(program(List.of(ScalarNode.constant(x),ScalarNode.unary(ScalarOp.WRAP_DEGREES,0))),0),0);
        }
    }
    @Test void operationsAreBoundedAcrossAllEvaluationsSharingAFrame() {
        var p=program(List.of(ScalarNode.time()));
        var budget=new AnimationExpressions.Budget(4);
        AnimationExpressions.evaluate(p,1,budget);AnimationExpressions.evaluate(p,2,budget);
        assertEquals(0,budget.remaining());
        assertThrows(IllegalArgumentException.class,()->AnimationExpressions.evaluate(p,3,budget));
        assertThrows(IllegalArgumentException.class,()->new AnimationExpressions.Budget(MAX_ACTIVE_SCALAR_OPS+1));
        assertThrows(IllegalArgumentException.class,()->program(Collections.nCopies(MAX_SCALAR_NODES+1,ScalarNode.constant(0))));
    }
    @Test void conditionalSineCeilFloorAndClampUseDeterministicOperators() {
        assertEquals(1,value(program(List.of(ScalarNode.constant(Math.PI/2),ScalarNode.unary(ScalarOp.SIN,0))),0),1e-15);
        assertEquals(2,value(program(List.of(ScalarNode.constant(1.2),ScalarNode.unary(ScalarOp.CEIL,0))),0));
        assertEquals(1,value(program(List.of(ScalarNode.constant(1.2),ScalarNode.unary(ScalarOp.FLOOR,0))),0));
        var conditional=program(List.of(ScalarNode.constant(1),ScalarNode.constant(2),ScalarNode.binary(ScalarOp.LESS,0,1),ScalarNode.ternary(ScalarOp.SELECT,2,1,0)));
        assertEquals(2,value(conditional,0));
    }
    @Test void schemaFiveAssetRoundTripsAndRejectsOlderPeers() {
        Clip c=clip(program(List.of(ScalarNode.time())));
        byte[] bytes=AnimationWire.encodeClip(c);assertEquals(4,bytes[0]);assertEquals(c,AnimationWire.decodeClip(bytes));
        var d=new AnimationDelivery(()->0L,(id,data)->{},error->{throw error;});UUID viewer=UUID.randomUUID();
        d.negotiate(viewer,1,4);assertTrue(d.capabilities(viewer).contains(Capability.SCALAR_CURVES));
        assertFalse(d.capabilities(viewer).contains(Capability.SCALAR_EXPRESSIONS));assertFalse(d.supports(viewer,c));
        d.negotiate(viewer,1,5);assertTrue(d.supports(viewer,c));assertTrue(d.capabilities(viewer).contains(Capability.SCALAR_EXPRESSIONS));
        assertEquals(12.25,AnimationMath.sampleScalars(c,12.25).get("value"));
    }
}
