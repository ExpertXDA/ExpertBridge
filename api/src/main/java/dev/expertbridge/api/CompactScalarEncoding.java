package dev.expertbridge.api;

import dev.expertbridge.api.Animations.*;
import java.util.*;

/** Pure compact wire layout shared by API-side import selection and the codec.
 * Does not encode, register or send an asset, retain mutable arrays, or sample a clock. */
public final class CompactScalarEncoding {
    private CompactScalarEncoding() {}
    /** Header flag ordinals are fixed by compact asset formats7/8. */
    public record Curve(ScalarTrack track, int vectorIndex, int flags) {
        public Curve {
            Objects.requireNonNull(track);
            if (vectorIndex<0||vectorIndex>=1024||flags<0||flags>5)
                throw new IllegalArgumentException("Compact curve layout");
        }
    }
    public record Layout(List<ScalarTrack> timeVectors, List<Curve> curves, long encodedBytes) {
        public Layout {
            if (encodedBytes<4) throw new IllegalArgumentException("Compact layout bounds");
            // Never pass caller collections to List.copyOf: their toArray may return
            // more elements than size advertised. Iterate at most the bounded count.
            timeVectors = boundedSnapshot(timeVectors);
            curves = boundedSnapshot(curves);
            checkedKeys(timeVectors);
            long keys=0;
            for (Curve curve:curves) {
                if (curve.vectorIndex()>=timeVectors.size())
                    throw new IllegalArgumentException("Compact layout vector index");
                if ((keys+=curve.track().keyCount())>Animations.MAX_PACKED_SCALAR_KEYS)
                    throw new IllegalArgumentException("Compact layout key budget");
            }
        }
    }
    private static <T> List<T> boundedSnapshot(List<T> input) {
        Objects.requireNonNull(input);
        int advertised=input.size();
        if (advertised<0||advertised>1024) throw new IllegalArgumentException("Compact layout track count");
        var owned=new ArrayList<T>();
        var iterator=input.iterator();
        while (iterator.hasNext()) {
            if (owned.size()==1024) throw new IllegalArgumentException("Compact layout track count");
            owned.add(Objects.requireNonNull(iterator.next()));
        }
        // Only our private ArrayList reaches copyOf; neither its size nor toArray
        // can change through caller code. Subsequent validation/planning uses this copy.
        return List.copyOf(owned);
    }
    private static void checkedKeys(List<ScalarTrack> tracks) {
        long keys=0;
        for (ScalarTrack track:tracks)
            if ((keys+=track.keyCount())>Animations.MAX_PACKED_SCALAR_KEYS)
                throw new IllegalArgumentException("Compact layout key budget");
    }
    public static Layout layout(List<ScalarTrack> tracks, boolean sparseTangents) {
        tracks=boundedSnapshot(tracks);
        checkedKeys(tracks);
        var vectors = new ArrayList<ScalarTrack>();
        var indices = new HashMap<TimeVector,Integer>();
        var curves = new ArrayList<Curve>();
        long bytes = 4; // vector and curve counts
        for (ScalarTrack track : tracks) {
            var times = new TimeVector(track);
            Integer index = indices.get(times);
            if (index == null) {
                index = vectors.size(); indices.put(times, index); vectors.add(track);
                bytes += 2L + 8L * track.keyCount();
            }
            boolean floats = true;
            int tangents = 0;
            for (int k=0;k<track.keyCount();k++) {
                double value = track.keyValue(k);
                floats &= Double.doubleToRawLongBits(value) == Double.doubleToRawLongBits((double)(float)value);
                if (Double.doubleToRawLongBits(track.keyTangent(k)) != 0) tangents++;
            }
            int flags = floats ? 1 : 0;
            long tangentBytes = 0;
            if (tangents != 0) {
                long denseBytes = 8L * track.keyCount();
                long sparseBytes = (track.keyCount()+7L)/8 + 8L * tangents;
                boolean sparse = sparseTangents && sparseBytes < denseBytes;
                flags |= sparse ? 4 : 2;
                tangentBytes = sparse ? sparseBytes : denseBytes;
            }
            curves.add(new Curve(track,index,flags));
            bytes += utfBytes(track.target()) + 5L + (floats ? 4L : 8L)*track.keyCount() + tangentBytes;
        }
        return new Layout(vectors,curves,bytes);
    }
    /** Exact compact (formats7/8/9) size, without encoded bytes or per-key objects. */
    public static long encodedBytes(Clip clip) {
        if (!clip.compactScalars()) throw new IllegalArgumentException("Compact scalar clip required");
        boolean typed = clip.requiresBinary32Data();
        long bytes = (typed ? 2L : 1L) + utfBytes(clip.id().value()) + 4 + utfBytes(clip.rig().id().value()) + 4 + 1;
        for (Bone bone : clip.rig().bones())
            bytes += utfBytes(bone.id()) + utfBytes(bone.parent()==null?"":bone.parent()) + transformBytes(bone.bind()) + 1;
        bytes++; // transform track count
        for (Track track : clip.tracks()) {
            bytes += utfBytes(track.bone()) + 3;
            for (Key key : track.keys()) bytes += 4 + transformBytes(key.value());
        }
        bytes += 8 + layout(clip.scalarTracks(),clip.sparseScalarTangents()).encodedBytes() + 1;
        ScalarProgram program = clip.scalarProgram();
        if (program != null) {
            bytes += 4L + (typed ? 19L : 15L) * program.nodes().size();
            for (ScalarOutput output : program.outputs()) bytes += utfBytes(output.target()) + (typed ? 4 : 3);
            bytes += layout(program.curves(),clip.sparseScalarTangents()).encodedBytes();
            if (typed) bytes += Binary32Encoding.layout(program.dataCurves()).encodedBytes();
        }
        bytes++;
        for (Marker marker : clip.markers()) bytes += utfBytes(marker.id()) + 5;
        return bytes;
    }
    private static int transformBytes(Transform transform) {
        return 1 + (transform.translation()==null?0:12) + (transform.rotation()==null?0:16)
                + (transform.scale()==null?0:12) + (transform.visible()==null?0:1) + (transform.bend()==null?0:4);
    }
    private static int utfBytes(String value) {
        int bytes = 2;
        for (int i=0;i<value.length();i++) {
            char c=value.charAt(i); bytes += c>=1&&c<=127 ? 1 : c<=2047 ? 2 : 3;
        }
        return bytes;
    }
    private static final class TimeVector {
        private final ScalarTrack track;
        private final int hash;
        TimeVector(ScalarTrack track) {
            this.track=track;int h=1;for(int k=0;k<track.keyCount();k++)h=31*h+Double.hashCode(track.keyTime(k));hash=h;
        }
        @Override public int hashCode(){return hash;}
        @Override public boolean equals(Object other) {
            if(!(other instanceof TimeVector vector)||track.keyCount()!=vector.track.keyCount())return false;
            for(int k=0;k<track.keyCount();k++)if(Double.doubleToRawLongBits(track.keyTime(k))!=Double.doubleToRawLongBits(vector.track.keyTime(k)))return false;
            return true;
        }
    }
}
