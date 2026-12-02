package dev.expertbridge.core;

import dev.expertbridge.api.Animations.*;
import dev.expertbridge.api.Animations.Vector;
import dev.expertbridge.api.Binary32Data;
import dev.expertbridge.api.Binary32Track;

import java.util.*;

public final class AnimationMath {
    private static final Vector ZERO = new Vector(0, 0, 0);
    private static final Vector ONE = new Vector(1, 1, 1);

    private AnimationMath() {}

    public static Quaternion multiply(Quaternion a, Quaternion b) {
        return new Quaternion(
                a.w() * b.x() + a.x() * b.w() + a.y() * b.z() - a.z() * b.y(),
                a.w() * b.y() - a.x() * b.z() + a.y() * b.w() + a.z() * b.x(),
                a.w() * b.z() + a.x() * b.y() - a.y() * b.x() + a.z() * b.w(),
                a.w() * b.w() - a.x() * b.x() - a.y() * b.y() - a.z() * b.z());
    }

    public static Quaternion slerp(Quaternion a, Quaternion b, float t) {
        double dot = a.x() * b.x() + a.y() * b.y() + a.z() * b.z() + a.w() * b.w();
        double sign = dot < 0 ? -1 : 1;
        dot = Math.min(1, Math.abs(dot));
        double left = 1 - t, right = t;
        if (dot < .9995) {
            double angle = Math.acos(dot);
            left = Math.sin(left * angle) / Math.sin(angle);
            right = Math.sin(right * angle) / Math.sin(angle);
        }
        right *= sign;
        return new Quaternion(
                (float) (left * a.x() + right * b.x()),
                (float) (left * a.y() + right * b.y()),
                (float) (left * a.z() + right * b.z()),
                (float) (left * a.w() + right * b.w()));
    }

