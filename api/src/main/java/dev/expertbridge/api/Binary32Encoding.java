package dev.expertbridge.api;

import java.util.*;

/** Exact typed STEP wire layout, reusing equal time vectors without changing the
 * conservative per-track decoded-memory charge. Never retains mutable arrays. */
public final class Binary32Encoding {
    private Binary32Encoding() {}
    public record Curve(Binary32Track track, int vectorIndex) {
        public Curve {
            Objects.requireNonNull(track);
            if(vectorIndex<0 || vectorIndex>=128) throw new IllegalArgumentException("Binary32 layout vector index");
        }
    }
    public record Layout(List<Binary32Track> timeVectors, List<Curve> curves, long encodedBytes) {
        public Layout {
            if(encodedBytes<4) throw new IllegalArgumentException("Binary32 layout byte count");
            timeVectors = owned(timeVectors); curves = owned(curves);
            long timeKeys=0,curveKeys=0;
            for(Binary32Track track:timeVectors)
                if((timeKeys+=track.keyCount())>Animations.MAX_PACKED_SCALAR_KEYS)
                    throw new IllegalArgumentException("Binary32 layout key budget");
            for(Curve curve:curves) {
                if(curve.vectorIndex()>=timeVectors.size()) throw new IllegalArgumentException("Binary32 layout vector index");
                if((curveKeys+=curve.track().keyCount())>Animations.MAX_PACKED_SCALAR_KEYS)
                    throw new IllegalArgumentException("Binary32 layout key budget");
            }
        }
    }
    public static Layout layout(List<Binary32Track> tracks) {
        tracks = owned(tracks);
        var times = new ArrayList<Binary32Track>();
        var curves = new ArrayList<Curve>();
        var indices = new HashMap<TimeVector,Integer>();
        long bytes = 4, keys = 0;
        for (Binary32Track track : tracks) {
            if ((keys += track.keyCount()) > Animations.MAX_PACKED_SCALAR_KEYS)
                throw new IllegalArgumentException("Binary32 curve key budget");
            var vector = new TimeVector(track);
            Integer index = indices.get(vector);
            if (index == null) {
                index = times.size(); indices.put(vector,index); times.add(track);
                bytes += 2L + 8L * track.keyCount();
            }
            curves.add(new Curve(track,index));
            bytes += 2L + track.target().length() + 2L + 4L * track.keyCount();
        }
        return new Layout(times,curves,bytes);
    }
    private static <T> List<T> owned(List<T> input) {
        Objects.requireNonNull(input);
        var result=new ArrayList<T>();
        for(T value:input) {
            if(result.size()>=128) throw new IllegalArgumentException("Binary32 curve count");
            result.add(Objects.requireNonNull(value));
        }
        return List.copyOf(result);
    }
    private static final class TimeVector {
        private final Binary32Track track;
        private final int hash;
        TimeVector(Binary32Track track) {
            this.track=track; int h=1;
            for(int i=0;i<track.keyCount();i++) h=31*h+Double.hashCode(track.keyTime(i));
            hash=h;
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object other) {
            if (!(other instanceof TimeVector vector) || track.keyCount()!=vector.track.keyCount()) return false;
            for(int i=0;i<track.keyCount();i++)
                if(Double.doubleToRawLongBits(track.keyTime(i))!=Double.doubleToRawLongBits(vector.track.keyTime(i))) return false;
            return true;
        }
    }
}
