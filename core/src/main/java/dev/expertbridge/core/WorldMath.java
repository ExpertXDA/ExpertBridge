package dev.expertbridge.core;

import dev.expertbridge.api.WorldVisuals.*;
import java.util.List;

/** Bounded pure expression evaluator; no jumps, recursion, reflection or world/gameplay reads. */
public final class WorldMath {
    private static final ThreadLocal<double[]> STACK=ThreadLocal.withInitial(()->new double[32]);
    private WorldMath() {}

    public static double evaluate(Expr expression, List<Double> parameters, double seconds, int index, long seed) {
        return evaluateWithLimit(expression,parameters,seconds,index,seed,30_000_000);
    }

    /** Root expressions may subtract two valid world positions on opposite sides of the world. */
    static double evaluateRoot(Expr expression,List<Double> parameters){
        return evaluateWithLimit(expression,parameters,0,0,0,120_000_000);
    }

    private static double evaluateWithLimit(Expr expression,List<Double> parameters,double seconds,int index,long seed,double limit) {
        double[] stack = STACK.get();
        int size = 0;
        var terms = expression.terms();
        for (int instruction = 0; instruction < terms.size(); instruction++) {
            Term term = terms.get(instruction);
            double value;
            switch (term.op()) {
                case CONSTANT -> value = term.value();
                case PARAMETER -> value = term.parameter() < parameters.size() ? parameters.get(term.parameter()) : 0;
                case TIME -> value = seconds;
                case INDEX -> value = index;
                case RANDOM -> {
                    long mixed = seed ^ (0x9e3779b97f4a7c15L * (index + 1L))
                            ^ (0xbf58476d1ce4e5b9L * (instruction + 1L)) ^ Double.doubleToLongBits(term.value());
                    mixed = (mixed ^ mixed >>> 30) * 0xbf58476d1ce4e5b9L;
                    mixed = (mixed ^ mixed >>> 27) * 0x94d049bb133111ebL;
                    // Shift the unsigned result after the final mixing, independent of host RNG.
                    long bits = mixed ^ mixed >>> 31;
                    value = (bits >>> 11) * 0x1.0p-53;
                }
                case SMOOTHERSTEP -> {double t=Math.clamp(stack[--size],0,1);value=t*t*t*(t*(t*6-15)+10);}
                case EXP -> value = Math.exp(stack[--size]);
                case SIN -> value = Math.sin(stack[--size]);
                case COS -> value = Math.cos(stack[--size]);
                case ABS -> value = Math.abs(stack[--size]);
                case FLOOR -> value = Math.floor(stack[--size]);
                case SQRT -> value = Math.sqrt(Math.max(0, stack[--size]));
                case NEGATE -> value = -stack[--size];
                case SELECT -> { double no = stack[--size], yes = stack[--size], condition = stack[--size]; value = condition != 0 ? yes : no; }
                case CLAMP -> { double max = stack[--size], min = stack[--size], x = stack[--size]; value = Math.max(Math.min(min,max), Math.min(Math.max(min,max),x)); }
                default -> {
                    double b = stack[--size], a = stack[--size];
                    value = switch (term.op()) {
                        case ADD -> a + b;
                        case SUBTRACT -> a - b;
                        case MULTIPLY -> a * b;
                        case DIVIDE -> b == 0 ? 0 : a / b;
                        case MODULO -> b == 0 ? 0 : a % b;
                        case MINIMUM -> Math.min(a,b);
                        case MAXIMUM -> Math.max(a,b);
                        case ATAN2 -> Math.atan2(a,b);
                        case LESS -> a < b ? 1 : 0;
                        default -> throw new IllegalArgumentException("Unexpected expression operation");
                    };
                }
            }
            stack[size++] = Double.isFinite(value) ? Math.clamp(value, -limit, limit) : 0;
        }
        return stack[0];
    }
}
