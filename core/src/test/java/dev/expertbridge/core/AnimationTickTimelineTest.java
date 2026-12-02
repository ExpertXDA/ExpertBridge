package dev.expertbridge.core;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class AnimationTickTimelineTest {
    @Test void slowServerInterpolatesBetweenAuthoritativeTicks() {
        var clock = new AnimationTickTimeline();
        clock.accept(new AnimationWire.TickClock(1000, 100));
        clock.accept(new AnimationWire.TickClock(1500, 150));
        assertEquals(100, clock.sample(1500));
        assertEquals(110, clock.sample(1600));
        assertEquals(120, clock.sample(1700));
        assertEquals(130, clock.sample(1800));
        assertEquals(140, clock.sample(1900));
        assertEquals(150, clock.sample(2000));
        assertEquals(150, clock.sample(2500)); // no unreceived server tick
    }

    @Test void normalRateAndChangingDelayNeverRewind() {
        var clock = new AnimationTickTimeline();
        clock.accept(new AnimationWire.TickClock(1000, 100));
        clock.accept(new AnimationWire.TickClock(1050, 150));
        assertEquals(125, clock.sample(1075));
        clock.accept(new AnimationWire.TickClock(1550, 200));
        assertEquals(150, clock.sample(1550));
        assertEquals(175, clock.sample(1800));
        clock.accept(new AnimationWire.TickClock(1549, 250)); // stale
        assertEquals(200, clock.sample(3000));
        clock.clear();
        assertEquals(0, clock.sample(3000));
        clock.accept(new AnimationWire.TickClock(10, 50));
        assertEquals(50, clock.sample(100));
    }

    @Test void boundedDelayHandlesLongGapsAndSimultaneousSamples() {
        var clock = new AnimationTickTimeline();
        clock.accept(new AnimationWire.TickClock(1000, 0));
        clock.accept(new AnimationWire.TickClock(3000, 50));
        assertEquals(25, clock.sample(3000));
        clock.accept(new AnimationWire.TickClock(3000, 100));
        assertEquals(100, clock.sample(4000));
        assertEquals(100, clock.sample(5000));
    }
}
