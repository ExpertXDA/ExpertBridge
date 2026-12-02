package dev.expertbridge.core;

import dev.expertbridge.api.*;
import dev.expertbridge.api.Animations.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static dev.expertbridge.api.Animations.*;
import static org.junit.jupiter.api.Assertions.*;

/** Hostile Java collection contracts cannot change the retained bounded plan. */
class CompactScalarOwnershipTest {
    private static ScalarTrack track(int count) {
        double[] data=new double[count*3];for(int k=0;k<count;k++)data[k*3]=k;
        return ScalarTrack.fromPacked("x",ScalarUnit.UNITLESS,CurveInterpolation.STEP,data);
    }
    private static <T> List<T> hostile(List<T> contents,int reported,AtomicInteger nextCalls) {
        return new AbstractList<T>() {
            @Override public int size(){return reported;}
            @Override public T get(int index){throw new AssertionError("caller get must not be reused");}
            @Override public Iterator<T> iterator(){
                var iterator=contents.iterator();return new Iterator<T>() {
                    public boolean hasNext(){return iterator.hasNext();}
                    public T next(){nextCalls.incrementAndGet();return iterator.next();}
                };
            }
            @Override public Object[] toArray(){throw new AssertionError("caller toArray must not allocate");}
            @Override public <U> U[] toArray(U[] target){throw new AssertionError("caller typed toArray must not allocate");}
        };
    }
    @Test void changingTraversalCannotReplaceValidatedKeysWithHeavyTracks() {
        ScalarTrack tiny=track(1),heavy=track(MAX_COMPACT_TRACK_KEYS);var iterations=new AtomicInteger();
        List<ScalarTrack> input=new AbstractList<>() {
            public int size(){return 6;}
            public ScalarTrack get(int index){throw new AssertionError("iterator only");}
            @Override public Iterator<ScalarTrack> iterator(){return Collections.nCopies(6,iterations.incrementAndGet()==1?tiny:heavy).iterator();}
            @Override public Object[] toArray(){throw new AssertionError("do not trust toArray");}
        };
        var layout=CompactScalarEncoding.layout(input,true);
        assertEquals(1,iterations.get());assertEquals(6,layout.curves().stream().mapToInt(c->c.track().keyCount()).sum());
        assertTrue(layout.curves().stream().allMatch(c->c.track()==tiny));
        assertThrows(IllegalArgumentException.class,()->CompactScalarEncoding.layout(input,true));
        assertEquals(2,iterations.get()); // Reusing the caller now snapshots heavy tracks and rejects them.
    }
    @Test void liedAboutIteratorLengthStopsBeforeReadingElement1025() {
        ScalarTrack tiny=track(1);var reads=new AtomicInteger();
        var input=hostile(Collections.nCopies(1025,tiny),1,reads);
        assertThrows(IllegalArgumentException.class,()->CompactScalarEncoding.layout(input,true));assertEquals(1024,reads.get());
        reads.set(0);assertThrows(IllegalArgumentException.class,()->new CompactScalarEncoding.Layout(input,List.of(),4));assertEquals(1024,reads.get());
        var entry=new CompactScalarEncoding.Curve(tiny,0,1);reads.set(0);
        var curves=hostile(Collections.nCopies(1025,entry),0,reads);
        assertThrows(IllegalArgumentException.class,()->new CompactScalarEncoding.Layout(List.of(tiny),curves,4));assertEquals(1024,reads.get());
    }
    @Test void hostileToArrayIsNeverConsultedAndCallerMutationCannotAlterPlan() {
        ScalarTrack tiny=track(1);var contents=new ArrayList<>(List.of(tiny));var reads=new AtomicInteger();
        var source=hostile(contents,1,reads);var plan=CompactScalarEncoding.layout(source,false);
        assertEquals(1,reads.get());contents.clear();assertEquals(1,plan.timeVectors().size());assertSame(tiny,plan.curves().getFirst().track());
        var vectors=hostile(List.of(tiny),1,new AtomicInteger());
        var curves=hostile(List.of(new CompactScalarEncoding.Curve(tiny,0,1)),1,new AtomicInteger());
        var layout=new CompactScalarEncoding.Layout(vectors,curves,4);
        assertEquals(1,layout.timeVectors().size());assertEquals(1,layout.curves().size());
        assertThrows(UnsupportedOperationException.class,()->layout.timeVectors().clear());assertThrows(UnsupportedOperationException.class,()->layout.curves().clear());
    }
    @Test void layoutConstructorRevalidatesOwnedKeyAndIndexBounds() {
        ScalarTrack heavy=track(MAX_COMPACT_TRACK_KEYS),tiny=track(1);var reads=new AtomicInteger();
        var heavyVectors=hostile(Collections.nCopies(6,heavy),1,reads);
        assertThrows(IllegalArgumentException.class,()->new CompactScalarEncoding.Layout(heavyVectors,List.of(),4));assertEquals(6,reads.get());
        var heavyCurves=Collections.nCopies(6,new CompactScalarEncoding.Curve(heavy,0,1));
        assertThrows(IllegalArgumentException.class,()->new CompactScalarEncoding.Layout(List.of(heavy),heavyCurves,4));
        assertThrows(IllegalArgumentException.class,()->new CompactScalarEncoding.Layout(List.of(tiny),List.of(new CompactScalarEncoding.Curve(tiny,1,1)),4));
        assertThrows(NullPointerException.class,()->CompactScalarEncoding.layout(Arrays.asList((ScalarTrack)null),true));
    }
    @Test void infiniteIteratorAndOversizedAdvertisedCountCannotAllocateUnboundedLists() {
        ScalarTrack tiny=track(1);var reads=new AtomicInteger();
        List<ScalarTrack> forever=new AbstractList<>() {
            public int size(){return 0;}
            public ScalarTrack get(int index){throw new AssertionError("iterator only");}
            public Iterator<ScalarTrack> iterator(){return new Iterator<>(){public boolean hasNext(){return true;}public ScalarTrack next(){reads.incrementAndGet();return tiny;}};}
        };
        assertThrows(IllegalArgumentException.class,()->CompactScalarEncoding.layout(forever,true));assertEquals(1024,reads.get());
        List<ScalarTrack> oversized=new AbstractList<>() {
            public int size(){return Integer.MAX_VALUE;}
            public ScalarTrack get(int index){throw new AssertionError("must reject before traversal");}
            public Iterator<ScalarTrack> iterator(){throw new AssertionError("must reject before iteration");}
        };
        assertThrows(IllegalArgumentException.class,()->CompactScalarEncoding.layout(oversized,true));
        assertThrows(IllegalArgumentException.class,()->new CompactScalarEncoding.Layout(oversized,List.of(),4));
    }
}
