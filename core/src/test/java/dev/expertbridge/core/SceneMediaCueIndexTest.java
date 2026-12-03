package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SceneMediaCueIndexTest {
    private static SceneMedia.Cue text(int start, int duration) {
        return new SceneMedia.Cue(SceneMedia.Kind.TEXT, start, duration, "", 0, 1, 0xffffff, 75);
    }

    @Test void maximumSparseTimelineQueriesOnlyActiveCues() {
        var cues = new ArrayList<SceneMedia.Cue>(SceneMedia.MAX_CUES);
        for (int i = 0; i < SceneMedia.MAX_CUES; i++) cues.add(text(i % 72001, 1));
        var index = SceneMediaCueIndex.create(cues);
        assertEquals(SceneMedia.MAX_CUES, index.size());
        assertEquals(2, index.maxActiveCues());
        assertArrayEquals(new int[]{42, 72043}, index.active(42.5));
        assertArrayEquals(new int[]{43, 72044}, index.active(43));
        assertArrayEquals(new int[0], index.active(-1));
    }

    @Test void activeResultsPreserveSourceOrderAndHalfOpenBounds() {
        var index = SceneMediaCueIndex.create(List.of(text(10, 10), text(0, 30), text(10, 1)));
        assertArrayEquals(new int[]{0, 1, 2}, index.active(10));
        assertArrayEquals(new int[]{0, 1}, index.active(11));
        assertArrayEquals(new int[]{1}, index.active(20));
        assertArrayEquals(new int[0], index.active(30));
    }

    @Test void excessiveOverlapAndAudioPathsAreRejectedBeforeTicks() {
        assertThrows(IllegalArgumentException.class,
                () -> SceneMediaCueIndex.create(Collections.nCopies(SceneMediaCueIndex.MAX_ACTIVE_CUES + 1, text(0, 1))));
        var audio = new ArrayList<SceneMedia.Cue>();
        for (int i = 0; i <= SceneMediaCueIndex.MAX_AUDIO_PATHS; i++)
            audio.add(new SceneMedia.Cue(SceneMedia.Kind.AUDIO, i, 1, "clip/" + i, 0, 1, 0xffffff, 75));
        assertThrows(IllegalArgumentException.class, () -> SceneMediaCueIndex.create(audio));
    }
}
