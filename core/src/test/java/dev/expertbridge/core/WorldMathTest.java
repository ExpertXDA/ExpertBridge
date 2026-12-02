package dev.expertbridge.core;

import static org.junit.jupiter.api.Assertions.*;

import dev.expertbridge.api.WorldVisuals.*;
import java.util.*;
import org.junit.jupiter.api.Test;

class WorldMathTest {
    private static Term c(double value){return Term.constant(value);}
    private static Term op(Op op){return Term.operation(op);}
    private static double eval(Term... terms){return WorldMath.evaluate(new Expr(List.of(terms)),List.of(),0,0,0);}

    @Test void postfixOperatorsUseTheirDeclaredOrderAndSourceInputs() {
        Expr expr=new Expr(List.of(c(2),c(3),op(Op.ADD),op(Op.TIME),op(Op.MULTIPLY),
                Term.parameter(1),op(Op.ADD),op(Op.INDEX),op(Op.SUBTRACT)));
        assertEquals(22,WorldMath.evaluate(expr,List.of(9d,7d),4,5,3));
        assertEquals(-3,eval(c(2),c(5),op(Op.SUBTRACT)));
        assertEquals(.4,eval(c(2),c(5),op(Op.DIVIDE)),1e-12);
        assertEquals(2,eval(c(12),c(5),op(Op.MODULO)));
        assertEquals(Math.atan2(2,5),eval(c(2),c(5),op(Op.ATAN2)),1e-12);
        assertEquals(10,eval(c(1),c(10),c(20),op(Op.SELECT)));
        assertEquals(20,eval(c(0),c(10),c(20),op(Op.SELECT)));
        assertEquals(1.5,eval(c(1.5),c(2),c(1),op(Op.CLAMP)));
        assertEquals(0,WorldMath.evaluate(Expr.parameter(3),List.of(),0,0,0));
    }

    @Test void seededRandomIsRepeatableAndDoesNotShareAHostRandomGenerator() {
        Expr expr=new Expr(List.of(op(Op.RANDOM)));
        List<Double> first=new ArrayList<>(),second=new ArrayList<>();
        for(int i=0;i<50;i++)first.add(WorldMath.evaluate(expr,List.of(),0,i,912));
        for(int i=0;i<50;i++){Math.random();second.add(WorldMath.evaluate(expr,List.of(),100,i,912));}
        assertEquals(first,second);
        assertTrue(first.stream().allMatch(value->value>=0&&value<1));
        assertTrue(new HashSet<>(first).size()>45);
        assertNotEquals(first.getFirst(),WorldMath.evaluate(expr,List.of(),0,0,913));
    }

    @Test void arithmeticAndExpressionBoundsCannotProduceUnboundedOrNonfiniteGeometry() {
        assertEquals(0,eval(c(2),c(0),op(Op.DIVIDE)));
        assertEquals(0,eval(c(2),c(0),op(Op.MODULO)));
        assertEquals(0,eval(c(-4),op(Op.SQRT)));
        assertEquals(30_000_000,eval(c(1_000_000),c(1_000_000),op(Op.MULTIPLY)));
        assertEquals(0,WorldMath.evaluate(new Expr(List.of(op(Op.TIME))),List.of(),Double.NaN,0,0));
        assertThrows(IllegalArgumentException.class,()->new Expr(List.of(op(Op.ADD))));
        assertThrows(IllegalArgumentException.class,()->new Expr(List.of(c(1),c(2))));
        assertThrows(IllegalArgumentException.class,()->new Expr(List.of(c(1),c(2),op(Op.SELECT))));
        List<Term> deep=new ArrayList<>();for(int i=0;i<33;i++)deep.add(c(1));for(int i=0;i<32;i++)deep.add(op(Op.ADD));
        assertThrows(IllegalArgumentException.class,()->new Expr(deep));
        List<Term> longExpr=new ArrayList<>();longExpr.add(c(1));for(int i=0;i<48;i++){longExpr.add(c(0));longExpr.add(op(Op.ADD));}
        assertThrows(IllegalArgumentException.class,()->new Expr(longExpr));
    }
}
