package dev.expertbridge.client;
import net.minecraft.client.DeltaTracker;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Real vanilla Timer + production policy; not a live-world/render integration test. */
class NativeBonesTargetPartialTest {
    private static DeltaTracker.Timer timer() {
        var t = new DeltaTracker.Timer(20, 0, ms -> ms);
        t.advanceTime(25, true);
        return t;
    }
    @Test void normalTargetUsesResidualNotFrozenCameraOne() {
        var t = timer(); t.updateFrozenState(true);
        assertEquals(.5f, NativeBones.targetPartial(t, false));
        assertNotEquals(1f, NativeBones.targetPartial(t, false));
    }
    @Test void frozenTargetMatchesWorldPolicy() {
        var t = timer(); t.updateFrozenState(true);
        assertEquals(1f, NativeBones.targetPartial(t, true));
    }
    @Test void pausedTargetKeepsPausedResidual() {
        var t = timer(); t.updatePauseState(true);
        assertEquals(.5f, NativeBones.targetPartial(t, false));
    }
    @Test void freezeTransitionDoesNotInventUnconditionalOne() {
        var t = timer();
        assertEquals(t.getGameTimeDeltaPartialTick(false), NativeBones.targetPartial(t, true));
        assertEquals(.5f, NativeBones.targetPartial(t, true));
    }
    @Test void repeatedCameraPartnerAndWorldSelectionsDoNotAdvanceClock() {
        var t = timer(); t.updateFrozenState(true);
        for (int i = 0; i < 6; i++) {
            assertEquals(t.getGameTimeDeltaPartialTick(true), NativeBones.targetPartial(t, false));
            assertEquals(1f, NativeBones.targetPartial(t, true));
        }
    }
}