    public static float unit(double value) {
        return (float) Math.max(0, Math.min(1, value));
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static Vector lerp(Vector a, Vector b, float t) {
        return new Vector(lerp(a.x(), b.x(), t), lerp(a.y(), b.y(), t), lerp(a.z(), b.z(), t));
    }

    public static Transform align(RootTransform actor, SceneAnchor anchor, String role) {
        if (!actor.world().equals(anchor.root().world()))
            throw new IllegalArgumentException("Scene anchor in another world");
        SceneOffset offset =
                anchor.offsets().getOrDefault(role, new SceneOffset(ZERO, Quaternion.IDENTITY));
        double[] shift =
                rotate(
                        anchor.root().rotation(),
                        offset.translation().x(),
                        offset.translation().y(),
                        offset.translation().z());
        var point = anchor.root().position();
        var origin = actor.position();
        var q = actor.rotation();
        var inverse = new Quaternion(-q.x(), -q.y(), -q.z(), q.w());
        double[] delta =
                rotate(
                        inverse,
                        point.x() + shift[0] - origin.x(),
                        point.y() + shift[1] - origin.y(),
                        point.z() + shift[2] - origin.z());
        if (Math.abs(delta[0]) > 1 || Math.abs(delta[1]) > 1 || Math.abs(delta[2]) > 1)
            throw new IllegalArgumentException("Scene anchor exceeds visual root limit");
        return new Transform(
                new Vector((float) delta[0], (float) delta[1], (float) delta[2]),
                multiply(inverse, multiply(anchor.root().rotation(), offset.rotation())),
                null,
                null,
                null);
    }

    public static Map<String, Transform> alignRoot(
            Map<String, Transform> values, Transform alignment) {
        if (alignment == null) return values;
        var result = new HashMap<>(values);
        Transform root = values.getOrDefault("root", EMPTY);
        Vector position = alignment.translation();
        Vector delta = root.translation() == null ? ZERO : root.translation();
        double[] rotated = rotate(alignment.rotation(), delta.x(), delta.y(), delta.z());
        result.put(
                "root",
                new Transform(
                        new Vector(
                                clamp((float) (position.x() + rotated[0]), -1, 1),
                                clamp((float) (position.y() + rotated[1]), -1, 1),
                                clamp((float) (position.z() + rotated[2]), -1, 1)),
                        multiply(
                                alignment.rotation(),
                                root.rotation() == null ? Quaternion.IDENTITY : root.rotation()),
                        root.scale(),
                        root.visible(),
                        root.bend()));
        return Map.copyOf(result);
    }

    private static double[] rotate(Quaternion q, double x, double y, double z) {
        double tx = 2 * (q.y() * z - q.z() * y),
                ty = 2 * (q.z() * x - q.x() * z),
                tz = 2 * (q.x() * y - q.y() * x);
        return new double[] {
            x + q.w() * tx + q.y() * tz - q.z() * ty,
            y + q.w() * ty + q.z() * tx - q.x() * tz,
            z + q.w() * tz + q.x() * ty - q.y() * tx
        };
    }

    public static Transform interpolate(Transform a, Transform b, float t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        // Interpolate numeric values only while both keys own that channel.
        // Setting or clearing a channel takes effect at the next key.
        return new Transform(
                a.translation() == null || b.translation() == null
                        ? a.translation()
                        : lerp(a.translation(), b.translation(), t),
                a.rotation() == null || b.rotation() == null
                        ? a.rotation()
                        : slerp(a.rotation(), b.rotation(), t),
                a.scale() == null || b.scale() == null ? a.scale() : lerp(a.scale(), b.scale(), t),
                a.visible() == null || b.visible() == null || t < .5f ? a.visible() : b.visible(),
                a.bend() == null || b.bend() == null
                        ? a.bend()
                        : Float.valueOf(lerp(a.bend(), b.bend(), t)));
    }

    public static Transform compose(Transform base, Transform delta, float weight, Blend mode) {
        boolean additive = mode == Blend.ADDITIVE;
        Vector translation = base.translation();
        if (delta.translation() != null) {
            var from = translation == null ? ZERO : translation;
            var to = delta.translation();
            translation =
                    additive
                            ? new Vector(
                                    clamp(from.x() + to.x() * weight, -16, 16),
                                    clamp(from.y() + to.y() * weight, -16, 16),
                                    clamp(from.z() + to.z() * weight, -16, 16))
                            : lerp(from, to, weight);
        }
        Quaternion rotation = base.rotation();
        if (delta.rotation() != null) {
            var from = rotation == null ? Quaternion.IDENTITY : rotation;
            rotation =
                    slerp(
                            from,
                            additive ? multiply(from, delta.rotation()) : delta.rotation(),
                            weight);
        }
        Vector scale = base.scale();
        if (delta.scale() != null) {
            var from = scale == null ? ONE : scale;
            var to = delta.scale();
            scale =
                    additive
                            ? new Vector(
                                    clamp(from.x() * lerp(1, to.x(), weight), .125f, 4),
                                    clamp(from.y() * lerp(1, to.y(), weight), .125f, 4),
                                    clamp(from.z() * lerp(1, to.z(), weight), .125f, 4))
                            : lerp(from, to, weight);
        }
        return new Transform(
                translation,
                rotation,
                scale,
                weight >= .5f && delta.visible() != null ? delta.visible() : base.visible(),
                null);
    }

    private static float clamp(float value, float low, float high) {
        return Math.max(low, Math.min(high, value));
    }

    public static Transform filter(Transform value, Set<Channel> mask) {
        return new Transform(
                mask.contains(Channel.TRANSLATION) ? value.translation() : null,
                mask.contains(Channel.ROTATION) ? value.rotation() : null,
                mask.contains(Channel.SCALE) ? value.scale() : null,
                mask.contains(Channel.VISIBILITY) ? value.visible() : null,
                mask.contains(Channel.BEND) ? value.bend() : null);
    }

    public static Transform set(Transform base, Transform changes) {
        return new Transform(
                changes.translation() == null ? base.translation() : changes.translation(),
                changes.rotation() == null ? base.rotation() : changes.rotation(),
                changes.scale() == null ? base.scale() : changes.scale(),
                changes.visible() == null ? base.visible() : changes.visible(),
                changes.bend() == null ? base.bend() : changes.bend());
    }

    public static final Transform EMPTY = new Transform(null, null, null, null, null);

    public static Map<String, Transform> apply(Map<String, Transform> previous, PoseFrame frame) {
        if (frame.baseline() == 0) return frame.pose();
        var result = new HashMap<>(previous);
        frame.clear()
                .forEach(
                        (bone, channels) ->
                                result.computeIfPresent(
                                        bone,
                                        (id, old) -> {
                                            var kept = EnumSet.allOf(Channel.class);
                                            kept.removeAll(channels);
                                            Transform value = filter(old, kept);
                                            return value.equals(EMPTY) ? null : value;
                                        }));
        frame.pose().forEach((bone, value) -> result.merge(bone, value, AnimationMath::set));
        return Map.copyOf(result);
    }

    public static Map<String, Transform> interpolate(
            Map<String, Transform> a, Map<String, Transform> b, float t) {
        if (t <= 0) return a;
        if (t >= 1) return b;
        var result = new HashMap<String, Transform>();
        a.forEach(
                (id, previous) -> {
                    Transform next = b.get(id);
                    result.put(id, next == null ? previous : interpolate(previous, next, t));
                });
        return result;
    }

    public static float layerWeight(
            Layer layer, long time, long started, long stopped, int fadeOutMs) {
        long fadeInTime = Math.min(time, stopped);
        float weight =
                layer.weight()
                        * (layer.fadeInMs() == 0
                                ? 1
                                : unit((fadeInTime - started) / (double) layer.fadeInMs()));
        return time < stopped
                ? weight
                : weight * (fadeOutMs == 0 ? 0 : 1 - unit((time - stopped) / (double) fadeOutMs));
    }

    /** Full frames reset; deltas preserve scalars unless supplying an atomic replacement. */
    public static ScalarPose applyScalars(ScalarPose previous, PoseFrame frame) {
        if (frame.scalarPose() != null) return frame.scalarPose();
        return frame.baseline() == 0 ? new ScalarPose(Map.of()) : previous;
    }

    public static Map<String, Double> sampleScalars(ScalarPose a, ScalarPose b, double fraction) {
        if (a.requiresBinary32Data() || b.requiresBinary32Data())
            throw new IllegalArgumentException("Typed binary32 snapshot requires sampleChannels");
        return sampleOrdinaryScalars(a,b,fraction);
    }
    private static Map<String, Double> sampleOrdinaryScalars(ScalarPose a, ScalarPose b, double fraction) {
        double t = Math.max(0, Math.min(1, fraction));
        if (!Double.isFinite(t)) throw new IllegalArgumentException("Nonfinite scalar stream time");
        if (t >= 1) a = b;
        var result = new LinkedHashMap<String, Double>();
        for (var entry : a.values().entrySet()) {
            var left = entry.getValue(); var right = b.values().get(entry.getKey());
            double value = left.value();
            if (t < 1 && right != null && right.unit() == left.unit()) {
                double eased = switch (left.interpolation()) {
                    case STEP -> 0;
                    case LINEAR -> t;
                    case SMOOTH -> t*t*(3-2*t);
                    case SMOOTHER -> t*t*t*(t*(t*6-15)+10);
                    default -> throw new IllegalArgumentException("Unsupported stream interpolation");
                };
                value += (right.value()-value)*eased;
            }
            result.put(entry.getKey(), value);
        }
        return Map.copyOf(result);
    }

    /** Typed snapshots use the same interpolation fraction and shared work budget. */
    public static SampledChannels sampleChannels(ScalarPose a,ScalarPose b,double fraction) {
        return sampleChannels(a,b,fraction,new AnimationExpressions.Budget(dev.expertbridge.api.Animations.MAX_ACTIVE_SCALAR_OPS));
    }
    public static SampledChannels sampleChannels(ScalarPose a,ScalarPose b,double fraction,AnimationExpressions.Budget budget) {
        double t=Math.max(0,Math.min(1,fraction));
        if(!Double.isFinite(t)) throw new IllegalArgumentException("Nonfinite scalar stream time");
        // Both buffered snapshots can own disjoint channels; charge their union conservatively.
        budget.consume(dev.expertbridge.api.Animations.BINARY32_STREAM_ENDPOINT_OPS*(a.binary32().size()+b.binary32().size()));
        Map<String,Double> ordinary=sampleOrdinaryScalars(a,b,fraction);
        if(t>=1) a=b;
        var result=new LinkedHashMap<String,Integer>();
        for(var entry:a.binary32().entrySet()) {
            Binary32Value left=entry.getValue(),right=b.binary32().get(entry.getKey());
            int bits=left.bits();
            if(t>0 && t<1 && right!=null && right.unit()==left.unit() && left.interpolation()!=CurveInterpolation.STEP) {
                float weight=(float)t;
                if(left.interpolation()==CurveInterpolation.SMOOTH) weight=weight*weight*(3.0f-2.0f*weight);
                bits=Binary32Data.lerp(bits,right.bits(),weight);
            }
            result.put(entry.getKey(),bits);
        }
        return new SampledChannels(ordinary,result);
    }

    /** Evaluates registered profile channels on the same phase as ordinary transform tracks. */
    public static Map<String, Double> sampleScalars(Clip clip, double time) {
        return sampleScalars(clip,time,new AnimationExpressions.Budget(dev.expertbridge.api.Animations.MAX_ACTIVE_SCALAR_OPS));
    }
    public static Map<String, Double> sampleScalars(Clip clip,double time,AnimationExpressions.Budget budget) {
        return sampleChannels(clip,time,budget).ordinaryOnly();
    }
    public static SampledChannels sampleChannels(Clip clip,double time) {
        return sampleChannels(clip,time,new AnimationExpressions.Budget(dev.expertbridge.api.Animations.MAX_ACTIVE_SCALAR_OPS));
    }
    public static SampledChannels sampleChannels(Clip clip,double time,AnimationExpressions.Budget budget) {
        var values=new LinkedHashMap<String,Double>();
        var data=new LinkedHashMap<String,Integer>();
        budget.consume(clip.directScalarOperations());
        for(ScalarTrack track:clip.scalarTracks()) values.put(track.target(),sampleScalar(track,time));
        if(clip.scalarProgram()!=null) {
            SampledChannels result=AnimationExpressions.evaluateChannels(clip.scalarProgram(),Math.max(0,Math.min(clip.durationMs(),time)),budget);
            values.putAll(result.scalars()); data.putAll(result.binary32());
        }
        return new SampledChannels(values,data);
    }
    /** Fixed STEP lookup, same bounded caller time; no second sampler or clock state. */
    public static int sampleBinary32(Binary32Track track,double time) {
        if(!Double.isFinite(time)) throw new IllegalArgumentException("Nonfinite binary32 sample time");
        if(time<=track.keyTime(0)) return track.keyBits(0);
        int low=0,high=track.keyCount()-1;
        if(time>=track.keyTime(high)) return track.keyBits(high);
        while(high-low>1) {
            int middle=(low+high)>>>1;
            if(track.keyTime(middle)<=time) low=middle; else high=middle;
        }
        return track.keyBits(low);
    }

    public static double sampleScalar(ScalarTrack track, double time) {
        if (!Double.isFinite(time)) throw new IllegalArgumentException("Nonfinite sample time");
        if (track.interpolation() == CurveInterpolation.ANGLE_LINEAR || track.interpolation() == CurveInterpolation.ANGLE_SMOOTH || track.interpolation() == CurveInterpolation.FLOAT_LINEAR || track.interpolation() == CurveInterpolation.FLOAT_SMOOTH) return sampleAngle(track, time);
        if (track.interpolation() == CurveInterpolation.FLOAT_HERMITE) return sampleFloatHermite(track, time);
        if (time <= track.keyTime(0)) return track.keyValue(0);
        int last = track.keyCount() - 1;
        if (time >= track.keyTime(last)) return track.keyValue(last);
        int low = 0, high = last;
        while (high - low > 1) {
            int mid = (low + high) >>> 1;
            if (track.keyTime(mid) <= time) low = mid; else high = mid;
        }
        double av = track.keyValue(low), bv = track.keyValue(high);
        double h = track.keyTime(high) - track.keyTime(low), t = (time - track.keyTime(low)) / h;
        double t2 = t * t, t3 = t2 * t;
        return switch (track.interpolation()) {
            case ANGLE_LINEAR, ANGLE_SMOOTH, FLOAT_LINEAR, FLOAT_SMOOTH, FLOAT_HERMITE -> throw new AssertionError("Float dispatch");
            case STEP -> av;
            case LINEAR -> av + (bv - av) * t;
            case SMOOTH -> av + (bv - av) * (t2 * (3 - 2 * t));
            case SMOOTHER -> av + (bv - av) * (t3 * (t * (t * 6 - 15) + 10));
            case MONOTONE_CUBIC, HERMITE -> {
                boolean explicit = track.interpolation() != CurveInterpolation.MONOTONE_CUBIC;
                double m0 = explicit ? track.keyTangent(low) : monotoneTangent(track, low);
                double m1 = explicit ? track.keyTangent(high) : monotoneTangent(track, high);
                double result = (2*t3 - 3*t2 + 1)*av + (t3 - 2*t2 + t)*h*m0
                        + (-2*t3 + 3*t2)*bv + (t3 - t2)*h*m1;
                yield result;
            }
        };
    }

    /** Source final-cast Hermite evaluates even clamped/exact endpoints. In particular,
     * returning a raw negative-zero key would skip the polynomial's signed-zero arithmetic.
     * As in the source, an interior exact key belongs to the preceding interval. */
    private static double sampleFloatHermite(ScalarTrack track, double time) {
        if (track.keyCount() == 1) return (float) track.keyValue(0);
        int last = track.keyCount() - 1, low = 0, high = last;
        time = Math.max(track.keyTime(0), Math.min(track.keyTime(last), time));
        while (high - low > 1) {
            int middle = (low + high) >>> 1;
            if (track.keyTime(middle) < time) low = middle; else high = middle;
        }
        double h = track.keyTime(high) - track.keyTime(low), t = (time - track.keyTime(low)) / h;
        double t2 = t * t, t3 = t2 * t;
        return (float) ((2*t3 - 3*t2 + 1)*track.keyValue(low)
                + (t3 - 2*t2 + t)*h*track.keyTangent(low)
                + (-2*t3 + 3*t2)*track.keyValue(high)
                + (t3 - t2)*h*track.keyTangent(high));
    }

    /** Shortest-path Euler segment interpolation with source float arithmetic.
     * Exact keys belong to the preceding interval; wrapped endpoints need not equal
     * the authored numeric key although their rotations are equivalent. */
    private static double sampleAngle(ScalarTrack track,double time) {
        if(track.keyCount()==1)return (float)track.keyValue(0);
        int last=track.keyCount()-1;
        time=Math.min(time,track.keyTime(last));int low=0,high=last;
        while(high-low>1){int middle=(low+high)>>>1;if(track.keyTime(middle)<time)low=middle;else high=middle;}
        // Source native sampler uses first-to-last for times before the first key.
        if(time<track.keyTime(0)){low=0;high=last;}
        double t=Math.max(0,Math.min(1,(time-track.keyTime(low))/(track.keyTime(high)-track.keyTime(low))));
        if(track.interpolation()==CurveInterpolation.ANGLE_SMOOTH || track.interpolation()==CurveInterpolation.FLOAT_SMOOTH)t=t*t*(3-2*t);
        float from=(float)track.keyValue(low),delta=(float)track.keyValue(high)-from;
        if(track.interpolation()==CurveInterpolation.ANGLE_LINEAR || track.interpolation()==CurveInterpolation.ANGLE_SMOOTH){delta%=360f;if(delta>=180f)delta-=360f;if(delta< -180f)delta+=360f;}
        return from+(float)t*delta;
    }

    private static double monotoneTangent(ScalarTrack track, int i) {
        if (i == 0 || i == track.keyCount()-1) return 0;
        double h0 = track.keyTime(i)-track.keyTime(i-1), h1 = track.keyTime(i+1)-track.keyTime(i);
        double a = (track.keyValue(i)-track.keyValue(i-1))/h0, b = (track.keyValue(i+1)-track.keyValue(i))/h1;
        if (a*b <= 0) return 0;
        double w0 = 2*h1+h0, w1 = h1+2*h0;
        return (w0+w1)/(w0/a+w1/b);
    }

    public static Map<String, Transform> sample(Clip clip, double time, boolean mirror) {
        var result = new HashMap<String, Transform>();
        for (Track track : clip.tracks()) {
            Transform value = sample(track, time);
            String bone = track.bone();
            if (mirror) {
                if (bone.startsWith("left_")) bone = "right_" + bone.substring(5);
                else if (bone.startsWith("right_")) bone = "left_" + bone.substring(6);
                value = mirror(value);
            }
            result.put(bone, value);
        }
        return result;
    }

    private static Transform sample(Track track, double time) {
        var keys = track.keys();
        if (time <= keys.getFirst().timeMs()) return keys.getFirst().value();
        if (time >= keys.getLast().timeMs()) return keys.getLast().value();
        int low = 0, high = keys.size() - 1;
        while (high - low > 1) {
            int mid = (low + high) / 2;
            if (keys.get(mid).timeMs() <= time) low = mid;
            else high = mid;
        }
        Key a = keys.get(low), b = keys.get(high);
        if (track.interpolation() == Interpolation.STEP) return a.value();
        float t = unit((time - a.timeMs()) / (b.timeMs() - a.timeMs()));
        if (track.interpolation() == Interpolation.SMOOTH) t = t * t * (3 - 2 * t);
        return interpolate(a.value(), b.value(), t);
    }

    private static Transform mirror(Transform value) {
        var position = value.translation();
        var rotation = value.rotation();
        return new Transform(
                position == null ? null : new Vector(-position.x(), position.y(), position.z()),
                rotation == null
                        ? null
                        : new Quaternion(rotation.x(), -rotation.y(), -rotation.z(), rotation.w()),
                value.scale(),
                value.visible(),
                value.bend());
    }

    /** Dispatch cosmetic crossings only, bounded after a stalled client frame. */
    public static void crossedMarkers(
            Clip clip,
            Loop loop,
            int repetitions,
            double previous,
            double current,
            java.util.function.Consumer<Marker> consumer) {
        if (current <= previous || clip.markers().isEmpty()) return;
        int cycles = loop == Loop.LOOP ? repetitions : 1;
        int span = clip.loopEndMs() - clip.loopStartMs();
        int last = loop == Loop.LOOP ? Math.min(cycles-1,
                current < clip.loopEndMs() ? 0 : 1+(int)((current-clip.loopEndMs())/span)) : 0;
        int first = Math.max(0, last - 3), emitted = 0;
        for (int cycle = first; cycle <= last; cycle++) {
            double origin = cycle == 0 ? 0 : clip.loopEndMs() + (double)(cycle-1)*span - clip.loopStartMs();
            for (Marker marker : clip.markers()) {
                if (loop == Loop.LOOP && (marker.timeMs() > clip.loopEndMs()
                        || cycle > 0 && marker.timeMs() < clip.loopStartMs())) continue;
                double time = origin + marker.timeMs();
                if (time > previous && time <= current) {
                    consumer.accept(marker);
                    if (++emitted == 16) return;
                }
            }
        }
    }

    public static double end(Clip clip, Loop loop, int repetitions) {
        return loop == Loop.LOOP
                ? clip.loopEndMs() + (double) (repetitions - 1) * (clip.loopEndMs() - clip.loopStartMs())
                : clip.durationMs();
    }

    public static double phase(Clip clip, Loop loop, int repetitions, double elapsed) {
        double end = end(clip, loop, repetitions);
        if (elapsed >= end) return loop == Loop.LOOP ? clip.loopEndMs() : clip.durationMs();
        if (loop != Loop.LOOP || elapsed < clip.loopEndMs()) return Math.min(elapsed, clip.durationMs());
        return clip.loopStartMs() + (elapsed - clip.loopEndMs()) % (clip.loopEndMs() - clip.loopStartMs());
    }
}
