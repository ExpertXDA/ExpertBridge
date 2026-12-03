package dev.expertbridge.core;

import dev.expertbridge.api.SceneMedia;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SceneMediaWorkBudgetTest {
    private static SceneMedia.Cue cue(int start, int duration) {
        return new SceneMedia.Cue(SceneMedia.Kind.TEXT, start, duration, "", 0, 1, 0xffffff, 75);
    }

    @Test void sharedLargeTimelineCountsForEveryLiveToken() {
        var cues = new ArrayList<SceneMedia.Cue>();
        for (int i = 0; i < 60000; i++) cues.add(cue(i, 1));
        var index = SceneMediaCueIndex.create(cues);
        var budget = new SceneMediaWorkBudget();
        UUID first = UUID.randomUUID(), second = UUID.randomUUID();
        assertTrue(budget.replace(first, index));
        assertFalse(budget.replace(second, index));
        assertEquals(60000, budget.admittedCues());
        budget.remove(first);
        assertTrue(budget.replace(second, index));
    }

    @Test void aggregatePeakWorkCannotExceedTickBudget() {
        var index = SceneMediaCueIndex.create(Collections.nCopies(SceneMediaCueIndex.MAX_ACTIVE_CUES, cue(0, 1)));
        var budget = new SceneMediaWorkBudget();
        for (int i = 0; i < SceneMediaWorkBudget.MAX_TICK_CUES / SceneMediaCueIndex.MAX_ACTIVE_CUES; i++)
            assertTrue(budget.replace(new UUID(0, i), index));
        assertEquals(SceneMediaWorkBudget.MAX_TICK_CUES, budget.admittedActiveCues());
        assertFalse(budget.replace(new UUID(0, Long.MAX_VALUE), index));
    }
}
