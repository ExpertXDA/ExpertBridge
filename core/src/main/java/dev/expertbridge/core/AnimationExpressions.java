package dev.expertbridge.core;

import dev.expertbridge.api.Animations;
import dev.expertbridge.api.Animations.*;
import dev.expertbridge.api.Binary32Data;
import java.util.*;

/** Fixed, bounded arithmetic only. No code, state, callbacks, randomness or independent clock. */
public final class AnimationExpressions {
    private AnimationExpressions() {}
    public static final class Budget {
        private int remaining;
        public Budget(int operations) {
            if (operations < 0 || operations > Animations.MAX_ACTIVE_SCALAR_OPS)
                throw new IllegalArgumentException("Scalar evaluation budget");
            remaining = operations;
        }
        public int remaining() { return remaining; }
        /** Shared by DAG evaluation and explicitly typed stream/layer work. */
        public void consume(int operations) {
            if (operations < 0 || operations > remaining)
                throw new IllegalArgumentException("Scalar frame operation budget exceeded");
            remaining -= operations;
        }
    }
    public static Map<String,Double> evaluate(ScalarProgram program,double timeMs,Budget budget) {
        return evaluateChannels(program,timeMs,budget).ordinaryOnly();
    }
    public static SampledChannels evaluateChannels(ScalarProgram program,double timeMs,Budget budget) {
        if (!Double.isFinite(timeMs) || timeMs < 0 || timeMs > Animations.MAX_DURATION)
            throw new IllegalArgumentException("Scalar program time");
        Objects.requireNonNull(budget).consume(program.operations());
        double[] values = new double[program.nodes().size()];
        int[] data = program.requiresBinary32Data() ? new int[values.length] : null;
        for (int i=0; i<values.length; i++) {
            ScalarNode node = program.nodes().get(i);
            double a=node.a()<0?0:values[node.a()], b=node.b()<0?0:values[node.b()], c=node.c()<0?0:values[node.c()];
            int x=data==null||node.a()<0?0:data[node.a()], y=data==null||node.b()<0?0:data[node.b()], z=data==null||node.c()<0?0:data[node.c()];
            if (node.resultType()==ValueType.BINARY32_DATA) {
                data[i] = switch(node.op()) {
                    case BINARY32_CONSTANT -> node.dataBits();
                    case BINARY32_FROM_SCALAR -> Binary32Data.bits((float)a);
                    case BINARY32_ADD -> Binary32Data.add(x,y);
                    case BINARY32_SUBTRACT -> Binary32Data.subtract(x,y);
                    case BINARY32_MULTIPLY -> Binary32Data.multiply(x,y);
                    case BINARY32_DIVIDE -> Binary32Data.divide(x,y);
                    case BINARY32_MIN -> Binary32Data.min(x,y);
                    case BINARY32_MAX -> Binary32Data.max(x,y);
                    case BINARY32_WRAP_DEGREES -> Binary32Data.wrapDegrees(x);
                    case BINARY32_SELECT -> a!=0?y:z;
                    case BINARY32_SAMPLE_STEP -> AnimationMath.sampleBinary32(program.dataCurves().get((int)node.constant()),a);
                    default -> throw new IllegalArgumentException("Binary32 result opcode");
                };
                continue;
            }
            double v = switch (node.op()) {
                case CONSTANT -> node.constant();
                case TIME_MS -> timeMs;
                case ADD -> a+b;
                case SUBTRACT -> a-b;
                case MULTIPLY -> a*b;
                case DIVIDE -> { if (b==0) throw new IllegalArgumentException("Scalar division by zero"); yield a/b; }
                case MIN -> Math.min(a,b);
                case MAX -> Math.max(a,b);
                case SIN -> Math.sin(a);
                case CEIL -> Math.ceil(a);
                case FLOOR -> Math.floor(a);
                case CLAMP -> { if (b>c) throw new IllegalArgumentException("Scalar clamp bounds"); yield Math.max(b,Math.min(c,a)); }
                case WRAP_DEGREES -> { double d=a%360; if(d>=180)d-=360; if(d< -180)d+=360; yield d; }
                case FLOAT32 -> (double)(float)a;
                case LESS -> a<b?1:0;
                case SELECT -> a!=0?b:c;
                case SAMPLE_TRACK -> AnimationMath.sampleScalar(program.curves().get((int)node.constant()),a);
                case BINARY32_TO_SCALAR -> {
                    if(!Binary32Data.isFinite(x)) throw new IllegalArgumentException("Source binary32 result is nonfinite at ordinary export");
                    yield Binary32Data.value(x);
                }
                case BINARY32_LESS -> Binary32Data.value(x)<Binary32Data.value(y)?1:0;
                case BINARY32_IS_FINITE -> Binary32Data.isFinite(x)?1:0;
                default -> throw new IllegalArgumentException("Scalar result opcode");
            };
            if (!Double.isFinite(v) || Math.abs(v)>1e12)
                throw new IllegalArgumentException("Scalar expression intermediate bounds");
            values[i]=v;
        }
        var ordinary=new LinkedHashMap<String,Double>();
        var binary32=new LinkedHashMap<String,Integer>();
        for(ScalarOutput output:program.outputs()) {
            if(output.type()==ValueType.BINARY32_DATA) binary32.put(output.target(),data[output.node()]);
            else {
                double v=values[output.node()];
                if (Math.abs(v)>Animations.scalarLimit(output.unit())) throw new IllegalArgumentException("Scalar expression output bounds");
                ordinary.put(output.target(),v);
            }
        }
        return new SampledChannels(ordinary,binary32);
    }
}
