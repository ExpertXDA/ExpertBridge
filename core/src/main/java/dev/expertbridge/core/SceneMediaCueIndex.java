package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.util.*;

/** Immutable time index for client scene-media evaluation. */
public final class SceneMediaCueIndex {
    public static final int MAX_ACTIVE_CUES = 256, MAX_AUDIO_PATHS = 32;

    private final int size, maxActive;
    private final int[] starts, sourceOrder, maxEndTree;
    private final List<String> audioPaths;

    private SceneMediaCueIndex(List<SceneMedia.Cue> input) {
        var cues = SceneMedia.validate(input);
        size = cues.size();
        long[] ordered = new long[size];
        int[] ends = new int[size];
        var audio = new LinkedHashSet<String>();
        for (int i = 0; i < size; i++) {
            var cue = cues.get(i);
            int end = cue.start() + cue.duration();
            ordered[i] = ((long) cue.start() << 32) | (i & 0xffffffffL);
            ends[i] = end;
            if (cue.kind() == SceneMedia.Kind.AUDIO && audio.add(cue.value()) && audio.size() > MAX_AUDIO_PATHS)
                throw new IllegalArgumentException("Media audio path budget");
        }
        Arrays.sort(ordered);
        starts = new int[size];
        sourceOrder = new int[size];
        for (int i = 0; i < size; i++) {
            starts[i] = (int) (ordered[i] >>> 32);
            sourceOrder[i] = (int) ordered[i];
        }
        Arrays.sort(ends);
        int active = 0, peak = 0, start = 0, end = 0;
        while (start < size) {
            if (starts[start] < ends[end]) {
                peak = Math.max(peak, ++active);
                if (peak > MAX_ACTIVE_CUES) throw new IllegalArgumentException("Media active cue budget");
                start++;
            } else {
                active--;
                end++;
            }
        }
        maxActive = peak;
        audioPaths = List.copyOf(audio);

        int leaves = 1;
        while (leaves < size) leaves <<= 1;
        maxEndTree = new int[leaves << 1];
        Arrays.fill(maxEndTree, Integer.MIN_VALUE);
        for (int i = 0; i < size; i++) {
            var cue = cues.get(sourceOrder[i]);
            maxEndTree[leaves + i] = cue.start() + cue.duration();
        }
        for (int i = leaves - 1; i > 0; i--)
            maxEndTree[i] = Math.max(maxEndTree[i << 1], maxEndTree[i << 1 | 1]);
    }

    public static SceneMediaCueIndex create(List<SceneMedia.Cue> cues) {
        return new SceneMediaCueIndex(cues);
    }

    public int size() { return size; }
    public int maxActiveCues() { return maxActive; }
    public List<String> audioPaths() { return audioPaths; }

    /** Returns active cue indexes in original source order without traversing inactive cues. */
    public int[] active(double time) {
        if (!Double.isFinite(time)) return new int[0];
        int limit = upperBound(time);
        if (limit == 0 || maxEndTree[1] <= time) return new int[0];
        int[] found = new int[maxActive];
        int count = collect(1, 0, maxEndTree.length >> 1, limit, time, found, 0);
        Arrays.sort(found, 0, count);
        return Arrays.copyOf(found, count);
    }

    private int upperBound(double time) {
        int low = 0, high = size;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (starts[middle] <= time) low = middle + 1;
            else high = middle;
        }
        return low;
    }

    private int collect(int node, int from, int to, int limit, double time, int[] found, int count) {
        if (from >= limit || maxEndTree[node] <= time) return count;
        if (to - from == 1) {
            if (count >= found.length) throw new IllegalStateException("Media active cue index overflow");
            found[count++] = sourceOrder[from];
            return count;
        }
        int middle = (from + to) >>> 1;
        count = collect(node << 1, from, middle, limit, time, found, count);
        return collect(node << 1 | 1, middle, to, limit, time, found, count);
    }
}
